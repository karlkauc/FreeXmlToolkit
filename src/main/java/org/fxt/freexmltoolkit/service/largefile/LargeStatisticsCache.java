package org.fxt.freexmltoolkit.service.largefile;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * Keeps the {@link LargeXmlStatistics} of a file in the {@link LargeFileIndexCache} next to its index, so
 * the statistics of an unchanged file are shown again without reading it. A changed file has another
 * fingerprint, so its old statistics are never used.
 */
public final class LargeStatisticsCache {

    private static final Logger logger = LogManager.getLogger(LargeStatisticsCache.class);

    /** The cache section. */
    public static final String SECTION = "statistics";
    private static final int FORMAT = 1;

    private LargeStatisticsCache() {
    }

    /**
     * The statistics stored for the file as it is now: with {@code profile}, only ones made with value
     * profiles; without, either kind.
     */
    public static Optional<LargeXmlStatistics.Result> load(Path file, LargeFileIndexCache cache, boolean profile) {
        return cached(file, cache) ? loadAnySize(file, cache, profile) : Optional.empty();
    }

    /** Files below {@link LargeFileIndexCache#MIN_CACHED_SIZE} are not kept, like their index. */
    private static boolean cached(Path file, LargeFileIndexCache cache) {
        try {
            return cache != null && cache.enabled() && Files.size(file) >= LargeFileIndexCache.MIN_CACHED_SIZE;
        } catch (IOException e) {
            return false;
        }
    }

    /** {@link #load} for a file of any size (tests). */
    static Optional<LargeXmlStatistics.Result> loadAnySize(Path file, LargeFileIndexCache cache, boolean profile) {
        try {
            byte[] section = cache.load(LargeFileIndexCache.Fingerprint.of(file))
                    .map(sections -> sections.get(SECTION)).orElse(null);
            if (section == null) {
                return Optional.empty();
            }
            try (DataInputStream in = LargeFileIndexCache.read(section)) {
                if (in.readInt() != FORMAT) {
                    return Optional.empty();
                }
                boolean profiled = in.readBoolean();
                if (profile && !profiled) {
                    return Optional.empty();
                }
                return Optional.of(readResult(in));
            }
        } catch (IOException | RuntimeException e) {
            logger.debug("Ignoring the cached statistics of {}", file, e);
            return Optional.empty();
        }
    }

    /** Stores the statistics of the file as it is now (nothing when the cache is off). */
    public static void store(Path file, LargeFileIndexCache cache, LargeXmlStatistics.Result result, boolean profiled) {
        if (cached(file, cache)) {
            storeAnySize(file, cache, result, profiled);
        }
    }

    /** {@link #store} for a file of any size (tests). */
    static void storeAnySize(Path file, LargeFileIndexCache cache, LargeXmlStatistics.Result result, boolean profiled) {
        try {
            byte[] section = LargeFileIndexCache.section(out -> {
                out.writeInt(FORMAT);
                out.writeBoolean(profiled);
                writeResult(out, result);
            });
            cache.store(LargeFileIndexCache.Fingerprint.of(file), Map.of(SECTION, section));
        } catch (IOException e) {
            logger.debug("Could not store the statistics of {}", file, e);
        }
    }

    // ---- format ---------------------------------------------------------------------------------

    static void writeResult(DataOutputStream out, LargeXmlStatistics.Result result) throws IOException {
        out.writeLong(result.elements());
        out.writeLong(result.attributes());
        out.writeInt(result.maxDepth());
        out.writeLong(result.droppedPaths());
        out.writeInt(result.paths().size());
        for (LargeXmlStatistics.PathStats path : result.paths()) {
            writeString(out, path.path());
            out.writeInt(path.depth());
            out.writeLong(path.count());
            out.writeLong(path.minPerParent());
            out.writeLong(path.maxPerParent());
            out.writeInt(path.attributes().size());
            for (String attribute : path.attributes()) {
                writeString(out, attribute);
            }
            out.writeBoolean(path.hasText());
            writeString(out, path.sample());
            out.writeBoolean(path.ordered());
            writeProfile(out, path.values());
            Map<String, LargeValueProfile.Profile> attributeValues =
                    path.attributeValues() == null ? Map.of() : path.attributeValues();
            out.writeInt(attributeValues.size());
            for (Map.Entry<String, LargeValueProfile.Profile> entry : attributeValues.entrySet()) {
                writeString(out, entry.getKey());
                writeProfile(out, entry.getValue());
            }
        }
    }

    static LargeXmlStatistics.Result readResult(DataInputStream in) throws IOException {
        long elements = in.readLong();
        long attributes = in.readLong();
        int maxDepth = in.readInt();
        long dropped = in.readLong();
        int count = in.readInt();
        List<LargeXmlStatistics.PathStats> paths = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            String path = readString(in);
            int depth = in.readInt();
            long occurrences = in.readLong();
            long min = in.readLong();
            long max = in.readLong();
            int attributeCount = in.readInt();
            List<String> names = new ArrayList<>(attributeCount);
            for (int k = 0; k < attributeCount; k++) {
                names.add(readString(in));
            }
            boolean hasText = in.readBoolean();
            String sample = readString(in);
            boolean ordered = in.readBoolean();
            LargeValueProfile.Profile values = readProfile(in);
            int profiles = in.readInt();
            Map<String, LargeValueProfile.Profile> attributeValues = new LinkedHashMap<>();
            for (int k = 0; k < profiles; k++) {
                attributeValues.put(readString(in), readProfile(in));
            }
            paths.add(new LargeXmlStatistics.PathStats(path, depth, occurrences, min, max, List.copyOf(names), hasText,
                    sample, ordered, values, attributeValues));
        }
        return new LargeXmlStatistics.Result(elements, attributes, maxDepth, List.copyOf(paths), dropped);
    }

    private static void writeProfile(DataOutputStream out, LargeValueProfile.Profile profile) throws IOException {
        out.writeBoolean(profile != null);
        if (profile == null) {
            return;
        }
        out.writeLong(profile.count());
        out.writeLong(profile.empty());
        out.writeInt(profile.minLength());
        out.writeInt(profile.maxLength());
        out.writeInt(profile.kinds().size());
        for (Map.Entry<LargeValueProfile.Kind, Long> kind : profile.kinds().entrySet()) {
            writeString(out, kind.getKey().name());
            out.writeLong(kind.getValue());
        }
        writeString(out, profile.min());
        writeString(out, profile.max());
        out.writeLong(profile.distinct());
        out.writeBoolean(profile.distinctExact());
        out.writeInt(profile.top().size());
        for (LargeValueProfile.TopValue top : profile.top()) {
            writeString(out, top.value());
            out.writeLong(top.count());
        }
    }

    private static LargeValueProfile.Profile readProfile(DataInputStream in) throws IOException {
        if (!in.readBoolean()) {
            return null;
        }
        long count = in.readLong();
        long empty = in.readLong();
        int minLength = in.readInt();
        int maxLength = in.readInt();
        int kindCount = in.readInt();
        Map<LargeValueProfile.Kind, Long> kinds = new EnumMap<>(LargeValueProfile.Kind.class);
        for (int i = 0; i < kindCount; i++) {
            kinds.put(LargeValueProfile.Kind.valueOf(readString(in)), in.readLong());
        }
        String min = readString(in);
        String max = readString(in);
        long distinct = in.readLong();
        boolean exact = in.readBoolean();
        int topCount = in.readInt();
        List<LargeValueProfile.TopValue> top = new ArrayList<>(topCount);
        for (int i = 0; i < topCount; i++) {
            top.add(new LargeValueProfile.TopValue(readString(in), in.readLong()));
        }
        return new LargeValueProfile.Profile(count, empty, minLength, maxLength, kinds, min, max, distinct, exact,
                List.copyOf(top));
    }

    /** A string of any length, or {@code null}. */
    private static void writeString(DataOutputStream out, String text) throws IOException {
        if (text == null) {
            out.writeInt(-1);
            return;
        }
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        out.writeInt(bytes.length);
        out.write(bytes);
    }

    private static String readString(DataInputStream in) throws IOException {
        int length = in.readInt();
        if (length < 0) {
            return null;
        }
        return new String(in.readNBytes(length), StandardCharsets.UTF_8);
    }
}
