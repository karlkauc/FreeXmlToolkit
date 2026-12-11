package org.fxt.freexmltoolkit.plugins.findatex;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("FinDatEx files: header row, column names, separators")
class FinDatExFileTest {

    private static final String DATA = "V8.0;LU0274208692;DE31;0.5";

    @Test
    @DisplayName("columns are recognised by code, number, FundsXML path or loose spelling")
    void columnNames() {
        FinDatExTemplates.Template tpt = FinDatExSamples.template("TPT", "V8.0");
        assertEquals("12_CIC_code_of_the_instrument", tpt.matchHeader("12_CIC_code_of_the_instrument").orElseThrow().code);
        assertEquals("12_CIC_code_of_the_instrument", tpt.matchHeader("12_CIC code").orElseThrow().code, "the number prefix");
        assertEquals("12_CIC_code_of_the_instrument", tpt.matchHeader("12").orElseThrow().code);
        assertEquals("12_CIC_code_of_the_instrument", tpt.matchHeader(" 12 cic CODE of the-instrument ").orElseThrow().code);
        assertEquals("8b_Total_number_of_shares", tpt.matchHeader("8b").orElseThrow().code);
        FinDatExTemplates.Field withPath = tpt.fields.stream().filter(f -> f.path != null && !f.path.isBlank()).findFirst().orElseThrow();
        assertEquals(withPath.code, tpt.matchHeader(withPath.path).orElseThrow().code);
        assertEquals(Optional.empty(), tpt.matchHeader("Comment"));
        assertEquals(Optional.empty(), tpt.matchHeader(""));

        FinDatExTemplates.Template emt = FinDatExSamples.template("EMT", "V4.3");
        assertEquals("00040_Financial_Instrument_Currency", emt.matchHeader("00040 Financial Instrument Currency").orElseThrow().code);
        assertEquals("00040_Financial_Instrument_Currency", emt.matchHeader("40_financial_instrument_currency").orElseThrow().code);
    }

    @Test
    @DisplayName("loosely spelled headers: the file is recognised and its cells are found under the field's code")
    void looseHeaders() {
        String text = "1000 TPT Version;14_Identification code;12 CIC code of the instrument;26_Valuation weight;Comment\n"
                + DATA + ";checked\n";
        FinDatExFile file = FinDatExFile.parse(text).orElseThrow();
        assertEquals("TPT V8.0", file.template().title());
        assertEquals(List.of("1000_TPT_Version", "14_Identification_code_of_the_instrument", "12_CIC_code_of_the_instrument",
                "26_Valuation_weight", "Comment"), file.codes());
        assertEquals("DE31", file.value(file.records().getFirst(), "12"));
        assertEquals("0.5", file.cell(file.records().getFirst(), "26_Valuation_weight").value());
        assertEquals("Comment is no field of TPT V8.0", FinDatExCheck.run(file, List.of()).findings().getFirst().message());
    }

    @Test
    @DisplayName("title rows above the header and a sep= line are skipped")
    void headerRow() {
        String header = "1000_TPT_Version;14_Identification_code_of_the_instrument;12_CIC_code_of_the_instrument;26_Valuation_weight\n";
        FinDatExFile titled = FinDatExFile.parse("Tripartite Template;;;\nProduced 2026-10-05;;;\n\n" + header + DATA + "\n").orElseThrow();
        assertFalse(titled.transposed());
        assertEquals(1, titled.records().size());
        assertEquals(4, titled.headerLine());
        assertEquals(5, titled.cell(titled.records().getFirst(), "12_CIC_code_of_the_instrument").line());

        FinDatExFile declared = FinDatExFile.parse("sep=,\n" + header.replace(';', ',') + DATA.replace(';', ',') + "\n").orElseThrow();
        assertEquals(1, declared.records().size());
        assertEquals("DE31", declared.value(declared.records().getFirst(), "12"));
        assertEquals(2, declared.headerLine());
    }

    @Test
    @DisplayName("a template is named from the start of a text without parsing it")
    void templateOf() {
        assertEquals(Optional.of("TPT"), FinDatExFile.templateOf("1000_TPT_Version;12_CIC_code_of_the_instrument\nV7.0;DE31"));
        assertEquals(Optional.of("EET"), FinDatExFile.templateOf("00010 EET Version,x\n"));
        assertEquals(Optional.empty(), FinDatExFile.templateOf("<root/>"));
        assertEquals(Optional.empty(), FinDatExFile.templateOf(null));
    }

    @Test
    @DisplayName("bare field numbers as headers work when the template is given")
    void numbersOnly() {
        String text = "1000;14;12;26\n" + DATA + "\n";
        assertTrue(FinDatExFile.parse(text).isEmpty(), "nothing names the template");
        FinDatExFile file = FinDatExFile.parse(text, FinDatExSamples.template("TPT", "V8.0")).orElseThrow();
        assertEquals("DE31", file.value(file.records().getFirst(), "12"));
    }
}
