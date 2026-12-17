package org.fxt.freexmltoolkit.plugins.findatex;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.fxt.freexmltoolkit.plugin.DocumentValidator.Problem;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

@DisplayName("FinDatEx plugin")
class FinDatExPluginTest {

    /** Checks against the template's default profiles, whatever the settings hold. */
    private final FinDatExValidator validator = new FinDatExValidator(template -> null);

    private static Map<String, String> emt() {
        return FinDatExSamples.filled(FinDatExSamples.template("EMT", "V4.3"), "EMT_BASE", null);
    }

    private static Map<String, String> tpt(String version, String cic) {
        return FinDatExSamples.filled(FinDatExSamples.template("TPT", version), "SOLVENCY_II", cic);
    }

    private static String csv(Map<String, String> values) {
        return FinDatExSamples.csv(values);
    }

    private List<String> messages(String text) {
        return validator.validate(text, null).stream().map(Problem::message).toList();
    }

    @Test
    @DisplayName("TPT: V7 and V8 told apart by the version value; CIC, country, LEI and per-category mandatory fields")
    void tpt() {
        Map<String, String> v8 = tpt("V8.0", "DE31");
        assertEquals(List.of(), messages(csv(v8)));
        assertEquals("V8.0", FinDatExFile.parse(csv(v8)).orElseThrow().template().version);
        Map<String, String> v7 = tpt("V7.0", "DE31");
        assertEquals(List.of(), messages(csv(v7)));
        assertEquals("V7.0", FinDatExFile.parse(csv(v7)).orElseThrow().template().version);
        assertTrue(FinDatExPlugin.describe(csv(v7)).startsWith("TPT V7.0 file · 1 instrument"), FinDatExPlugin.describe(csv(v7)));

        Map<String, String> official = tpt("V7.0", "DE31");
        official.put("1000_TPT_Version", "V7.0 (official) dated 25 November 2024");
        assertEquals("V7.0", FinDatExFile.parse(csv(official)).orElseThrow().template().version,
                "the version as the specification spells it");
        assertEquals(List.of(), messages(csv(official)));

        for (String spelling : List.of("7.0", "TPT V7.0", "v7", "V7.0_20241125")) {
            Map<String, String> other = tpt("V7.0", "DE31");
            other.put("1000_TPT_Version", spelling);
            assertEquals("V7.0", FinDatExFile.parse(csv(other)).orElseThrow().template().version, spelling);
        }
        Map<String, String> unnamed = tpt("V8.0", "DE31");
        unnamed.put("1000_TPT_Version", "current");
        assertEquals("V8.0", FinDatExFile.parse(csv(unnamed)).orElseThrow().template().version, "no version: the newest");

        // V6 still has the type columns 116 / 120 / 141 that V8 dropped: it is checked as V7, the closest older version
        Map<String, String> old = tpt("V7.0", "DE31");
        old.put("1000_TPT_Version", "V6.0");
        old.put("115_Fund_issuer_code", "KVG-0001");
        old.put("116_Fund_issuer_code_type", "9");
        assertEquals("V7.0", FinDatExFile.parse(csv(old)).orElseThrow().template().version, "V6: checked as V7");
        Problem version = validator.validate(csv(old), null).getFirst();
        assertTrue(version.message().contains("the checks follow V7.0"), version.message());
        assertEquals(List.of(version), validator.validate(csv(old), null), "an internal fund issuer code (type 9) is no LEI");
        assertEquals("warning", version.severity());
        assertEquals("XF-15/TPT_VERSION", version.rule());

        Map<String, String> bad = tpt("V8.0", "DE31");
        bad.put("12_CIC_code_of_the_instrument", "D31");
        bad.put("52_Issuer_country", "Germany");
        List<String> problems = messages(csv(bad));
        assertTrue(problems.stream().anyMatch(m -> m.contains("12_CIC_code_of_the_instrument \"D31\": expected a CIC code")), problems.toString());
        assertTrue(problems.stream().anyMatch(m -> m.contains("52_Issuer_country \"Germany\": expected an ISO 3166")), problems.toString());
        assertTrue(problems.getFirst().startsWith("Row 1 (US0378331005): "), "rows are named after the instrument code");
        for (String special : List.of("XA", "EU")) { // supranational issuers, EU institutions (TPT 52 closed list)
            Map<String, String> issuerCountry = tpt("V7.0", "DE31");
            issuerCountry.put("52_Issuer_country", special);
            assertEquals(List.of(), messages(csv(issuerCountry)), special);
        }
        bad.put("12_CIC_code_of_the_instrument", "QQ31");
        assertTrue(messages(csv(bad)).stream().anyMatch(m -> m.contains("QQ is no ISO 3166 country code")));

        Map<String, String> lei = tpt("V8.0", "DE31");
        lei.put("47_Issuer_identification_code", "5493001KJTIIGC8Y1R13");
        lei.put("48_Type_of_identification_code_for_issuer", "1");
        assertTrue(messages(csv(lei)).stream().anyMatch(m -> m.contains("not a valid LEI (identification type 1)")),
                messages(csv(lei)).toString());

        // Type 2 (other external) or 9 (internal): the code is no LEI and is not held against one
        for (String release : List.of("V7.0", "V8.0")) {
            Map<String, String> internal = tpt(release, "DE31");
            internal.put("47_Issuer_identification_code", "INT-0001");
            internal.put("48_Type_of_identification_code_for_issuer", "9");
            assertEquals(List.of(), messages(csv(internal)), release);
        }
        Map<String, String> vat = tpt("V8.0", "DE31");
        vat.put("47_Issuer_identification_code", "DE123456789");
        vat.put("48_Type_of_identification_code_for_issuer", "2");
        assertEquals(List.of(), messages(csv(vat)));

        // The issuer is mandatory for equity (category 3), not for property (category 9)
        Map<String, String> issuer = tpt("V8.0", "DE31");
        issuer.put("47_Issuer_identification_code", "");
        Problem empty = validator.validate(csv(issuer), null).getFirst();
        assertEquals("Row 1 (US0378331005): 47_Issuer_identification_code: the mandatory field is empty (Solvency II).",
                empty.message());
        assertEquals("error", empty.severity());
        assertEquals("PRESENCE/47", empty.rule());
        assertEquals("PLUGIN_RULE", empty.category());
        assertEquals("ISIN", empty.subjectKind());
        assertEquals("US0378331005", empty.subjectKey());
        issuer.put("12_CIC_code_of_the_instrument", "DE91");
        assertTrue(messages(csv(issuer)).stream().noneMatch(m -> m.contains("47_Issuer")), messages(csv(issuer)).toString());

        String transposed = FinDatExSamples.transposed(v7);
        assertEquals("V7.0", FinDatExFile.parse(transposed).orElseThrow().template().version);
        assertEquals(List.of(), messages(transposed));

        String fresh = FinDatExPlugin.headerFile(FinDatExTemplates.byName("TPT", "V8.0").orElseThrow());
        assertEquals("V8.0", FinDatExFile.parse(fresh).orElseThrow().template().version);
        assertTrue(validator.validate(fresh, null).stream().allMatch(p -> p.rule().startsWith("PRESENCE/")),
                validator.validate(fresh, null).toString());
    }

    @Test
    @DisplayName("the field definitions of EMT, EET, EPT and TPT are bundled, two versions each, with their profiles")
    void templates() {
        assertEquals(List.of("EMT V4.2 111", "EMT V4.3 114", "EET V1.1.2 616", "EET V1.1.3 616", "EPT V20 123",
                        "EPT V21 144", "TPT V7.0 152", "TPT V8.0 154"),
                FinDatExTemplates.all().stream().map(t -> t.template + " " + t.version + " " + t.fields.size()).toList());
        assertEquals("V8.0", FinDatExTemplates.byName("TPT").orElseThrow().version, "the newest version");
        assertEquals("V7.0", FinDatExTemplates.byName("TPT", "V7").orElseThrow().version);
        var tpt = FinDatExTemplates.byName("TPT").orElseThrow();
        assertEquals(List.of("SOLVENCY_II", "NW_675", "SST", "IORP_EIOPA_ECB"), tpt.profileCodes());
        var cic = tpt.field("12_CIC_code_of_the_instrument").orElseThrow();
        assertEquals("cic", cic.type);
        assertEquals("12", cic.num);
        assertEquals("M", cic.flagFor("SOLVENCY_II"));
        assertTrue(cic.appliesAlways());
        assertEquals(List.of("findatex-new-emt", "findatex-new-eet", "findatex-new-ept", "findatex-new-tpt-v7-0",
                "findatex-new-tpt-v8-0"), FinDatExPlugin.newFileTemplates().stream().map(FinDatExPlugin::newFileActionId).toList());
        assertEquals(List.of("EMT V4.3", "EET V1.1.3", "EPT V21", "TPT V7.0", "TPT V8.0"),
                FinDatExPlugin.newFileTemplates().stream().map(FinDatExTemplates.Template::title).toList());
        var currency = FinDatExTemplates.byName("EMT").orElseThrow().field("00040_Financial_Instrument_Currency").orElseThrow();
        assertEquals("currency", currency.type);
        assertEquals("M", currency.flagFor("EMT_BASE"));
        assertEquals(List.of("PRIIPS_KID", "UCITS_KIID"), FinDatExSamples.template("EPT", "V20").profileCodes());
        assertEquals(List.of("PRIIPS_KID"), FinDatExSamples.template("EPT", "V21").profileCodes(),
                "profiles without a column in the specification are left out");
        assertEquals(List.of("PRIIPS_KID"), FinDatExCheck.defaultProfiles(FinDatExSamples.template("EPT", "V20")));
    }

    @Test
    @DisplayName("a valid row passes; formats, ISIN, currency, code lists, columns are checked")
    void checks() {
        assertEquals(List.of(), messages(csv(emt())));
        assertTrue(validator.accepts(csv(emt()), null));
        assertFalse(validator.accepts("<a/>", null));
        assertEquals(List.of("This is no EMT, EET, EPT or TPT file (no version field found)."), messages("a;b\n1;2"));

        Map<String, String> bad = emt();
        bad.put("00010_Financial_Instrument_Identifying_Data", "US0378331006");
        bad.put("00040_Financial_Instrument_Currency", "Euro");
        bad.put("00050_General_Reference_Date", "31.10.2026");
        bad.put("00045_Financial_Instrument_Performance_Fee", "yes");
        bad.put("00073_Financial_Instrument_Manufacturer_LEI", "5493001KJTIIGC8Y1R13");
        List<Problem> problems = validator.validate(csv(bad), null);
        assertEquals(List.of(
                "Row 1 (US0378331006): 00010_Financial_Instrument_Identifying_Data \"US0378331006\": not a valid ISIN (identification type 1).",
                "Row 1 (US0378331006): 00040_Financial_Instrument_Currency \"Euro\": expected an ISO 4217 currency code like EUR.",
                "Row 1 (US0378331006): 00045_Financial_Instrument_Performance_Fee \"yes\": expected one of Y, N.",
                "Row 1 (US0378331006): 00050_General_Reference_Date \"31.10.2026\": expected a date like 2026-01-31.",
                "Row 1 (US0378331006): 00073_Financial_Instrument_Manufacturer_LEI \"5493001KJTIIGC8Y1R13\": not a valid LEI."),
                problems.stream().map(Problem::message).toList());
        assertEquals(List.of("ISIN/9/10", "FORMAT/12", "FORMAT/13", "FORMAT/15", "LEI/20"),
                problems.stream().map(Problem::rule).toList());
        assertTrue(problems.stream().allMatch(p -> p.severity().equals("error")), "value problems are errors");
        assertEquals("RECORD", problems.getFirst().subjectKind(), "an instrument without a valid ISIN is named by its row");

        Map<String, String> unknown = emt();
        unknown.put("00040_Financial_Instrument_Currency", "EUX");
        assertEquals(List.of("Row 1 (US0378331005): 00040_Financial_Instrument_Currency \"EUX\": EUX is no ISO 4217 currency code."),
                messages(csv(unknown)));
        unknown.put("00040_Financial_Instrument_Currency", "eur");
        assertEquals(List.of(), messages(csv(unknown)), "codes are compared without regard to case");

        Map<String, String> other = emt();
        other.put("00020_Type_Of_Identification_Code_For_The_Financial_Instrument", "4");
        other.put("00010_Financial_Instrument_Identifying_Data", "865985");
        assertEquals(List.of(), messages(csv(other)), "a WKN is no ISIN");

        Map<String, String> columns = emt();
        columns.remove("00030_Financial_Instrument_Name");
        columns.put("99999_Own_Field", "x");
        assertEquals(List.of("99999_Own_Field is no field of EMT V4.3.",
                "00030_Financial_Instrument_Name: the column is missing; the field is mandatory (instruments: 1)."),
                messages(csv(columns)));

        Map<String, String> empty = emt();
        empty.put("00030_Financial_Instrument_Name", "");
        assertEquals(List.of("Row 1 (US0378331005): 00030_Financial_Instrument_Name: the mandatory field is empty."),
                messages(csv(empty)));
        var problem = validator.validate(csv(empty), null).getFirst();
        assertEquals("error", problem.severity());
        assertEquals(2, problem.line());
    }

    @Test
    @DisplayName("transposed files: one field per row, an instrument per column")
    void transposed() {
        Map<String, String> values = emt();
        values.put("00040_Financial_Instrument_Currency", "Euro");
        String text = FinDatExSamples.transposed(values);
        FinDatExFile file = FinDatExFile.parse(text).orElseThrow();
        assertTrue(file.transposed());
        List<Problem> problems = validator.validate(text, null);
        assertEquals(1, problems.size(), problems.toString());
        assertEquals("Instrument 1 (US0378331005): 00040_Financial_Instrument_Currency \"Euro\": expected an ISO 4217 currency code like EUR.",
                problems.getFirst().message());
        int line = 1 + List.copyOf(values.keySet()).indexOf("00040_Financial_Instrument_Currency");
        assertEquals(line, problems.getFirst().line());
        assertEquals("EMT V4.3 file · 1 instrument · " + values.size() + " of 114 fields · one instrument per column",
                FinDatExPlugin.describe(text));
    }

    @Test
    @DisplayName("a new file has the header and passes except for its empty mandatory fields")
    void newFile() {
        var emt = FinDatExTemplates.byName("EMT").orElseThrow();
        String text = FinDatExPlugin.headerFile(emt);
        assertTrue(text.startsWith("00001_EMT_Version;00002_EMT_Producer_Name;"));
        assertTrue(validator.validate(text, null).stream().allMatch(p -> p.severity().equals("error")
                && p.message().endsWith("the mandatory field is empty.")), validator.validate(text, null).toString());
        assertEquals("EMT V4.3 file · 1 instrument · 114 of 114 fields", FinDatExPlugin.describe(text));
        assertNull(FinDatExPlugin.describe("a;b\n1;2"));
    }

    @Test
    @DisplayName("more than 500 value problems: the list is cut, with a note")
    void limit() {
        Map<String, String> values = emt();
        values.put("00040_Financial_Instrument_Currency", "Euro");
        StringBuilder text = new StringBuilder(String.join(";", values.keySet())).append('\n');
        String row = String.join(";", values.values());
        for (int i = 0; i < FinDatExValidator.LIMIT + 20; i++) {
            text.append(row).append('\n');
        }
        List<Problem> problems = validator.validate(text.toString(), null);
        assertEquals(FinDatExValidator.LIMIT + 1, problems.size());
        assertEquals("More than 500 problems with values; the rest is not listed (the report holds all of them).",
                problems.getLast().message());
        assertEquals(FinDatExValidator.LIMIT + 20, validator.check(text.toString()).findings().size(), "the check itself has all");
    }

    @Test
    @DisplayName("Excel files become CSV: ISO dates, plain numbers, quoted text")
    void excel(@TempDir Path dir) throws Exception {
        Path xlsx = dir.resolve("emt.xlsx");
        try (XSSFWorkbook workbook = new XSSFWorkbook(); OutputStream out = Files.newOutputStream(xlsx)) {
            var sheet = workbook.createSheet("EMT");
            var header = sheet.createRow(0);
            header.createCell(0).setCellValue("00001_EMT_Version");
            header.createCell(1).setCellValue("00050_General_Reference_Date");
            header.createCell(2).setCellValue("00030_Financial_Instrument_Name");
            header.createCell(3).setCellValue("01010_Max_Value");
            var row = sheet.createRow(1);
            row.createCell(0).setCellValue("V4.3");
            var date = row.createCell(1);
            date.setCellValue(LocalDate.of(2026, 10, 31));
            var style = workbook.createCellStyle();
            style.setDataFormat(workbook.getCreationHelper().createDataFormat().getFormat("dd.mm.yyyy"));
            date.setCellStyle(style);
            row.createCell(2).setCellValue("Fund; A");
            row.createCell(3).setCellValue(0.0115);
            workbook.write(out);
        }
        assertEquals("00001_EMT_Version;00050_General_Reference_Date;00030_Financial_Instrument_Name;01010_Max_Value\n"
                + "V4.3;2026-10-31;\"Fund; A\";0.0115\n", FinDatExPlugin.excelToCsv(xlsx.toFile()));
    }
}
