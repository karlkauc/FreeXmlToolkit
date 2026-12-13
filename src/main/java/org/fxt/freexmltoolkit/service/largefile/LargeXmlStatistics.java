package org.fxt.freexmltoolkit.service.largefile;

import java.io.IOException;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.LongConsumer;

/**
 * The element statistics of a large XML file in one streaming pass: how many elements there are, how
 * deep they nest, and per element path (names without positions, e.g. {@code /orders/order/item}) how
 * often it occurs, how often per parent, its attributes, whether it carries text, and a sample value.
 */
public final class LargeXmlStatistics {

    /** At most this many distinct paths are kept; the rest is only counted. */
    public static final int MAX_PATHS = 10_000;
    /** At most this many attribute names per path. */
    static final int MAX_ATTRIBUTES = 50;
    /** Samples are cut to this length. */
    static final int SAMPLE_LENGTH = 80;
    /** At most this many value profiles (elements and attributes) are kept. */
    static final int MAX_PROFILES = 5_000;
    /** The text of a leaf element is profiled up to this length. */
    static final int MAX_PROFILED_TEXT = 4096;

    /**
     * One element path.
     *
     * @param path       the names from the root, e.g. {@code /orders/order}
     * @param depth      1 for the root
     * @param count      how many elements have this path
     * @param minPerParent the fewest occurrences in one parent (0 when some parents have none)
     * @param maxPerParent the most occurrences in one parent
     * @param attributes the attribute names seen (without namespace declarations)
     * @param hasText    whether any of them has non-whitespace text of its own
     * @param sample     the first non-blank text, cut, or empty
     * @param ordered    whether the children of every element with this path come in one order (the order of
     *                   their first appearance, each name in one run)
     * @param values     the profile of the texts of the elements without child elements, or {@code null}
     *                   (none, or not profiled)
     * @param attributeValues the profile of each attribute's values (names as in {@code attributes})
     */
    public record PathStats(String path, int depth, long count, long minPerParent, long maxPerParent,
                            List<String> attributes, boolean hasText, String sample, boolean ordered,
                            LargeValueProfile.Profile values, Map<String, LargeValueProfile.Profile> attributeValues) {
    }

    /**
     * The result.
     *
     * @param elements     the number of elements
     * @param attributes   the number of attributes (without namespace declarations)
     * @param maxDepth     the deepest nesting (1 = only the root)
     * @param paths        the paths in order of first appearance
     * @param droppedPaths the number of distinct paths beyond {@link #MAX_PATHS} (only counted in {@code elements})
     */
    public record Result(long elements, long attributes, int maxDepth, List<PathStats> paths, long droppedPaths) {
    }

    /**
     * Statistics of one path: within one part of the file while it is read, then (in a {@link Merger}) for
     * the whole file.
     */
    private static final class Entry {
        final String name;
        final String path;
        final int depth;
        final Entry parent;
        /** the position among the parent's children paths (order of first appearance) */
        final int order;
        long count;
        long min = Long.MAX_VALUE;
        long max;
        /** parents (of the parent path) whose run of occurrences was folded into min/max */
        long parentsWith;
        final Set<String> attributes = new LinkedHashSet<>();
        boolean hasText;
        String sample = "";
        final Map<String, Entry> children = new LinkedHashMap<>();
        LargeValueProfile values;
        final Map<String, LargeValueProfile> attributeValues = new LinkedHashMap<>();
        /** the serial number of the parent element the current run of occurrences belongs to */
        long runParent = -1;
        long runCount;
        /** in a part: the occurrences in a parent that was open when the part began and closed in it */
        long headRun;
        /** in a part: the occurrences in a parent open during the whole part */
        long throughRun;
        /** in a part: the occurrences in a parent that opened in the part and was still open at its end */
        long tailRun;
        /** in the merger: the occurrences in the parent open at the border between two parts */
        long pending;
        /** pairs of consecutive different children (their orders): small orders in a bit set, others boxed */
        BitSet smallPairs;
        Set<Long> pairs;

        Entry(String name, String path, int depth, Entry parent) {
            this.name = name;
            this.path = path;
            this.depth = depth;
            this.parent = parent;
            this.order = parent == null ? 0 : parent.children.size();
        }

        /** Counts one occurrence inside the parent element with the given serial number. */
        void occurrence(long parentSerial, int initialSerials) {
            count++;
            if (runParent != parentSerial) {
                closeRun(initialSerials);
                runParent = parentSerial;
            }
            runCount++;
        }

        /** The parent of the current run has closed. */
        void closeRun(int initialSerials) {
            if (runCount > 0) {
                if (runParent < initialSerials) {
                    headRun = runCount;
                } else {
                    fold(runCount);
                }
            }
            runCount = 0;
        }

        /** Folds the occurrences in one parent into min/max. */
        void fold(long run) {
            min = Math.min(min, run);
            max = Math.max(max, run);
            parentsWith++;
        }

        void pair(int from, int to) {
            if (from < PAIR_BITS && to < PAIR_BITS) {
                if (smallPairs == null) {
                    smallPairs = new BitSet(PAIR_BITS * PAIR_BITS);
                }
                smallPairs.set(from * PAIR_BITS + to);
            } else {
                if (pairs == null) {
                    pairs = new java.util.HashSet<>();
                }
                pairs.add(((long) from << 32) | to);
            }
        }

        void forEachPair(PairSink sink) {
            if (smallPairs != null) {
                for (int i = smallPairs.nextSetBit(0); i >= 0; i = smallPairs.nextSetBit(i + 1)) {
                    sink.accept(i / PAIR_BITS, i % PAIR_BITS);
                }
            }
            if (pairs != null) {
                for (long pair : pairs) {
                    sink.accept((int) (pair >>> 32), (int) pair);
                }
            }
        }

        /** @return whether some element of this path has two children in another order than their first appearance */
        boolean unordered() {
            boolean[] found = {false};
            forEachPair((from, to) -> found[0] |= from > to);
            return found[0];
        }
    }

    private static final int PAIR_BITS = 64;

    private interface PairSink {
        void accept(int from, int to);
    }

    private LargeXmlStatistics() {
    }

    /** An open element during the scan. */
    private static final class Frame {
        final StringBuilder text = new StringBuilder();
        boolean hadChild;
        /** the entry of the last child seen, null before the first */
        Entry lastChild;
        /** whether it was open when the part began */
        final boolean initial;

        Frame(boolean initial) {
            this.initial = initial;
            this.hadChild = initial;
        }
    }

    /** Scans the whole file, with value profiles. */
    public static Result scan(LargeXmlStructure structure, BooleanSupplier cancelled, LongConsumer progress)
            throws IOException {
        return scan(structure, true, cancelled, progress);
    }

    /**
     * Scans the whole file on one thread.
     *
     * @param profile whether to profile the values of leaf elements and attributes (reads every text)
     */
    public static Result scan(LargeXmlStructure structure, boolean profile, BooleanSupplier cancelled,
                              LongConsumer progress) throws IOException {
        return scan(structure, profile, 1, cancelled, progress);
    }

    /**
     * Scans the whole file on {@code threads} threads: with the structure's checkpoints, the parts between
     * them are read at the same time and merged in file order (the result equals one thread's, except for
     * the estimated counts of frequent values when there are more than {@link LargeValueProfile#COUNTERS});
     * without checkpoints on one thread.
     *
     * @param progress receives the bytes done so far
     */
    public static Result scan(LargeXmlStructure structure, boolean profile, int threads, BooleanSupplier cancelled,
                              LongConsumer progress) throws IOException {
        LargeXmlCheckpoints known = structure.checkpoints();
        List<LargeXmlCheckpoints.Checkpoint> borders = known == null ? List.of() : known.list();
        long start = structure.index().bomLength();
        if (threads <= 1 || borders.isEmpty()) {
            Part part = new Part(profile, List.of(), Long.MAX_VALUE);
            structure.scanFrom(start, 0, part, cancelled, progress);
            Merger merger = new Merger();
            merger.add(part.finish());
            return merger.result();
        }
        return new ParallelScan(structure, profile, borders, cancelled, progress).run(threads);
    }

    /** One part of the file: from the document's start or a checkpoint to the next checkpoint. */
    private static final class Part implements LargeXmlStructure.Listener {
        final boolean profile;
        final long stopAt;
        final Entry document = new Entry("", "", 0, null);
        final Map<String, Entry> entries = new LinkedHashMap<>();
        // the open elements: their entries (null beyond MAX_PATHS), frames and serial numbers
        final List<Entry> stack = new ArrayList<>();
        final List<Frame> frames = new ArrayList<>();
        long[] serials = new long[64];
        long nextSerial;
        /** the open elements (the document included) when the part began */
        final int initialSize;
        /** the fewest open elements during the part: the first ones that never closed */
        int minSize;
        /** the first child seen of each element open when the part began */
        final Entry[] firstChild;
        /** the last child of each element open at the end */
        Entry[] lastChild;
        long elements;
        long attributeCount;
        int maxDepth;
        int profiles;
        final Set<String> dropped = new java.util.HashSet<>();

        /** @param open the names of the elements open where the part begins, from the root down */
        Part(boolean profile, List<String> open, long stopAt) {
            this.profile = profile;
            this.stopAt = stopAt;
            stack.add(document);
            frames.add(new Frame(true));
            for (String name : open) {
                Entry parent = stack.getLast();
                serials[stack.size()] = stack.size();
                stack.add(parent == null ? null : child(parent, name));
                frames.add(new Frame(true));
            }
            nextSerial = stack.size();
            initialSize = stack.size();
            minSize = initialSize;
            firstChild = new Entry[initialSize];
        }

        /** @return the entry of the path {@code parent/name}, made if needed; null beyond MAX_PATHS */
        private Entry child(Entry parent, String name) {
            Entry entry = parent.children.get(name);
            if (entry == null) {
                String path = parent.path + "/" + name;
                if (entries.size() < MAX_PATHS) {
                    entry = new Entry(name, path, parent.depth + 1, parent);
                    parent.children.put(name, entry);
                    entries.put(path, entry);
                } else if (dropped.size() < 1_000_000) {
                    dropped.add(path);
                }
            }
            return entry;
        }

        @Override
        public boolean wantsText(int depth) {
            Entry top = stack.getLast();
            return top != null && top != document && (profile || !top.hasText);
        }

        @Override
        public void text(String text) {
            Entry entry = stack.getLast();
            if (entry == null || entry == document) {
                return;
            }
            if (profile) {
                StringBuilder collected = frames.getLast().text;
                if (collected.length() < MAX_PROFILED_TEXT) {
                    collected.append(text, 0, Math.min(text.length(), MAX_PROFILED_TEXT - collected.length()));
                }
            }
            if (entry.hasText) {
                return;
            }
            String value = text.strip();
            if (!value.isEmpty()) {
                entry.hasText = true;
                if (entry.sample.isEmpty()) {
                    entry.sample = value.length() > SAMPLE_LENGTH ? value.substring(0, SAMPLE_LENGTH) + "…" : value;
                }
            }
        }

        @Override
        public boolean start(String name, long offset, LargeXmlStructure.Tag tag, boolean selfClosing, long afterTag) {
            if (offset >= stopAt) {
                return false;
            }
            elements++;
            Entry parent = stack.getLast();
            long parentSerial = serials[stack.size() - 1];
            Entry entry = parent == null ? null : child(parent, name);
            Frame parentFrame = frames.getLast();
            parentFrame.hadChild = true;
            if (entry != null) {
                if (parentFrame.lastChild == null) {
                    if (parentFrame.initial) {
                        firstChild[frames.size() - 1] = entry;
                    }
                } else if (parentFrame.lastChild != entry) {
                    parent.pair(parentFrame.lastChild.order, entry.order);
                }
                parentFrame.lastChild = entry;
            }
            int depth = stack.size();
            maxDepth = Math.max(maxDepth, depth);
            String attributes = tag.text();
            if (attributes.indexOf('=') >= 0) {
                Entry target = entry;
                forEachAttribute(attributes, (attribute, from, to) -> {
                    attributeCount++;
                    if (target != null && (target.attributes.size() < MAX_ATTRIBUTES
                            || target.attributes.contains(attribute))) {
                        target.attributes.add(attribute);
                        if (profile) {
                            LargeValueProfile values = target.attributeValues.get(attribute);
                            if (values == null && profiles < MAX_PROFILES) {
                                values = new LargeValueProfile();
                                target.attributeValues.put(attribute, values);
                                profiles++;
                            }
                            if (values != null) {
                                values.add(LargeXmlStructure.unescape(attributes.substring(from, to)).strip());
                            }
                        }
                    }
                });
            }
            if (entry != null) {
                entry.occurrence(parentSerial, initialSize);
            }
            if (!selfClosing) {
                if (stack.size() == serials.length) {
                    serials = java.util.Arrays.copyOf(serials, serials.length * 2);
                }
                serials[stack.size()] = nextSerial++;
                stack.add(entry);
                frames.add(new Frame(false));
            } else if (profile && entry != null) {
                profileText(entry, "");
            }
            return true;
        }

        private void profileText(Entry entry, String value) {
            if (entry.values == null) {
                if (profiles >= MAX_PROFILES) {
                    return;
                }
                entry.values = new LargeValueProfile();
                profiles++;
            }
            entry.values.add(value);
        }

        @Override
        public boolean end(String name, long afterTag) {
            if (stack.size() <= 1) {
                return true;
            }
            Entry entry = stack.removeLast();
            Frame frame = frames.removeLast();
            minSize = Math.min(minSize, stack.size());
            if (profile && entry != null && !frame.hadChild) {
                profileText(entry, frame.text.toString().strip());
            }
            return true;
        }

        /** Sorts the runs still counting by whether their parent is open, and notes the open elements' last child. */
        Part finish() {
            int open = stack.size();
            for (Entry entry : entries.values()) {
                if (entry.runCount == 0) {
                    continue;
                }
                boolean stillOpen = false;
                for (int i = 0; i < open; i++) {
                    if (serials[i] == entry.runParent) {
                        stillOpen = true;
                        break;
                    }
                }
                if (!stillOpen) {
                    entry.closeRun(initialSize);
                } else if (entry.runParent < initialSize) {
                    entry.throughRun = entry.runCount;
                } else {
                    entry.tailRun = entry.runCount;
                }
                entry.runCount = 0;
            }
            lastChild = new Entry[open];
            for (int i = 0; i < open; i++) {
                lastChild[i] = frames.get(i).lastChild;
            }
            return this;
        }
    }

    /** Joins the parts in file order into the statistics of the whole file. */
    private static final class Merger {
        final Entry document = new Entry("", "", 0, null);
        final Map<String, Entry> entries = new LinkedHashMap<>();
        final Set<Entry> pending = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        /** the last child of each element open at the border with the next part */
        Entry[] carry = new Entry[0];
        final Set<String> dropped = new java.util.HashSet<>();
        long elements;
        long attributes;
        int maxDepth;
        int profiles;

        Merger() {
            document.count = 1;
        }

        void add(Part part) {
            Map<Entry, Entry> map = new java.util.IdentityHashMap<>();
            map.put(part.document, document);
            elements += part.elements;
            attributes += part.attributeCount;
            maxDepth = Math.max(maxDepth, part.maxDepth);
            for (String path : part.dropped) {
                if (dropped.size() < 1_000_000) {
                    dropped.add(path);
                }
            }
            for (Entry local : part.entries.values()) {
                Entry parent = map.get(local.parent);
                if (parent == null) {
                    continue;
                }
                Entry entry = parent.children.get(local.name);
                if (entry == null) {
                    if (entries.size() >= MAX_PATHS) {
                        if (dropped.size() < 1_000_000) {
                            dropped.add(local.path);
                        }
                        continue;
                    }
                    entry = new Entry(local.name, local.path, local.depth, parent);
                    parent.children.put(local.name, entry);
                    entries.put(local.path, entry);
                }
                map.put(local, entry);
                mergeFacts(entry, local);
                mergeRuns(entry, local, part);
            }
            // a parent open at the border that closed in this part without more children
            Set<Entry> touched = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
            touched.addAll(map.values());
            for (java.util.Iterator<Entry> it = pending.iterator(); it.hasNext(); ) {
                Entry entry = it.next();
                if (entry.pending > 0 && part.minSize <= entry.depth - 1 && !touched.contains(entry)) {
                    entry.fold(entry.pending);
                    entry.pending = 0;
                }
                if (entry.pending == 0) {
                    it.remove();
                }
            }
            mergePairs(part, map);
        }

        private void mergeFacts(Entry entry, Entry local) {
            entry.count += local.count;
            for (String attribute : local.attributes) {
                if (entry.attributes.size() < MAX_ATTRIBUTES || entry.attributes.contains(attribute)) {
                    entry.attributes.add(attribute);
                }
            }
            if (local.hasText && !entry.hasText) {
                entry.hasText = true;
                entry.sample = local.sample;
            }
            entry.values = mergeProfile(entry.values, local.values);
            local.attributeValues.forEach((name, values) -> {
                LargeValueProfile merged = mergeProfile(entry.attributeValues.get(name), values);
                if (merged != null) {
                    entry.attributeValues.put(name, merged);
                }
            });
        }

        private LargeValueProfile mergeProfile(LargeValueProfile into, LargeValueProfile from) {
            if (from == null) {
                return into;
            }
            if (into == null) {
                if (profiles >= MAX_PROFILES) {
                    return null;
                }
                profiles++;
                return from;
            }
            into.merge(from);
            return into;
        }

        private void mergeRuns(Entry entry, Entry local, Part part) {
            int parentIndex = local.depth - 1;
            if (local.headRun > 0) {
                entry.fold(entry.pending + local.headRun);
                entry.pending = 0;
            } else if (local.throughRun > 0) {
                entry.pending += local.throughRun;
            } else if (entry.pending > 0 && part.minSize <= parentIndex) {
                entry.fold(entry.pending);
                entry.pending = 0;
            }
            if (local.parentsWith > 0) {
                entry.min = Math.min(entry.min, local.min);
                entry.max = Math.max(entry.max, local.max);
                entry.parentsWith += local.parentsWith;
            }
            if (local.tailRun > 0) {
                entry.pending = local.tailRun;
            }
            if (entry.pending > 0) {
                pending.add(entry);
            }
        }

        private void mergePairs(Part part, Map<Entry, Entry> map) {
            for (Entry local : part.entries.values()) {
                Entry entry = map.get(local);
                if (entry == null || local.smallPairs == null && local.pairs == null) {
                    continue;
                }
                List<Entry> byOrder = new ArrayList<>(local.children.values());
                local.forEachPair((from, to) -> {
                    Entry a = map.get(byOrder.get(from));
                    Entry b = map.get(byOrder.get(to));
                    if (a != null && b != null && a != b) {
                        entry.pair(a.order, b.order);
                    }
                });
            }
            // the last child before the border and the first after it are neighbours too
            for (int i = 0; i < part.initialSize && i < carry.length; i++) {
                Entry first = part.firstChild[i] == null ? null : map.get(part.firstChild[i]);
                if (first != null && carry[i] != null && carry[i] != first) {
                    first.parent.pair(carry[i].order, first.order);
                }
            }
            Entry[] next = new Entry[part.lastChild.length];
            for (int i = 0; i < next.length; i++) {
                Entry last = part.lastChild[i] == null ? null : map.get(part.lastChild[i]);
                next[i] = last != null ? last : i < part.minSize && i < carry.length ? carry[i] : null;
            }
            carry = next;
        }

        Result result() {
            for (Entry entry : pending) {
                if (entry.pending > 0) {
                    entry.fold(entry.pending);
                    entry.pending = 0;
                }
            }
            pending.clear();
            List<PathStats> paths = new ArrayList<>(entries.size());
            for (Entry entry : entries.values()) {
                long parents = entry.parent.count;
                long min = entry.parentsWith < parents ? 0 : (entry.min == Long.MAX_VALUE ? 0 : entry.min);
                Map<String, LargeValueProfile.Profile> attributeValues = new LinkedHashMap<>();
                entry.attributeValues.forEach((name, values) -> attributeValues.put(name, values.snapshot()));
                paths.add(new PathStats(entry.path, entry.depth, entry.count, min, entry.max,
                        List.copyOf(entry.attributes), entry.hasText, entry.sample, !entry.unordered(),
                        entry.values == null ? null : entry.values.snapshot(),
                        java.util.Collections.unmodifiableMap(attributeValues)));
            }
            return new Result(elements, attributes, maxDepth, List.copyOf(paths), dropped.size());
        }
    }

    /** The parts between checkpoints, read on several threads and merged in file order. */
    private static final class ParallelScan {
        private final LargeXmlStructure structure;
        private final boolean profile;
        private final List<LargeXmlCheckpoints.Checkpoint> borders;
        private final BooleanSupplier cancelled;
        private final LongConsumer progress;
        private final Part[] done;
        private final java.util.concurrent.atomic.AtomicInteger next = new java.util.concurrent.atomic.AtomicInteger();
        private final java.util.concurrent.atomic.AtomicBoolean stop = new java.util.concurrent.atomic.AtomicBoolean();
        private final java.util.concurrent.atomic.AtomicLong bytesDone = new java.util.concurrent.atomic.AtomicLong();
        private final Merger merger = new Merger();
        private final Object lock = new Object();
        private int merged;
        private Exception failure;

        ParallelScan(LargeXmlStructure structure, boolean profile, List<LargeXmlCheckpoints.Checkpoint> borders,
                     BooleanSupplier cancelled, LongConsumer progress) {
            this.structure = structure;
            this.profile = profile;
            this.borders = borders;
            this.cancelled = cancelled;
            this.progress = progress;
            this.done = new Part[borders.size() + 1];
        }

        Result run(int threads) throws IOException {
            // futures read by the caller
            java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(threads, r -> { // NOPMD - shut down in finally
                Thread thread = new Thread(r, "fxt-large-statistics");
                thread.setDaemon(true);
                return thread;
            });
            try {
                List<java.util.concurrent.Future<?>> futures = new ArrayList<>();
                for (int i = 0; i < threads; i++) {
                    futures.add(pool.submit(this::work));
                }
                for (java.util.concurrent.Future<?> future : futures) {
                    future.get();
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                stop.set(true);
                java.util.concurrent.CancellationException stopped = new java.util.concurrent.CancellationException("Statistics interrupted");
                stopped.initCause(e);
                throw stopped;
            } catch (java.util.concurrent.ExecutionException e) {
                throw new IOException(e.getCause() == null ? e.getMessage() : e.getCause().getMessage(), e);
            } finally {
                pool.shutdownNow();
            }
            synchronized (lock) {
                if (failure instanceof IOException io) {
                    throw io;
                }
                if (failure instanceof RuntimeException runtime) {
                    throw runtime;
                }
                if (cancelled != null && cancelled.getAsBoolean()) {
                    throw new java.util.concurrent.CancellationException("Statistics cancelled");
                }
                return merger.result();
            }
        }

        private void work() {
            int index;
            while (!stop.get() && (index = next.getAndIncrement()) < done.length) {
                try {
                    Part part = read(index);
                    synchronized (lock) {
                        done[index] = part;
                        while (merged < done.length && done[merged] != null) {
                            merger.add(done[merged]);
                            done[merged] = null;
                            merged++;
                        }
                    }
                } catch (IOException | RuntimeException e) {
                    synchronized (lock) {
                        if (failure == null) {
                            failure = e;
                        }
                    }
                    stop.set(true);
                }
            }
        }

        private Part read(int index) throws IOException {
            long from;
            List<String> open = new ArrayList<>();
            if (index == 0) {
                from = structure.index().bomLength();
            } else {
                LargeXmlCheckpoints.Checkpoint border = borders.get(index - 1);
                from = border.offset();
                List<LargeXmlCheckpoints.Level> levels = border.levels();
                for (int i = 1; i < levels.size(); i++) {
                    open.add(levels.get(i).step().name());
                }
            }
            long to = index < borders.size() ? borders.get(index).offset() : structure.index().size();
            Part part = new Part(profile, open, index < borders.size() ? to : Long.MAX_VALUE);
            long[] reached = {from};
            structure.scanFrom(from, open.size(), part, () -> stop.get() || cancelled != null && cancelled.getAsBoolean(),
                    at -> {
                        if (at > reached[0]) {
                            report(at - reached[0]);
                            reached[0] = at;
                        }
                    });
            if (to > reached[0]) {
                report(to - reached[0]);
            }
            return part.finish();
        }

        private void report(long bytes) {
            long total = bytesDone.addAndGet(bytes);
            if (progress != null) {
                progress.accept(total);
            }
        }
    }

    /** Receives an attribute: its name and the range of its (still escaped) value in the tag's text. */
    interface AttributeSink {
        void accept(String name, int valueFrom, int valueTo);
    }

    /** Calls {@code sink} with every attribute name of a start tag's text, namespace declarations left out. */
    static void forEachAttributeName(String attributes, Consumer<String> sink) {
        forEachAttribute(attributes, (name, from, to) -> sink.accept(name));
    }

    /** Calls {@code sink} with every attribute of a start tag's text, namespace declarations left out. */
    static void forEachAttribute(String attributes, AttributeSink sink) {
        int n = attributes.length();
        int i = 0;
        while (i < n) {
            while (i < n && (Character.isWhitespace(attributes.charAt(i)) || attributes.charAt(i) == '/')) {
                i++;
            }
            int nameStart = i;
            while (i < n && attributes.charAt(i) != '=' && !Character.isWhitespace(attributes.charAt(i))) {
                i++;
            }
            int nameEnd = i;
            while (i < n && Character.isWhitespace(attributes.charAt(i))) {
                i++;
            }
            if (i >= n || attributes.charAt(i) != '=') {
                return;
            }
            i++;
            while (i < n && Character.isWhitespace(attributes.charAt(i))) {
                i++;
            }
            if (i >= n) {
                return;
            }
            char quote = attributes.charAt(i);
            if (quote != '"' && quote != '\'') {
                return;
            }
            int close = attributes.indexOf(quote, i + 1);
            if (close < 0) {
                return;
            }
            int valueFrom = i + 1;
            i = close + 1;
            String name = attributes.substring(nameStart, nameEnd);
            if (!name.isEmpty() && !name.equals("xmlns") && !name.startsWith("xmlns:")) {
                sink.accept(name, valueFrom, close);
            }
        }
    }
}
