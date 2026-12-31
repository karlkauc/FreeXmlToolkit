package org.fxt.freexmltoolkit.service.xslt.blocks;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.fxt.freexmltoolkit.service.xslt.blocks.XsltBlockEdits.Place;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** What may stand where, and the reason when it may not. */
class XsltBlockRulesTest {

    private static final String SHEET = """
            <xsl:stylesheet xmlns:xsl="http://www.w3.org/1999/XSL/Transform" xmlns:x="urn:x">
              <xsl:output method="html"/>
              <xsl:variable name="g" select="1"/>
              <xsl:template match="/">
                <xsl:param name="p"/>
                <div><xsl:attribute name="a"/>text<em/></div>
                <xsl:for-each select="A"><xsl:sort select="B"/><li/></xsl:for-each>
                <xsl:choose><xsl:when test="C"/><xsl:otherwise/></xsl:choose>
                <xsl:apply-templates select="D"/>
                <xsl:call-template name="t"><xsl:with-param name="q" select="1"/></xsl:call-template>
                <xsl:value-of select="E"/>
                <xsl:message>m</xsl:message>
                <svg xmlns="urn:svg" xmlns:y="urn:y"><g><y:h/></g></svg>
              </xsl:template>
            </xsl:stylesheet>
            """;

    private final XsltBlockTree tree = XsltBlockParser.parse(SHEET);

    /** Instructions are written with their attribute; {@code -} stands for "allowed". */
    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '`', value = {
            "li               | BEFORE | p             | -",
            "xsl:sort         | BEFORE | p             | 'xsl:sort' must stand before the other content.",
            "li               | AFTER  | sort select=C | 'xsl:sort' must stand before the other content.",
            "xsl:sort         | AFTER  | sort select=C | -",
            "div              | INTO   | sort select=C | 'xsl:sort' cannot stand in 'div'.",
            "div              | AFTER  | param name=r  | 'xsl:param' must stand before the other content.",
            "xsl:param        | AFTER  | param name=r  | -",
            "xsl:param        | BEFORE | p             | 'xsl:param' must stand before the other content.",
            "xsl:stylesheet   | INTO   | param name=r  | -",
            "em               | BEFORE | attribute name=b | An attribute must stand before text and elements.",
            "div              | INTO   | attribute name=b | -",
            "xsl:attribute    | BEFORE | p             | An attribute must stand before text and elements.",
            "xsl:choose       | INTO   | p             | A choice only holds cases ('when' and 'otherwise'), not 'p'.",
            "xsl:choose       | INTO   | when test=1   | -",
            "xsl:otherwise    | AFTER  | when test=1   | 'xsl:otherwise' must stand last.",
            "xsl:when         | AFTER  | otherwise     | A choice can have only one 'otherwise'.",
            "div              | INTO   | when test=1   | 'xsl:when' can only stand in a choice ('choose').",
            "xsl:call-template | INTO  | with-param name=r | -",
            "xsl:apply-templates | INTO | with-param name=r | -",
            "xsl:apply-templates | INTO | p            | 'xsl:apply-templates' only holds parameters and sort keys, not output.",
            "div              | INTO   | with-param name=r | 'xsl:with-param' cannot stand in 'div'.",
            "xsl:stylesheet   | INTO   | template match=A | -",
            "xsl:stylesheet   | INTO   | p             | 'p' cannot stand outside a template.",
            "xsl:stylesheet   | INTO   | if test=1     | 'xsl:if' cannot stand outside a template.",
            "div              | INTO   | template match=A | 'xsl:template' can only stand directly in the stylesheet.",
            "div              | INTO   | output method=xml | 'xsl:output' can only stand directly in the stylesheet.",
            "xsl:value-of     | INTO   | p             | Nothing can be placed inside 'xsl:value-of'.",
            "#text            | INTO   | p             | Nothing can be placed inside 'text'.",
            "xsl:message      | INTO   | p             | 'xsl:message' is shown as code; edit its source instead.",
            "xsl:variable     | INTO   | p             | 'xsl:variable' takes its value from 'select' or from its content, not from both.",
            "xsl:stylesheet   | AFTER  | p             | The stylesheet itself cannot be changed this way.",
            "li               | AFTER  | z:p           | The prefix 'z' is not declared.",
            "li               | AFTER  | x:p           | -",
            "li               | AFTER  | xsl:if        | 'xsl:if' would be an XSLT instruction, not an output element.",
            "li               | AFTER  | 1p            | '1p' is not a valid name.",
    })
    void insert(String target, Place place, String block, String expected) {
        assertEquals(expected.equals("-") ? Optional.empty() : Optional.of(expected),
                XsltBlockRules.insert(tree, find(target), place, block(block)));
    }

    @Test
    void insertedSourceHasToBeWellFormed() {
        assertEquals(Optional.of("The start tag of 'p' is not closed."), XsltBlockRules.insert(tree, find("li"), Place.AFTER,
                NewBlock.code("<p")));
        assertEquals(Optional.of("The element 'p' has no end tag."), XsltBlockRules.insert(tree, find("li"), Place.AFTER,
                NewBlock.code("<p><b/>")));
        assertEquals(Optional.of("The end tag 'p' has no start tag."), XsltBlockRules.insert(tree, find("li"), Place.AFTER,
                NewBlock.code("</p>")));
        assertEquals(Optional.of("There is nothing to insert."), XsltBlockRules.insert(tree, find("li"), Place.AFTER,
                NewBlock.code("  ")));
        assertEquals(Optional.of("The text holds a character that is not allowed in XML."),
                XsltBlockRules.insert(tree, find("li"), Place.AFTER, NewBlock.text("\u0001")));
        assertEquals(Optional.of("The prefix 'z' is not declared."),
                XsltBlockRules.insert(tree, find("li"), Place.AFTER, NewBlock.code("<p><q z:a='1'/></p>")));
        assertEquals(Optional.empty(),
                XsltBlockRules.insert(tree, find("li"), Place.AFTER, NewBlock.code("<p xmlns:z='urn:z'><q z:a='1'/></p><p/>")));
    }

    @Test
    void move() {
        assertEquals(Optional.of("A block cannot be moved into itself."),
                XsltBlockRules.move(tree, List.of(find("div")), find("em"), Place.AFTER));
        assertEquals(Optional.of("A choice needs at least one case; delete the whole choice instead."),
                XsltBlockRules.move(tree, List.of(find("xsl:when")), find("xsl:choose"), Place.INTO));
        assertEquals(Optional.of("The prefix 'y' is not declared there or means something else."),
                XsltBlockRules.move(tree, List.of(find("y:h")), find("div"), Place.INTO));
        assertEquals(Optional.of("The default namespace is a different one there."),
                XsltBlockRules.move(tree, List.of(find("g")), find("div"), Place.INTO));
        assertEquals(Optional.of("The default namespace is a different one there."),
                XsltBlockRules.move(tree, List.of(find("li")), find("g"), Place.INTO));
        assertEquals(Optional.empty(), XsltBlockRules.move(tree, List.of(find("svg")), find("div"), Place.INTO));
        assertEquals(Optional.empty(), XsltBlockRules.move(tree, List.of(find("xsl:value-of")), find("g"), Place.INTO));
    }

    @Test
    void delete() {
        assertEquals(Optional.of("A choice needs at least one case; delete the whole choice instead."),
                XsltBlockRules.delete(tree, List.of(find("xsl:when"))));
        assertEquals(Optional.empty(), XsltBlockRules.delete(tree, List.of(find("xsl:otherwise"))));
        assertEquals(Optional.empty(), XsltBlockRules.delete(tree, List.of(find("xsl:when"), find("xsl:otherwise"))));
    }

    @Test
    void duplicate() {
        assertEquals(Optional.of("A choice can have only one 'otherwise'."), XsltBlockRules.duplicate(tree, find("xsl:otherwise")));
        assertEquals(Optional.empty(), XsltBlockRules.duplicate(tree, find("xsl:when")));
    }

    @Test
    void wrapAndUnwrap() {
        NewBlock loop = NewBlock.loop("A");
        assertEquals(Optional.of("Only blocks that stand next to each other can be wrapped."),
                XsltBlockRules.wrap(tree, List.of(find("div"), find("xsl:choose")), loop));
        assertEquals(Optional.of("'xsl:param' cannot stand in 'xsl:for-each'."),
                XsltBlockRules.wrap(tree, List.of(find("xsl:param")), loop));
        assertEquals(Optional.of("A choice only holds cases ('when' and 'otherwise'), not 'xsl:for-each'."),
                XsltBlockRules.wrap(tree, List.of(find("xsl:when")), loop));
        assertEquals(Optional.of("'xsl:for-each' cannot stand outside a template."),
                XsltBlockRules.wrap(tree, List.of(find("xsl:variable")), loop));
        assertEquals(Optional.empty(), XsltBlockRules.wrap(tree, List.of(find("xsl:attribute")), NewBlock.condition("A")));

        assertEquals(Optional.empty(), XsltBlockRules.unwrap(tree, find("xsl:for-each")));
        assertEquals(Optional.of("'xsl:when' can only stand in a choice ('choose')."),
                XsltBlockRules.unwrap(tree, find("xsl:choose")));
        assertEquals(Optional.of("'xsl:with-param' cannot stand in 'xsl:template'."),
                XsltBlockRules.unwrap(tree, find("xsl:call-template")));
        assertEquals(Optional.of("'svg' declares a namespace that its content may need."),
                XsltBlockRules.unwrap(tree, find("svg")));
        assertEquals(Optional.of("'li' has no content that can take its place."), XsltBlockRules.unwrap(tree, find("li")));
    }

    @Test
    void namesAttributesAndText() {
        assertEquals(Optional.of("'a b' is not a valid name."), XsltBlockRules.rename(tree, find("li"), "a b"));
        assertEquals(Optional.of("The prefix 'z' is not declared."), XsltBlockRules.rename(tree, find("li"), "z:a"));
        assertEquals(Optional.of("'xsl:if' would be an XSLT instruction, not an output element."),
                XsltBlockRules.rename(tree, find("li"), "xsl:if"));
        assertEquals(Optional.of("'xsl:for-each' has no name."), XsltBlockRules.rename(tree, find("xsl:for-each"), "a"));
        assertEquals(Optional.empty(), XsltBlockRules.rename(tree, find("xsl:attribute"), "{$name}"));
        assertEquals(Optional.of("Text and comments have no attributes."),
                XsltBlockRules.setAttribute(tree, find("#text"), "a", "1"));
        assertEquals(Optional.of("'div' has no text of its own."), XsltBlockRules.setText(tree, find("div"), "a"));
        assertEquals(Optional.of("'xsl:param' must stand before the other content."),
                XsltBlockRules.setText(tree, find("xsl:message"), "<xsl:param name='z'/>"));
        assertTrue(XsltBlockRules.setText(tree, find("xsl:message"), "<xsl:message>").isPresent());
    }

    /** An old mistake in a parent does not block edits beside it. */
    @Test
    void onlyTheEditedBlocksCount() {
        XsltBlockTree wrong = XsltBlockParser.parse("<xsl:stylesheet xmlns:xsl='http://www.w3.org/1999/XSL/Transform'>"
                + "<xsl:template name='t'><p/><xsl:param name='late'/><q/></xsl:template></xsl:stylesheet>");
        XsltBlock last = wrong.root().children().getFirst().children().getLast();
        assertEquals(Optional.empty(), XsltBlockRules.insert(wrong, last, Place.AFTER, NewBlock.element("r")));
    }

    private static NewBlock block(String text) {
        if (text.startsWith("xsl:") || text.matches("(\\w:)?1?p")) {
            return NewBlock.element(text);
        }
        String[] parts = text.split("[ =]");
        return NewBlock.instruction(parts[0], parts.length == 1 ? Map.of() : Map.of(parts[1], parts[2]));
    }

    private XsltBlock find(String name) {
        List<XsltBlock> found = new ArrayList<>();
        collect(tree.root(), name, found);
        return found.getFirst();
    }

    private static void collect(XsltBlock block, String name, List<XsltBlock> found) {
        if (block.name().equals(name)) {
            found.add(block);
        }
        block.children().forEach(child -> collect(child, name, found));
    }
}
