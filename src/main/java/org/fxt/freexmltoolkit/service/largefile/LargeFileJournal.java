package org.fxt.freexmltoolkit.service.largefile;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.Channels;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Optional;

/**
 * The undo record of a write into a large file in place ({@link LargeFilePatcher#applyInPlace}): before
 * the new bytes are written, the bytes they replace are stored here and forced to disk; after the write
 * is on disk, the record is deleted. A record that is still there means the write may have been
 * interrupted (crash, power loss): {@link Pending#restore()} puts the old bytes back, which always gives
 * the consistent file from before the write.
 */
public final class LargeFileJournal {

    private static final int MAGIC = 0x46584a4c; // "FXJL"
    private static final String SUFFIX = ".journal";

    private final Path directory;

    /** @param directory where the records are kept (created on the first write) */
    public LargeFileJournal(Path directory) {
        this.directory = directory;
    }

    /** The journal in {@code ~/.freeXmlToolkit/cache/largefile/journal}. */
    public static LargeFileJournal inUserCache() {
        return new LargeFileJournal(LargeFileIndexCache.defaultDirectory().resolve("journal"));
    }

    /** A record of an unfinished write. */
    public final class Pending {
        private final Path record;
        private final long offset;
        private final long size;
        private final byte[] old;

        private Pending(Path record, long offset, long size, byte[] old) {
            this.record = record;
            this.offset = offset;
            this.size = size;
            this.old = old;
        }

        /** @return the offset of the bytes that were being replaced */
        public long offset() {
            return offset;
        }

        /** @return the number of bytes that were being replaced */
        public int length() {
            return old.length;
        }

        /**
         * Writes the old bytes back and deletes the record.
         *
         * @throws IOException when the file's size is no longer the one the record was made for
         */
        public void restore(Path file) throws IOException {
            if (Files.size(file) != size) {
                throw new IOException(file.getFileName() + " was changed since; its earlier content cannot be restored.");
            }
            try (FileChannel channel = FileChannel.open(file, StandardOpenOption.WRITE)) {
                ByteBuffer buffer = ByteBuffer.wrap(old);
                while (buffer.hasRemaining()) {
                    channel.write(buffer, offset + buffer.position());
                }
                channel.force(true);
            }
            Files.deleteIfExists(record);
        }

        /** Deletes the record and keeps the file as it is. */
        public void discard() throws IOException {
            Files.deleteIfExists(record);
        }
    }

    /** @return the unfinished write of a file, if there is one */
    public Optional<Pending> pending(Path file) {
        Path record = record(file);
        if (!Files.isRegularFile(record)) {
            return Optional.empty();
        }
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(Files.newInputStream(record)))) {
            if (in.readInt() != MAGIC || !in.readUTF().equals(key(file))) {
                return Optional.empty();
            }
            long offset = in.readLong();
            long size = in.readLong();
            int length = in.readInt();
            byte[] old = in.readNBytes(length);
            if (old.length != length || offset < 0 || offset + length > size) {
                return Optional.empty();
            }
            return Optional.of(new Pending(record, offset, size, old));
        } catch (IOException | RuntimeException e) {
            return Optional.empty();       // a record cut short was never completed: the write did not start
        }
    }

    /** Stores the bytes a write is about to replace and forces them to disk. */
    void begin(Path file, long offset, long size, byte[] old) throws IOException {
        Files.createDirectories(directory);
        Path record = record(file);
        Path temp = directory.resolve(record.getFileName() + ".tmp");
        try (FileChannel channel = FileChannel.open(temp, StandardOpenOption.CREATE, StandardOpenOption.WRITE,
                StandardOpenOption.TRUNCATE_EXISTING);
             DataOutputStream out = new DataOutputStream(Channels.newOutputStream(channel))) {
            out.writeInt(MAGIC);
            out.writeUTF(key(file));
            out.writeLong(offset);
            out.writeLong(size);
            out.writeInt(old.length);
            out.write(old);
            out.flush();
            channel.force(true);
        }
        try {
            Files.move(temp, record, java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                    java.nio.file.StandardCopyOption.ATOMIC_MOVE);
        } catch (java.nio.file.AtomicMoveNotSupportedException e) {
            Files.move(temp, record, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        }
    }

    /** Deletes the record after the write is on disk. */
    void finish(Path file) throws IOException {
        Files.deleteIfExists(record(file));
    }

    private Path record(Path file) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-1").digest(key(file).getBytes(StandardCharsets.UTF_8));
            return directory.resolve(HexFormat.of().formatHex(digest) + SUFFIX);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String key(Path file) {
        return file.toAbsolutePath().normalize().toString();
    }
}
