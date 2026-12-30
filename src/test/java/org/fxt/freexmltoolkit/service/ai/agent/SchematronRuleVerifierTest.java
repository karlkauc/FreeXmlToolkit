package org.fxt.freexmltoolkit.service.ai.agent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import org.fxt.freexmltoolkit.service.ai.context.DataLevel;
import org.fxt.freexmltoolkit.service.ai.provider.CancelToken;
import org.fxt.freexmltoolkit.service.ai.tool.ToolLimits;

/** Each check of a rule written by a model, with a rule that would pass without that check. */
class SchematronRuleVerifierTest {

    private static final String GOOD = "<fund xmlns=\"urn:f\"><share w=\"40\"/><share w=\"60\"/></fund>";
    private static final String BAD = GOOD.replace("60", "61");
    private static final String EXAMPLE = "<!-- wrong-example: /f:fund/f:share[1]/@w := 41 -->";
    private static final String TEST = "sum(f:share/@w) = 100";

    @BeforeAll
    static void services() {
        org.fxt.freexmltoolkit.di.ServiceRegistry.initialize();
    }

    private static String rule(String context, String test) {
        return "<sch:schema xmlns:sch=\"http://purl.oclc.org/dsdl/schematron\" queryBinding=\"xslt2\">"
                + "<sch:ns prefix=\"f\" uri=\"urn:f\"/><sch:pattern><sch:rule context=\"" + context + "\"><sch:assert test=\"" + test
                + "\">Sum is <sch:value-of select=\"sum(f:share/@w)\"/></sch:assert></sch:rule></sch:pattern></sch:schema>";
    }

    private static Verification verify(String wrong, String target, String candidate) {
        return new SchematronRuleVerifier(GOOD, wrong, target, null, ToolLimits.DEFAULTS).verify(candidate, CancelToken.none());
    }

    private static void assertFails(String label, Verification v) {
        assertEquals(Verification.Status.FAILED, v.status(), v.toString());
        assertEquals(label, v.checks().getLast().label(), v.toString());
        assertFalse(v.checks().getLast().passed());
    }

    @Test
    void aRuleThatSeparatesTheDocumentsIsVerified() {
        Verification v = verify(BAD, null, rule("f:fund", TEST));
        assertTrue(v.verified(), v.toString());
        assertTrue(v.checks().getLast().detail().contains("Sum is 101"));
    }

    @Test
    void withoutAWrongDocumentTheNamedChangeIsUsedAndShown() {
        Verification v = verify(null, null, EXAMPLE + rule("f:fund", TEST));
        assertTrue(v.verified(), v.toString());
        assertTrue(v.checks().getLast().label().contains("the AI's own choice"));
        assertTrue(v.checks().getLast().detail().contains("/f:fund/f:share[1]/@w := 41"));
        assertFails("An example of a wrong value", verify(null, null, rule("f:fund", TEST)));
        assertFails("An example of a wrong value", verify(null, null, EXAMPLE.replace("share[1]", "nothing") + rule("f:fund", TEST)));
    }

    @Test
    void aRuleThatIsSilentOrLoudEverywhereIsNot() {
        assertFails("The wrong document has a finding", verify(BAD, null, rule("f:fund", "true()")));
        assertFails("The rule applies to the correct document", verify(BAD, null, rule("fund", TEST)));
        assertFails("The correct document has no finding", verify(BAD, null, rule("f:fund", "sum(f:share/@w) = 1")));
    }

    @Test
    void whatIsNoRuleOrDoesNotCompileIsNot() {
        assertFails("Well-formed", verify(BAD, null, "<a"));
        assertFails("Only Schematron rules", verify(BAD, null, rule("f:fund", TEST).replace("<sch:pattern>",
                "<sch:include href=\"x\"/><sch:pattern>")));
        assertFails("It compiles", verify(BAD, null, rule("f:fund", "$undeclared")));
        assertEquals(Verification.Status.FAILED, verify(BAD, null, rule("f:fund", "sum(f:share[")).status());
        assertFails("Runs on the correct document", verify(BAD, null, rule("f:fund", "doc('file:///etc/hostname')/* = 'a'")));
    }

    @Test
    void theWholeSchematronMustStillCompile() {
        String target = "<schema xmlns=\"http://purl.oclc.org/dsdl/schematron\" queryBinding=\"xslt2\"><ns prefix=\"f\" uri=\"urn:f\"/>"
                + "<pattern id=\"a\"><rule context=\"f:x\"><assert test=\"1\">m</assert></rule></pattern></schema>";
        assertTrue(verify(BAD, target, rule("f:fund", TEST)).verified());
        assertFails("It fits into the Schematron", verify(BAD, target.replace("urn:f", "urn:other"), rule("f:fund", TEST)));
        assertEquals(Verification.Status.NOT_CHECKABLE, verify(BAD, target.replace("test=\"1\"", "test=\"$gone\""),
                rule("f:fund", TEST)).status(), "it did not compile before");
    }

    @Test
    void belowExcerptsNoValueGoesBack() {
        Verification findings = verify(BAD, null, rule("f:fund", "sum(f:share/@w) = 1"));
        assertTrue(findings.feedbackFor(DataLevel.EXCERPTS).contains("Sum is 100"));
        assertEquals("Failed: The correct document has no finding", findings.feedbackFor(DataLevel.STRUCTURE));
        Verification error = verify(BAD, null, rule("f:fund", "xs:date(string(f:share[1]/@w)) = xs:date('2020-01-01')"));
        assertFails("Runs on the correct document", error);
        assertFalse(error.feedbackFor(DataLevel.STRUCTURE).contains("40"), error.toString());
        Verification compile = verify(BAD, null, rule("f:fund", "$undeclared"));
        assertTrue(compile.feedbackFor(DataLevel.SCHEMA).contains("undeclared"));
    }

    @Test
    void anEndlessRuleEndsAsNotCheckable() {
        ToolLimits d = ToolLimits.DEFAULTS;
        ToolLimits limits = new ToolLimits(Duration.ofSeconds(4), d.maxOutputChars(), d.maxInputBytes(), d.maxItems());
        String endless = rule("f:fund", "count(for $a in 1 to 100000, $b in 1 to 100000 return $a[. = $b]) = 1");
        assertEquals(Verification.Status.NOT_CHECKABLE, new SchematronRuleVerifier(GOOD, BAD, null, null, limits)
                .verify(endless, CancelToken.none()).status());
    }
}
