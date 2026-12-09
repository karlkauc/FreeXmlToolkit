package org.fxt.freexmltoolkit.plugins.pkmeldewesen;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * "Not applicable" is reported as the text or as the code {@code x0}, the first entry of the taxonomy's NACE lists:
 * neither counts as a reported value where a field must stay empty (PK_258) or where only one of two may be reported
 * (PK_270). Before, {@code x0} in {@code Wert_C1070PK} of a category 9 look-through row was a PK_258 finding.
 */
class PkNotApplicableTest {

    private static String example;

    @BeforeAll
    static void read() throws Exception {
        try (InputStream in = PkNotApplicableTest.class
                .getResourceAsStream("/plugins/pkmeldewesen/examples/01.pfq.20260331.00001.test.xml")) {
            example = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static List<PkRuleCheck.Finding> run(String xml, String rule) throws Exception {
        return PkRuleCheck.run(xml, "01.pfq.20260331.00001.test.xml", PkRuleCheck.Options.defaults()).stream()
                .filter(f -> f.rule().id().equals(rule)).toList();
    }

    /** The first look-through row as a property (category 9) with this issuer sector. */
    private static String propertyWithSector(String sector) {
        String row = "<Wert_C1070PK>K6420</Wert_C1070PK>\n            <Wert_C0030PK>3L</Wert_C0030PK>";
        return example.replaceFirst(java.util.regex.Pattern.quote(row),
                java.util.regex.Matcher.quoteReplacement("<Wert_C1070PK>" + sector
                        + "</Wert_C1070PK>\n            <Wert_C0030PK>9</Wert_C0030PK>"));
    }

    @Test
    void x0LeavesTheLookThroughIssuerSectorEmpty() throws Exception {
        assertEquals(List.of(), run(propertyWithSector("x0"), "PK_258"));
        assertEquals(List.of(), run(propertyWithSector("Not applicable"), "PK_258"));
        assertEquals(1, run(propertyWithSector("K6420"), "PK_258").size(), "a real sector is still reported");
    }

    @Test
    void x0InOneNaceVersionIsNotASecondSector() throws Exception {
        String sector = "<Wert_C0170>K6419</Wert_C0170>";
        assertEquals(List.of(), run(example.replaceFirst(sector, sector + "<Wert_C0175>x0</Wert_C0175>"), "PK_270"));
        assertEquals(1, run(example.replaceFirst(sector, sector + "<Wert_C0175>K64.19</Wert_C0175>"), "PK_270").size(),
                "two real sectors are still reported");
    }
}
