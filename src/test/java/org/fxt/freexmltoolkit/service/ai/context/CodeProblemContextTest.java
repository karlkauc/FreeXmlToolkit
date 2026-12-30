package org.fxt.freexmltoolkit.service.ai.context;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class CodeProblemContextTest {

    private static final String XSLT = """
            <xsl:stylesheet version="3.0" xmlns:xsl="http://www.w3.org/1999/XSL/Transform" xmlns:f="urn:f">
              <!-- SECRET comment -->
              <xsl:include href="/home/somebody/lib/common.xsl"/>
              <xsl:variable name="total" select="'FAR-AWAY-VALUE'"/>
              <xsl:function name="f:sum" as="xs:integer"><xsl:sequence select="1"/></xsl:function>
            %s
              <xsl:template match="/"><xsl:value-of select="$totl"/></xsl:template>
            </xsl:stylesheet>""".formatted("\n".repeat(40));

    private static final ValidationProblemFacts PROBLEM = new ValidationProblemFacts("XSLT", "error", 47, 40,
            "Variable $totl has not been declared", "XPST0008", null);

    private static AiContext at(DataLevel level) {
        return new ContextBuilder(level, ContextBudget.DEFAULT).forCodeProblem(XSLT, "XSLT stylesheet", PROBLEM);
    }

    @Test
    void theRequestHoldsTheErrorItsPlaceAndWhatIsDeclared() {
        String text = at(DataLevel.EXCERPTS).userText();
        assertTrue(text.contains("XPST0008: Variable $totl"), text);
        assertTrue(text.contains("select=\"$totl\""), "the line itself: " + text);
        assertTrue(text.contains("variable name=\"total\""), "a name far from the error: " + text);
        assertTrue(text.contains("function name=\"f:sum\" as=\"xs:integer\""), text);
        assertTrue(text.contains("include href=\"common.xsl\""), "file name only: " + text);
        assertFalse(text.contains("somebody"), text);
        assertFalse(text.contains("FAR-AWAY-VALUE"), "declarations have no values: " + text);
        assertFalse(text.contains("SECRET"), text);
    }

    @Test
    void belowExcerptsNoRequestIsBuilt() {
        assertThrows(IllegalStateException.class, () -> at(DataLevel.STRUCTURE));
        assertThrows(IllegalStateException.class, () -> at(DataLevel.SCHEMA));
    }

    @Test
    void theInstructionsAskForACorrectionNotForSilence() {
        String system = at(DataLevel.EXCERPTS).systemPrompt();
        assertTrue(system.contains("smallest change to the XSLT stylesheet"), system);
        assertTrue(system.contains("do not remove"), system);
    }
}
