package org.fxt.freexmltoolkit.plugins.findatex;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.apache.poi.xssf.usermodel.XSSFSheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.fxt.freexmltoolkit.plugins.findatex.FinDatExFinding.Kind;
import org.fxt.freexmltoolkit.plugins.findatex.FinDatExFinding.Severity;
import org.fxt.freexmltoolkit.service.excel.FxtExcelTheme;
import org.fxt.freexmltoolkit.service.finance.OnlineFakes;
import org.fxt.freexmltoolkit.service.finance.gleif.Gleif;
import org.fxt.freexmltoolkit.service.finance.isin.Isin;
import org.fxt.freexmltoolkit.service.progress.Progress;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Workbooks read directly, the quality score, the reports and the online rules of the FinDatEx check. */
@DisplayName("FinDatEx: Excel input, score, reports, online rules")
class FinDatExReportingTest {

    private static final FinDatExTemplates.Template TPT = FinDatExSamples.template("TPT", "V8.0");

    @AfterEach
    void reset() {
        OnlineFakes.reset();
    }

    private static String code(String num) {
        return TPT.byNum(num).orElseThrow().code;
    }

    /** @return a valid Solvency II share (CIC DE31) of a portfolio, half of its value */
    private static Map<String, String> share(String portfolio, String isin) {
        Map<String, String> values = new LinkedHashMap<>(FinDatExSamples.filled(TPT, "SOLVENCY_II", "DE31"));
        values.put(code("1"), portfolio);
        values.put(code("14"), isin);
        values.put(code("26"), "0.5");
        return values;
    }

    /** @return the share with no LEI but the issuer's (the group and fund issuer codes emptied) */
    private static Map<String, String> issuerOnly(Map<String, String> values) {
        for (String num : List.of("50", "81", "84", "115", "119", "140")) {
            values.computeIfPresent(code(num), (k, v) -> "");
        }
        return values;
    }

    private static String csv(List<Map<String, String>> rows) {
        StringBuilder csv = new StringBuilder(String.join(";", rows.getFirst().keySet())).append('\n');
        for (Map<String, String> row : rows) {
            csv.append(rows.getFirst().keySet().stream().map(k -> row.getOrDefault(k, "")).collect(Collectors.joining(";")))
                    .append('\n');
        }
        return csv.toString();
    }

    private static FinDatExCheck.Result check(String csv) {
        return FinDatExCheck.run(FinDatExFile.parse(csv).orElseThrow(), List.of("SOLVENCY_II"));
    }

    /** Two portfolios of two shares each; the second portfolio has a wrong date, an unknown country and no CIC. */
    private static String twoPortfolios() {
        List<Map<String, String>> rows = new ArrayList<>();
        rows.add(share("DE0001102580", "US0378331005"));
        rows.add(share("DE0001102580", "IE00B4L5Y983"));
        Map<String, String> bad = share("FR0000120271", "US0378331005");
        bad.put(code("6"), "30.09.2026");
        bad.put(code("52"), "XX");
        rows.add(bad);
        Map<String, String> incomplete = share("FR0000120271", "IE00B4L5Y983");
        incomplete.put(code("17"), "");
        rows.add(incomplete);
        return csv(rows);
    }

    // ------------------------------------------------------------------ workbook

    @Test
    @DisplayName("a workbook is read directly: the template's sheet, the header below a title, typed cells")
    void workbook(@TempDir Path dir) throws Exception {
        Path xlsx = dir.resolve("tpt.xlsx");
        Map<String, String> values = share("DE0001102580", "US0378331005");
        try (XSSFWorkbook workbook = new XSSFWorkbook(); OutputStream out = Files.newOutputStream(xlsx)) {
            workbook.createSheet("Notes").createRow(0).createCell(0).setCellValue("Delivered by the asset manager");
            var sheet = workbook.createSheet("TPT");
            sheet.createRow(0).createCell(0).setCellValue("Tripartite template");
            var header = sheet.createRow(2);
            var row = sheet.createRow(3);
            var dateStyle = workbook.createCellStyle();
            dateStyle.setDataFormat(workbook.getCreationHelper().createDataFormat().getFormat("dd.mm.yyyy"));
            int c = 0;
            for (Map.Entry<String, String> e : values.entrySet()) {
                header.createCell(c).setCellValue(e.getKey());
                var cell = row.createCell(c++);
                if (e.getKey().equals(code("6"))) {
                    cell.setCellValue(LocalDate.of(2026, 9, 30));
                    cell.setCellStyle(dateStyle);
                } else if (e.getKey().equals(code("26"))) {
                    cell.setCellFormula("0.25*4");
                    cell.setCellValue(1.0);
                } else if (e.getKey().equals(code("5"))) {
                    cell.setCellValue(1.0);
                } else {
                    cell.setCellValue(e.getValue());
                }
            }
            workbook.write(out);
        }
        assertTrue(FinDatExWorkbook.isWorkbook(xlsx));
        FinDatExFile file = FinDatExFile.read(xlsx, null).orElseThrow();
        assertEquals("TPT V8.0", FinDatExTemplates.forVersion(FinDatExTemplates.versions("TPT"),
                file.value(file.records().getFirst(), "1000")).title());
        assertEquals(1, file.records().size());
        FinDatExFile.Record record = file.records().getFirst();
        assertEquals("2026-09-30", file.value(record, "6"), "a date cell is an ISO date");
        assertEquals("1", file.value(record, "26"), "a formula gives its value, whole numbers without .0");
        assertEquals("1", file.value(record, "5"), "a number cell, without .0");
        assertEquals(4, file.cell(record, code("6")).line(), "the line is the row in the sheet");
        assertEquals(3, file.headerLine());
        assertEquals(List.of(), FinDatExCheck.run(file, List.of("SOLVENCY_II")).findings());

        String csv = FinDatExWorkbook.toCsv(xlsx);
        assertTrue(csv.startsWith("Tripartite template\n\n" + code("1000")) || csv.startsWith("Tripartite template\n\n"),
                "rows keep their place: " + csv.substring(0, 60));
        FinDatExFile fromCsv = FinDatExFile.parse(csv).orElseThrow();
        assertEquals(4, fromCsv.cell(fromCsv.records().getFirst(), code("6")).line(), "same line as in Excel");
        assertEquals(List.of(), FinDatExCheck.run(fromCsv, List.of("SOLVENCY_II")).findings());

        Path other = dir.resolve("other.xlsx");
        try (XSSFWorkbook workbook = new XSSFWorkbook(); OutputStream out = Files.newOutputStream(other)) {
            workbook.createSheet("Sheet1").createRow(0).createCell(0).setCellValue("nothing of interest");
            workbook.write(out);
        }
        assertTrue(FinDatExFile.read(other, null).isEmpty(), "no template in the workbook");
    }

    @Test
    @DisplayName("text files are read as UTF-8, UTF-16 or Windows-1252")
    void encodings(@TempDir Path dir) throws Exception {
        Map<String, String> values = share("DE0001102580", "US0378331005");
        values.put(code("17"), "Müller Aktie");
        String csv = FinDatExSamples.csv(values);
        Path utf16 = dir.resolve("utf16.csv");
        byte[] body = csv.getBytes(StandardCharsets.UTF_16LE);
        byte[] withBom = new byte[body.length + 2];
        withBom[0] = (byte) 0xFF;
        withBom[1] = (byte) 0xFE;
        System.arraycopy(body, 0, withBom, 2, body.length);
        Files.write(utf16, withBom);
        Path latin = dir.resolve("latin.csv");
        Files.write(latin, csv.getBytes("windows-1252"));
        Path utf8 = dir.resolve("utf8.csv");
        Files.writeString(utf8, "﻿" + csv);
        for (Path path : List.of(utf16, latin, utf8)) {
            FinDatExFile file = FinDatExFile.read(path, null).orElseThrow();
            assertEquals("Müller Aktie", file.value(file.records().getFirst(), "17"), path.getFileName().toString());
            assertTrue(file.hasColumn(TPT.fields.getFirst()) || file.codes().size() == values.size());
        }
    }

    // ------------------------------------------------------------------ score

    @Test
    @DisplayName("a file without findings scores 100 %, every kind of finding lowers its own part")
    void score() {
        FinDatExScore clean = FinDatExScore.of(check(FinDatExSamples.csv(share("DE0001102580", "US0378331005")
                .entrySet().stream().collect(LinkedHashMap::new, (m, e) -> m.put(e.getKey(),
                        e.getKey().equals(code("26")) ? "1" : e.getValue()), Map::putAll))));
        assertEquals(1.0, clean.overall());
        assertEquals(100, FinDatExScore.percent(clean.overall()));
        assertEquals(List.of(), clean.funds(), "one portfolio: no table per portfolio");
        assertEquals(1.0, clean.profiles().get("SOLVENCY_II").completeness());

        FinDatExCheck.Result result = check(twoPortfolios());
        assertEquals(List.of("FORMAT/52@3", "FORMAT/6@3", "PRESENCE/17/SOLVENCY_II@4"),
                FinDatExSamples.rules(result).stream().sorted().toList());
        FinDatExScore score = FinDatExScore.of(result);
        assertTrue(score.mandatory() < 1.0 && score.mandatory() > 0.9, "one of many mandatory fields: " + score.mandatory());
        assertTrue(score.format() < 1.0, "two values in a wrong form");
        assertEquals(1.0, score.codeList());
        assertEquals(1.0, score.crossField());
        assertTrue(score.overall() < 1.0 && score.overall() > 0.9);
        assertEquals(99, FinDatExScore.percent(score.overall()), "errors never round to 100");
        assertEquals(FinDatExScore.WEIGHT_MANDATORY * score.mandatory() + FinDatExScore.WEIGHT_FORMAT * score.format()
                + FinDatExScore.WEIGHT_CODE_LIST + FinDatExScore.WEIGHT_CROSS_FIELD
                + FinDatExScore.WEIGHT_PROFILE * score.profile(), score.overall(), 1e-9);

        assertEquals(2, score.funds().size());
        FinDatExScore.FundScore first = score.funds().get(0);
        FinDatExScore.FundScore second = score.funds().get(1);
        assertEquals("DE0001102580", first.id());
        assertEquals(1.0, first.overall());
        assertEquals(0, first.errors());
        assertEquals(3, second.first());
        assertEquals(2, second.instruments());
        assertEquals(3, second.errors());
        assertTrue(second.overall() < 1.0);
    }

    @Test
    @DisplayName("a missing column counts for every instrument it applies to, in the file and in each portfolio")
    void scoreOfMissingColumn() {
        List<Map<String, String>> rows = new ArrayList<>();
        for (String portfolio : List.of("DE0001102580", "FR0000120271")) {
            for (String isin : List.of("US0378331005", "IE00B4L5Y983")) {
                Map<String, String> values = share(portfolio, isin);
                values.remove(code("17"));
                rows.add(values);
            }
        }
        FinDatExCheck.Result result = check(csv(rows));
        assertEquals(1, result.findings().size(), result.findings().toString());
        assertEquals(4, result.findings().getFirst().occurrences());
        FinDatExScore score = FinDatExScore.of(result);
        long mandatory = TPT.fields.stream().filter(f -> "M".equals(f.flagFor("SOLVENCY_II")) && f.appliesTo('3', '1')).count();
        assertEquals(1.0 - 1.0 / mandatory, score.mandatory(), 0.02, "one field of every instrument");
        assertEquals(score.mandatory(), score.funds().getFirst().mandatory(), 1e-9, "the same share in each portfolio");
    }

    @Test
    @DisplayName("percent: only a perfect score says 100, only zero says 0")
    void percent() {
        assertEquals(100, FinDatExScore.percent(1.0));
        assertEquals(99, FinDatExScore.percent(0.9999));
        assertEquals(1, FinDatExScore.percent(0.0001));
        assertEquals(0, FinDatExScore.percent(0.0));
        assertEquals(87, FinDatExScore.percent(0.874));
        assertEquals(0, FinDatExScore.percent(Double.NaN));
    }

    // ------------------------------------------------------------------ reports

    @Test
    @DisplayName("the Excel report: summary, scores, portfolios, findings, coverage and the marked source data")
    void excelReport(@TempDir Path dir) throws Exception {
        FinDatExCheck.Result result = check(twoPortfolios());
        Path target = dir.resolve("report.xlsx");
        FinDatExReport.writeXlsx(result, "tpt.csv", target);
        try (InputStream in = Files.newInputStream(target); XSSFWorkbook workbook = new XSSFWorkbook(in)) {
            List<String> sheets = new ArrayList<>();
            workbook.forEach(s -> sheets.add(s.getSheetName()));
            assertEquals(List.of("Summary", "Scores", "Per Portfolio", "Findings", "By Rule", "Field Coverage", "Source"), sheets);

            XSSFSheet summary = workbook.getSheet("Summary");
            assertEquals("FinDatEx Check — tpt.csv", summary.getRow(0).getCell(0).getStringCellValue());
            Map<String, String> facts = new LinkedHashMap<>();
            summary.forEach(r -> {
                if (r.getCell(1) != null) {
                    facts.put(r.getCell(0).getStringCellValue(), r.getCell(1).getStringCellValue());
                }
            });
            assertEquals("TPT V8.0", facts.get("Template"));
            assertEquals("Solvency II", facts.get("Profiles"));
            assertEquals("4", facts.get("Instruments"));
            assertEquals("99 %", facts.get("Quality Score"));
            assertEquals("3", facts.get("Errors"));
            assertEquals("2", facts.get("Format"));
            assertEquals("1", facts.get("Mandatory field"));

            XSSFSheet scores = workbook.getSheet("Scores");
            assertEquals("Overall", scores.getRow(1).getCell(0).getStringCellValue());
            assertEquals(99.0, scores.getRow(1).getCell(1).getNumericCellValue());
            assertEquals("Solvency II — mandatory", scores.getRow(7).getCell(0).getStringCellValue());

            XSSFSheet funds = workbook.getSheet("Per Portfolio");
            assertEquals("FR0000120271", funds.getRow(2).getCell(0).getStringCellValue());
            assertEquals(3.0, funds.getRow(2).getCell(8).getNumericCellValue());

            XSSFSheet findings = workbook.getSheet("Findings");
            assertEquals(3, findings.getLastRowNum());
            List<String> rules = new ArrayList<>();
            findings.forEach(r -> rules.add(r.getCell(2).getStringCellValue()));
            assertEquals(List.of("Rule", "FORMAT/6", "FORMAT/52", "PRESENCE/17"), rules);
            assertEquals("Error", findings.getRow(1).getCell(1).getStringCellValue());
            assertEquals("30.09.2026", findings.getRow(1).getCell(11).getStringCellValue());
            assertEquals("FR0000120271", findings.getRow(1).getCell(10).getStringCellValue());
            assertEquals("Solvency II", findings.getRow(3).getCell(4).getStringCellValue());

            XSSFSheet coverage = workbook.getSheet("Field Coverage");
            assertEquals(TPT.fields.size(), coverage.getLastRowNum());
            int name = -1;
            for (int r = 1; r <= coverage.getLastRowNum(); r++) {
                if (code("17").equals(coverage.getRow(r).getCell(1).getStringCellValue())) {
                    name = r;
                }
            }
            assertEquals("Solvency II", coverage.getRow(0).getCell(3).getStringCellValue());
            assertEquals("M", coverage.getRow(name).getCell(3).getStringCellValue());
            assertEquals("yes", coverage.getRow(name).getCell(4).getStringCellValue());
            assertEquals(3.0, coverage.getRow(name).getCell(5).getNumericCellValue(), "filled");
            assertEquals(1.0, coverage.getRow(name).getCell(6).getNumericCellValue(), "empty");

            XSSFSheet source = workbook.getSheet("Source");
            assertEquals(4, source.getLastRowNum());
            int dateColumn = -1;
            for (int c = 0; c < source.getRow(0).getLastCellNum(); c++) {
                if (code("6").equals(source.getRow(0).getCell(c).getStringCellValue())) {
                    dateColumn = c;
                }
            }
            var marked = source.getRow(3).getCell(dateColumn);
            assertEquals("30.09.2026", marked.getStringCellValue());
            assertEquals("FF" + FxtExcelTheme.Accent.ERROR.fill(), marked.getCellStyle().getFillForegroundXSSFColor().getARGBHex());
            assertNotNull(marked.getCellComment(), "the finding is a comment on its cell");
            assertTrue(marked.getCellComment().getString().getString().startsWith("Error FORMAT/6 (" + code("6") + "): "),
                    marked.getCellComment().getString().getString());
            assertNull(source.getRow(1).getCell(dateColumn).getCellComment());
            assertNull(source.getRow(1).getCell(dateColumn).getCellStyle().getFillForegroundXSSFColor(), "clean cells stay plain");
        }
    }

    @Test
    @DisplayName("the HTML report shows the score, the portfolios and the findings by rule")
    void htmlReport() {
        String html = FinDatExReport.html(check(twoPortfolios()), "tpt <1>.csv");
        assertTrue(html.contains("<h1>FinDatEx TPT V8.0</h1>"));
        assertTrue(html.contains("tpt &lt;1&gt;.csv · 4 instruments"), "names are escaped");
        assertTrue(html.contains("<b>99 %</b><span>quality score</span>"));
        assertTrue(html.contains("<b>3</b><span>errors</span>"));
        assertTrue(html.contains("<h2>Portfolios</h2>"));
        assertTrue(html.contains("PRESENCE/17<br><span class=\"count\">1 finding</span>"));
        assertTrue(html.contains("<td>30.09.2026</td>"));
        assertFalse(html.contains("… and"), "few findings: all listed");

        String clean = FinDatExReport.html(check(FinDatExSamples.csv(FinDatExSamples.filled(TPT, "SOLVENCY_II", "DE31"))), "ok.csv");
        assertTrue(clean.contains("<b>100 %</b>"));
        assertFalse(clean.contains("Findings by rule"));
        assertFalse(clean.contains("<h2>Portfolios</h2>"));
    }

    // ------------------------------------------------------------------ online

    @Test
    @DisplayName("online rules: the registers' answers are held against the fields next to the identifier")
    void online() {
        OnlineFakes.install();
        Map<String, String> known = issuerOnly(share("DE0001102580", "US0378331005"));
        known.put(code("21"), "EUR"); // FIRDS: USD
        known.put(code("47"), "506700GE1G29325QX363");
        known.put(code("48"), "1");
        known.put(code("46"), "Global Legal Entity Identifier Foundation Ltd."); // the legal form does not matter
        known.put(code("52"), "DE"); // GLEIF: CH
        Map<String, String> unknown = issuerOnly(share("DE0001102580", "IE00B4L5Y983"));
        unknown.put(code("21"), "usd");
        unknown.put(code("47"), FinDatExSamples.LEI); // not in the saved answers
        unknown.put(code("48"), "1");
        unknown.put(code("46"), "Somebody else");
        Map<String, String> other = issuerOnly(share("DE0001102580", "XS1234567890"));
        other.put(code("15"), "99"); // not an ISIN: never sent
        other.put(code("47"), "506700GE1G29325QX363");
        other.put(code("48"), "1");
        other.put(code("46"), "Another Name AG");
        other.put(code("52"), "CH");
        FinDatExFile file = FinDatExFile.parse(csv(List.of(known, unknown, other))).orElseThrow();

        FinDatExOnline.Outcome outcome = FinDatExOnline.check(file, Gleif.cache(), Isin.cache(), Progress.NONE);
        assertEquals(2, outcome.leis());
        assertEquals(2, outcome.isins());
        assertEquals(List.of(), outcome.failures());
        assertEquals(0, outcome.unchecked());
        assertEquals(List.of("LEI-LIVE-COUNTRY/47@1 WARNING DE", "ISIN-LIVE-CCY/14@1 WARNING EUR",
                        "LEI-LIVE/47@2 ERROR " + FinDatExSamples.LEI, "LEI-LIVE-NAME/47@3 WARNING Another Name AG"),
                outcome.findings().stream().map(f -> f.rule() + "@" + f.record() + " " + f.severity() + " " + f.value()).toList());
        FinDatExFinding country = outcome.findings().getFirst();
        assertEquals(Kind.ONLINE, country.kind());
        assertEquals(code("52"), country.field().code, "the finding sits on the field that differs");
        assertEquals("GLEIF gives the country CH for LEI 506700GE1G29325QX363", country.message());
        assertTrue(OnlineFakes.REQUESTS.stream().noneMatch(r -> r.contains("XS1234567890")), "only ISINs are asked");

        known.put(code("52"), "XA"); // supranational: no country to compare with GLEIF's legal address
        FinDatExFile supranational = FinDatExFile.parse(csv(List.of(known, unknown, other))).orElseThrow();
        assertTrue(FinDatExOnline.check(supranational, Gleif.cache(), Isin.cache(), Progress.NONE).findings().stream()
                .noneMatch(f -> f.rule().equals("LEI-LIVE-COUNTRY/47") && f.record() == 1));

        FinDatExCheck.Result result = FinDatExCheck.withOnline(FinDatExCheck.run(file, List.of("SOLVENCY_II")), outcome.findings());
        FinDatExFinding placed = result.findings().stream().filter(f -> f.rule().equals("LEI-LIVE/47")).findFirst().orElseThrow();
        assertEquals("IE00B4L5Y983", placed.instrument());
        assertEquals("DE0001102580", placed.fund());
        assertEquals(Severity.ERROR, placed.severity());
        // the registers' answers do not move the score: it must not depend on a service being reachable
        assertEquals(FinDatExScore.of(FinDatExCheck.run(file, List.of("SOLVENCY_II"))).overall(), FinDatExScore.of(result).overall());

        // without caches nothing is asked
        int requests = OnlineFakes.REQUESTS.size();
        FinDatExOnline.Outcome none = FinDatExOnline.check(file, null, null, Progress.NONE);
        assertEquals(List.of(), none.findings());
        assertEquals(requests, OnlineFakes.REQUESTS.size());
    }

    @Test
    @DisplayName("names are compared without case, accents, punctuation and legal form")
    void names() {
        assertTrue(FinDatExOnline.sameName("Société Générale S.A.", "SOCIETE GENERALE"));
        assertTrue(FinDatExOnline.sameName("Apple Inc.", "APPLE INC"));
        assertFalse(FinDatExOnline.sameName("Apple Inc.", "Apple Bank"));
    }
}
