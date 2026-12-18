package org.fxt.freexmltoolkit.controls.v2.xmleditor.view.stats;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.fxt.freexmltoolkit.controls.v2.editor.statistics.report.ReportFormat;
import org.fxt.freexmltoolkit.controls.v2.editor.statistics.report.ReportWriters;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Figures over several columns, the status line, the copy tables and the export. */
class GridSelectionStatisticsTest {

    private static GridSelectionStatistics sample() {
        return GridSelectionStatistics.of(List.of(
                new ColumnValues("preis", "preis", List.of("10.50", "20", "4.25")),
                new ColumnValues("kaufdatum", "kaufdatum", List.of("2026-01-03", "2026-03-01"))));
    }

    @Test
    void figuresAreGivenInTotalAndPerColumn() {
        GridSelectionStatistics stats = sample();

        assertEquals(5, stats.cells());
        assertEquals(2, stats.columns().size());
        assertEquals(ValueStatistics.Kind.NUMBER, stats.columns().get(0).result().kind());
        assertEquals(ValueStatistics.Kind.DATE, stats.columns().get(1).result().kind());
        assertEquals("2026-01-03", stats.columns().get(1).result().earliest());
    }

    @Test
    void plainRowsCarryUnroundedNumbersWithAPoint() {
        List<List<String>> rows = StatisticsFormat.rows(sample(), true);

        assertEquals(3, rows.size(), "total + 2 columns");
        List<String> preis = rows.get(1);
        assertEquals("preis", preis.get(0));
        assertEquals("34.75", preis.get(StatisticsFormat.headers().indexOf(
                org.fxt.freexmltoolkit.i18n.I18n.t("GridStatistics.header.sum"))));
    }

    @Test
    void aSingleColumnHasNoTotalRow() {
        GridSelectionStatistics stats = GridSelectionStatistics.of(List.of(
                new ColumnValues("wert", "wert", List.of("1", "2", "3"))));

        assertEquals(1, StatisticsFormat.rows(stats, false).size());
        String line = StatisticsFormat.statusLine(stats);
        assertTrue(line.contains("Sum 6"), line);
        assertTrue(line.contains("Avg 2.00"), line);
        assertTrue(line.contains("Min 1") && line.contains("Max 3"), line);
    }

    @Test
    void theStatusLineOfDatesShowsTheRange() {
        GridSelectionStatistics stats = GridSelectionStatistics.of(List.of(
                new ColumnValues("d", "d", List.of("2026-01-01", "2026-01-11"))));

        String line = StatisticsFormat.statusLine(stats);
        assertTrue(line.contains("2026-01-01 – 2026-01-11"), line);
        assertTrue(line.contains("10 days"), line);
    }

    @Test
    void thePendingLineNamesTheCellCount() {
        GridSelectionStatistics stats = GridSelectionStatistics.pending(List.of(
                new ColumnValues("a", "a", List.of("1", "2", "3"))));

        assertTrue(stats.pending());
        assertTrue(StatisticsFormat.statusLine(stats).contains("3"));
    }

    @Test
    void theValueTablePutsColumnsSideBySide() {
        List<List<String>> table = GridStatisticsReport.valueTable(sample());

        assertEquals(List.of("preis", "kaufdatum"), table.get(0));
        assertEquals(List.of("4.25", ""), table.get(3), "the shorter column is padded");
    }

    @Test
    void theExcelExportWritesNumbersAsNumberCells(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("stats.xlsx");
        ReportWriters.write(GridStatisticsReport.report(sample(), "products.xml"), ReportFormat.XLSX, file);

        try (Workbook wb = WorkbookFactory.create(file.toFile())) {
            boolean numberCell = false;
            for (Sheet sheet : wb) {
                for (Row row : sheet) {
                    if (row.getCell(0) != null && "preis".equals(row.getCell(0).toString())
                            && row.getCell(6) != null && row.getCell(6).getCellType() == CellType.NUMERIC) {
                        numberCell = row.getCell(6).getNumericCellValue() == 34.75;
                    }
                }
            }
            assertTrue(numberCell, "the sum is a number cell");
        }
    }

    @Test
    void theCsvExportHoldsFiguresAndValues(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("stats.csv");
        ReportWriters.write(GridStatisticsReport.report(sample(), "products.xml"), ReportFormat.CSV, file);

        String csv = Files.readString(file);
        assertTrue(csv.contains("34.75"), csv);
        assertTrue(csv.contains("2026-03-01"), csv);
    }
}
