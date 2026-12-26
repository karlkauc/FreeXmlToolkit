package org.fxt.freexmltoolkit.service.excel;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.when;

import java.io.File;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;

import org.apache.poi.xssf.usermodel.XSSFCell;
import org.apache.poi.xssf.usermodel.XSSFCellStyle;
import org.apache.poi.xssf.usermodel.XSSFFont;
import org.apache.poi.xssf.usermodel.XSSFSheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.fxt.freexmltoolkit.controls.shell.editor.SpreadsheetActionRunner;
import org.fxt.freexmltoolkit.controls.shell.editor.ValidationExcelExporter;
import org.fxt.freexmltoolkit.controls.shell.editor.ValidationProblem;
import org.fxt.freexmltoolkit.controls.shell.editor.ValidationRunner;
import org.fxt.freexmltoolkit.controls.v2.editor.statistics.report.KeyValue;
import org.fxt.freexmltoolkit.controls.v2.editor.statistics.report.ReportFormat;
import org.fxt.freexmltoolkit.controls.v2.editor.statistics.report.ReportModel;
import org.fxt.freexmltoolkit.controls.v2.editor.statistics.report.ReportRow;
import org.fxt.freexmltoolkit.controls.v2.editor.statistics.report.ReportSection;
import org.fxt.freexmltoolkit.controls.v2.editor.statistics.report.ReportTable;
import org.fxt.freexmltoolkit.controls.v2.editor.statistics.report.ReportWriters;
import org.fxt.freexmltoolkit.di.FxtTestModule;
import org.fxt.freexmltoolkit.di.ServiceRegistry;
import org.fxt.freexmltoolkit.domain.XsdDocumentationData;
import org.fxt.freexmltoolkit.domain.XsdExtendedElement;
import org.fxt.freexmltoolkit.service.DataDictionaryExcelExporter;
import org.fxt.freexmltoolkit.service.XsdDocumentationHtmlService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mockito;

/**
 * Every Excel workbook the application writes must look the same ({@link FxtExcelTheme}): slate header
 * row with white bold Calibri 10, zebra rows, no gridlines, coloured tabs, a 16 pt title on info sheets.
 * One test per exporter, all checked by the same assertions.
 */
class ExcelHouseStyleTest {

    private static final Set<String> FONTS = Set.of(FxtExcelTheme.SANS, FxtExcelTheme.MONO);

    @TempDir
    Path dir;

    @BeforeEach
    void registry() {
        new FxtTestModule().configure();
    }

    @AfterEach
    void reset() {
        ServiceRegistry.reset();
    }

    @Test
    void validationProblems() throws Exception {
        Path target = dir.resolve("problems.xlsx");
        ValidationExcelExporter.export(List.of(
                new ValidationProblem("XSD", "error", 3, "cvc-complex-type.2.4.a: Invalid content"),
                new ValidationProblem("Schematron", "warning", 7, "Amount should be positive"),
                new ValidationProblem("XSD", "error", 0, "=SUM(A1) is not a formula here")), "order.xml", target);
        try (XSSFWorkbook workbook = open(target)) {
            assertInfoSheet(workbook.getSheet("Summary"));
            XSSFSheet problems = workbook.getSheet("Problems");
            assertTableSheet(problems, 0);
            // severity as coloured bold text
            XSSFFont error = problems.getRow(1).getCell(2).getCellStyle().getFont();
            XSSFFont warning = problems.getRow(2).getCell(2).getCellStyle().getFont();
            assertTrue(error.getBold());
            assertEquals("FF" + FxtExcelTheme.Accent.ERROR.text(), error.getXSSFColor().getARGBHex());
            assertEquals("FF" + FxtExcelTheme.Accent.WARNING.text(), warning.getXSSFColor().getARGBHex());
            assertEquals("'=SUM(A1) is not a formula here", problems.getRow(3).getCell(4).getStringCellValue());
            assertNotNull(problems.getCTWorksheet().getAutoFilter());
            // document properties: what was checked and what came out
            var core = workbook.getProperties().getCoreProperties();
            assertEquals("Validation Problems — order.xml", core.getTitle());
            assertEquals("order.xml", core.getSubject());
            assertEquals("Validation Report", core.getCategory());
            assertTrue(core.getDescription().startsWith("3 problems (2 errors, 1 warnings, 0 hints)"), core.getDescription());
            assertTrue(core.getKeywords().contains("Document"), core.getKeywords());
            var custom = workbook.getProperties().getCustomProperties();
            assertEquals(2, custom.getProperty("Errors").getI4());
            assertEquals("order.xml", custom.getProperty("Source File").getLpwstr());
            assertEquals("All problems", custom.getProperty("Filter").getLpwstr());
        }
    }

    @Test
    void validationProblemsOfABatchRun() throws Exception {
        var problem = new ValidationProblem("XSD", "error", 3, "Invalid content");
        var same = new ValidationProblem("XSD", "error", 3, "Invalid content");
        Path target = dir.resolve("batch.xlsx");
        ValidationExcelExporter.exportBatch(List.of(
                new ValidationRunner.FileValidationResult(dir.resolve("a/order.xml").toFile(), List.of(problem), null),
                new ValidationRunner.FileValidationResult(dir.resolve("b/order.xml").toFile(), List.of(same,
                        new ValidationProblem("Schematron", "warning", 7, "Amount should be positive")), null),
                new ValidationRunner.FileValidationResult(dir.resolve("b/good.xml").toFile(), List.of(), null),
                new ValidationRunner.FileValidationResult(dir.resolve("b/locked.xml").toFile(), List.of(), "Access denied")),
                target);
        try (XSSFWorkbook workbook = open(target)) {
            assertInfoSheet(workbook.getSheet("Summary"));
            XSSFSheet problems = workbook.getSheet("Problems");
            assertTableSheet(problems, 0);
            assertTableSheet(workbook.getSheet("By File"), 0);
            assertEquals("File", problems.getRow(0).getCell(11).getStringCellValue());
            assertEquals(List.of("a/order.xml", "b/order.xml", "b/order.xml", "b/locked.xml"),
                    java.util.stream.IntStream.rangeClosed(1, 4)
                            .mapToObj(i -> problems.getRow(i).getCell(11).getStringCellValue()).toList(),
                    "every problem names its file, equal problems of two files too");
            assertEquals("Access denied", problems.getRow(4).getCell(4).getStringCellValue());
            assertEquals(List.of("a/order.xml invalid 1", "b/order.xml invalid 2", "b/good.xml valid 0", "b/locked.xml not read 1"),
                    java.util.stream.IntStream.rangeClosed(1, 4).mapToObj(i -> workbook.getSheet("By File").getRow(i))
                            .map(r -> r.getCell(0).getStringCellValue() + " " + r.getCell(1).getStringCellValue() + " "
                                    + (int) r.getCell(2).getNumericCellValue()).toList());
        }
    }

    @Test
    void finDatExReport() throws Exception {
        var template = org.fxt.freexmltoolkit.plugins.findatex.FinDatExSamples.template("TPT", "V8.0");
        var values = new java.util.LinkedHashMap<>(
                org.fxt.freexmltoolkit.plugins.findatex.FinDatExSamples.filled(template, "SOLVENCY_II", "DE31"));
        String header = String.join(";", values.keySet());
        String row = String.join(";", values.values());
        // the third instrument breaks rules of three kinds: a date, a code list, a mandatory field
        String bad = values.entrySet().stream().map(e -> e.getKey().startsWith("6_") ? "30.09.2026"
                : e.getKey().startsWith("15_") ? "77" : e.getKey().startsWith("17_") ? "" : e.getValue())
                .collect(java.util.stream.Collectors.joining(";"));
        var file = org.fxt.freexmltoolkit.plugins.findatex.FinDatExFile.parse(
                header + "\n" + row + "\n" + row + "\n" + bad + "\n").orElseThrow();
        var result = org.fxt.freexmltoolkit.plugins.findatex.FinDatExCheck.run(file, List.of("SOLVENCY_II"));
        assertTrue(result.findings().size() >= 3, result.findings().toString());
        Path target = dir.resolve("findatex.xlsx");
        org.fxt.freexmltoolkit.plugins.findatex.FinDatExReport.writeXlsx(result, "tpt.csv", target);
        try (XSSFWorkbook workbook = open(target)) {
            assertInfoSheet(workbook.getSheet("Summary"));
            for (String name : List.of("Scores", "Findings", "By Rule", "Field Coverage", "Source")) {
                assertTableSheet(workbook.getSheet(name), 0);
            }
            XSSFFont error = workbook.getSheet("Findings").getRow(1).getCell(1).getCellStyle().getFont();
            assertTrue(error.getBold());
            assertEquals("FF" + FxtExcelTheme.Accent.ERROR.text(), error.getXSSFColor().getARGBHex());
        }
        // the report of a folder check: the same file twice
        Path csv = dir.resolve("tpt.csv");
        Files.writeString(csv, header + "\n" + row + "\n" + row + "\n" + bad + "\n");
        Path copy = Files.copy(csv, dir.resolve("tpt2.csv"));
        Path batch = dir.resolve("findatex-batch.xlsx");
        org.fxt.freexmltoolkit.plugins.findatex.FinDatExReport.writeBatchXlsx(
                org.fxt.freexmltoolkit.plugins.findatex.FinDatExRunner.checkAll(List.of(csv, copy),
                        org.fxt.freexmltoolkit.plugins.findatex.FinDatExRunner.Options.defaults(),
                        org.fxt.freexmltoolkit.service.progress.Progress.NONE), "folder", batch);
        try (XSSFWorkbook workbook = open(batch)) {
            assertInfoSheet(workbook.getSheet("Summary"));
            assertTableSheet(workbook.getSheet("Files"), 0);
            assertTableSheet(workbook.getSheet("All Findings"), 0);
        }
    }

    @Test
    void schemaAnalysisReport() throws Exception {
        ReportTable issues = new ReportTable("issues", "Issues", List.of("Severity", "Message"), List.of(
                ReportRow.of("INFO", "one"), ReportRow.of("INFO", "two"), ReportRow.of("INFO", "three")));
        ReportSection quality = new ReportSection("quality", "Quality Checks", List.of(), List.of(issues), null);
        ReportSection overview = new ReportSection("overview", "Overview",
                List.of(KeyValue.of("XSD version", "1.1")), List.of(), null);
        Path target = dir.resolve("report.xlsx");
        ReportWriters.write(new ReportModel("Schema Analysis Report", "test.xsd", LocalDateTime.now(),
                List.of(overview, quality)), ReportFormat.XLSX, target);
        try (XSSFWorkbook workbook = open(target)) {
            XSSFSheet sheet = workbook.getSheet("Quality Checks");
            assertTitle(sheet.getRow(0).getCell(0));
            // title, subject, generated, blank, section heading, header
            assertTableSheet(sheet, 5);
            assertTitle(workbook.getSheet("Overview").getRow(0).getCell(0));
        }
    }

    @Test
    void xmlToExcel() throws Exception {
        File target = dir.resolve("data.xlsx").toFile();
        var result = SpreadsheetActionRunner.exportToExcel(
                "<root><a>1</a><b>two</b><c>three</c><d>four</d></root>", target);
        assertFalse(result.isError(), String.valueOf(result.error()));
        try (XSSFWorkbook workbook = open(target.toPath())) {
            assertTableSheet(workbook.getSheetAt(0), 0);
        }
    }

    @Test
    void dataDictionary() throws Exception {
        XsdDocumentationData data = Mockito.mock(XsdDocumentationData.class);
        when(data.getGlobalElements()).thenReturn(Collections.emptyList());
        when(data.getGlobalComplexTypes()).thenReturn(Collections.emptyList());
        when(data.getGlobalSimpleTypes()).thenReturn(Collections.emptyList());
        List<XsdExtendedElement> elements = new ArrayList<>();
        for (String name : List.of("First", "Second", "Third")) {
            XsdExtendedElement element = new XsdExtendedElement();
            element.setElementName(name);
            element.setElementType("xs:string");
            element.setLevel(1);
            element.setCurrentNode(Mockito.mock(org.w3c.dom.Node.class));
            elements.add(element);
        }
        File target = dir.resolve("dictionary.xlsx").toFile();
        new DataDictionaryExcelExporter(data, Mockito.mock(XsdDocumentationHtmlService.class))
                .exportToExcel(target, elements);
        try (XSSFWorkbook workbook = open(target.toPath())) {
            assertInfoSheet(workbook.getSheet("Schema Info"));
            assertTableSheet(workbook.getSheet("DEFAULT"), 0);
        }
    }

    @Test
    void derivativeRiskReport() throws Exception {
        String xml;
        try (InputStream in = getClass().getResourceAsStream("/plugins/kagmeldewesen/examples/derimv-example.xml")) {
            xml = new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        }
        Path target = dir.resolve("derimv.xlsx");
        try (var out = Files.newOutputStream(target)) {
            org.fxt.freexmltoolkit.plugins.kagmeldewesen.DerimvSpreadsheet.writeXlsx(
                    org.fxt.freexmltoolkit.plugins.kagmeldewesen.DerimvSpreadsheet.fromXml(xml), "derimv-example.xml", out);
        }
        try (XSSFWorkbook workbook = open(target)) {
            assertInfoSheet(workbook.getSheet("Info"));
            assertTableSheet(workbook.getSheet("Funds"), 0);
        }
    }

    // ------------------------------------------------------------------ shared assertions

    @Test
    void largeFileRecords() throws Exception {
        Path xml = Files.writeString(dir.resolve("records.xml"),
                "<r><row id=\"1\"><name>A</name></row><row id=\"2\"><name>B</name></row><row id=\"3\"/></r>");
        var structure = new org.fxt.freexmltoolkit.service.largefile.LargeXmlStructure(
                org.fxt.freexmltoolkit.service.largefile.LargeFileIndex.build(xml, null, null));
        Path target = dir.resolve("records.xlsx");
        org.fxt.freexmltoolkit.service.largefile.LargeRecordExport.export(structure, structure.root(),
                org.fxt.freexmltoolkit.service.largefile.LargeRecordExport.Format.XLSX, target, null, null);
        try (XSSFWorkbook workbook = open(target)) {
            assertInfoSheet(workbook.getSheet("Summary"));
            assertTableSheet(workbook.getSheet("Records"), 0);
        }
    }

    private static XSSFWorkbook open(Path file) throws Exception {
        try (InputStream in = Files.newInputStream(file)) {
            return new XSSFWorkbook(in);
        }
    }

    /** A sheet with a table whose header is in {@code headerRow} and at least two data rows below. */
    private static void assertTableSheet(XSSFSheet sheet, int headerRow) {
        assertNotNull(sheet);
        assertFalse(sheet.isDisplayGridlines(), sheet.getSheetName() + ": gridlines");
        assertEquals("FF" + FxtExcelTheme.ACCENT_RULE, sheet.getTabColor().getARGBHex(), sheet.getSheetName() + ": tab");

        XSSFCellStyle header = sheet.getRow(headerRow).getCell(0).getCellStyle();
        assertEquals("FF" + FxtExcelTheme.HEADER_FILL, header.getFillForegroundXSSFColor().getARGBHex(),
                sheet.getSheetName() + ": header fill");
        XSSFFont headerFont = header.getFont();
        assertTrue(headerFont.getBold());
        assertEquals("FFFFFFFF", headerFont.getXSSFColor().getARGBHex());
        assertEquals(FxtExcelTheme.SANS, headerFont.getFontName());
        assertEquals(10, headerFont.getFontHeightInPoints());

        XSSFCellStyle first = sheet.getRow(headerRow + 1).getCell(1).getCellStyle();
        XSSFCellStyle second = sheet.getRow(headerRow + 2).getCell(1).getCellStyle();
        assertTrue(FONTS.contains(first.getFont().getFontName()), sheet.getSheetName() + ": body font");
        assertEquals(10, first.getFont().getFontHeightInPoints());
        assertNull(first.getFillForegroundXSSFColor(), sheet.getSheetName() + ": first row plain");
        assertEquals("FF" + FxtExcelTheme.ZEBRA_FILL, second.getFillForegroundXSSFColor().getARGBHex(),
                sheet.getSheetName() + ": second row striped");
        assertEquals("FF" + FxtExcelTheme.RULE, first.getBottomBorderXSSFColor().getARGBHex());
    }

    private static void assertInfoSheet(XSSFSheet sheet) {
        assertNotNull(sheet);
        assertFalse(sheet.isDisplayGridlines());
        assertEquals("FF" + FxtExcelTheme.HEADER_FILL, sheet.getTabColor().getARGBHex());
        assertTitle(sheet.getRow(0).getCell(0));
        // first section heading two rows below the title
        XSSFFont section = sheet.getRow(2).getCell(0).getCellStyle().getFont();
        assertEquals("FF" + FxtExcelTheme.ACCENT, section.getXSSFColor().getARGBHex());
        assertEquals(FxtExcelTheme.INFO_LABEL_WIDTH, sheet.getColumnWidth(0));
    }

    private static void assertTitle(XSSFCell cell) {
        XSSFFont font = cell.getCellStyle().getFont();
        assertEquals(16, font.getFontHeightInPoints());
        assertTrue(font.getBold());
        assertEquals("FF" + FxtExcelTheme.STRONG, font.getXSSFColor().getARGBHex());
        assertEquals(FxtExcelTheme.SANS, font.getFontName());
    }
}
