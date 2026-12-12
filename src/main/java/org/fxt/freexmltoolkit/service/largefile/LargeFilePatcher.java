package org.fxt.freexmltoolkit.service.largefile;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileStore;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFileAttributeView;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.BooleanSupplier;
import java.util.function.LongConsumer;

/**
 * Writes changes into a large file without loading it: byte ranges are replaced in one streaming
 * pass into a temporary file next to it, which then replaces the original (atomically where the
 * file system can). The bytes outside the ranges are copied unchanged. A cancelled or failed run
 * leaves the original as it was.
 */
public final class LargeFilePatcher {

    /** Bytes copied per step (cancel and progress are checked between steps). */
    private static final long STEP = 64L * 1024 * 1024;

    /**
     * One replacement.
     *
     * @param start the first byte replaced
     * @param end   the offset after the last byte replaced
     * @param bytes what replaces them
     */
    public record Patch(long start, long end, byte[] bytes) {
        public Patch {
            if (start < 0 || end < start) {
                throw new IllegalArgumentException("Invalid range " + start + ".." + end);
            }
        }
    }

    /**
     * The outcome.
     *
     * @param size   the new file size
     * @param backup the backup of the old file, or {@code null}
     */
    public record Result(long size, Path backup) {
    }

    /**
     * Setting: whether writing into a large file keeps the previous version as {@code <name>.bak}
     * next to it ({@code true} / {@code false}, default {@code false}).
     */
    public static final String BACKUP_PROPERTY = "largefile.backup";

    private LargeFilePatcher() {
    }

    /**
     * Applies the patches.
     *
     * @param expectedSize     the file size the patches were made for
     * @param expectedModified the modification time (ms) the patches were made for
     * @param keepBackup       whether the old file is kept as {@code <name>.bak}
     * @param progress         receives the bytes written so far (may be {@code null})
     * @param cancelled        polled between steps (may be {@code null})
     * @throws IOException when the file changed since, the patches overlap or leave the file, there is
     *                     not enough space, or writing fails
     */
    public static Result apply(Path file, long expectedSize, long expectedModified, List<Patch> patches,
                               boolean keepBackup, LongConsumer progress, BooleanSupplier cancelled) throws IOException {
        long size = Files.size(file);
        long modified = Files.getLastModifiedTime(file).toMillis();
        if (size != expectedSize || modified != expectedModified) {
            throw new IOException(file.getFileName() + " was changed on disk; reload it before applying changes.");
        }
        List<Patch> sorted = new ArrayList<>(patches);
        sorted.sort(Comparator.comparingLong(Patch::start));
        long newSize = size;
        long previousEnd = 0;
        for (Patch patch : sorted) {
            if (patch.start() < previousEnd || patch.end() > size) {
                throw new IOException("The changes overlap or lie outside the file.");
            }
            previousEnd = patch.end();
            newSize += patch.bytes().length - (patch.end() - patch.start());
        }
        Path folder = file.toAbsolutePath().getParent();
        FileStore store = Files.getFileStore(folder);
        if (store.getUsableSpace() < newSize) {
            throw new IOException("Not enough free space in " + folder + " to write " + newSize + " bytes.");
        }
        Path temp = folder.resolve("." + file.getFileName() + ".fxt-" + Long.toHexString(ThreadLocalRandom.current().nextLong())
                + ".tmp");
        boolean done = false;
        try {
            long written = 0;
            try (FileChannel in = FileChannel.open(file, StandardOpenOption.READ);
                 FileChannel out = FileChannel.open(temp, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)) {
                long at = 0;
                for (Patch patch : sorted) {
                    written = copy(in, out, at, patch.start(), written, progress, cancelled);
                    ByteBuffer replacement = ByteBuffer.wrap(patch.bytes());
                    while (replacement.hasRemaining()) {
                        out.write(replacement);
                    }
                    written += patch.bytes().length;
                    at = patch.end();
                }
                copy(in, out, at, size, written, progress, cancelled);
                out.force(true);
            }
            copyPermissions(file, temp);
            Path backup = null;
            if (keepBackup) {
                backup = file.resolveSibling(file.getFileName() + ".bak");
                Files.move(file, backup, StandardCopyOption.REPLACE_EXISTING);
                try {
                    Files.move(temp, file);
                } catch (IOException e) {
                    // put the original back so the file never goes missing
                    try {
                        Files.move(backup, file);
                    } catch (IOException restore) {
                        e.addSuppressed(restore);
                    }
                    throw e;
                }
            } else {
                try {
                    Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                } catch (AtomicMoveNotSupportedException e) {
                    Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
                }
            }
            done = true;
            return new Result(newSize, backup);
        } finally {
            if (!done) {
                Files.deleteIfExists(temp);
            }
        }
    }

    /**
     * Writes a replacement of the same length into the file itself, without copying the file: only the
     * bytes that differ are written, after the bytes they replace were stored in the journal. A crash in
     * between leaves a journal record that restores the earlier content ({@link LargeFileJournal}).
     *
     * @param patch a replacement whose length equals its range's
     * @return the result (same size, no backup); whether anything was written is in {@link Result#size()}
     * @throws IOException when the file changed since, or writing fails (the journal then still holds the
     *                     old bytes, so the next opening offers to restore them)
     */
    public static Result applyInPlace(Path file, long expectedSize, long expectedModified, Patch patch,
                                      LargeFileJournal journal) throws IOException {
        long size = Files.size(file);
        long modified = Files.getLastModifiedTime(file).toMillis();
        if (size != expectedSize || modified != expectedModified) {
            throw new IOException(file.getFileName() + " was changed on disk; reload it before applying changes.");
        }
        int length = patch.bytes().length;
        if (patch.end() - patch.start() != length || patch.end() > size) {
            throw new IllegalArgumentException("An in-place patch keeps its range's length.");
        }
        try (FileChannel channel = FileChannel.open(file, StandardOpenOption.READ, StandardOpenOption.WRITE)) {
            ByteBuffer read = ByteBuffer.allocate(length);
            while (read.hasRemaining()) {
                if (channel.read(read, patch.start() + read.position()) < 0) {
                    throw new IOException("Unexpected end of file.");
                }
            }
            byte[] old = read.array();
            byte[] replacement = patch.bytes();
            int from = 0;
            while (from < length && old[from] == replacement[from]) {
                from++;
            }
            int to = length;
            while (to > from && old[to - 1] == replacement[to - 1]) {
                to--;
            }
            if (from == to) {
                return new Result(size, null);
            }
            long offset = patch.start() + from;
            journal.begin(file, offset, size, java.util.Arrays.copyOfRange(old, from, to));
            ByteBuffer write = ByteBuffer.wrap(replacement, from, to - from);
            while (write.hasRemaining()) {
                channel.write(write, offset + (write.position() - from));
            }
            channel.force(true);
        }
        journal.finish(file);
        return new Result(size, null);
    }

    private static long copy(FileChannel in, FileChannel out, long from, long to, long written, LongConsumer progress,
                             BooleanSupplier cancelled) throws IOException {
        long at = from;
        long total = written;
        while (at < to) {
            if (cancelled != null && cancelled.getAsBoolean()) {
                throw new CancellationException("Cancelled");
            }
            long step = Math.min(STEP, to - at);
            long moved = 0;
            while (moved < step) {
                long n = in.transferTo(at + moved, step - moved, out);
                if (n <= 0) {
                    throw new IOException("Unexpected end of file at " + (at + moved) + ".");
                }
                moved += n;
            }
            at += step;
            total += step;
            if (progress != null) {
                progress.accept(total);
            }
        }
        return total;
    }

    private static void copyPermissions(Path from, Path to) {
        try {
            PosixFileAttributeView source = Files.getFileAttributeView(from, PosixFileAttributeView.class);
            PosixFileAttributeView target = Files.getFileAttributeView(to, PosixFileAttributeView.class);
            if (source != null && target != null) {
                target.setPermissions(source.readAttributes().permissions());
            }
        } catch (IOException | UnsupportedOperationException e) {
            // keep the defaults of a new file
        }
    }
}
