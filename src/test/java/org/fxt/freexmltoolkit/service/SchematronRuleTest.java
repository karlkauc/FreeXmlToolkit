package org.fxt.freexmltoolkit.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Optional;

import org.junit.jupiter.api.Test;

/** A rule of one schema is added to another one, whose own text stays as it is. */
class SchematronRuleTest {

    private static final String NS = "http://purl.oclc.org/dsdl/schematron";
    private static final String RULE = """
            <!-- wrong-example: /f:fund/f:share[1]/@w := 90 -->
            <schema xmlns="http://purl.oclc.org/dsdl/schematron" queryBinding="xslt2">
              <title>t</title><ns prefix="f" uri="urn:f"/><let name="limit" value="100"/>
              <pattern id="weights"><rule context="f:fund[count(f:share) &gt; 0 and @a != &quot;x&quot;]">
                <assert test="sum(f:share/@w) = $limit">Sum is <value-of select="sum(f:share/@w)"/> &amp; not 100</assert>
              </rule></pattern>
            </schema>""";

    private static final String TARGET = """
            <?xml version="1.0"?>
            <!-- mine -->
            <sch:schema xmlns:sch="http://purl.oclc.org/dsdl/schematron" queryBinding="xslt2">
              <sch:title>Mine</sch:title>
              <sch:ns prefix="x" uri="urn:x"/>
              <sch:let name="one" value="1"/>
              <sch:phase id="p"><sch:active pattern="a"/></sch:phase>
              <sch:pattern id="a"><sch:rule context="x:a"><sch:assert test="$one">m</sch:assert></sch:rule></sch:pattern>
              <sch:diagnostics><sch:diagnostic id="d">d</sch:diagnostic></sch:diagnostics>
            </sch:schema>
            """;

    private static SchematronRule rule(String text) throws Exception {
        return SchematronRule.parse(text);
    }

    @Test
    void theRuleIsAddedWithThePrefixOfTheOtherSchema() throws Exception {
        SchematronRule rule = rule(RULE);
        assertEquals(java.util.List.of(), rule.notAllowed());
        assertEquals(new SchematronRule.WrongExample("/f:fund/f:share[1]/@w", "90"), rule.wrongExample());
        assertFalse(SchematronRule.withoutExample(RULE).contains("wrong-example"));
        String merged = rule.addTo(TARGET);
        assertEquals(Optional.empty(), SchematronServiceImpl.compileError(merged, TARGET, null), merged);
        int ns = merged.indexOf("<sch:ns prefix=\"f\" uri=\"urn:f\"/>");
        int let = merged.indexOf("<sch:let name=\"limit\"");
        int pattern = merged.indexOf("<sch:pattern id=\"weights\">");
        assertTrue(merged.indexOf("urn:x") < ns && ns < let && let < merged.indexOf("<sch:phase"), merged);
        assertTrue(merged.indexOf("<sch:pattern id=\"a\"") < pattern && pattern < merged.indexOf("<sch:diagnostics"), merged);
        String without = merged.replaceFirst("\n  <sch:ns prefix=\"f\"[^\n]*", "").replaceFirst("\n  <sch:let name=\"limit\"[^\n]*", "")
                .replaceFirst("(?s)\n  <sch:pattern id=\"weights\">.*?</sch:pattern>", "");
        assertEquals(TARGET, without, "nothing else changed");
        assertTrue(SchematronRule.hasPhases(merged));
    }

    @Test
    void anAddedRuleReportsTheSame() throws Exception {
        String empty = "<schema xmlns=\"" + NS + "\"><ns prefix=\"f\" uri=\"urn:f\"/></schema>";
        String merged = rule(RULE).addTo(empty);
        String xml = "<fund xmlns=\"urn:f\" a=\"y\"><share w=\"40\"/><share w=\"50\"/></fund>";
        var run = SchematronServiceImpl.runIsolated(xml, merged);
        assertTrue(run.ran(), run + merged);
        assertEquals("Sum is 90 & not 100", run.findings().getFirst().message());
        assertEquals(1, merged.split("prefix=\"f\"", -1).length - 1, "a known namespace is not declared twice");
    }

    @Test
    void whatClashesIsRefused() throws Exception {
        SchematronRule rule = rule(RULE);
        assertThrows(SchematronRule.NotMergeableException.class, () -> rule.addTo(TARGET.replace("prefix=\"x\"", "prefix=\"f\"")));
        assertThrows(SchematronRule.NotMergeableException.class, () -> rule.addTo(TARGET.replace("\"one\"", "\"limit\"")));
        assertThrows(SchematronRule.NotMergeableException.class, () -> rule.addTo(TARGET.replace("id=\"d\"", "id=\"weights\"")));
        assertThrows(SchematronRule.NotMergeableException.class, () -> rule.addTo("<a/>"));
        assertThrows(SchematronRule.NotMergeableException.class, () -> rule.addTo("<a"));
        assertThrows(SchematronRule.NotMergeableException.class, () -> rule.addTo("<schema xmlns=\"" + NS + "\"/>"));
    }

    @Test
    void moreThanRulesIsNamed() throws Exception {
        String start = "<sch:schema xmlns:sch=\"" + NS + "\" xmlns:xsl=\"http://www.w3.org/1999/XSL/Transform\" xmlns:q=\"q\"";
        for (String part : new String[] {"<sch:include href=\"a\"/>", "<sch:extends href=\"a\"/>", "<xsl:function name=\"q:a\"/>",
            "<sch:let name=\"a\"><xsl:text/></sch:let>", "<sch:pattern documents=\"'a'\" q:use-when=\"1\"/>", "<sch:phase id=\"a\"/>"}) {
            assertEquals(1, rule(start + ">" + part + "</sch:schema>").notAllowed().size(), part);
        }
        assertEquals(1, rule(start + " defaultPhase=\"a\"/>").notAllowed().size());
        assertEquals(2, rule("<schema/>").notAllowed().size() + 1);
    }
}
