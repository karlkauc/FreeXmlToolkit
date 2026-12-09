package org.fxt.freexmltoolkit.plugins.pkmeldewesen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * INT_LTISIN: in the look-through (PK.006.03) a {@code Wert_C1010PK} whose {@code Wert_C1020PK} is {@code ISIN} must be
 * an ISIN with a valid check digit - on the bundled synthetic example with a planted wrong check digit.
 */
class PkLookThroughIsinTest {

    private static String example;

    @BeforeAll
    static void read() throws Exception {
        try (InputStream in = PkLookThroughIsinTest.class
                .getResourceAsStream("/plugins/pkmeldewesen/examples/01.pfq.20260331.00001.test.xml")) {
            example = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static List<PkRuleCheck.Finding> run(String xml, boolean additional) throws Exception {
        return PkRuleCheck.run(xml, "01.pfq.20260331.00001.test.xml",
                PkRuleCheck.Options.defaults().withAdditional(additional)).stream()
                .filter(f -> f.rule().id().equals("INT_LTISIN")).toList();
    }

    @Test
    void theExampleHasValidIsinsInItsLookThrough() throws Exception {
        assertTrue(example.contains("<Wert_C1010PK>AT000FXT1015</Wert_C1010PK>"));
        assertEquals(List.of(), run(example, true));
    }

    @Test
    void aWrongCheckDigitIsAnErrorOnItsEntry() throws Exception {
        String broken = example.replace("<Wert_C1010PK>AT000FXT1015</Wert_C1010PK>",
                "<Wert_C1010PK>AT000FXT1016</Wert_C1010PK>");
        List<PkRuleCheck.Finding> found = run(broken, true);
        assertEquals(1, found.size(), found.toString());
        PkRuleCheck.Finding f = found.getFirst();
        assertEquals("error", f.severity());
        assertTrue(f.detail().contains("AT000FXT1016"), f.detail());
        int line = (int) broken.substring(0, broken.indexOf("AT000FXT1016")).chars().filter(c -> c == '\n').count() + 1;
        assertTrue(f.line() > 0 && f.line() <= line, "on the entry: " + f.line() + " vs value line " + line);
        assertEquals(List.of(), run(broken, false), "an additional check: off with the FMA rules only");
    }

    @Test
    void anotherTypeOfCodeIsNotChecked() throws Exception {
        int at = example.indexOf("<Wert_C1010PK>AT000FXT1015</Wert_C1010PK>");
        int type = example.indexOf("<Wert_C1020PK>ISIN</Wert_C1020PK>", at);
        String wkn = example.substring(0, at) + "<Wert_C1010PK>A0XYZ1</Wert_C1010PK>"
                + example.substring(at + "<Wert_C1010PK>AT000FXT1015</Wert_C1010PK>".length(), type)
                + "<Wert_C1020PK>WKN</Wert_C1020PK>" + example.substring(type + "<Wert_C1020PK>ISIN</Wert_C1020PK>".length());
        assertEquals(List.of(), run(wkn, true));
    }

    @Test
    void theCatalogueKnowsTheRule() throws Exception {
        String broken = example.replace("AT000FXT1015", "AT000FXT1016");
        PkRuleCheck.Finding f = run(broken, true).getFirst();
        assertTrue(f.rule().additional());
        assertEquals("lt", f.rule().group());
    }
}
