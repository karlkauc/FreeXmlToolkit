package org.fxt.freexmltoolkit.service.largefile;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Collects the profile of the values of one element path or attribute in bounded memory: how many there
 * are and how many are empty, their lengths, which types they look like, the smallest and largest, an
 * estimate of the distinct values (HyperLogLog) and the most frequent values (counters that are pruned to the
 * largest ones when they grow too many: exact while there are few distinct values).
 */
public final class LargeValueProfile {

    /** What a value looks like. */
    public enum Kind { INTEGER, DECIMAL, BOOLEAN, DATE, DATE_TIME, TIME, STRING }

    /**
     * A frequent value.
     *
     * @param value the value (cut at {@link #MAX_VALUE_LENGTH})
     * @param count how often it occurs (an upper bound when the profile is not exact)
     */
    public record TopValue(String value, long count) {
    }

    /**
     * The profile.
     *
     * @param count         the values seen (empty ones included)
     * @param empty         the empty values
     * @param minLength     the shortest non-empty value's length (0 when there is none)
     * @param maxLength     the longest value's length
     * @param kinds         how many non-empty values look like each kind
     * @param min           the smallest non-empty value in the order of {@link #kind()} (numbers by value), or
     *                      {@code null}
     * @param max           the largest, or {@code null}
     * @param distinct      the number of distinct non-empty values (estimated when not {@code distinctExact})
     * @param distinctExact whether {@code distinct} and {@code top} are exact
     * @param top           the most frequent non-empty values, most frequent first (at most {@link #TOP})
     */
    public record Profile(long count, long empty, int minLength, int maxLength, Map<Kind, Long> kinds, String min,
                          String max, long distinct, boolean distinctExact, List<TopValue> top) {

        /** @return the narrowest kind all non-empty values share, or {@code null} when every value is empty */
        public Kind kind() {
            return LargeValueProfile.kind(kinds);
        }

        /** @return the non-empty values */
        public long nonEmpty() {
            return count - empty;
        }
    }

    /** The most frequent values reported. */
    public static final int TOP = 20;
    /** Values are compared and kept up to this length. */
    static final int MAX_VALUE_LENGTH = 200;
    /** Counters kept after pruning (exact while there are no more distinct values). */
    static final int COUNTERS = 100;
    /** Counters collected before they are pruned to {@link #COUNTERS}. */
    private static final int CAPACITY = 1_000;
    /** HyperLogLog precision: 2^11 registers, about 2.3 % error. */
    private static final int P = 11;
    private static final int M = 1 << P;

    private static final Pattern DATE = Pattern.compile("-?\\d{4,}-\\d{2}-\\d{2}(Z|[+-]\\d{2}:\\d{2})?");
    private static final Pattern DATE_TIME = Pattern.compile(
            "-?\\d{4,}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}(\\.\\d+)?(Z|[+-]\\d{2}:\\d{2})?");
    private static final Pattern TIME = Pattern.compile("\\d{2}:\\d{2}:\\d{2}(\\.\\d+)?(Z|[+-]\\d{2}:\\d{2})?");

    private long count;
    private long empty;
    private int minLength = Integer.MAX_VALUE;
    private int maxLength;
    private final long[] kinds = new long[Kind.values().length];
    private BigDecimal minNumber;
    private BigDecimal maxNumber;
    private long minLong = Long.MAX_VALUE;
    private long maxLong = Long.MIN_VALUE;
    private String minText;
    private String maxText;
    private final byte[] registers = new byte[M];
    /** value → {count, error} */
    private final Map<String, long[]> counters = new HashMap<>();
    private boolean evicted;

    /** Adds one value (stripped of surrounding white space by the caller). */
    public void add(String value) {
        count++;
        if (value.isEmpty()) {
            empty++;
            return;
        }
        int length = value.length();
        minLength = Math.min(minLength, length);
        maxLength = Math.max(maxLength, length);
        Kind kind = classify(value);
        kinds[kind.ordinal()]++;
        if (kind == Kind.INTEGER && length <= 18) {
            long number = Long.parseLong(value);
            minLong = Math.min(minLong, number);
            maxLong = Math.max(maxLong, number);
        } else if (kind == Kind.INTEGER || kind == Kind.DECIMAL) {
            try {
                BigDecimal number = new BigDecimal(value.startsWith("+") ? value.substring(1) : value);
                if (minNumber == null || number.compareTo(minNumber) < 0) {
                    minNumber = number;
                }
                if (maxNumber == null || number.compareTo(maxNumber) > 0) {
                    maxNumber = number;
                }
            } catch (NumberFormatException e) {
                // classified as a number, so this does not happen
            }
        }
        String key = length > MAX_VALUE_LENGTH ? value.substring(0, MAX_VALUE_LENGTH) : value;
        if (minText == null || key.compareTo(minText) < 0) {
            minText = key;
        }
        if (maxText == null || key.compareTo(maxText) > 0) {
            maxText = key;
        }
        hll(key);
        count(key);
    }

    private void hll(String value) {
        long hash = hash(value);
        int register = (int) (hash >>> (64 - P));
        int rank = Long.numberOfLeadingZeros((hash << P) | (1L << (P - 1))) + 1;
        if (rank > registers[register]) {
            registers[register] = (byte) rank;
        }
    }

    /** FNV-1a over the characters, then the SplitMix64 finalizer. */
    static long hash(String value) {
        long h = 0xcbf29ce484222325L;
        for (int i = 0; i < value.length(); i++) {
            h ^= value.charAt(i);
            h *= 0x100000001b3L;
        }
        h ^= h >>> 30;
        h *= 0xbf58476d1ce4e5b9L;
        h ^= h >>> 27;
        h *= 0x94d049bb133111ebL;
        h ^= h >>> 31;
        return h;
    }

    private void count(String value) {
        long[] counter = counters.get(value);
        if (counter != null) {
            counter[0]++;
            return;
        }
        if (counters.size() >= (evicted ? CAPACITY : COUNTERS) && !evicted) {
            evicted = true;     // more distinct values than counters: from now on an estimate
        }
        if (counters.size() >= CAPACITY) {
            prune();
        }
        counters.put(value, new long[] {1});
    }

    /** Keeps the {@link #COUNTERS} largest counters (amortized: once per {@code CAPACITY - COUNTERS} new values). */
    private void prune() {
        List<Map.Entry<String, long[]>> entries = new ArrayList<>(counters.entrySet());
        entries.sort(Comparator.comparingLong(e -> -e.getValue()[0]));
        counters.clear();
        for (int i = 0; i < COUNTERS; i++) {
            counters.put(entries.get(i).getKey(), entries.get(i).getValue());
        }
    }

    /** @return what a non-empty value looks like */
    static Kind classify(String value) {
        if (isInteger(value)) {
            return Kind.INTEGER;
        }
        if (isDecimal(value)) {
            return Kind.DECIMAL;
        }
        if ("true".equals(value) || "false".equals(value)) {
            return Kind.BOOLEAN;
        }
        char first = value.charAt(0);
        if (Character.isDigit(first) || first == '-') {
            int length = value.length();
            if (length >= 10 && length <= 16 && DATE.matcher(value).matches()) {
                return Kind.DATE;
            }
            if (length >= 19 && DATE_TIME.matcher(value).matches()) {
                return Kind.DATE_TIME;
            }
            if (length >= 8 && TIME.matcher(value).matches()) {
                return Kind.TIME;
            }
        }
        return Kind.STRING;
    }

    private static boolean isInteger(String value) {
        int i = value.charAt(0) == '-' || value.charAt(0) == '+' ? 1 : 0;
        if (i == value.length() || value.length() > 40) {
            return false;
        }
        for (; i < value.length(); i++) {
            if (!isAsciiDigit(value.charAt(i))) {
                return false;
            }
        }
        return true;
    }

    private static boolean isDecimal(String value) {
        int i = value.charAt(0) == '-' || value.charAt(0) == '+' ? 1 : 0;
        if (value.length() > 60) {
            return false;
        }
        boolean digits = false;
        boolean point = false;
        for (; i < value.length(); i++) {
            char c = value.charAt(i);
            if (isAsciiDigit(c)) {
                digits = true;
            } else if (c == '.' && !point) {
                point = true;
            } else {
                return false;
            }
        }
        return digits;
    }

    private static boolean isAsciiDigit(char c) {
        return c >= '0' && c <= '9';
    }

    /** @return the narrowest kind covering the counts, or {@code null} when there are none */
    static Kind kind(Map<Kind, Long> kinds) {
        long total = kinds.values().stream().mapToLong(Long::longValue).sum();
        if (total == 0) {
            return null;
        }
        long integer = kinds.getOrDefault(Kind.INTEGER, 0L);
        long decimal = kinds.getOrDefault(Kind.DECIMAL, 0L);
        if (integer == total) {
            return Kind.INTEGER;
        }
        if (integer + decimal == total) {
            return Kind.DECIMAL;
        }
        for (Kind kind : new Kind[] {Kind.BOOLEAN, Kind.DATE, Kind.DATE_TIME, Kind.TIME}) {
            if (kinds.getOrDefault(kind, 0L) == total) {
                return kind;
            }
        }
        return Kind.STRING;
    }

    /**
     * Adds the values of another profile (of another part of the file): counts, lengths, kinds, smallest and
     * largest add up exactly, the distinct estimate is that of both; the frequent values are exact while
     * both are and together they have at most {@link #COUNTERS} distinct values.
     */
    public void merge(LargeValueProfile other) {
        count += other.count;
        empty += other.empty;
        minLength = Math.min(minLength, other.minLength);
        maxLength = Math.max(maxLength, other.maxLength);
        for (int i = 0; i < kinds.length; i++) {
            kinds[i] += other.kinds[i];
        }
        if (other.minNumber != null && (minNumber == null || other.minNumber.compareTo(minNumber) < 0)) {
            minNumber = other.minNumber;
        }
        if (other.maxNumber != null && (maxNumber == null || other.maxNumber.compareTo(maxNumber) > 0)) {
            maxNumber = other.maxNumber;
        }
        minLong = Math.min(minLong, other.minLong);
        maxLong = Math.max(maxLong, other.maxLong);
        if (other.minText != null && (minText == null || other.minText.compareTo(minText) < 0)) {
            minText = other.minText;
        }
        if (other.maxText != null && (maxText == null || other.maxText.compareTo(maxText) > 0)) {
            maxText = other.maxText;
        }
        for (int i = 0; i < M; i++) {
            registers[i] = (byte) Math.max(registers[i], other.registers[i]);
        }
        other.counters.forEach((value, counter) -> counters.merge(value, new long[] {counter[0]}, (a, b) -> {
            a[0] += b[0];
            return a;
        }));
        if (other.evicted || counters.size() > COUNTERS) {
            evicted = true;
        }
        if (counters.size() > CAPACITY) {
            prune();
        }
    }

    /** @return the profile so far */
    public Profile snapshot() {
        Map<Kind, Long> byKind = new EnumMap<>(Kind.class);
        for (Kind kind : Kind.values()) {
            if (kinds[kind.ordinal()] > 0) {
                byKind.put(kind, kinds[kind.ordinal()]);
            }
        }
        Kind kind = kind(byKind);
        String min = null;
        String max = null;
        BigDecimal low = minNumber;
        BigDecimal high = maxNumber;
        if (minLong <= maxLong) {
            low = low == null || BigDecimal.valueOf(minLong).compareTo(low) < 0 ? BigDecimal.valueOf(minLong) : low;
            high = high == null || BigDecimal.valueOf(maxLong).compareTo(high) > 0 ? BigDecimal.valueOf(maxLong) : high;
        }
        if ((kind == Kind.INTEGER || kind == Kind.DECIMAL) && low != null) {
            min = low.toPlainString();
            max = high.toPlainString();
        } else if (kind != null) {
            min = minText;
            max = maxText;
        }
        List<TopValue> top = new ArrayList<>();
        counters.entrySet().stream()
                .sorted(Comparator.<Map.Entry<String, long[]>>comparingLong(e -> -e.getValue()[0])
                        .thenComparing(Map.Entry::getKey))
                .limit(TOP)
                .forEach(e -> top.add(new TopValue(e.getKey(), e.getValue()[0])));
        long distinct = evicted ? Math.max(estimate(), counters.size()) : counters.size();
        return new Profile(count, empty, minLength == Integer.MAX_VALUE ? 0 : minLength, maxLength, byKind, min, max,
                distinct, !evicted, List.copyOf(top));
    }

    /** The HyperLogLog estimate with the small-range correction. */
    private long estimate() {
        double sum = 0;
        int zeros = 0;
        for (byte register : registers) {
            sum += 1.0 / (1L << register);
            if (register == 0) {
                zeros++;
            }
        }
        double alpha = 0.7213 / (1 + 1.079 / M);
        double raw = alpha * M * M / sum;
        if (raw <= 2.5 * M && zeros > 0) {
            raw = M * Math.log((double) M / zeros);
        }
        return Math.round(raw);
    }
}
