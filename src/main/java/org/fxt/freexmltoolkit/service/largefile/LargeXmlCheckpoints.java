package org.fxt.freexmltoolkit.service.largefile;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.LongConsumer;

import org.fxt.freexmltoolkit.service.largefile.LargeXmlStructure.Cursor;
import org.fxt.freexmltoolkit.service.largefile.LargeXmlStructure.Step;

/**
 * Snapshots of the open elements at regular byte distances through an XML file (about every
 * {@value #DEFAULT_INTERVAL} bytes), made in one pass by {@link LargeXmlStructure#buildCheckpoints}.
 * With them, finding the element at an offset, the children around child number <i>n</i> or an
 * element by its path reads at most one interval of the file instead of everything before it - for a
 * file of 130 GB, a fraction of a second instead of minutes. They also hold the number of children of
 * every element that spans a checkpoint (the long ones, which would take longest to count).
 *
 * <p>Immutable; the {@link Cursor}s and {@link Step}s are those of a fixed page size
 * ({@link #pageSize()}).
 */
public final class LargeXmlCheckpoints {

    /** The default distance between two checkpoints. */
    public static final long DEFAULT_INTERVAL = 64L * 1024 * 1024;
    /** The name of the section in a {@link LargeFileIndexCache} entry. */
    public static final String SECTION = "xml-checkpoints";
    private static final int FORMAT = 3; // 3: positions and counters as long

    /**
     * One open element (or the document, {@code step == null}) at a checkpoint.
     *
     * @param step     the element's step from its parent
     * @param counters the same-name counters of its children so far
     * @param children the number of its children so far
     * @param page     the cursor of the last page of its children begun so far ({@code null} before the first
     *                 full page)
     */
    record Level(Step step, Map<String, Long> counters, long children, Cursor page) {
        Level {
            counters = Map.copyOf(counters);
        }
    }

    /**
     * The state before the start tag at {@code offset}.
     *
     * @param offset the offset of a start tag's {@code <}
     * @param levels the document first, then the open elements from the root down
     */
    record Checkpoint(long offset, List<Level> levels) {
        Checkpoint {
            levels = List.copyOf(levels);
        }
    }

    private final long interval;
    private final int pageSize;
    private final List<Checkpoint> checkpoints;
    private final Map<Long, Long> totals;
    /** start → offset after the end tag, for every element open at a checkpoint */
    private final Map<Long, Long> ends;

    LargeXmlCheckpoints(long interval, int pageSize, List<Checkpoint> checkpoints, Map<Long, Long> totals,
                        Map<Long, Long> ends) {
        this.interval = interval;
        this.pageSize = pageSize;
        this.checkpoints = List.copyOf(checkpoints);
        this.totals = Map.copyOf(totals);
        this.ends = Map.copyOf(ends);
    }

    /**
     * @return the offset after the end tag of the element starting at {@code elementStart}, known for every
     *         element open at a checkpoint (at least as large as the checkpoint interval); -1 if not known
     */
    public long end(long elementStart) {
        Long end = ends.get(elementStart);
        return end == null ? -1 : end;
    }

    /** @return the page size of the stored cursors */
    public int pageSize() {
        return pageSize;
    }

    /** @return the checkpoints in file order */
    List<Checkpoint> list() {
        return checkpoints;
    }

    /** @return the number of checkpoints */
    public int size() {
        return checkpoints.size();
    }

    /** @return the distance between checkpoints in bytes */
    public long interval() {
        return interval;
    }

    /** @return the last checkpoint at or before {@code offset}, or {@code null} */
    Checkpoint before(long offset) {
        int lo = 0;
        int hi = checkpoints.size() - 1;
        Checkpoint found = null;
        while (lo <= hi) {
            int mid = (lo + hi) >>> 1;
            Checkpoint checkpoint = checkpoints.get(mid);
            if (checkpoint.offset() <= offset) {
                found = checkpoint;
                lo = mid + 1;
            } else {
                hi = mid - 1;
            }
        }
        return found;
    }

    /**
     * @param elementStart the offset of an element's {@code <}
     * @return its number of children, or -1 when the checkpoints do not know it (it spans no checkpoint)
     */
    public long total(long elementStart) {
        Long total = totals.get(elementStart);
        return total == null ? -1 : total;
    }

    /**
     * The places in an element's children where a listing can start, known from the checkpoints: a
     * cursor at the element's first child, then one per checkpoint inside it, by child index.
     */
    public List<Cursor> anchors(long elementStart, long contentStart) {
        List<Cursor> anchors = new ArrayList<>();
        anchors.add(new Cursor(elementStart, Map.of()));
        for (Checkpoint checkpoint : checkpoints) {
            List<Level> levels = checkpoint.levels();
            for (int i = 1; i < levels.size(); i++) {
                if (levels.get(i).step().start() != elementStart) {
                    continue;
                }
                Level element = levels.get(i);
                if (i == levels.size() - 1) {
                    // the checkpoint's tag is a child of the element
                    if (checkpoint.offset() >= contentStart) {
                        anchors.add(new Cursor(checkpoint.offset(), element.counters()));
                    }
                } else {
                    // a child of the element is open: the cursor starts at that child
                    Step child = levels.get(i + 1).step();
                    Map<String, Long> before = new HashMap<>(element.counters());
                    before.computeIfPresent(child.name(), (name, count) -> count <= 1 ? null : count - 1);
                    anchors.add(new Cursor(child.start(), before));
                }
                break;
            }
        }
        anchors.sort(Comparator.comparingLong(Cursor::index));
        // drop repeats (two checkpoints inside the same child)
        List<Cursor> distinct = new ArrayList<>(anchors.size());
        for (Cursor anchor : anchors) {
            if (distinct.isEmpty() || distinct.getLast().index() != anchor.index()) {
                distinct.add(anchor);
            }
        }
        return Collections.unmodifiableList(distinct);
    }

    /**
     * Loads the checkpoints of the structure's file from the cache or makes them (one pass over the file)
     * and stores them there.
     *
     * @param cache the cache, or {@code null}
     */
    public static LargeXmlCheckpoints open(LargeXmlStructure structure, LargeFileIndexCache cache, long interval,
                                           int pageSize, BooleanSupplier cancelled, LongConsumer progress)
            throws IOException {
        LargeFileIndexCache.Fingerprint fingerprint = cache == null || !cache.enabled() ? null
                : LargeFileIndexCache.Fingerprint.of(structure.index().path());
        if (fingerprint != null) {
            byte[] stored = cache.load(fingerprint).map(sections -> sections.get(SECTION)).orElse(null);
            if (stored != null) {
                try {
                    LargeXmlCheckpoints loaded = fromSection(stored);
                    if (loaded.pageSize() == pageSize && loaded.interval() == interval) {
                        return loaded;
                    }
                } catch (IOException | RuntimeException e) {
                    // damaged: made again below
                }
            }
        }
        LargeXmlCheckpoints built = structure.buildCheckpoints(interval, pageSize, cancelled, progress);
        if (fingerprint != null) {
            cache.store(fingerprint, Map.of(SECTION, built.toSection()));
        }
        return built;
    }

    /**
     * The checkpoints after the bytes {@code [start, oldEnd)} were replaced with {@code delta} more bytes,
     * for a change that keeps the elements at the top level of that range (same names, same order): offsets
     * after the range move by {@code delta}; checkpoints that refer to a place inside the range are dropped
     * (a neighbouring one is used instead).
     */
    public LargeXmlCheckpoints patched(long start, long oldEnd, long delta) {
        List<Checkpoint> kept = new ArrayList<>(checkpoints.size());
        for (Checkpoint checkpoint : checkpoints) {
            Checkpoint moved = moved(checkpoint, start, oldEnd, delta);
            if (moved != null) {
                kept.add(moved);
            }
        }
        Map<Long, Long> movedTotals = new HashMap<>();
        totals.forEach((elementStart, total) -> {
            if (elementStart < start) {
                movedTotals.put(elementStart, total);
            } else if (elementStart >= oldEnd) {
                movedTotals.put(elementStart + delta, total);
            }
        });
        Map<Long, Long> movedEnds = new HashMap<>();
        ends.forEach((elementStart, end) -> {
            if (end <= start) {
                movedEnds.put(elementStart, end);                   // before the change
            } else if (elementStart >= oldEnd) {
                movedEnds.put(elementStart + delta, end + delta);   // after it
            } else if (elementStart < start && end >= oldEnd) {
                movedEnds.put(elementStart, end + delta);           // around it
            }
        });
        return new LargeXmlCheckpoints(interval, pageSize, kept, movedTotals, movedEnds);
    }

    /** @return the checkpoint with its offsets moved, or {@code null} when it refers into the range */
    private static Checkpoint moved(Checkpoint checkpoint, long start, long oldEnd, long delta) {
        long offset = shift(checkpoint.offset(), start, oldEnd, delta);
        if (offset < 0) {
            return null;
        }
        List<Level> levels = new ArrayList<>(checkpoint.levels().size());
        for (Level level : checkpoint.levels()) {
            Step step = level.step();
            Step movedStep = null;
            if (step != null) {
                long stepStart = shift(step.start(), start, oldEnd, delta);
                Cursor stepPage = shift(step.page(), start, oldEnd, delta);
                if (stepStart < 0 || step.page() != null && stepPage == null) {
                    return null;
                }
                movedStep = new Step(step.name(), step.position(), step.index(), stepStart, stepPage);
            }
            Cursor page = shift(level.page(), start, oldEnd, delta);
            if (level.page() != null && page == null) {
                return null;
            }
            levels.add(new Level(movedStep, level.counters(), level.children(), page));
        }
        return new Checkpoint(offset, levels);
    }

    /** @return the offset after the change, or -1 when it lies inside the replaced range */
    private static long shift(long offset, long start, long oldEnd, long delta) {
        if (offset < start) {
            return offset;
        }
        return offset >= oldEnd ? offset + delta : -1;
    }

    private static Cursor shift(Cursor cursor, long start, long oldEnd, long delta) {
        if (cursor == null) {
            return null;
        }
        long offset = shift(cursor.offset(), start, oldEnd, delta);
        return offset < 0 ? null : new Cursor(offset, cursor.positions());
    }

    // ---- cache section --------------------------------------------------------------------------

    /** @return the checkpoints as a cache section */
    public byte[] toSection() throws IOException {
        return LargeFileIndexCache.section(out -> {
            out.writeInt(FORMAT);
            out.writeLong(interval);
            out.writeInt(pageSize);
            out.writeInt(checkpoints.size());
            for (Checkpoint checkpoint : checkpoints) {
                out.writeLong(checkpoint.offset());
                out.writeInt(checkpoint.levels().size());
                for (Level level : checkpoint.levels()) {
                    writeStep(out, level.step());
                    writeCounters(out, level.counters());
                    out.writeLong(level.children());
                    writeCursor(out, level.page());
                }
            }
            out.writeInt(totals.size());
            for (Map.Entry<Long, Long> total : totals.entrySet()) {
                out.writeLong(total.getKey());
                out.writeLong(total.getValue());
            }
            out.writeInt(ends.size());
            for (Map.Entry<Long, Long> end : ends.entrySet()) {
                out.writeLong(end.getKey());
                out.writeLong(end.getValue());
            }
        });
    }

    /** Reads checkpoints from a cache section. */
    public static LargeXmlCheckpoints fromSection(byte[] section) throws IOException {
        try (DataInputStream in = LargeFileIndexCache.read(section)) {
            if (in.readInt() != FORMAT) {
                throw new IOException("Unknown checkpoint format");
            }
            long interval = in.readLong();
            int pageSize = in.readInt();
            int count = in.readInt();
            List<Checkpoint> checkpoints = new ArrayList<>(count);
            for (int i = 0; i < count; i++) {
                long offset = in.readLong();
                int levelCount = in.readInt();
                List<Level> levels = new ArrayList<>(levelCount);
                for (int k = 0; k < levelCount; k++) {
                    levels.add(new Level(readStep(in), readCounters(in), in.readLong(), readCursor(in)));
                }
                checkpoints.add(new Checkpoint(offset, levels));
            }
            int totalCount = in.readInt();
            Map<Long, Long> totals = new HashMap<>();
            for (int i = 0; i < totalCount; i++) {
                totals.put(in.readLong(), in.readLong());
            }
            int endCount = in.readInt();
            Map<Long, Long> ends = new HashMap<>();
            for (int i = 0; i < endCount; i++) {
                ends.put(in.readLong(), in.readLong());
            }
            return new LargeXmlCheckpoints(interval, pageSize, checkpoints, totals, ends);
        }
    }

    private static void writeStep(DataOutputStream out, Step step) throws IOException {
        out.writeBoolean(step != null);
        if (step != null) {
            out.writeUTF(step.name());
            out.writeLong(step.position());
            out.writeLong(step.index());
            out.writeLong(step.start());
            writeCursor(out, step.page());
        }
    }

    private static Step readStep(DataInputStream in) throws IOException {
        if (!in.readBoolean()) {
            return null;
        }
        return new Step(in.readUTF(), in.readLong(), in.readLong(), in.readLong(), readCursor(in));
    }

    private static void writeCursor(DataOutputStream out, Cursor cursor) throws IOException {
        out.writeBoolean(cursor != null);
        if (cursor != null) {
            out.writeLong(cursor.offset());
            writeCounters(out, cursor.positions());
        }
    }

    private static Cursor readCursor(DataInputStream in) throws IOException {
        if (!in.readBoolean()) {
            return null;
        }
        return new Cursor(in.readLong(), readCounters(in));
    }

    private static void writeCounters(DataOutputStream out, Map<String, Long> counters) throws IOException {
        out.writeInt(counters.size());
        for (Map.Entry<String, Long> counter : counters.entrySet()) {
            out.writeUTF(counter.getKey());
            out.writeLong(counter.getValue());
        }
    }

    private static Map<String, Long> readCounters(DataInputStream in) throws IOException {
        int size = in.readInt();
        Map<String, Long> counters = new LinkedHashMap<>();
        for (int i = 0; i < size; i++) {
            counters.put(in.readUTF(), in.readLong());
        }
        return counters;
    }
}
