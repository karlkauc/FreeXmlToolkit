package org.fxt.freexmltoolkit.plugins.findatex;

import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.DateUtil;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;

/**
 * Reads FinDatEx template files kept as Excel workbooks. The template may be on any sheet: the first sheet
 * whose first rows name a template's version field is taken. Cells become the text a CSV file would hold: dates
 * as {@code YYYY-MM-DD}, date and time as {@code YYYY-MM-DD hh:mm:ss}, numbers plain (no grouping, decimal
 * point), booleans {@code Y} / {@code N}, formulas their last computed value. UI-free.
 */
public final class FinDatExWorkbook {

    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    /** A sheet's cells and, when it holds a template, which one. */
    private record Found(List<List<FinDatExFile.Cell>> rows, List<FinDatExTemplates.Template> candidates) {
    }

    private FinDatExWorkbook() {
    }

    /** @return whether a file is an Excel workbook by its name */
    public static boolean isWorkbook(Path path) {
        String name = path.getFileName().toString().toLowerCase(Locale.ROOT);
        return name.endsWith(".xlsx") || name.endsWith(".xls") || name.endsWith(".xlsm");
    }

    /**
     * @param wanted the template the workbook is said to hold (its first sheet is then taken unless another one
     *               names the template), or {@code null} to recognise it
     * @return the template file of the workbook; a finding's line is the row in the sheet. Empty when no sheet
     *         holds a template
     */
    public static Optional<FinDatExFile> read(Path path, FinDatExTemplates.Template wanted) throws IOException {
        Found found = find(path);
        if (wanted != null) {
            return FinDatExFile.ofRows(found.rows(), List.of(wanted), true, ';');
        }
        return FinDatExFile.ofRows(found.rows(), found.candidates(), false, ';');
    }

    /** @return the template's sheet (else the first sheet) as semicolon-separated text, quoted where needed */
    public static String toCsv(Path path) throws IOException {
        StringBuilder csv = new StringBuilder();
        int line = 1;
        for (List<FinDatExFile.Cell> row : find(path).rows()) {
            // rows keep their place, so that a finding's line is the row in the workbook
            for (int next = row.isEmpty() ? line : row.getFirst().line(); line < next; line++) {
                csv.append('\n');
            }
            int last = row.size();
            while (last > 0 && row.get(last - 1).value().isEmpty()) {
                last--;
            }
            for (int c = 0; c < last; c++) {
                csv.append(c > 0 ? ";" : "").append(quote(row.get(c).value()));
            }
            csv.append('\n');
            line++;
        }
        return csv.toString();
    }

    private static Found find(Path path) throws IOException {
        try (InputStream in = Files.newInputStream(path); Workbook workbook = WorkbookFactory.create(in)) {
            Found first = null;
            for (Sheet sheet : workbook) {
                if (workbook.isSheetHidden(workbook.getSheetIndex(sheet))) {
                    continue;
                }
                List<List<FinDatExFile.Cell>> rows = rows(sheet);
                StringBuilder start = new StringBuilder();
                rows.stream().limit(FinDatExFile.HEADER_SEARCH_ROWS)
                        .forEach(row -> row.forEach(cell -> start.append(cell.value()).append('\n')));
                List<FinDatExTemplates.Template> candidates = FinDatExFile.candidates(start.toString());
                if (!candidates.isEmpty()) {
                    return new Found(rows, candidates);
                }
                if (first == null) {
                    first = new Found(rows, List.of());
                }
            }
            return first == null ? new Found(List.of(), List.of()) : first;
        } catch (RuntimeException e) {
            // POI reports a damaged or password-protected workbook with unchecked exceptions
            throw new IOException(e.getMessage() == null ? e.toString() : e.getMessage(), e);
        }
    }

    /** @return the sheet's rows that hold anything; a cell's line is its row number in the sheet (from 1) */
    private static List<List<FinDatExFile.Cell>> rows(Sheet sheet) {
        List<List<FinDatExFile.Cell>> rows = new ArrayList<>();
        for (Row row : sheet) {
            int line = row.getRowNum() + 1;
            int last = Math.max(row.getLastCellNum(), 0);
            List<FinDatExFile.Cell> cells = new ArrayList<>(last);
            boolean any = false;
            for (int c = 0; c < last; c++) {
                String value = text(row.getCell(c));
                any |= !value.isBlank();
                cells.add(new FinDatExFile.Cell(value, line));
            }
            if (any) {
                rows.add(cells);
            }
        }
        return rows;
    }

    static String text(Cell cell) {
        if (cell == null) {
            return "";
        }
        CellType type = cell.getCellType() == CellType.FORMULA ? cell.getCachedFormulaResultType() : cell.getCellType();
        return switch (type) {
            case NUMERIC -> {
                if (DateUtil.isCellDateFormatted(cell)) {
                    LocalDateTime value = cell.getLocalDateTimeCellValue();
                    yield value.toLocalTime().toSecondOfDay() == 0 ? value.toLocalDate().toString()
                            : value.format(DATE_TIME);
                }
                yield BigDecimal.valueOf(cell.getNumericCellValue()).stripTrailingZeros().toPlainString();
            }
            case BOOLEAN -> cell.getBooleanCellValue() ? "Y" : "N";
            case STRING -> cell.getStringCellValue();
            default -> "";
        };
    }

    private static String quote(String value) {
        return value.contains(";") || value.contains("\"") || value.contains("\n") || value.contains("\r")
                ? "\"" + value.replace("\"", "\"\"") + "\"" : value;
    }
}
