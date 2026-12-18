package org.fxt.freexmltoolkit.controls.v2.xmleditor.view.stats;

import java.math.BigDecimal;
import java.math.MathContext;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Key figures of a set of cell values, as a spreadsheet's status bar shows them: the values are read in XML's
 * lexical forms (independent of the display language) and the set is treated as numbers, dates or text by the
 * majority of its non-empty values; values of another kind are counted as not matching and left out, as a
 * spreadsheet leaves text out of a sum.
 *
 * <ul>
 *   <li>Numbers: {@code xs:decimal}, {@code xs:integer} and {@code xs:double} without {@code INF}/{@code NaN};
 *       sums are exact ({@link BigDecimal}).</li>
 *   <li>Dates: {@code xs:date}, {@code xs:dateTime} (with or without zone) and {@code xs:gYearMonth}; values
 *       with a zone are compared as instants, values without one as UTC.</li>
 * </ul>
 */
public final class ValueStatistics {

    /** What a value set is treated as. */
    public enum Kind { NUMBER, DATE, TEXT, EMPTY }

    private static final Pattern NUMBER = Pattern.compile("[+-]?(\\d+(\\.\\d*)?|\\.\\d+)([eE][+-]?\\d+)?");
    /** Digits after the point shown at most. */
    static final int MAX_SCALE = 10;

    private ValueStatistics() {
    }

    /**
     * The key figures of a value set.
     *
     * @param kind        numbers, dates or text (by the majority of the non-empty values), EMPTY without any
     * @param count       non-empty values
     * @param empty       empty (or blank) values
     * @param distinct    different non-empty values (trimmed)
     * @param notMatching non-empty values that are not of {@code kind} (left out of the figures)
     * @param sum         numbers: the exact sum, else {@code null}
     * @param average     numbers: the mean, else {@code null}
     * @param min         numbers: the smallest, else {@code null}
     * @param max         numbers: the largest, else {@code null}
     * @param median      numbers: the median, else {@code null}
     * @param scale       numbers: the digits after the point of the most precise value (at most
     *                    {@value #MAX_SCALE})
     * @param earliest    dates: the earliest value as written, else {@code null}
     * @param latest      dates: the latest value as written, else {@code null}
     * @param spanSeconds dates: seconds from the earliest to the latest
     * @param dateOnly    dates: whether every date value is a date without time (span in days)
     */
    public record Result(Kind kind, int count, int empty, int distinct, int notMatching,
                         BigDecimal sum, BigDecimal average, BigDecimal min, BigDecimal max, BigDecimal median,
                         int scale, String earliest, String latest, long spanSeconds, boolean dateOnly) {

        /** @return the number of values the figures were computed from */
        public int matching() {
            return count - notMatching;
        }
    }

    /** @return the key figures of the values ({@code null} values count as empty) */
    public static Result of(List<String> values) {
        int empty = 0;
        List<BigDecimal> numbers = new ArrayList<>();
        int scale = 0;
        List<String> dateTexts = new ArrayList<>();
        List<Long> dateKeys = new ArrayList<>();
        boolean dateOnly = true;
        Set<String> distinct = new HashSet<>();
        for (String raw : values) {
            String value = raw == null ? "" : raw.strip();
            if (value.isEmpty()) {
                empty++;
                continue;
            }
            distinct.add(value);
            BigDecimal number = parseNumber(value);
            if (number != null) {
                numbers.add(number);
                scale = Math.max(scale, Math.min(MAX_SCALE, Math.max(0, number.scale())));
                continue;
            }
            DateValue date = parseDate(value);
            if (date != null) {
                dateTexts.add(value);
                dateKeys.add(date.epochSecond());
                dateOnly &= date.dateOnly();
            }
        }
        int count = values.size() - empty;
        if (count == 0) {
            return new Result(Kind.EMPTY, 0, empty, 0, 0, null, null, null, null, null, 0, null, null, 0, true);
        }
        int textCount = count - numbers.size() - dateTexts.size();
        if (!numbers.isEmpty() && numbers.size() >= dateTexts.size() && numbers.size() >= textCount) {
            return numberResult(numbers, count, empty, distinct.size(), scale);
        }
        if (!dateTexts.isEmpty() && dateTexts.size() >= textCount) {
            return dateResult(dateTexts, dateKeys, dateOnly, count, empty, distinct.size());
        }
        return new Result(Kind.TEXT, count, empty, distinct.size(), 0, null, null, null, null, null, 0, null,
                null, 0, true);
    }

    private static Result numberResult(List<BigDecimal> numbers, int count, int empty, int distinct, int scale) {
        BigDecimal sum = BigDecimal.ZERO;
        BigDecimal min = null;
        BigDecimal max = null;
        for (BigDecimal n : numbers) {
            sum = sum.add(n);
            min = min == null || n.compareTo(min) < 0 ? n : min;
            max = max == null || n.compareTo(max) > 0 ? n : max;
        }
        BigDecimal average = sum.divide(BigDecimal.valueOf(numbers.size()), MathContext.DECIMAL64);
        List<BigDecimal> sorted = new ArrayList<>(numbers);
        sorted.sort(null);
        int mid = sorted.size() / 2;
        BigDecimal median = sorted.size() % 2 == 1 ? sorted.get(mid)
                : sorted.get(mid - 1).add(sorted.get(mid)).divide(BigDecimal.valueOf(2), MathContext.DECIMAL64);
        return new Result(Kind.NUMBER, count, empty, distinct, count - numbers.size(), sum, average, min, max,
                median, scale, null, null, 0, true);
    }

    private static Result dateResult(List<String> texts, List<Long> keys, boolean dateOnly, int count, int empty,
                                     int distinct) {
        int first = 0;
        int last = 0;
        for (int i = 1; i < keys.size(); i++) {
            if (keys.get(i) < keys.get(first)) {
                first = i;
            }
            if (keys.get(i) > keys.get(last)) {
                last = i;
            }
        }
        return new Result(Kind.DATE, count, empty, distinct, count - texts.size(), null, null, null, null, null, 0,
                texts.get(first), texts.get(last), keys.get(last) - keys.get(first), dateOnly);
    }

    /** @return the value as a number in one of XML's numeric forms, or {@code null} */
    static BigDecimal parseNumber(String value) {
        if (value.length() > 400 || !NUMBER.matcher(value).matches()) {
            return null;
        }
        try {
            return new BigDecimal(value.startsWith("+") ? value.substring(1) : value);
        } catch (NumberFormatException | ArithmeticException e) {
            return null;
        }
    }

    /** A parsed date: its instant (UTC for values without zone) and whether it has no time part. */
    record DateValue(long epochSecond, boolean dateOnly) {
    }

    /** @return the value as an {@code xs:date}, {@code xs:dateTime} or {@code xs:gYearMonth}, or {@code null} */
    static DateValue parseDate(String value) {
        if (value.length() < 7 || value.length() > 40 || !Character.isDigit(value.charAt(0))) {
            return null;
        }
        try {
            if (value.indexOf('T') > 0) {
                boolean zoned = value.endsWith("Z") || value.matches(".*[+-]\\d{2}:\\d{2}$");
                long seconds = zoned ? OffsetDateTime.parse(value).toEpochSecond()
                        : LocalDateTime.parse(value).toEpochSecond(ZoneOffset.UTC);
                return new DateValue(seconds, false);
            }
            if (value.length() == 7) {
                return new DateValue(YearMonth.parse(value).atDay(1).atStartOfDay().toEpochSecond(ZoneOffset.UTC),
                        true);
            }
            // xs:date may carry a zone ("2026-03-14Z", "2026-03-14+01:00"): the day counts
            return new DateValue(LocalDate.parse(value.substring(0, 10)).atStartOfDay()
                    .toEpochSecond(ZoneOffset.UTC), value.length() == 10 || value.substring(10).matches("Z|[+-]\\d{2}:\\d{2}"));
        } catch (DateTimeParseException | StringIndexOutOfBoundsException e) {
            return null;
        }
    }
}
