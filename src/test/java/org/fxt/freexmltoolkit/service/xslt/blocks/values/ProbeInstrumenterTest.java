package org.fxt.freexmltoolkit.service.xslt.blocks.values;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;

import org.fxt.freexmltoolkit.service.xslt.blocks.XsltBlockParser;
import org.fxt.freexmltoolkit.service.xslt.blocks.XsltBlockTree;
import org.fxt.freexmltoolkit.service.xslt.blocks.values.ProbeInstrumenter.Instrumented;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/** The copy of a stylesheet with probes: well-formed, the same lines, and probes only where instructions may stand. */
class ProbeInstrumenterTest {

    @ParameterizedTest(name = "{0}")
    @MethodSource("org.fxt.freexmltoolkit.service.xslt.blocks.values.ProbeFeasibilityTest#stylesheets")
    void everyExampleKeepsItsLines(Path file) throws Exception {
        String xslt = Files.readString(file);
        Instrumented copy = ProbeInstrumenter.instrument(XsltBlockParser.parse(xslt));

        assertNull(XsltBlockParser.parse(copy.text()).error(), "well-formed");
        assertFalse(copy.probes().isEmpty());
        String[] before = xslt.split("\n", -1);
        String[] after = copy.text().split("\n", -1);
        assertEquals(before.length, after.length);
        for (int i = 0; i < before.length; i++) {
            assertEquals(before[i], after[i].replaceAll("<([\\w.-]+:)?message[^>]*><([\\w.-]+:)?(variable name=\"fxt-v\"|fxt-probe:p"
                    + "|p xmlns:fxt-probe).*?</([\\w.-]+:)?message>", ""), "line " + (i + 1));
        }
    }

    @Test
    void parametersAndSortsStayInFront() {
        String copy = copy("""
                <xsl:template match="/"><xsl:param name="a"/><xsl:param name="b" select="1"/><x/></xsl:template>
                <xsl:template match="r"><xsl:for-each select="i"><xsl:sort select="."/><xsl:value-of select="."/></xsl:for-each></xsl:template>
                """);
        assertTrue(copy.contains("<xsl:param name=\"a\"/><xsl:param name=\"b\" select=\"1\"/><xsl:message>"), copy);
        assertTrue(copy.contains("<xsl:for-each select=\"i\"><xsl:sort select=\".\"/><xsl:message>"), copy);
    }

    @Test
    void anExpressionOnSeveralLinesIsReportedOnOne() {
        String copy = copy("<xsl:template match='/'><xsl:value-of select='concat(\n  \"a\",\n  \"b\")'/></xsl:template>");
        assertTrue(copy.contains("select='concat(   \"a\",   \"b\")'/><fxt-probe:p"), copy);
    }

    @Test
    void theProbeTakesOverWhatTheExpressionNeeds() {
        String copy = copy("<xsl:template match='/'><xsl:if xmlns:xs='u:x' xpath-default-namespace='u:d' use-when='true()'"
                + " test='a'/></xsl:template>");
        assertTrue(copy.contains("<xsl:message xmlns:xs='u:x' xpath-default-namespace='u:d' use-when='true()'>"), copy);
    }

    @Test
    void whatCanHoldNoInstructionsIsLeftAlone() {
        String source = "<xsl:key name='k' match='a' use='b'/><xsl:variable name='v' select='1'/><xsl:output method='xml'/>";
        assertEquals(sheet(source), copy(source));
    }

    private static String copy(String declarations) {
        XsltBlockTree tree = XsltBlockParser.parse(sheet(declarations));
        assertNull(tree.error());
        return ProbeInstrumenter.instrument(tree).text();
    }

    private static String sheet(String declarations) {
        return "<xsl:stylesheet version=\"3.0\" xmlns:xsl=\"http://www.w3.org/1999/XSL/Transform\">" + declarations
                + "</xsl:stylesheet>";
    }
}
