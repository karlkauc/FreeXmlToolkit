package org.fxt.freexmltoolkit.service.xslt.blocks;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.fxt.freexmltoolkit.service.xslt.blocks.XsltBlockField.Type;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/** What can be edited in a row, and the text an edit writes. */
class XsltBlockFieldTest {

    private XsltBlockViewState state;

    @Test
    void aRowOffersItsNamesAndExpressionsFromLeftToRight() {
        rows("<td><xsl:value-of select='Name'/></td>");
        assertEquals(List.of("NAME td", "EXPRESSION Name"), fields(0));
        assertEquals("Name", main(0).value());

        rows("<xsl:variable name='v' select='1'/>");
        assertEquals(List.of("NAME v", "EXPRESSION 1"), fields(0));
        rows("<xsl:call-template name='t'/>");
        assertEquals(List.of("NAME t"), fields(0));
        rows("some <b/>");
        assertEquals("TEXT", fields(0).getFirst().split(" ")[0]);
    }

    @Test
    void aSortKeyWithoutASelectSortsByTheItemItself() {
        rows("<xsl:for-each select='A'><xsl:sort/><b/></xsl:for-each>");
        assertEquals(List.of("EXPRESSION A", "EXPRESSION ."), fields(0));
        assertTrue(write(field(0, 1), "Name").contains("<xsl:sort select=\"Name\"/>"));
    }

    @Test
    void anEditChangesOnlyItsValue() {
        rows("<p><xsl:value-of select=\"a &lt; 1\"/></p>");
        assertEquals("a < 1", main(0).value());
        assertEquals(state.tree().text().replace("a &lt; 1", "a &lt; 2"), write(main(0), "a < 2"));
        assertEquals(state.tree().text().replace("<p>", "<li>").replace("</p>", "</li>"), write(field(0, 0), "li"));
        assertTrue(field(0, 0).blocked(state.tree(), "a b").isPresent());
        assertFalse(main(0).blocked(state.tree(), "a <").isPresent(), "a mistake in an expression can be written");
    }

    @Test
    void sourceIsShownWithoutTheIndentationAroundIt() {
        rows("<xsl:message>\n      <a/>\n    </xsl:message>");
        XsltBlockField code = main(0);
        assertEquals(Type.CODE, code.type());
        assertEquals("<xsl:message>\n  <a/>\n</xsl:message>", code.value());
        assertEquals(state.tree().text().replace("<a/>", "<b/>"), write(code, code.value().replace("<a/>", "<b/>")));
    }

    @ParameterizedTest
    @MethodSource("org.fxt.freexmltoolkit.service.xslt.blocks.XsltBlockParserExamplesTest#stylesheets")
    void writingTheValueShownChangesNothing(Path file) throws Exception {
        state = new XsltBlockViewState();
        state.show(XsltBlockParser.parse(Files.readString(file)));
        int seen = 0;
        for (XsltBlock scope : state.scopes()) {
            state.setScope(scope);
            for (BlockRow row : state.rows()) {
                for (XsltBlockField field : XsltBlockField.of(state.tree(), row)) {
                    if (field.type() == Type.NAME || field.type() == Type.CODE || field.attribute() != null) {
                        if (field.blocked(state.tree(), field.value()).isEmpty() && !isImplied(field)) {
                            assertEquals(state.tree().text(), write(field, field.value()),
                                    () -> file + " line " + field.block().line() + " " + field.type());
                            seen++;
                        }
                    }
                }
            }
        }
        assertTrue(seen > 0);
    }

    private static boolean isImplied(XsltBlockField field) {
        return field.attribute() != null && field.block().attribute(field.attribute()).isEmpty();
    }

    private String write(XsltBlockField field, String value) {
        return field.edit(state.tree(), value).plan().applyTo(state.tree().text());
    }

    private XsltBlockField main(int row) {
        return XsltBlockField.main(state.tree(), state.rows().get(row)).orElseThrow();
    }

    private XsltBlockField field(int row, int index) {
        return XsltBlockField.of(state.tree(), state.rows().get(row)).get(index);
    }

    private List<String> fields(int row) {
        return XsltBlockField.of(state.tree(), state.rows().get(row)).stream().map(f -> f.type() + " " + f.value()).toList();
    }

    private void rows(String content) {
        state = new XsltBlockViewState();
        state.show(XsltBlockParser.parse("""
                <xsl:stylesheet xmlns:xsl="http://www.w3.org/1999/XSL/Transform" version="3.0">
                  <xsl:template match="/">
                    %s
                  </xsl:template>
                </xsl:stylesheet>
                """.formatted(content)));
    }
}
