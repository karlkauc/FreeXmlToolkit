package org.fxt.freexmltoolkit.service.xslt;

import static org.junit.jupiter.api.Assertions.*;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

/** {@link StylesheetIndex}: declarations and uses across a stylesheet and its modules. */
class StylesheetIndexTest {

    @Test
    void declarationsAndUsesAcrossModules() {
        Map<String, String> modules = new LinkedHashMap<>();
        modules.put("main.xsl", """
                <xsl:stylesheet xmlns:xsl="http://www.w3.org/1999/XSL/Transform" xmlns:f="urn:f" version="3.0">
                  <xsl:variable name="rate" select="0.2"/>
                  <xsl:key name="byId" match="item" use="@id"/>
                  <xsl:template match="/" >
                    <xsl:apply-templates select="key('byId', 'a')" mode="m"/>
                    <xsl:value-of select="f:net(1) * $rate"/>
                  </xsl:template>
                  <xsl:template match="item" mode="m #default" priority="1"/>
                  <xsl:function name="f:net"><xsl:param name="x"/><xsl:sequence select="$x"/></xsl:function>
                </xsl:stylesheet>
                """);
        modules.put("lib.xsl", """
                <xsl:stylesheet xmlns:xsl="http://www.w3.org/1999/XSL/Transform" version="3.0">
                  <xsl:template name="t"><p>{$rate}</p></xsl:template>
                  <xsl:template match="*" mode="#all"/>
                </xsl:stylesheet>
                """);
        StylesheetIndex index = StylesheetIndex.of(modules);

        assertEquals(4, index.templates().size());
        assertEquals(List.of("m", "#default"), index.templates().get(1).modes());
        assertEquals(2, index.rulesInMode("m").size(), "item in m, and the #all rule");
        assertEquals(3, index.rulesInMode("#default").size());
        assertEquals(1, index.namedTemplates("t").size());
        assertEquals(new StylesheetIndex.Location("lib.xsl", 2), index.namedTemplates("t").get(0).at());

        assertEquals(1, index.declarations("variable", "rate").size());
        assertTrue(index.declarations("param", "x").isEmpty(), "a function's parameter is not global");
        assertEquals(2, index.references("variable", "rate").size(), "an expression and a text value template");
        assertEquals(1, index.references("function", "f:net").size());
        assertEquals(1, index.references("key", "byId").size());
        assertEquals(1, index.references("apply-templates", "m").size());
    }

    @Test
    void aModuleThatIsNotWellFormedContributesWhatWasRead() {
        StylesheetIndex index = StylesheetIndex.of(Map.of("bad.xsl", """
                <xsl:stylesheet xmlns:xsl="http://www.w3.org/1999/XSL/Transform">
                  <xsl:template name="ok"/>
                  <xsl:template name="broken">
                """));
        assertEquals(2, index.templates().size());
    }
}
