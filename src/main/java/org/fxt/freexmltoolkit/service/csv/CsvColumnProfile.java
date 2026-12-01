package org.fxt.freexmltoolkit.service.csv;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * What a CSV column holds: the kind most of its values have (at least 60 % of the filled ones,
 * integers counting for a decimal column), how many cells are filled, how many values differ, the
 * smallest and largest number or date, a few examples - and whether a value fits that kind.
 */
public record CsvColumnProfile(int index, String name, CsvValueType type, int filled, int total, int distinct,
                               String min, String max, List<String> examples) {

    /** @return the profile of a column of the index */
    public static CsvColumnProfile of(CsvIndex csv, int index) {
        List<String> values = csv.column(index);
        String name = index < csv.columnNames().size() ? csv.columnNames().get(index) : "";
        Map<CsvValueType, Integer> counts = new EnumMap<>(CsvValueType.class);
        Set<String> distinct = new HashSet<>();
        List<String> examples = new ArrayList<>();
        int filled = 0;
        for (String value : values) {
            if (value.isBlank()) {
                continue;
            }
            filled++;
            counts.merge(CsvValueType.of(value), 1, Integer::sum);
            if (distinct.add(value.strip()) && examples.size() < 3) {
                examples.add(value.strip());
            }
        }
        CsvValueType type = CsvValueType.TEXT;
        int best = 0;
        for (var entry : counts.entrySet()) {
            int count = entry.getValue();
            if (entry.getKey() == CsvValueType.DECIMAL_POINT || entry.getKey() == CsvValueType.DECIMAL_COMMA) {
                count += counts.getOrDefault(CsvValueType.INTEGER, 0);
            }
            if (entry.getKey() == CsvValueType.DATE_SLASH_US || entry.getKey() == CsvValueType.DATE_SLASH_EU) {
                count = counts.getOrDefault(CsvValueType.DATE_SLASH_US, 0) + counts.getOrDefault(CsvValueType.DATE_SLASH_EU, 0);
            }
            if (count > best || count == best && entry.getKey() != CsvValueType.INTEGER && type == CsvValueType.INTEGER) {
                best = count;
                type = entry.getKey();
            }
        }
        if (type == CsvValueType.DATE_SLASH_US && counts.getOrDefault(CsvValueType.DATE_SLASH_EU, 0) > 0) {
            type = CsvValueType.DATE_SLASH_EU; // a first part above 12 shows day/month
        }
        if (filled == 0 || best * 10 < filled * 6) {
            type = CsvValueType.TEXT;
        }
        String min = null;
        String max = null;
        if (type.numeric()) {
            BigDecimal lo = null;
            BigDecimal hi = null;
            for (String value : values) {
                CsvValueType kind = CsvValueType.of(value);
                BigDecimal n = type.accepts(kind) ? kind.number(value) : null;
                if (n != null) {
                    lo = lo == null || n.compareTo(lo) < 0 ? n : lo;
                    hi = hi == null || n.compareTo(hi) > 0 ? n : hi;
                }
            }
            min = lo == null ? null : lo.toPlainString();
            max = hi == null ? null : hi.toPlainString();
        } else if (type.date()) {
            LocalDate lo = null;
            LocalDate hi = null;
            for (String value : values) {
                LocalDate d = type.accepts(CsvValueType.of(value)) ? CsvValueType.of(value).dateOf(value) : null;
                if (d != null) {
                    lo = lo == null || d.isBefore(lo) ? d : lo;
                    hi = hi == null || d.isAfter(hi) ? d : hi;
                }
            }
            min = lo == null ? null : lo.toString();
            max = hi == null ? null : hi.toString();
        }
        return new CsvColumnProfile(index, name, type, filled, values.size(), distinct.size(), min, max, List.copyOf(examples));
    }

    /** @return the profiles of all columns */
    public static List<CsvColumnProfile> all(CsvIndex csv) {
        List<CsvColumnProfile> profiles = new ArrayList<>();
        for (int i = 0; i < csv.columnCount(); i++) {
            profiles.add(of(csv, i));
        }
        return profiles;
    }

    /**
     * @return why a value does not fit this column (another kind than the column's, a date that does
     *         not exist, a wrong check digit), or {@code null}; empty values fit
     */
    public String problem(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        CsvValueType kind = CsvValueType.of(value);
        if (type != CsvValueType.TEXT && !type.accepts(kind)) {
            return org.fxt.freexmltoolkit.i18n.I18n.t("CsvLint.type-mismatch", value.strip(),
                    org.fxt.freexmltoolkit.i18n.I18n.t("CsvValueType." + type.name()));
        }
        return kind.problem(value);
    }
}
