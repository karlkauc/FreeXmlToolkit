package org.fxt.freexmltoolkit.service.ai.agent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import org.fxt.freexmltoolkit.service.ai.context.ValidationProblemFacts;
import org.fxt.freexmltoolkit.service.ai.provider.CancelToken;
import org.fxt.freexmltoolkit.service.ai.tool.ToolContext;
import org.fxt.freexmltoolkit.service.ai.tool.ToolLimits;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class VerifiersTest {

    private static final String XSD = """
            <xs:schema xmlns:xs="http://www.w3.org/2001/XMLSchema">
              <xs:element name="root"><xs:complexType><xs:sequence>
                <xs:element name="n" type="xs:int" maxOccurs="unbounded"/>
              </xs:sequence></xs:complexType></xs:element>
            </xs:schema>""";

    private static final String XML = "<root>\n  <n>1</n>\n  <n>x</n>\n</root>";

    @TempDir
    Path temp;

    private Path schema;
    private ToolContext context;

    @BeforeAll
    static void services() {
        org.fxt.freexmltoolkit.di.ServiceRegistry.initialize();
    }

    @BeforeEach
    void setUp() throws IOException {
        schema = Files.writeString(temp.resolve("s.xsd"), XSD);
        context = InAppToolContext.forFiles(List.of(schema.toFile()), List.of(), ToolLimits.DEFAULTS);
    }

    private ProblemFixVerifier fixVerifier() {
        return new ProblemFixVerifier(XML, new ValidationProblemFacts("XSD", "error", 3, 10,
                "cvc-datatype-valid.1.2.1: 'x' is not a valid value for 'integer'.", null, null), schema, null, context);
    }

    @Test
    void aGoodFixIsVerifiedAndPlanned() {
        ProblemFixVerifier verifier = fixVerifier();
        String fix = "{\"xpath\": \"/root/n[2]\", \"mode\": \"SET_VALUE\", \"replacement\": \"2\"}";
        Verification v = verifier.verify(fix, CancelToken.none());
        assertTrue(v.verified(), v.toString());
        assertNotNull(verifier.planFor(fix));
        assertEquals("<root>\n  <n>1</n>\n  <n>2</n>\n</root>", verifier.planFor(fix).applyTo(XML));
    }

    @Test
    void aFixThatDeletesContentIsRejected() {
        String fix = "{\"xpath\": \"/root/n[2]\", \"mode\": \"REPLACE_FRAGMENT\", \"replacement\": \"<!-- gone -->\"}";
        Verification v = fixVerifier().verify(fix, CancelToken.none());
        assertFalse(v.verified(), v.toString());
        assertTrue(v.feedbackForModel().contains("removes"), v.feedbackForModel());
    }

    @Test
    void aFixThatLeavesTheProblemOrAddsOneIsRejected() {
        ProblemFixVerifier verifier = fixVerifier();
        Verification same = verifier.verify("{\"xpath\": \"/root/n[1]\", \"mode\": \"SET_VALUE\", \"replacement\": \"5\"}",
                CancelToken.none());
        assertFalse(same.verified(), same.toString());
        Verification worse = verifier.verify("{\"xpath\": \"/root/n[2]\", \"mode\": \"SET_VALUE\", \"replacement\": \"y\"}",
                CancelToken.none());
        assertFalse(worse.verified(), worse.toString());
        assertNotNull(verifier.planFor("{\"xpath\": \"/root/n[2]\", \"mode\": \"SET_VALUE\", \"replacement\": \"y\"}"),
                "an applicable but unverified fix keeps its plan for \"Apply unverified\"");
        assertNull(verifier.planFor("{\"xpath\": \"/root/q\"}"));
    }

    @Test
    void badProposalsAreFailedRounds() {
        ProblemFixVerifier verifier = fixVerifier();
        assertFalse(verifier.verify("not json", CancelToken.none()).verified());
        assertFalse(verifier.verify("{\"xpath\": \"/root/q\", \"mode\": \"SET_VALUE\", \"replacement\": \"1\"}",
                CancelToken.none()).verified());
        assertFalse(verifier.verify("{\"xpath\": \"/root/n\", \"mode\": \"SET_VALUE\", \"replacement\": \"1\"}",
                CancelToken.none()).feedbackForModel().isEmpty(), "two matches");
        assertFalse(verifier.verify("{\"xpath\": \"/root/n[2]\", \"mode\": \"COMPUTE_VALUE\", \"replacement\": \"1\"}",
                CancelToken.none()).verified());
    }

    @Test
    void xsltVerifierRunsValidatesAndComparesWithoutWritingFiles() throws IOException {
        String source = "<items><i>a</i><i>b</i></items>";
        String target = "<list><entry>a</entry><entry>b</entry></list>";
        Path targetXsd = Files.writeString(temp.resolve("t.xsd"), """
                <xs:schema xmlns:xs="http://www.w3.org/2001/XMLSchema">
                  <xs:element name="list"><xs:complexType><xs:sequence>
                    <xs:element name="entry" type="xs:string" maxOccurs="unbounded"/>
                  </xs:sequence></xs:complexType></xs:element>
                </xs:schema>""");
        List<Path> before = files();
        XsltVerifier verifier = new XsltVerifier(source, target, targetXsd, context);
        Verification good = verifier.verify("""
                <xsl:stylesheet version="3.0" xmlns:xsl="http://www.w3.org/1999/XSL/Transform">
                  <xsl:template match="/"><list><xsl:for-each select="//i"><entry><xsl:value-of select="."/></entry></xsl:for-each></list></xsl:template>
                </xsl:stylesheet>""", CancelToken.none());
        assertTrue(good.verified(), good.toString());
        assertTrue(verifier.lastOutput().contains("<entry>a</entry>"));
        Verification invalid = verifier.verify("""
                <xsl:stylesheet version="3.0" xmlns:xsl="http://www.w3.org/1999/XSL/Transform">
                  <xsl:template match="/"><list><wrong/></list></xsl:template>
                </xsl:stylesheet>""", CancelToken.none());
        assertFalse(invalid.verified());
        assertTrue(invalid.feedbackForModel().contains("not valid"), invalid.feedbackForModel());
        Verification broken = verifier.verify("<xsl:stylesheet version=\"3.0\" xmlns:xsl=\"http://www.w3.org/1999/XSL/Transform\">"
                + "<xsl:template match=\"/\"><xsl:value-of select=\"//i[\"/></xsl:template></xsl:stylesheet>", CancelToken.none());
        assertFalse(broken.verified());
        assertFalse(broken.checks().getFirst().passed(), "does not compile");
        assertEquals(before, files());
    }

    private List<Path> files() throws IOException {
        try (Stream<Path> files = Files.walk(temp)) {
            return files.filter(Files::isRegularFile).sorted().toList();
        }
    }

    @Test
    void aProblemTheValidationNeverReportsIsNotCheckable() {
        // a live-check message of a stylesheet: the validate tool does not know it, so its absence says nothing
        String xslt = "<xsl:stylesheet version=\"3.0\" xmlns:xsl=\"http://www.w3.org/1999/XSL/Transform\">\n"
                + "  <xsl:template match=\"/\"><a><xsl:value-of select=\"//i[\"/></a></xsl:template>\n</xsl:stylesheet>";
        ProblemFixVerifier verifier = new ProblemFixVerifier(xslt, new ValidationProblemFacts("XSLT", "error", 2, 5,
                "XPST0003 expected \"]\", found \"<eof>\"", null, null), null, null, context);
        String unrelated = "{\"xpath\": \"/*/@version\", \"mode\": \"SET_VALUE\", \"replacement\": \"2.0\"}";
        Verification v = verifier.verify(unrelated, CancelToken.none());
        assertEquals(Verification.Status.NOT_CHECKABLE, v.status(), v.toString());
        assertNotNull(verifier.planFor(unrelated), "it can still be applied unverified");
    }

    @Test
    void aSchematronThatMayNotBeReadIsNotCheckableAndIsCheckedWithItsFolder(@TempDir Path rules) throws IOException {
        Path schematron = Files.writeString(rules.resolve("rules.sch"), """
                <sch:schema xmlns:sch="http://purl.oclc.org/dsdl/schematron" queryBinding="xslt2">
                  <sch:pattern><sch:rule context="n"><sch:assert test="number(.) lt 10">n must be small</sch:assert>
                  </sch:rule></sch:pattern></sch:schema>""");
        String xml = "<root>\n  <n>1</n>\n  <n>50</n>\n</root>";
        ValidationProblemFacts problem = new ValidationProblemFacts("Schematron", "error", 3, 0, "n must be small", null,
                null);
        String wrong = "{\"xpath\": \"/root/n[2]\", \"mode\": \"SET_VALUE\", \"replacement\": \"60\"}";
        String right = "{\"xpath\": \"/root/n[2]\", \"mode\": \"SET_VALUE\", \"replacement\": \"6\"}";
        Verification refused = new ProblemFixVerifier(xml, problem, schema, schematron, context).verify(wrong,
                CancelToken.none());
        assertEquals(Verification.Status.NOT_CHECKABLE, refused.status(), refused.toString());

        ToolContext withRules = InAppToolContext.forFiles(List.of(schema.toFile(), schematron.toFile()), List.of(),
                ToolLimits.DEFAULTS);
        ProblemFixVerifier verifier = new ProblemFixVerifier(xml, problem, schema, schematron, withRules);
        assertEquals(Verification.Status.FAILED, verifier.verify(wrong, CancelToken.none()).status());
        assertTrue(verifier.verify(right, CancelToken.none()).verified());
    }

    @Test
    void aValidationThatDoesNotFinishOrDoesNotRunIsNotCheckable() throws IOException {
        String fix = "{\"xpath\": \"/root/n[2]\", \"mode\": \"SET_VALUE\", \"replacement\": \"2\"}";
        ValidationProblemFacts problem = new ValidationProblemFacts("XSD", "error", 3, 10,
                "cvc-datatype-valid.1.2.1: 'x' is not a valid value for 'integer'.", null, null);
        ToolContext noTime = InAppToolContext.forFiles(List.of(schema.toFile()), List.of(),
                new ToolLimits(java.time.Duration.ofNanos(1), 64 * 1024, 64L * 1024 * 1024, 200));
        Verification late = new ProblemFixVerifier(XML, problem, schema, null, noTime).verify(fix, CancelToken.none());
        assertEquals(Verification.Status.NOT_CHECKABLE, late.status(), late.toString());

        Path broken = Files.writeString(temp.resolve("broken.xsd"), "<xs:schema xmlns:xs=\"http://www.w3.org/2001/XMLSchema\">"
                + "<xs:element name=\"root\" type=\"Missing\"/></xs:schema>");
        Verification notRun = new ProblemFixVerifier(XML, problem, broken, null, context).verify(fix, CancelToken.none());
        assertEquals(Verification.Status.NOT_CHECKABLE, notRun.status(), notRun.toString());
    }

    private static ValidationProblemFacts badInteger(String value, int line, int column) {
        return new ValidationProblemFacts("XSD", "error", line, column,
                "cvc-datatype-valid.1.2.1: '" + value + "' is not a valid value for 'integer'.", null, null);
    }

    private static String set(String xpath, String value) {
        return "{\"xpath\": \"" + xpath + "\", \"mode\": \"SET_VALUE\", \"replacement\": \"" + value + "\"}";
    }

    @Test
    void theSameMessageOnAnotherLineDoesNotRejectAFix() {
        String xml = "<root>\n  <n>x</n>\n  <n>x</n>\n  <n>x</n>\n</root>";
        ProblemFixVerifier verifier = new ProblemFixVerifier(xml, badInteger("x", 3, 11), schema, null, context);
        Verification right = verifier.verify(set("/root/n[2]", "2"), CancelToken.none());
        assertTrue(right.verified(), right.toString());
        // the problem the user picked is the one on line 3: fixing its twin does not solve it
        assertEquals(Verification.Status.FAILED, verifier.verify(set("/root/n[1]", "2"), CancelToken.none()).status());
        assertEquals(Verification.Status.FAILED, verifier.verify(set("/root/n[3]", "2"), CancelToken.none()).status());
    }

    @Test
    void aFixThatMovesTheFollowingLinesIsComparedByPosition() {
        String xml = "<root>\n  <n>x</n>\n  <n>x</n>\n  <n>x</n>\n</root>";
        ProblemFixVerifier verifier = new ProblemFixVerifier(xml, badInteger("x", 2, 11), schema, null, context);
        String longer = "{\"xpath\": \"/root/n[1]\", \"mode\": \"REPLACE_FRAGMENT\", "
                + "\"replacement\": \"<n>\\n2\\n</n>\"}";
        assertTrue(verifier.verify(longer, CancelToken.none()).verified());
        // the wrong one, moving the picked problem down by two lines
        ProblemFixVerifier last = new ProblemFixVerifier(xml, badInteger("x", 4, 11), schema, null, context);
        assertEquals(Verification.Status.FAILED, last.verify(longer, CancelToken.none()).status());
    }

    @Test
    void severalProblemsOnOneLineAreToldApartByColumn() {
        String xml = "<root><n>x</n><n>x</n></root>";
        int second = xml.lastIndexOf("</n>") + "</n>".length() + 1;
        ProblemFixVerifier verifier = new ProblemFixVerifier(xml, badInteger("x", 1, second), schema, null, context);
        assertTrue(verifier.verify(set("/root/n[2]", "2"), CancelToken.none()).verified());
        assertEquals(Verification.Status.FAILED, verifier.verify(set("/root/n[1]", "2"), CancelToken.none()).status());
    }

    @Test
    void anotherOccurrenceOfAKnownMessageIsANewProblem() {
        String xml = "<root>\n  <n>y</n>\n  <n>x</n>\n</root>";
        Verification v = new ProblemFixVerifier(xml, badInteger("x", 3, 11), schema, null, context)
                .verify(set("/root/n[2]", "y"), CancelToken.none());
        assertEquals(Verification.Status.FAILED, v.status(), v.toString());
    }

    @Test
    void aDocumentWithMoreProblemsThanAToolAnswerHoldsCanBeFixed() {
        StringBuilder xml = new StringBuilder("<root>\n");
        for (int i = 1; i <= 300; i++) {
            xml.append("<n>x").append(i).append("</n>\n");
        }
        xml.append("</root>");
        Verification first = new ProblemFixVerifier(xml.toString(), badInteger("x1", 2, 0), schema, null, context)
                .verify(set("/root/n[1]", "1"), CancelToken.none());
        assertTrue(first.verified(), first.toString());
        Verification beyond = new ProblemFixVerifier(xml.toString(), badInteger("x290", 291, 0), schema, null, context)
                .verify(set("/root/n[290]", "1"), CancelToken.none());
        assertTrue(beyond.verified(), beyond.toString());
    }
}
