package org.fxt.freexmltoolkit.cli;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import org.apache.poi.xssf.usermodel.XSSFSheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.fxt.freexmltoolkit.plugins.findatex.FinDatExRunner;
import org.fxt.freexmltoolkit.plugins.findatex.FinDatExSamples;
import org.fxt.freexmltoolkit.service.finance.OnlineFakes;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/** {@code fxt-cli findatex} on the synthetic sample files of the findatex-validator project. */
class FinDatExCommandTest {

    private static final Path SAMPLES = Path.of("src/test/resources/findatex");

    @TempDir
    Path dir;
    private String out;
    private String err;

    @AfterEach
    void real() {
        OnlineFakes.reset();
    }

    private int run(String... args) {
        StringWriter o = new StringWriter();
        StringWriter e = new StringWriter();
        int code = FxtCli.newCommandLine(new PrintWriter(o, true), new PrintWriter(e, true)).execute(args);
        out = o.toString();
        err = e.toString();
        return code;
    }

    private static String sample(String name) {
        return SAMPLES.resolve(name).toString();
    }

    @Test
    void checksOneFileAndPrintsScoreAndFindings() {
        assertEquals(ExitCodes.OK, run("findatex", sample("emt/01_clean.xlsx")), out + err);
        assertTrue(out.contains("01_clean.xlsx: EMT V4.3, 1 instruments, profiles EMT_BASE - score 100 %, 0 errors, 0 warnings"), out);

        assertEquals(ExitCodes.FAILED, run("findatex", sample("tpt/03_bad_formats.xlsx")), out + err);
        assertTrue(out.contains("03_bad_formats.xlsx: TPT V7.0, 3 instruments, profiles SOLVENCY_II - score "), out);
        assertTrue(out.lines().anyMatch(l -> l.startsWith("  error    FORMAT/") && l.contains("Row ")), out);
        assertFalse(out.contains("checked,"), "no summary line for one file");

        assertEquals(ExitCodes.FAILED, run("findatex", sample("tpt/00_showcase.xlsx"), "--max-findings", "3"));
        assertEquals(5, out.lines().count(), out);
        assertTrue(out.lines().toList().getLast().startsWith("  … and "), out);

        assertEquals(ExitCodes.FAILED, run("findatex", sample("tpt/02_missing_mandatory.csv"), "--profile", "sst,nw_675"));
        assertTrue(out.contains("profiles NW_675, SST"), out);
    }

    @Test
    void aFolderIsCheckedFileByFileWithOneReport() throws Exception {
        Path folder = Files.createDirectory(dir.resolve("deliveries"));
        try (Stream<Path> files = Files.list(SAMPLES.resolve("emt"))) {
            for (Path file : files.toList()) {
                Files.copy(file, folder.resolve(file.getFileName()));
            }
        }
        Files.writeString(folder.resolve("notes.txt"), "name;value\na;1\n", StandardCharsets.UTF_8);
        Files.writeString(folder.resolve("broken.xlsx"), "this is no workbook", StandardCharsets.UTF_8);
        Files.writeString(folder.resolve("readme.md"), "not looked at", StandardCharsets.UTF_8);
        Files.writeString(folder.resolve("~$01_clean.xlsx"), "lock file", StandardCharsets.UTF_8);
        Path sub = Files.createDirectory(folder.resolve("old"));
        Files.copy(SAMPLES.resolve("ept/01_clean.xlsx"), sub.resolve("ept.xlsx"));
        assertEquals(6, FinDatExRunner.collect(List.of(folder), false).size());
        assertEquals(7, FinDatExRunner.collect(List.of(folder), true).size());

        Path report = dir.resolve("out/report.xlsx");
        assertEquals(ExitCodes.NOT_RUN, run("findatex", folder.toString(), "--report", report.toString()),
                "an unreadable file: " + out + err);
        assertTrue(out.contains("notes.txt: skipped - "), out);
        assertTrue(out.contains("broken.xlsx: not readable - "), out);
        assertTrue(out.contains("4 checked, 2 not checked, "), out);
        assertTrue(out.contains("Report: " + report), out);
        try (InputStream in = Files.newInputStream(report); XSSFWorkbook workbook = new XSSFWorkbook(in)) {
            List<String> sheets = new ArrayList<>();
            workbook.forEach(s -> sheets.add(s.getSheetName()));
            assertEquals(List.of("Summary", "Files", "All Findings", "Not Checked"), sheets);
            XSSFSheet files = workbook.getSheet("Files");
            assertEquals(4, files.getLastRowNum());
            assertEquals("00_showcase.xlsx", files.getRow(1).getCell(0).getStringCellValue());
            assertEquals("EMT V4.3", files.getRow(1).getCell(1).getStringCellValue());
            assertEquals(100.0, files.getRow(2).getCell(4).getNumericCellValue(), "01_clean");
            XSSFSheet findings = workbook.getSheet("All Findings");
            assertEquals("File", findings.getRow(0).getCell(1).getStringCellValue());
            assertEquals("Rule", findings.getRow(0).getCell(3).getStringCellValue());
            assertTrue(findings.getLastRowNum() > 3);
            assertEquals(findings.getLastRowNum(), (int) findings.getRow(findings.getLastRowNum()).getCell(0).getNumericCellValue(),
                    "findings are numbered across the files");
            XSSFSheet not = workbook.getSheet("Not Checked");
            assertEquals("broken.xlsx", not.getRow(1).getCell(0).getStringCellValue());
            assertEquals("Not readable", not.getRow(1).getCell(1).getStringCellValue());
            assertEquals("No template file", not.getRow(2).getCell(1).getStringCellValue());
        }

        // without the unreadable file a skipped one is no fault; the showcase has errors
        Files.delete(folder.resolve("broken.xlsx"));
        assertEquals(ExitCodes.FAILED, run("findatex", folder.toString(), "-r", "--max-findings", "1"), out + err);
        assertTrue(out.contains("5 checked, 1 not checked, "), out);
        // a file named on the command line must be a template file
        assertEquals(ExitCodes.NOT_RUN, run("findatex", folder.resolve("notes.txt").toString()));
    }

    @Test
    void jsonNamesTemplateScoreAndFindings() {
        assertEquals(ExitCodes.FAILED, run("findatex", sample("tpt/13_multi_fund_with_errors.xlsx"), "-f", "json"), err);
        JsonObject file = JsonParser.parseString(out).getAsJsonObject().getAsJsonArray("files").get(0).getAsJsonObject();
        assertEquals("checked", file.get("status").getAsString());
        assertEquals("TPT", file.get("template").getAsString());
        assertEquals("V7.0", file.get("version").getAsString());
        assertEquals("SOLVENCY_II", file.getAsJsonArray("profiles").get(0).getAsString());
        assertEquals(9, file.get("instruments").getAsInt());
        assertTrue(file.get("score").getAsInt() < 100);
        assertNotNull(file.getAsJsonObject("scoreParts").get("crossField"));
        JsonObject finding = file.getAsJsonArray("findings").get(0).getAsJsonObject();
        assertNotNull(finding.get("rule"));
        assertNotNull(finding.get("message"));
        assertEquals(file.get("errors").getAsInt() + file.get("warnings").getAsInt() + file.get("hints").getAsInt(),
                file.getAsJsonArray("findings").size());
    }

    @Test
    void reportsOfOneFile() throws Exception {
        Path xlsx = dir.resolve("one.xlsx");
        assertEquals(ExitCodes.FAILED, run("findatex", sample("tpt/13_multi_fund_with_errors.xlsx"), "--report", xlsx.toString()));
        try (InputStream in = Files.newInputStream(xlsx); XSSFWorkbook workbook = new XSSFWorkbook(in)) {
            assertNotNull(workbook.getSheet("Per Portfolio"), "several portfolios");
            assertNotNull(workbook.getSheet("Source"));
        }
        Path html = dir.resolve("one.html");
        assertEquals(ExitCodes.OK, run("findatex", sample("ept/01_clean.xlsx"), "--report", html.toString()), out + err);
        assertTrue(Files.readString(html).contains("<h1>FinDatEx EPT V"));
        assertEquals(ExitCodes.USAGE, run("findatex", sample("emt"), "--report", html.toString()), "HTML is of one file");
        assertEquals(ExitCodes.USAGE, run("findatex", sample("emt/01_clean.xlsx"), "--report", dir.resolve("x.pdf").toString()));
    }

    @Test
    void aGivenTemplateReadsColumnsNamedByNumber() throws Exception {
        var template = FinDatExSamples.template("TPT", "V8.0");
        var values = FinDatExSamples.filled(template, "SOLVENCY_II", "DE31");
        StringBuilder header = new StringBuilder();
        StringBuilder row = new StringBuilder();
        values.forEach((code, value) -> {
            // the version field goes: nothing in the file says which template it is
            if (!code.equals(template.versionField())) {
                header.append(header.isEmpty() ? "" : ";").append(template.field(code).orElseThrow().num);
                row.append(row.isEmpty() ? "" : ";").append(value);
            }
        });
        Path csv = dir.resolve("numbers.csv");
        Files.writeString(csv, header + "\n" + row + "\n", StandardCharsets.UTF_8);
        assertEquals(ExitCodes.NOT_RUN, run("findatex", csv.toString()), "not recognised: " + out);
        run("findatex", csv.toString(), "--template", "tpt", "--template-version", "V8.0");
        assertTrue(out.contains("numbers.csv: TPT V8.0, 1 instruments, profiles SOLVENCY_II"), out + err);
    }

    @Test
    void onlineLookupsAddTheirFindings() {
        OnlineFakes.install();
        assertEquals(ExitCodes.FAILED, run("findatex", sample("tpt/11_unknown_isin_lei.xlsx"), "--online", "--max-findings", "0"), err);
        assertTrue(out.contains("LEI-LIVE/"), out);
        run("findatex", sample("tpt/11_unknown_isin_lei.xlsx"), "--max-findings", "0");
        assertFalse(out.contains("-LIVE"), "only on request");
    }

    @Test
    void usageErrors() {
        assertEquals(ExitCodes.USAGE, run("findatex"));
        assertEquals(ExitCodes.USAGE, run("findatex", dir.resolve("missing.csv").toString()));
        assertTrue(err.contains("Not found"), err);
        assertEquals(ExitCodes.USAGE, run("findatex", sample("emt/01_clean.xlsx"), "--profile", "BASEL"));
        assertEquals(ExitCodes.USAGE, run("findatex", sample("emt/01_clean.xlsx"), "--template-version", "V4.3"));
        assertEquals(ExitCodes.USAGE, run("findatex", sample("emt/01_clean.xlsx"), "--template", "XYZ"));
        assertTrue(err.contains("known: "), err);
        assertEquals(ExitCodes.USAGE, run("findatex", sample("emt/01_clean.xlsx"), "-f", "xml"));
        assertEquals(ExitCodes.OK, run("findatex", "--help"));
        assertTrue(out.contains("--profile") && out.contains("Examples:"), out);
    }
}
