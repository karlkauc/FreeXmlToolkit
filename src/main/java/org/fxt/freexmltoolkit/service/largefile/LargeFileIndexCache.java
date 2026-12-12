package org.fxt.freexmltoolkit.service.largefile;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.FileTime;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.zip.CRC32;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * Keeps what the Large File Viewer learned about a file - the row index, later also the structure
 * checkpoints and statistics - in the application's cache folder, so opening the same file again does
 * not read it once more (130 GB take minutes). An entry is a set of named sections and is valid only
 * for the same path, size, modification time and the same first and last 64 KB of the file. The folder
 * is kept below a size limit: the entries used longest ago are deleted first.
 *
 * <p>Entries are written to a temporary file and moved into place, so a reader never sees half an
 * entry; a damaged entry counts as missing.
 */
public final class LargeFileIndexCache {

    private static final Logger logger = LogManager.getLogger(LargeFileIndexCache.class);

    /** Setting: the size limit of the cache folder in MB ({@code 0} turns the cache off). */
    public static final String MAX_MB_PROPERTY = "largefile.indexCache.maxMb";
    /** The default size limit in MB. */
    public static final long DEFAULT_MAX_MB = 2048;
    /** Files smaller than this are indexed again instead (faster than reading an entry). */
    public static final long MIN_CACHED_SIZE = 64L * 1024 * 1024;

    private static final int MAGIC = 0x46585449; // "FXTI"
    private static final int VERSION = 1;
    private static final int SAMPLE = 64 * 1024;
    private static final String SUFFIX = ".idx";

    /**
     * What identifies the file an entry was made for.
     *
     * @param path     the absolute, normalized path
     * @param size     the size in bytes
     * @param modified the modification time in ms
     * @param head     CRC32 of the first 64 KB
     * @param tail     CRC32 of the last 64 KB
     */
    public record Fingerprint(String path, long size, long modified, long head, long tail) {

        /** Reads the fingerprint of a file (two 64-KB reads). */
        public static Fingerprint of(Path file) throws IOException {
            Path absolute = file.toAbsolutePath().normalize();
            long size = Files.size(absolute);
            long modified = Files.getLastModifiedTime(absolute).toMillis();
            try (FileChannel channel = FileChannel.open(absolute, StandardOpenOption.READ)) {
                return new Fingerprint(absolute.toString(), size, modified, crc(channel, 0, size),
                        crc(channel, Math.max(0, size - SAMPLE), size));
            }
        }

        private static long crc(FileChannel channel, long from, long size) throws IOException {
            ByteBuffer buffer = ByteBuffer.allocate((int) Math.min(SAMPLE, size - from));
            while (buffer.hasRemaining()) {
                if (channel.read(buffer, from + buffer.position()) < 0) {
                    break;
                }
            }
            CRC32 crc = new CRC32();
            crc.update(buffer.array(), 0, buffer.position());
            return crc.getValue();
        }
    }

    private final Path directory;
    private final long maxBytes;

    /**
     * @param directory the cache folder (created on the first write)
     * @param maxBytes  the size limit of the folder; {@code 0} or less turns the cache off
     */
    public LargeFileIndexCache(Path directory, long maxBytes) {
        this.directory = directory;
        this.maxBytes = maxBytes;
    }

    /** The cache in {@code ~/.freeXmlToolkit/cache/largefile} with the given limit in MB. */
    public static LargeFileIndexCache inUserCache(long maxMb) {
        return new LargeFileIndexCache(defaultDirectory(), maxMb * 1024 * 1024);
    }

    /** @return {@code ~/.freeXmlToolkit/cache/largefile} */
    public static Path defaultDirectory() {
        return Path.of(System.getProperty("user.home"), ".freeXmlToolkit", "cache", "largefile");
    }

    /** @return the limit in MB from a stored setting value; the default when missing or invalid */
    public static long maxMb(String setting) {
        if (setting == null || setting.isBlank()) {
            return DEFAULT_MAX_MB;
        }
        try {
            return Math.max(0, Long.parseLong(setting.strip()));
        } catch (NumberFormatException e) {
            return DEFAULT_MAX_MB;
        }
    }

    /** @return whether the cache is on */
    public boolean enabled() {
        return maxBytes > 0;
    }

    public Path directory() {
        return directory;
    }

    /**
     * Loads the sections stored for a file.
     *
     * @return the sections, or empty when there is no valid entry for the file as it is now
     */
    public Optional<Map<String, byte[]>> load(Fingerprint fingerprint) {
        if (!enabled()) {
            return Optional.empty();
        }
        Path entry = entryFile(fingerprint.path());
        if (!Files.isRegularFile(entry)) {
            return Optional.empty();
        }
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(Files.newInputStream(entry), 1 << 16))) {
            if (in.readInt() != MAGIC || in.readInt() != VERSION) {
                return Optional.empty();
            }
            Fingerprint stored = new Fingerprint(in.readUTF(), in.readLong(), in.readLong(), in.readLong(), in.readLong());
            if (!stored.equals(fingerprint)) {
                return Optional.empty();
            }
            int count = in.readInt();
            Map<String, byte[]> sections = new LinkedHashMap<>();
            for (int i = 0; i < count; i++) {
                String name = in.readUTF();
                int length = in.readInt();
                if (length < 0) {
                    return Optional.empty();
                }
                sections.put(name, in.readNBytes(length));
            }
            Files.setLastModifiedTime(entry, FileTime.fromMillis(System.currentTimeMillis()));
            return Optional.of(sections);
        } catch (IOException | RuntimeException e) {
            logger.debug("Ignoring a damaged large-file cache entry {}", entry, e);
            return Optional.empty();
        }
    }

    /**
     * Stores sections for a file, replacing its entry; sections of a still valid entry that are not
     * given are kept. Failures are logged, never thrown: the cache is only an optimisation.
     */
    public void store(Fingerprint fingerprint, Map<String, byte[]> sections) {
        if (!enabled()) {
            return;
        }
        Map<String, byte[]> all = new LinkedHashMap<>(load(fingerprint).orElse(Map.of()));
        all.putAll(sections);
        Path entry = entryFile(fingerprint.path());
        try {
            Files.createDirectories(directory);
            Path temp = Files.createTempFile(directory, "entry", ".tmp");
            try {
                try (DataOutputStream out = new DataOutputStream(new BufferedOutputStream(Files.newOutputStream(temp), 1 << 16))) {
                    out.writeInt(MAGIC);
                    out.writeInt(VERSION);
                    out.writeUTF(fingerprint.path());
                    out.writeLong(fingerprint.size());
                    out.writeLong(fingerprint.modified());
                    out.writeLong(fingerprint.head());
                    out.writeLong(fingerprint.tail());
                    out.writeInt(all.size());
                    for (Map.Entry<String, byte[]> section : all.entrySet()) {
                        out.writeUTF(section.getKey());
                        out.writeInt(section.getValue().length);
                        out.write(section.getValue());
                    }
                }
                try {
                    Files.move(temp, entry, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
                } catch (AtomicMoveNotSupportedException e) {
                    Files.move(temp, entry, StandardCopyOption.REPLACE_EXISTING);
                }
            } finally {
                Files.deleteIfExists(temp);
            }
            trim(entry);
        } catch (IOException | RuntimeException e) {
            logger.warn("Could not store the large-file cache entry for {}", fingerprint.path(), e);
        }
    }

    /** Removes the entry of a file (after it was rewritten in a way the entry cannot follow). */
    public void remove(Path file) {
        try {
            Files.deleteIfExists(entryFile(file.toAbsolutePath().normalize().toString()));
        } catch (IOException e) {
            logger.debug("Could not remove the large-file cache entry of {}", file, e);
        }
    }

    /** Deletes every entry. */
    public void clear() throws IOException {
        if (!Files.isDirectory(directory)) {
            return;
        }
        for (Path entry : entries()) {
            Files.deleteIfExists(entry);
        }
    }

    /** @return the bytes the entries take */
    public long usedBytes() throws IOException {
        long total = 0;
        for (Path entry : entries()) {
            total += Files.size(entry);
        }
        return total;
    }

    /** Deletes the entries used longest ago until the folder is within its limit; never {@code keep}. */
    private void trim(Path keep) throws IOException {
        List<Path> entries = entries();
        long total = 0;
        for (Path entry : entries) {
            total += Files.size(entry);
        }
        if (total <= maxBytes) {
            return;
        }
        entries.sort(Comparator.comparingLong(LargeFileIndexCache::lastUsed));
        for (Path entry : entries) {
            if (total <= maxBytes) {
                break;
            }
            if (entry.equals(keep)) {
                continue;
            }
            long size = Files.size(entry);
            Files.deleteIfExists(entry);
            total -= size;
        }
    }

    private static long lastUsed(Path entry) {
        try {
            return Files.getLastModifiedTime(entry).toMillis();
        } catch (IOException e) {
            return 0;
        }
    }

    private List<Path> entries() throws IOException {
        List<Path> result = new ArrayList<>();
        if (!Files.isDirectory(directory)) {
            return result;
        }
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(directory, "*" + SUFFIX)) {
            stream.forEach(result::add);
        }
        return result;
    }

    private Path entryFile(String absolutePath) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-1").digest(absolutePath.getBytes(StandardCharsets.UTF_8));
            return directory.resolve(HexFormat.of().formatHex(digest) + SUFFIX);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    // ---- section helpers ------------------------------------------------------------------------

    /** Writes a section with a {@link DataOutputStream}. */
    public static byte[] section(SectionWriter writer) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(bytes)) {
            writer.write(out);
        }
        return bytes.toByteArray();
    }

    /** @return a stream over a section */
    public static DataInputStream read(byte[] section) {
        return new DataInputStream(new ByteArrayInputStream(section));
    }

    /** Writes one section. */
    @FunctionalInterface
    public interface SectionWriter {
        void write(DataOutputStream out) throws IOException;
    }
}
