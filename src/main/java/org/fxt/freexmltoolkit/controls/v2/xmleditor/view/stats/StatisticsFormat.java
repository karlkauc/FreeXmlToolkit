package org.fxt.freexmltoolkit.controls.v2.xmleditor.view.stats;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import org.fxt.freexmltoolkit.i18n.I18n;

/**
 * Texts of the grid's key figures: the status-bar line in the interface language, the figure table (shown values
 * for the popup, plain values for the clipboard and the export - numbers with a point and unrounded, so a
 * spreadsheet reads them as numbers).
 */
public final class StatisticsFormat {

    private StatisticsFormat() {
    }

    /** The columns of the figure table. */
    public static List<String> headers() {
        List<String> headers = new ArrayList<>();
        for (String key : new String[]{"column", "kind", "count", "empty", "distinct", "not-matching", "sum",
                "average", "min", "max", "median", "earliest", "latest", "span"}) {
            headers.add(I18n.t("GridStatistics.header." + key));
        }
        return headers;
    }

    /**
     * @param stats the figures (not pending)
     * @param plain whether numbers are written plain (point, unrounded) instead of for reading
     * @return the figure table: the total first (only with more than one column), then one row per column
     */
    public static List<List<String>> rows(GridSelectionStatistics stats, boolean plain) {
        List<List<String>> rows = new ArrayList<>();
        if (stats.columns().size() != 1) {
            rows.add(row(I18n.t("GridStatistics.total"), stats.total(), plain));
        }
        for (GridSelectionStatistics.ColumnResult column : stats.columns()) {
            rows.add(row(column.name(), column.result(), plain));
        }
        return rows;
    }

    private static List<String> row(String name, ValueStatistics.Result r, boolean plain) {
        List<String> row = new ArrayList<>();
        row.add(name);
        row.add(kind(r.kind()));
        row.add(integer(r.count(), plain));
        row.add(integer(r.empty(), plain));
        row.add(integer(r.distinct(), plain));
        row.add(integer(r.notMatching(), plain));
        boolean number = r.kind() == ValueStatistics.Kind.NUMBER;
        int scale = r.scale();
        row.add(number ? number(r.sum(), scale, plain) : "");
        row.add(number ? number(r.average(), Math.max(scale, 2), plain) : "");
        row.add(number ? number(r.min(), scale, plain) : "");
        row.add(number ? number(r.max(), scale, plain) : "");
        row.add(number ? number(r.median(), Math.max(scale, 1), plain) : "");
        boolean date = r.kind() == ValueStatistics.Kind.DATE;
        row.add(date ? r.earliest() : "");
        row.add(date ? r.latest() : "");
        row.add(date ? span(r, plain) : "");
        return row;
    }

    /** @return the status-bar line of the figures */
    public static String statusLine(GridSelectionStatistics stats) {
        if (stats.pending()) {
            return I18n.t("GridStatistics.status.pending", integer(stats.cells(), false));
        }
        ValueStatistics.Result r = stats.total();
        String count = I18n.t("GridStatistics.status.count", integer(r.count(), false));
        String line = switch (r.kind()) {
            case NUMBER -> String.join(" · ", count,
                    I18n.t("GridStatistics.status.sum", number(r.sum(), r.scale(), false)),
                    I18n.t("GridStatistics.status.average", number(r.average(), Math.max(r.scale(), 2), false)),
                    I18n.t("GridStatistics.status.min", number(r.min(), r.scale(), false)),
                    I18n.t("GridStatistics.status.max", number(r.max(), r.scale(), false)));
            case DATE -> String.join(" · ", count, r.earliest().equals(r.latest()) ? r.earliest()
                    : I18n.t("GridStatistics.status.range", r.earliest(), r.latest(), span(r, false)));
            case TEXT -> String.join(" · ", count,
                    I18n.t("GridStatistics.status.distinct", integer(r.distinct(), false)));
            case EMPTY -> count;
        };
        if (r.notMatching() > 0) {
            line += " · " + I18n.t(r.kind() == ValueStatistics.Kind.DATE ? "GridStatistics.status.not-dates"
                    : "GridStatistics.status.not-numbers", integer(r.notMatching(), false));
        }
        return line;
    }

    /** @return the kind's name */
    public static String kind(ValueStatistics.Kind kind) {
        return I18n.t("GridStatistics.kind." + kind.name().toLowerCase(Locale.ROOT));
    }

    static String integer(long value, boolean plain) {
        return plain ? Long.toString(value) : NumberFormat.getIntegerInstance(I18n.locale()).format(value);
    }

    /**
     * @param scale digits after the point shown (for reading); plain values keep all digits (up to 16
     *              significant ones for a computed mean)
     */
    static String number(BigDecimal value, int scale, boolean plain) {
        if (value == null) {
            return "";
        }
        if (plain) {
            BigDecimal rounded = value.round(MathContext.DECIMAL64).stripTrailingZeros();
            return rounded.scale() < 0 ? rounded.setScale(0, RoundingMode.UNNECESSARY).toPlainString()
                    : rounded.toPlainString();
        }
        NumberFormat format = NumberFormat.getNumberInstance(I18n.locale());
        format.setGroupingUsed(true);
        format.setRoundingMode(RoundingMode.HALF_UP);
        int digits = Math.min(ValueStatistics.MAX_SCALE, scale);
        format.setMinimumFractionDigits(digits);
        format.setMaximumFractionDigits(digits);
        return format.format(value);
    }

    /** @return the span of a date set: days for dates, else days / hours / minutes */
    static String span(ValueStatistics.Result r, boolean plain) {
        long seconds = r.spanSeconds();
        if (r.dateOnly()) {
            long days = seconds / 86_400;
            return plain ? Long.toString(days) : I18n.t("GridStatistics.span.days", integer(days, false));
        }
        if (plain) {
            // in days, as for dates, so the export column has one unit
            return BigDecimal.valueOf(seconds).divide(BigDecimal.valueOf(86_400), 4, RoundingMode.HALF_UP)
                    .stripTrailingZeros().toPlainString();
        }
        long days = seconds / 86_400;
        long hours = seconds % 86_400 / 3_600;
        long minutes = seconds % 3_600 / 60;
        if (days > 0) {
            return I18n.t("GridStatistics.span.days-hours", integer(days, false), String.valueOf(hours));
        }
        if (hours > 0) {
            return I18n.t("GridStatistics.span.hours-minutes", String.valueOf(hours), String.valueOf(minutes));
        }
        return I18n.t("GridStatistics.span.minutes-seconds", String.valueOf(minutes), String.valueOf(seconds % 60));
    }
}
