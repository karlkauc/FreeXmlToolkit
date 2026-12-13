package org.fxt.freexmltoolkit.service.largefile;

import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.LongConsumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * A memory-light index of a text file of any size, for the Large File Viewer: the file is read
 * once and every {@value #BLOCK}th display row's byte offset and line number is kept; any row is
 * then read from disk on demand. A display row is a line, or a piece of at most
 * {@value #MAX_ROW_BYTES} bytes of a longer line (a minified 1-GB document is one line), so no row
 * is ever large. Memory: about 12 bytes per {@value #BLOCK} rows (a 1-GB file with 25 million lines
 * needs about 300 KB).
 *
 * <p>Single-byte encodings and UTF-8 only (bytes {@code \n} never appear inside a character); a
 * UTF-16 file is refused. Thread-safe for reading after construction.
 */
public final class LargeFileIndex implements AutoCloseable {

    private static final Logger logger = LogManager.getLogger(LargeFileIndex.class);

    /** Rows per index entry. */
    static final int BLOCK = 1024;
    /** A line longer than this is shown as several rows. */
    public static final int MAX_ROW_BYTES = 4096;
    private static final int READ_BUFFER = 1 << 20;
    private static final Pattern XML_ENCODING = Pattern.compile("<\\?xml[^>]*encoding\\s*=\\s*[\"']([^\"']+)[\"']");

    /** One display row. */
    public record Row(long index, long line, boolean continuation, long offset, String text) {
    }

    private final Path path;
    private final long size;
    private final Charset charset;
    private final int bomLength;
    private final long rows;
    private final long lines;
    private final long[] blockOffsets;
    private final long[] blockLines;
    /** the index of the first row of every block (blocks are {@value #BLOCK} rows, shorter around a patch) */
    private final long[] blockRows;
    private final BitSet blockContinuation;
    private boolean fromCache;
    private final FileChannel channel;
    /** see {@link #isPartial()} */
    private boolean partial;
    private final Map<Long, List<Row>> cache = new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Long, List<Row>> eldest) {
            return size() > 8;
        }
    };

    private LargeFileIndex(Path path, long size, Charset charset, int bomLength, long rows, long lines,
                           long[] blockOffsets, long[] blockLines, long[] blockRows, BitSet blockContinuation)
            throws IOException {
        this.path = path;
        this.size = size;
        this.charset = charset;
        this.bomLength = bomLength;
        this.rows = rows;
        this.lines = lines;
        this.blockOffsets = blockOffsets;
        this.blockLines = blockLines;
        this.blockRows = blockRows;
        this.blockContinuation = blockContinuation;
        this.channel = FileChannel.open(path, StandardOpenOption.READ);
    }

    /**
     * Reads the file once and builds the index.
     *
     * @param progress  receives the bytes read so far (may be {@code null})
     * @param cancelled polled per megabyte; {@code true} throws {@link CancellationException} (may be {@code null})
     * @throws IOException if the file cannot be read, or it is UTF-16/32
     */
    public static LargeFileIndex build(Path path, LongConsumer progress, BooleanSupplier cancelled) throws IOException {
        return build(path, progress, cancelled, null);
    }

    /** First partial index after this long, then at growing intervals up to {@link #PARTIAL_MAX_INTERVAL_MS}. */
    static volatile long partialFirstMs = 400;

    /** Test hook: the first partial index after {@code ms} (0 = after every megabyte). */
    public static void setPartialFirstMs(long ms) {
        partialFirstMs = ms;
    }
    private static final long PARTIAL_MAX_INTERVAL_MS = 4_000;

    /**
     * Builds the index; while it reads, hands on indexes of the part read so far.
     *
     * @param partials receives, from the building thread, an index of the rows before the last block start
     *                 read (see {@link #isPartial()}); its owner closes it. May be {@code null}.
     */
    public static LargeFileIndex build(Path path, LongConsumer progress, BooleanSupplier cancelled,
                                       java.util.function.Consumer<LargeFileIndex> partials) throws IOException {
        long size = Files.size(path);
        byte[] head = new byte[(int) Math.min(size, 4096)];
        try (InputStream in = Files.newInputStream(path)) {
            in.readNBytes(head, 0, head.length);
        }
        int bom = 0;
        Charset charset = StandardCharsets.UTF_8;
        if (head.length >= 2 && (head[0] == (byte) 0xFE && head[1] == (byte) 0xFF || head[0] == (byte) 0xFF && head[1] == (byte) 0xFE)
                || head.length >= 4 && head[0] == 0 && head[1] == 0) {
            throw new IOException("UTF-16 and UTF-32 files are not supported by the Large File Viewer.");
        }
        if (head.length >= 3 && head[0] == (byte) 0xEF && head[1] == (byte) 0xBB && head[2] == (byte) 0xBF) {
            bom = 3;
        } else {
            Matcher declared = XML_ENCODING.matcher(new String(head, StandardCharsets.ISO_8859_1));
            if (declared.find()) {
                charset = declaredCharset(declared.group(1));
            }
        }

        Entries entries = new Entries();
        entries.add(bom, 1, false, 0);
        RowScan scan = new RowScan(entries, size, 0, 0, 1, Long.MAX_VALUE);
        long position = 0;
        long started = System.nanoTime();
        long interval = partialFirstMs;
        long nextPartial = started + interval * 1_000_000;
        try (FileChannel in = FileChannel.open(path, StandardOpenOption.READ)) {
            ByteBuffer buffer = ByteBuffer.allocate(READ_BUFFER);
            int read;
            while ((read = in.read(buffer)) > 0) {
                if (cancelled != null && cancelled.getAsBoolean()) {
                    throw new CancellationException("Indexing cancelled");
                }
                int from = (int) Math.max(0, Math.min(read, bom - position));
                scan.accept(buffer.array(), from, read, position);
                position += read;
                buffer.clear();
                if (progress != null) {
                    progress.accept(position);
                }
                if (partials != null && System.nanoTime() >= nextPartial && position < size && entries.size > 1) {
                    partials.accept(partial(path, charset, bom, entries));
                    interval = Math.min(PARTIAL_MAX_INTERVAL_MS, interval * 2);
                    nextPartial = System.nanoTime() + interval * 1_000_000;
                }
            }
        }
        long lineTotal = size > bom && endsWithNewline(path, size) ? scan.line - 1 : scan.line;
        return new LargeFileIndex(path, size, charset, bom, Math.max(1, scan.row + 1), Math.max(1, lineTotal),
                entries.offsets(), entries.lines(), entries.rows(), entries.continuation());
    }

    /** An index of the rows before the last entry: they are complete, whatever follows. */
    private static LargeFileIndex partial(Path path, Charset charset, int bom, Entries entries) throws IOException {
        int last = entries.size - 1;
        long cut = entries.offsets[last];
        long rows = entries.rows[last];
        boolean continued = entries.continuation.get(last);
        long lines = continued ? entries.lines[last] : entries.lines[last] - 1;
        LargeFileIndex index = new LargeFileIndex(path, cut, charset, bom, Math.max(1, rows), Math.max(1, lines),
                Arrays.copyOf(entries.offsets, last), Arrays.copyOf(entries.lines, last),
                Arrays.copyOf(entries.rows, last), entries.continuation.get(0, last));
        index.partial = true;
        return index;
    }

    /**
     * Splits bytes into display rows exactly like the whole-file index: a row ends at a newline or, in a
     * long line, before the first character that would take it past {@value #MAX_ROW_BYTES} bytes. Adds an
     * entry for every {@value #BLOCK}th row counted from {@code row0}.
     */
    private static final class RowScan {
        private final Entries entries;
        private final long size;
        private final long row0;
        /** no entry is added at or after this offset */
        private final long entryLimit;
        /** the index of the current row */
        long row;
        /** the line of the next byte */
        long line;
        private long lineOfRow;
        private long bytesInRow;

        RowScan(Entries entries, long size, long row0, long row, long line, long entryLimit) {
            this.entries = entries;
            this.size = size;
            this.row0 = row0;
            this.row = row;
            this.line = line;
            this.lineOfRow = line;
            this.entryLimit = entryLimit;
        }

        void accept(byte[] bytes, int from, int to, long bufferOffset) {
            for (int i = from; i < to; i++) {
                long offset = bufferOffset + i;
                byte b = bytes[i];
                if (b == '\n') {
                    line++;
                    // the next row starts after the newline
                    if (offset + 1 < size) {
                        row++;
                        if ((row - row0) % BLOCK == 0 && offset + 1 < entryLimit) {
                            entries.add(offset + 1, line, false, row);
                        }
                    }
                    bytesInRow = 0;
                    lineOfRow = line;
                } else {
                    bytesInRow++;
                    // split long lines, never inside a UTF-8 character (continuation bytes 10xxxxxx)
                    if (bytesInRow > MAX_ROW_BYTES && (b & 0xC0) != 0x80) {
                        row++;
                        if ((row - row0) % BLOCK == 0 && offset < entryLimit) {
                            entries.add(offset, lineOfRow, true, row);
                        }
                        bytesInRow = 1;
                    }
                }
            }
        }
    }

    /** Growable primitive arrays for the index entries (a 130-GB file has millions of them). */
    private static final class Entries {
        private long[] offsets = new long[1024];
        private long[] lines = new long[1024];
        private long[] rows = new long[1024];
        private final BitSet continuation = new BitSet();
        private int size;

        void add(long offset, long line, boolean continued, long row) {
            if (size == offsets.length) {
                int grown = size + (size >> 1);
                offsets = Arrays.copyOf(offsets, grown);
                lines = Arrays.copyOf(lines, grown);
                rows = Arrays.copyOf(rows, grown);
            }
            offsets[size] = offset;
            lines[size] = line;
            rows[size] = row;
            continuation.set(size, continued);
            size++;
        }

        long[] rows() {
            return Arrays.copyOf(rows, size);
        }

        long[] offsets() {
            return Arrays.copyOf(offsets, size);
        }

        long[] lines() {
            return Arrays.copyOf(lines, size);
        }

        BitSet continuation() {
            return continuation;
        }
    }

    // ---- following a patch ---------------------------------------------------------------------

    /** How far after a patch the index looks for a line start to join the old entries again. */
    static long rejoinDistance = 64L * 1024 * 1024;

    /**
     * The index of the file after the bytes {@code [start, oldEnd)} were replaced by {@code newLength}
     * bytes: only the rows around the change are read again; the entries after it are moved by the
     * differences in bytes, rows and lines. This index stays usable (it is closed by its owner).
     *
     * @return the new index, or {@code null} when the change cannot be followed this way (no line start
     *         within {@link #rejoinDistance} after it, as in a file on one line) - index the file again then
     */
    public LargeFileIndex patched(long start, long oldEnd, long newLength, BooleanSupplier cancelled)
            throws IOException {
        long delta = newLength - (oldEnd - start);
        long newSize = Files.size(path);
        if (newSize != size + delta || start < bomLength) {
            return null;
        }
        int first = Arrays.binarySearch(blockOffsets, start);
        first = first >= 0 ? first : Math.max(0, -first - 2);
        // the first entry after the change that starts a line (rows split from a long line would move)
        int rejoin = Arrays.binarySearch(blockOffsets, oldEnd);
        rejoin = rejoin >= 0 ? rejoin : -rejoin - 1;
        while (rejoin < blockOffsets.length && (blockContinuation.get(rejoin) || blockOffsets[rejoin] <= oldEnd)) {
            if (blockOffsets[rejoin] - oldEnd > rejoinDistance) {
                return null;
            }
            rejoin++;
        }
        if (rejoin >= blockOffsets.length && size - oldEnd > rejoinDistance) {
            return null;
        }
        long regionStart = blockOffsets[first];
        long regionEnd = rejoin < blockOffsets.length ? blockOffsets[rejoin] + delta : newSize;

        Entries entries = new Entries();
        for (int i = 0; i < first; i++) {
            entries.add(blockOffsets[i], blockLines[i], blockContinuation.get(i), blockRows[i]);
        }
        entries.add(regionStart, blockLines[first], blockContinuation.get(first), blockRows[first]);
        RowScan scan = new RowScan(entries, newSize, blockRows[first], blockRows[first], blockLines[first], regionEnd);
        // a continuation entry starts inside a line: the line's row so far counts from the entry
        try (FileChannel in = FileChannel.open(path, StandardOpenOption.READ)) {
            ByteBuffer buffer = ByteBuffer.allocate(READ_BUFFER);
            long at = regionStart;
            while (at < regionEnd) {
                if (cancelled != null && cancelled.getAsBoolean()) {
                    throw new CancellationException("Indexing cancelled");
                }
                buffer.clear();
                buffer.limit((int) Math.min(READ_BUFFER, regionEnd - at));
                int read = in.read(buffer, at);
                if (read <= 0) {
                    return null;
                }
                scan.accept(buffer.array(), 0, read, at);
                at += read;
            }
        }
        long newRows;
        long newLines;
        if (rejoin < blockOffsets.length) {
            long rowShift = scan.row - blockRows[rejoin];
            long lineShift = scan.line - blockLines[rejoin];
            for (int i = rejoin; i < blockOffsets.length; i++) {
                entries.add(blockOffsets[i] + delta, blockLines[i] + lineShift, blockContinuation.get(i),
                        blockRows[i] + rowShift);
            }
            newRows = rows + rowShift;
            newLines = lines + lineShift;
        } else {
            newRows = Math.max(1, scan.row + 1);
            newLines = Math.max(1, newSize > bomLength && endsWithNewline(path, newSize) ? scan.line - 1 : scan.line);
        }
        return new LargeFileIndex(path, newSize, charset, bomLength, newRows, newLines, entries.offsets(),
                entries.lines(), entries.rows(), entries.continuation());
    }

    // ---- cache ---------------------------------------------------------------------------------

    /** The name of the index's section in a {@link LargeFileIndexCache} entry. */
    static final String SECTION = "rows";
    private static final int SECTION_FORMAT = 2;

    /**
     * Opens the index of a file: from the cache when it holds one for the file as it is now, else by
     * reading the file ({@link #build}) and storing the result for the next time.
     *
     * @param cache the cache, or {@code null} for none
     */
    public static LargeFileIndex open(Path path, LargeFileIndexCache cache, LongConsumer progress,
                                      BooleanSupplier cancelled) throws IOException {
        return open(path, cache, progress, cancelled, null);
    }

    /** As {@link #open(Path, LargeFileIndexCache, LongConsumer, BooleanSupplier)}, with partial indexes while it builds. */
    public static LargeFileIndex open(Path path, LargeFileIndexCache cache, LongConsumer progress,
                                      BooleanSupplier cancelled, java.util.function.Consumer<LargeFileIndex> partials)
            throws IOException {
        if (cache == null || !cache.enabled() || Files.size(path) < LargeFileIndexCache.MIN_CACHED_SIZE) {
            return build(path, progress, cancelled, partials);
        }
        return open(path, cache, LargeFileIndexCache.Fingerprint.of(path), progress, cancelled, partials);
    }

    /** {@link #open} without the size threshold, for tests. */
    static LargeFileIndex open(Path path, LargeFileIndexCache cache, LargeFileIndexCache.Fingerprint fingerprint,
                               LongConsumer progress, BooleanSupplier cancelled) throws IOException {
        return open(path, cache, fingerprint, progress, cancelled, null);
    }

    private static LargeFileIndex open(Path path, LargeFileIndexCache cache, LargeFileIndexCache.Fingerprint fingerprint,
                                       LongConsumer progress, BooleanSupplier cancelled,
                                       java.util.function.Consumer<LargeFileIndex> partials) throws IOException {
        byte[] stored = cache.load(fingerprint).map(sections -> sections.get(SECTION)).orElse(null);
        if (stored != null) {
            try {
                LargeFileIndex loaded = fromSection(path, stored); // NOPMD - returned to the caller, who owns it
                if (progress != null) {
                    progress.accept(loaded.size());
                }
                return loaded.markCached();
            } catch (IOException | RuntimeException e) {
                logger.debug("Ignoring the cached index of {}", path, e);
            }
        }
        LargeFileIndex built = build(path, progress, cancelled, partials);
        cache.store(fingerprint, Map.of(SECTION, built.toSection()));
        return built;
    }

    /**
     * Stores this index (and checkpoints, if given) in the cache for the file as it is now - after a
     * patch was followed, so the next opening needs no pass over the file either.
     */
    public void storeIn(LargeFileIndexCache cache, LargeXmlCheckpoints checkpoints) {
        if (cache == null || !cache.enabled() || size < LargeFileIndexCache.MIN_CACHED_SIZE) {
            return;
        }
        try {
            Map<String, byte[]> sections = new java.util.HashMap<>();
            sections.put(SECTION, toSection());
            if (checkpoints != null) {
                sections.put(LargeXmlCheckpoints.SECTION, checkpoints.toSection());
            }
            cache.store(LargeFileIndexCache.Fingerprint.of(path), sections);
        } catch (IOException e) {
            logger.debug("Could not store the index of {}", path, e);
        }
    }

    /** @return the index as a cache section */
    byte[] toSection() throws IOException {
        return LargeFileIndexCache.section(out -> {
            out.writeInt(SECTION_FORMAT);
            out.writeUTF(charset.name());
            out.writeInt(bomLength);
            out.writeLong(size);
            out.writeLong(rows);
            out.writeLong(lines);
            out.writeInt(blockOffsets.length);
            for (int i = 0; i < blockOffsets.length; i++) {
                out.writeLong(blockOffsets[i]);
                out.writeLong(blockLines[i]);
                out.writeLong(blockRows[i]);
            }
            byte[] bits = blockContinuation.toByteArray();
            out.writeInt(bits.length);
            out.write(bits);
        });
    }

    private static LargeFileIndex fromSection(Path path, byte[] section) throws IOException {
        try (DataInputStream in = LargeFileIndexCache.read(section)) {
            if (in.readInt() != SECTION_FORMAT) {
                throw new IOException("Cached index of an older format");
            }
            Charset charset = Charset.forName(in.readUTF());
            int bom = in.readInt();
            long size = in.readLong();
            long rows = in.readLong();
            long lines = in.readLong();
            int count = in.readInt();
            long[] offsets = new long[count];
            long[] lineNumbers = new long[count];
            long[] firstRows = new long[count];
            for (int i = 0; i < count; i++) {
                offsets[i] = in.readLong();
                lineNumbers[i] = in.readLong();
                firstRows[i] = in.readLong();
                if (i > 0 && (firstRows[i] <= firstRows[i - 1] || offsets[i] <= offsets[i - 1])) {
                    throw new IOException("Cached index is not in order");
                }
            }
            BitSet continuation = BitSet.valueOf(in.readNBytes(in.readInt()));
            if (size != Files.size(path) || count == 0 || firstRows[0] != 0 || firstRows[count - 1] >= rows) {
                throw new IOException("Cached index does not match the file");
            }
            return new LargeFileIndex(path, size, charset, bom, rows, lines, offsets, lineNumbers, firstRows, continuation);
        }
    }

    private LargeFileIndex markCached() {
        fromCache = true;
        return this;
    }

    /** @return whether this index was read from the cache instead of the file */
    public boolean fromCache() {
        return fromCache;
    }

    private static boolean endsWithNewline(Path path, long size) throws IOException {
        try (FileChannel in = FileChannel.open(path, StandardOpenOption.READ)) {
            ByteBuffer last = ByteBuffer.allocate(1);
            in.read(last, size - 1);
            return last.get(0) == '\n';
        }
    }

    private static Charset declaredCharset(String name) throws IOException {
        String upper = name.toUpperCase(Locale.ROOT);
        if (upper.startsWith("UTF-16") || upper.startsWith("UTF-32") || upper.startsWith("UCS")) {
            throw new IOException("UTF-16 and UTF-32 files are not supported by the Large File Viewer.");
        }
        try {
            Charset charset = Charset.forName(name);
            float bytesPerChar = charset.newEncoder().maxBytesPerChar();
            return bytesPerChar <= 1.0f || charset.equals(StandardCharsets.UTF_8) ? charset : StandardCharsets.UTF_8;
        } catch (RuntimeException e) {
            return StandardCharsets.UTF_8;
        }
    }

    // ---- reading -----------------------------------------------------------------------------

    /** @return the rows {@code [from, from + count)} (fewer at the end) */
    public List<Row> rows(long from, int count) throws IOException {
        List<Row> result = new ArrayList<>(count);
        long row = Math.max(0, from);
        long end = Math.min(rows, from + count);
        while (row < end) {
            int block = blockOf(row);
            List<Row> inBlock = block(block);
            int start = (int) (row - blockRows[block]);
            for (int i = start; i < inBlock.size() && row < end; i++, row++) {
                result.add(inBlock.get(i));
            }
            if (start >= inBlock.size()) {
                break;
            }
        }
        return result;
    }

    /** @return one row */
    public Row row(long index) throws IOException {
        List<Row> one = rows(index, 1);
        return one.isEmpty() ? new Row(index, 1, false, size, "") : one.get(0);
    }

    private List<Row> block(long block) throws IOException {
        synchronized (cache) {
            List<Row> cached = cache.get(block);
            if (cached != null) {
                return cached;
            }
        }
        List<Row> loaded = readBlock(block);
        synchronized (cache) {
            cache.put(block, loaded);
        }
        return loaded;
    }

    /** @return the block that holds a row */
    private int blockOf(long row) {
        int found = Arrays.binarySearch(blockRows, row);
        return found >= 0 ? found : Math.max(0, -found - 2);
    }

    /** @return the number of rows in a block */
    private long rowsIn(int block) {
        return (block + 1 < blockRows.length ? blockRows[block + 1] : rows) - blockRows[block];
    }

    /** Reads the rows of one block from disk, splitting lines exactly like {@link #build}. */
    private List<Row> readBlock(long block) throws IOException {
        return readBlock(block, null);
    }

    /** Reads a block with a channel of the caller's own (no lock), or the shared one when {@code null}. */
    private List<Row> readBlock(long block, FileChannel own) throws IOException {
        int b = (int) block;
        long start = blockOffsets[b];
        long endOffset = b + 1 < blockOffsets.length ? blockOffsets[b + 1] : size;
        long line = blockLines[b];
        boolean continuation = blockContinuation.get(b);
        int length = (int) (endOffset - start);
        ByteBuffer buffer = ByteBuffer.allocate(length);
        if (own != null) {
            readFully(own, buffer, start, length);
        } else {
            synchronized (channel) {
                readFully(channel, buffer, start, length);
            }
        }
        byte[] bytes = buffer.array();
        long expected = rowsIn(b);
        List<Row> result = new ArrayList<>((int) Math.min(expected, BLOCK * 4L));
        long rowIndex = blockRows[b];
        int rowStart = 0;
        int bytesInRow = 0;
        for (int i = 0; i < length; i++) {
            byte c = bytes[i];
            if (c == '\n') {
                result.add(new Row(rowIndex++, line, continuation, start + rowStart, decode(bytes, rowStart, i)));
                line++;
                continuation = false;
                rowStart = i + 1;
                bytesInRow = 0;
            } else {
                bytesInRow++;
                if (bytesInRow > MAX_ROW_BYTES && (c & 0xC0) != 0x80) {
                    result.add(new Row(rowIndex++, line, continuation, start + rowStart, decode(bytes, rowStart, i)));
                    continuation = true;
                    rowStart = i;
                    bytesInRow = 1;
                }
            }
        }
        if (rowStart < length || result.size() < expected && rowIndex < rows) {
            result.add(new Row(rowIndex, line, continuation, start + rowStart, decode(bytes, rowStart, length)));
        }
        return result;
    }

    private static void readFully(FileChannel from, ByteBuffer buffer, long start, int length) throws IOException {
        int at = 0;
        while (at < length) {
            int n = from.read(buffer, start + at);
            if (n < 0) {
                break;
            }
            at += n;
        }
    }

    private String decode(byte[] bytes, int from, int to) {
        int end = to;
        if (end > from && bytes[end - 1] == '\r') {
            end--;
        }
        return new String(bytes, from, end - from, charset);
    }

    /**
     * @param line a 1-based line number
     * @return the first row of that line (clamped to the file)
     */
    public long rowOfLine(long line) throws IOException {
        long target = Math.max(1, Math.min(line, lines));
        // the last block that starts before the target line: the line's first row is in it or later
        int lo = 0;
        int hi = blockLines.length - 1;
        int block = 0;
        while (lo <= hi) {
            int mid = (lo + hi) >>> 1;
            if (blockLines[mid] < target) {
                block = mid;
                lo = mid + 1;
            } else {
                hi = mid - 1;
            }
        }
        for (int b = block; b < blockOffsets.length; b++) {
            for (Row row : block(b)) {
                if (row.line() == target && !row.continuation()) {
                    return row.index();
                }
                if (row.line() > target) {
                    return Math.max(0, row.index() - 1);
                }
            }
        }
        return rows - 1;
    }

    /** @return the byte offset where a row starts */
    public long offsetOfRow(long row) throws IOException {
        return row(Math.max(0, Math.min(row, rows - 1))).offset();
    }

    /**
     * @param offset a byte offset in the file
     * @return the row that contains it
     */
    public long rowOfOffset(long offset) throws IOException {
        int block = Arrays.binarySearch(blockOffsets, offset);
        if (block < 0) {
            block = -block - 2;
        }
        block = Math.max(0, block);
        long found = blockRows[block];
        for (Row row : block(block)) {
            if (row.offset() > offset) {
                break;
            }
            found = row.index();
        }
        return found;
    }

    /** A search hit: the row, the 1-based line, the character range in the row's text. */
    public record Hit(long row, long line, int start, int end, String text) {
    }

    /**
     * Searches every row (in a background thread). A match that would span two rows of a split long
     * line is not found.
     *
     * @param maxHits   stop after this many hits
     * @param progress  receives the bytes searched so far (may be {@code null})
     * @param cancelled polled per block (may be {@code null})
     * @return the hits in file order
     */
    public List<Hit> search(Pattern pattern, int maxHits, LongConsumer progress, BooleanSupplier cancelled)
            throws IOException {
        return search(pattern, SearchOptions.firstHits(maxHits, 1), null, progress, cancelled).hits();
    }

    /**
     * The outcome of {@link #search(Pattern, SearchOptions, Consumer, LongConsumer, BooleanSupplier)}.
     *
     * @param hits     the hits found (at most {@link SearchOptions#maxHits()}), in file order
     * @param total    the number of matches in the searched range when {@link #complete()}, else the hits
     * @param complete whether the whole range was searched
     */
    public record SearchResult(List<Hit> hits, long total, boolean complete) {
    }

    /**
     * How to search.
     *
     * @param maxHits  the most hits to keep
     * @param countAll whether to go on after {@code maxHits} and count every match
     * @param from     the first byte of the range (0 = the file's start)
     * @param to       the end of the range ({@link Long#MAX_VALUE} = the file's end); every row that overlaps
     *                 the range is searched
     * @param threads  how many parts of the file are read at the same time (1 = one after the other)
     */
    public record SearchOptions(int maxHits, boolean countAll, long from, long to, int threads,
                                LargeSearchScope scope) {
        public SearchOptions {
            scope = scope == null ? LargeSearchScope.ANYWHERE : scope;
        }

        public SearchOptions(int maxHits, boolean countAll, long from, long to, int threads) {
            this(maxHits, countAll, from, to, threads, LargeSearchScope.ANYWHERE);
        }

        public static SearchOptions firstHits(int maxHits, int threads) {
            return new SearchOptions(maxHits, false, 0, Long.MAX_VALUE, threads);
        }

        /** @return these options for matches in {@code where} only */
        public SearchOptions in(LargeSearchScope where) {
            return new SearchOptions(maxHits, countAll, from, to, threads, where);
        }
    }

    /** Blocks searched as one unit of work. */
    private static final int SEARCH_UNIT = 256;

    /**
     * Searches the rows of a range with several threads; hits arrive in file order in batches while the
     * search runs.
     *
     * @param batches receives the hits as they are found, in file order (from a search thread; may be
     *                {@code null})
     */
    public SearchResult search(Pattern pattern, SearchOptions options, Consumer<List<Hit>> batches,
                               LongConsumer progress, BooleanSupplier cancelled) throws IOException {
        int firstBlock = Math.max(0, blockOfOffset(options.from()));
        int lastBlock = options.to() >= size ? blockOffsets.length - 1 : blockOfOffset(options.to());
        int units = (lastBlock - firstBlock) / SEARCH_UNIT + 1;
        int threads = Math.max(1, Math.min(options.threads(), units));
        java.util.concurrent.atomic.AtomicBoolean stop = new java.util.concurrent.atomic.AtomicBoolean();
        java.util.concurrent.atomic.AtomicBoolean limited = new java.util.concurrent.atomic.AtomicBoolean();
        java.util.concurrent.atomic.AtomicLong searched = new java.util.concurrent.atomic.AtomicLong();
        @SuppressWarnings("unchecked")
        List<Hit>[] found = new List[units];
        long[] counts = new long[units];
        boolean[] done = new boolean[units];
        java.util.concurrent.atomic.AtomicInteger nextUnit = new java.util.concurrent.atomic.AtomicInteger();
        Object lock = new Object();
        List<Hit> kept = new ArrayList<>();
        long[] total = {0};
        int[] flushed = {0};
        IOException[] failure = new IOException[1];

        Runnable worker = () -> {
            try (FileChannel own = FileChannel.open(path, StandardOpenOption.READ)) {
                int unit;
                while (!stop.get() && (unit = nextUnit.getAndIncrement()) < units) {
                    if (cancelled != null && cancelled.getAsBoolean()) {
                        stop.set(true);
                        break;
                    }
                    int from = firstBlock + unit * SEARCH_UNIT;
                    int to = Math.min(lastBlock, from + SEARCH_UNIT - 1);
                    List<Hit> hits = new ArrayList<>();
                    long count = 0;
                    for (int b = from; b <= to && !stop.get(); b++) {
                        List<Row> blockRows = readBlock(b, own);
                        long blockEnd = b + 1 < blockOffsets.length ? blockOffsets[b + 1] : size;
                        for (int r = 0; r < blockRows.size(); r++) {
                            Row row = blockRows.get(r);
                            long rowEnd = r + 1 < blockRows.size() ? blockRows.get(r + 1).offset() : blockEnd;
                            if (rowEnd <= options.from() || row.offset() >= options.to()) {
                                continue;    // the row does not overlap the range
                            }
                            Matcher matcher = pattern.matcher(row.text());
                            byte[] classes = null;
                            while (matcher.find()) {
                                if (matcher.end() == matcher.start() && matcher.end() >= row.text().length()) {
                                    break;
                                }
                                if (options.scope() != LargeSearchScope.ANYWHERE) {
                                    if (classes == null) {
                                        classes = LargeSearchScope.classify(row.text());
                                    }
                                    if (!options.scope().accepts(classes, matcher.start(), matcher.end())) {
                                        continue;
                                    }
                                }
                                count++;
                                if (hits.size() < options.maxHits()) {
                                    hits.add(hit(row, matcher.start(), matcher.end()));
                                }
                            }
                        }
                    }
                    long bytes = (to + 1 < blockOffsets.length ? blockOffsets[to + 1] : size) - blockOffsets[from];
                    if (progress != null) {
                        progress.accept(searched.addAndGet(bytes));
                    }
                    List<Hit> batch = new ArrayList<>();
                    synchronized (lock) {
                        found[unit] = hits;
                        counts[unit] = count;
                        done[unit] = true;
                        // hand on every finished unit in order
                        while (flushed[0] < units && done[flushed[0]]) {
                            int u = flushed[0]++;
                            total[0] += counts[u];
                            for (Hit hit : found[u]) {
                                if (kept.size() < options.maxHits()) {
                                    kept.add(hit);
                                    batch.add(hit);
                                }
                            }
                            found[u] = null;
                        }
                        if (kept.size() >= options.maxHits() && !options.countAll()) {
                            limited.set(true);
                            stop.set(true);
                        }
                    }
                    if (!batch.isEmpty() && batches != null) {
                        batches.accept(batch);
                    }
                }
            } catch (IOException e) {
                synchronized (lock) {
                    failure[0] = e;
                }
                stop.set(true);
            }
        };
        if (threads == 1) {
            worker.run();
        } else {
            // futures read by the caller
            java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(threads, r -> { // NOPMD - shut down in finally
                Thread thread = new Thread(r, "fxt-large-search");
                thread.setDaemon(true);
                return thread;
            });
            try {
                List<java.util.concurrent.Future<?>> futures = new ArrayList<>();
                for (int i = 0; i < threads; i++) {
                    futures.add(pool.submit(worker));
                }
                for (java.util.concurrent.Future<?> future : futures) {
                    future.get();
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                stop.set(true);
                CancellationException stopped = new CancellationException("Search interrupted");
                stopped.initCause(e);
                throw stopped;
            } catch (java.util.concurrent.ExecutionException e) {
                throw new IOException(e.getCause() == null ? e.getMessage() : e.getCause().getMessage(), e);
            } finally {
                pool.shutdownNow();
            }
        }
        if (failure[0] != null) {
            throw failure[0];
        }
        if (cancelled != null && cancelled.getAsBoolean()) {
            throw new CancellationException("Search cancelled");
        }
        boolean complete;
        synchronized (lock) {
            complete = flushed[0] == units && !limited.get();
        }
        return new SearchResult(List.copyOf(kept), complete ? total[0] : kept.size(), complete);
    }

    /**
     * The next match after (or, backwards, before) a row, however far away - the search goes on past the
     * listed hits.
     *
     * @param fromRow  the row to start after (forward) or before (backward); -1 forward = from the start
     * @param progress receives the bytes searched (may be {@code null})
     * @return the hit, or {@code null} when there is none in that direction
     */
    public Hit nextHit(Pattern pattern, long fromRow, boolean forward, LongConsumer progress, BooleanSupplier cancelled)
            throws IOException {
        return nextHit(pattern, LargeSearchScope.ANYWHERE, fromRow, forward, progress, cancelled);
    }

    /** {@link #nextHit(Pattern, long, boolean, LongConsumer, BooleanSupplier)} for matches in {@code scope} only. */
    public Hit nextHit(Pattern pattern, LargeSearchScope scope, long fromRow, boolean forward, LongConsumer progress,
                       BooleanSupplier cancelled) throws IOException {
        long startRow = forward ? fromRow + 1 : fromRow - 1;
        if (startRow < 0 || startRow >= rows) {
            return null;
        }
        long searched = 0;
        try (FileChannel own = FileChannel.open(path, StandardOpenOption.READ)) {
            for (int b = blockOf(startRow); b >= 0 && b < blockOffsets.length; b += forward ? 1 : -1) {
                if (cancelled != null && cancelled.getAsBoolean()) {
                    throw new CancellationException("Search cancelled");
                }
                List<Row> blockRows = readBlock(b, own);
                if (!forward) {
                    blockRows = new ArrayList<>(blockRows);
                    java.util.Collections.reverse(blockRows);
                }
                for (Row row : blockRows) {
                    if (forward ? row.index() < startRow : row.index() > startRow) {
                        continue;
                    }
                    Matcher matcher = pattern.matcher(row.text());
                    Hit last = null;
                    byte[] classes = null;
                    while (matcher.find()) {
                        if (matcher.end() == matcher.start() && matcher.end() >= row.text().length()) {
                            break;
                        }
                        if (scope != null && scope != LargeSearchScope.ANYWHERE) {
                            if (classes == null) {
                                classes = LargeSearchScope.classify(row.text());
                            }
                            if (!scope.accepts(classes, matcher.start(), matcher.end())) {
                                continue;
                            }
                        }
                        Hit hit = hit(row, matcher.start(), matcher.end());
                        if (forward) {
                            return hit;
                        }
                        last = hit;
                    }
                    if (last != null) {
                        return last;
                    }
                }
                searched += (b + 1 < blockOffsets.length ? blockOffsets[b + 1] : size) - blockOffsets[b];
                if (progress != null) {
                    progress.accept(searched);
                }
            }
        }
        return null;
    }

    private int blockOfOffset(long offset) {
        int block = Arrays.binarySearch(blockOffsets, offset);
        return block >= 0 ? block : Math.max(0, -block - 2);
    }

    /** A hit with the row text cut to a window around the match (rows can be 4 KB). */
    private static Hit hit(Row row, int start, int end) {
        String text = row.text();
        if (text.length() <= 400) {
            return new Hit(row.index(), row.line(), start, end, text);
        }
        int from = Math.max(0, start - 100);
        int to = Math.min(text.length(), Math.max(end, start) + 300);
        return new Hit(row.index(), row.line(), start - from, end - from, text.substring(from, to));
    }

    /**
     * Reads raw bytes of the file (for extracting an element).
     *
     * @return at most {@code length} bytes from {@code offset}
     */
    public byte[] read(long offset, int length) throws IOException {
        int n = (int) Math.max(0, Math.min(length, size - offset));
        ByteBuffer buffer = ByteBuffer.allocate(n);
        synchronized (channel) {
            int at = 0;
            while (at < n) {
                int r = channel.read(buffer, offset + at);
                if (r < 0) {
                    break;
                }
                at += r;
            }
        }
        return buffer.array();
    }

    public Path path() {
        return path;
    }

    /** @return the file size in bytes */
    /**
     * @return whether this is the index of the first part of a file still being indexed: {@link #size()} is
     *         the bytes covered (complete rows), not the file's size
     */
    public boolean isPartial() {
        return partial;
    }

    public long size() {
        return size;
    }

    /** @return the number of display rows */
    public long rowCount() {
        return rows;
    }

    /** @return the number of lines */
    public long lineCount() {
        return lines;
    }

    public Charset charset() {
        return charset;
    }

    /** @return the length of the byte order mark (0 or 3) */
    public int bomLength() {
        return bomLength;
    }

    @Override
    public void close() throws IOException {
        channel.close();
    }
}
