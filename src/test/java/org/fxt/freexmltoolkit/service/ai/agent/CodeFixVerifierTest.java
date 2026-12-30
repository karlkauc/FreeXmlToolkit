package org.fxt.freexmltoolkit.service.ai.agent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.Map;

import org.fxt.freexmltoolkit.controls.shell.editor.SchematronCheckRunner;
import org.fxt.freexmltoolkit.service.XsltTransformationEngine;
import org.fxt.freexmltoolkit.service.ai.context.ValidationProblemFacts;
import org.fxt.freexmltoolkit.service.ai.provider.CancelToken;
import org.fxt.freexmltoolkit.service.ai.tool.ToolLimits;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** A fix of code is verified by the check that reported the error, and silencing the error is not a fix. */
class CodeFixVerifierTest {

    private static final String XSLT = """
            <xsl:stylesheet version="3.0" xmlns:xsl="http://www.w3.org/1999/XSL/Transform">
              <xsl:variable name="total" select="1"/>
              <xsl:template match="/"><out>
                <xsl:value-of select="$totl"/>
                <xsl:if test="$total = 1">one</xsl:if></out>
              </xsl:template>
            </xsl:stylesheet>""";
    private static final String VALUE_OF = "/*/*:template/*:out/*:value-of";

    private static final String SCH = """
            <sch:schema xmlns:sch="http://purl.oclc.org/dsdl/schematron" queryBinding="xslt2">
              <sch:pattern><sch:rule context="fund">
                <sch:assert test="count(share[) = 1">one share</sch:assert>
              </sch:rule></sch:pattern>
            </sch:schema>""";
    private static final String TEST = "/*/*:pattern/*:rule/*:assert/@test";

    @BeforeAll
    static void services() {
        org.fxt.freexmltoolkit.di.ServiceRegistry.initialize();
    }

    private static ValidationProblemFacts first(String xslt) {
        var d = XsltTransformationEngine.getInstance().checkStylesheet(xslt, null, null).getFirst();
        return new ValidationProblemFacts("XSLT", "error", d.line(), d.column(), d.problemText(), d.code(), null);
    }

    private static CodeFixVerifier xslt(String xslt) {
        return CodeFixVerifier.xslt(xslt, first(xslt), null, Map.of(), ToolLimits.DEFAULTS);
    }

    private static CodeFixVerifier schematron(String schematron) {
        var e = SchematronCheckRunner.check(schematron).getFirst();
        return CodeFixVerifier.schematron(schematron, new ValidationProblemFacts("Schematron", "error", e.line(),
                e.column(), e.message(), null, null), null, ToolLimits.DEFAULTS);
    }

    private static String fix(String xpath, String mode, String replacement) {
        com.google.gson.JsonObject o = new com.google.gson.JsonObject();
        o.addProperty("xpath", xpath);
        o.addProperty("mode", mode);
        o.addProperty("replacement", replacement);
        return o.toString();
    }

    private static Verification verify(FixVerifier verifier, String fix) {
        return verifier.verify(fix, CancelToken.none());
    }

    private static void assertStatus(Verification.Status expected, Verification v) {
        assertEquals(expected, v.status(), v.toString());
    }

    @Test
    void aCorrectedStylesheetIsVerifiedAndPlanned() {
        CodeFixVerifier verifier = xslt(XSLT);
        String fix = fix(VALUE_OF + "/@select", "SET_VALUE", "$total");
        assertStatus(Verification.Status.VERIFIED, verify(verifier, fix));
        assertEquals(XSLT.replace("$totl", "$total"), verifier.planFor(fix).applyTo(XSLT));
    }

    @Test
    void aFixThatDoesNotTouchTheErrorOrAddsOneIsRejected() {
        CodeFixVerifier verifier = xslt(XSLT);
        assertStatus(Verification.Status.FAILED, verify(verifier, fix("/*/*:variable/@select", "SET_VALUE", "2")));
        Verification worse = verify(verifier, fix(VALUE_OF + "/@select", "SET_VALUE", "nope()"));
        assertStatus(Verification.Status.FAILED, worse);
        assertTrue(worse.feedbackForModel().contains("nope"), worse.feedbackForModel());
    }

    @Test
    void removingTheInstructionIsNotVerifiedButCanBeApplied() {
        CodeFixVerifier verifier = xslt(XSLT);
        String delete = fix(VALUE_OF, "DELETE", "");
        Verification v = verify(verifier, delete);
        assertStatus(Verification.Status.FAILED, v);
        assertTrue(v.feedbackForModel().contains("removes"), v.feedbackForModel());
        assertNotNull(verifier.planFor(delete), "the user may still want it");
    }

    @Test
    void aFixThatStopsTheCheckIsNotCheckable() {
        // a static doc() makes the check report nothing at all: that is no proof
        String silencing = fix("/*/*:variable", "REPLACE_FRAGMENT",
                "<xsl:variable name=\"total\" static=\"yes\" select=\"doc('x.xml')\"/>");
        assertStatus(Verification.Status.NOT_CHECKABLE, verify(xslt(XSLT), silencing));
    }

    @Test
    void aFragmentMayUseThePrefixesOfTheFile() {
        assertStatus(Verification.Status.VERIFIED, verify(xslt(XSLT),
                fix(VALUE_OF, "REPLACE_FRAGMENT", "<xsl:value-of select=\"$total\"/>")));
    }

    @Test
    void anErrorTheCheckDoesNotReportIsNotCheckable() {
        CodeFixVerifier verifier = CodeFixVerifier.xslt(XSLT, new ValidationProblemFacts("XSLT", "error", 4, 5,
                "some other message", null, null), null, Map.of(), ToolLimits.DEFAULTS);
        assertStatus(Verification.Status.NOT_CHECKABLE,
                verify(verifier, fix(VALUE_OF + "/@select", "SET_VALUE", "$total")));
    }

    @Test
    void aCheckWithoutTimeIsNotCheckable() {
        ToolLimits noTime = new ToolLimits(Duration.ofNanos(1), 1000, 1000, 10);
        CodeFixVerifier verifier = CodeFixVerifier.xslt(XSLT, first(XSLT), null, Map.of(), noTime);
        assertStatus(Verification.Status.NOT_CHECKABLE,
                verify(verifier, fix(VALUE_OF + "/@select", "SET_VALUE", "$total")));
    }

    @Test
    void aCorrectedSchematronIsVerified() {
        assertStatus(Verification.Status.VERIFIED,
                verify(schematron(SCH), fix(TEST, "SET_VALUE", "count(share) = 1")));
    }

    @Test
    void aTestMadeConstantIsNotAFix() {
        for (String constant : new String[] {"true()", " fn:true( ) ", "not(false())", "1", "'x'"}) {
            Verification v = verify(schematron(SCH), fix(TEST, "SET_VALUE", constant));
            assertStatus(Verification.Status.FAILED, v);
            assertTrue(v.feedbackForModel().contains("constant"), v.feedbackForModel());
        }
    }

    @Test
    void aSchematronThatNoLongerCompilesIsRejected() {
        // the check of the editor accepts both
        for (String broken : new String[] {"$undeclared = 1", "unknown-function(.)"}) {
            Verification v = verify(schematron(SCH), fix(TEST, "SET_VALUE", broken));
            assertStatus(Verification.Status.FAILED, v);
            assertTrue(v.feedbackForModel().contains("does not compile"), v.feedbackForModel());
        }
    }

    @Test
    void anotherErrorThatWasThereBeforeDoesNotRejectTheFix() {
        String two = SCH.replace("</sch:rule>", "  <sch:assert test=\"count(fee[) = 1\">one fee</sch:assert>\n  </sch:rule>");
        assertStatus(Verification.Status.VERIFIED, verify(schematron(two),
                fix("/*/*:pattern/*:rule/*:assert[1]/@test", "SET_VALUE", "count(share) = 1")));
    }
}
