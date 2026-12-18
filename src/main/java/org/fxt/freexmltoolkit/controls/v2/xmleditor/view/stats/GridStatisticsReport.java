package org.fxt.freexmltoolkit.controls.v2.xmleditor.view.stats;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import org.fxt.freexmltoolkit.controls.v2.editor.statistics.report.ReportModel;
import org.fxt.freexmltoolkit.controls.v2.editor.statistics.report.ReportRow;
import org.fxt.freexmltoolkit.controls.v2.editor.statistics.report.ReportSection;
import org.fxt.freexmltoolkit.controls.v2.editor.statistics.report.ReportTable;
import org.fxt.freexmltoolkit.i18n.I18n;

/**
 * The grid's key figures for the clipboard and the export: the figure table (plain values, so a spreadsheet reads
 * numbers as numbers) and the selected values, one column per table column.
 */
public final class GridStatisticsReport {

    private GridStatisticsReport() {
    }

    /** @return the figure table with its header line, plain values */
    public static List<List<String>> figureTable(GridSelectionStatistics stats) {
        List<List<String>> table = new ArrayList<>();
        table.add(StatisticsFormat.headers());
        table.addAll(StatisticsFormat.rows(stats, true));
        return table;
    }

    /** @return the selected values side by side, one column per table column, with the column names first */
    public static List<List<String>> valueTable(GridSelectionStatistics stats) {
        List<ColumnValues> columns = stats.values();
        List<List<String>> table = new ArrayList<>();
        List<String> header = new ArrayList<>();
        int rows = 0;
        for (ColumnValues column : columns) {
            header.add(column.displayName());
            rows = Math.max(rows, column.values().size());
        }
        table.add(header);
        for (int r = 0; r < rows; r++) {
            List<String> line = new ArrayList<>(columns.size());
            for (ColumnValues column : columns) {
                String value = r < column.values().size() ? column.values().get(r) : null;
                line.add(value == null ? "" : value);
            }
            table.add(line);
        }
        return table;
    }

    /**
     * @param stats   the figures (not pending)
     * @param subject what was analysed (document name)
     * @return the report: the figures and the selected values
     */
    public static ReportModel report(GridSelectionStatistics stats, String subject) {
        List<List<String>> figures = figureTable(stats);
        List<List<String>> values = valueTable(stats);
        ReportTable figureTable = new ReportTable("figures", I18n.t("GridStatistics.report.figures"),
                figures.get(0), rows(figures));
        ReportTable valueTable = new ReportTable("values", I18n.t("GridStatistics.report.values"),
                values.get(0), rows(values));
        return new ReportModel(I18n.t("GridStatistics.report.title"), subject, LocalDateTime.now(), List.of(
                new ReportSection("figures", I18n.t("GridStatistics.report.figures"), List.of(),
                        List.of(figureTable), null),
                new ReportSection("values", I18n.t("GridStatistics.report.values"), List.of(),
                        List.of(valueTable), null)));
    }

    private static List<ReportRow> rows(List<List<String>> table) {
        List<ReportRow> rows = new ArrayList<>(table.size());
        for (List<String> line : table.subList(1, table.size())) {
            rows.add(new ReportRow(line, null));
        }
        return rows;
    }
}
