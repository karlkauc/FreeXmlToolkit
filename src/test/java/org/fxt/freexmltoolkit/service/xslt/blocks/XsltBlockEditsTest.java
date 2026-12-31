package org.fxt.freexmltoolkit.service.xslt.blocks;

import static org.fxt.freexmltoolkit.service.xslt.blocks.XsltBlockEdits.Place.AFTER;
import static org.fxt.freexmltoolkit.service.xslt.blocks.XsltBlockEdits.Place.BEFORE;
import static org.fxt.freexmltoolkit.service.xslt.blocks.XsltBlockEdits.Place.INTO;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import org.fxt.freexmltoolkit.service.xslt.blocks.XsltBlockEdits.Edit;
import org.junit.jupiter.api.Test;

/** The text each block operation writes. The sources are the content of a template, indented by four blanks. */
class XsltBlockEditsTest {

    private static final String HEAD = """
            <xsl:stylesheet version="3.0" xmlns:xsl="http://www.w3.org/1999/XSL/Transform" xmlns:x="urn:x">
                <xsl:template match="/">
            """;
    private static final String TAIL = """
                </xsl:template>
            </xsl:stylesheet>
            """;

    private XsltBlockTree tree;
    private String selected;

    // ----- attributes, text, names ------------------------------------------

    @Test
    void anAttributeIsChangedInPlace() {
        assertEquals("<p a='1' b=\"x &lt; &quot;y&quot;\"/>",
                inline("<p a='1' b=\"2\"/>", t -> XsltBlockEdits.setAttribute(t, find("p"), "b", "x < \"y\"")));
        assertEquals("<p a='it&apos;s'/>", inline("<p a='1'/>", t -> XsltBlockEdits.setAttribute(t, find("p"), "a", "it's")));
        assertEquals("p", selected);
    }

    @Test
    void referencesOutsideTheChangeStayAsWritten() {
        assertEquals("<xsl:if test=\"a &gt; 1 and b &#60; 3\"/>", inline("<xsl:if test=\"a &gt; 1 and b &#60; 2\"/>",
                t -> XsltBlockEdits.setAttribute(t, find("xsl:if"), "test", "a > 1 and b < 3")));
        assertEquals("<p>5 &#8364; and more</p>",
                inline("<p>5 &#8364;</p>", t -> XsltBlockEdits.setText(t, find("#text"), "5 € and more")));
    }

    @Test
    void anAttributeIsAddedAndRemoved() {
        assertEquals("<p a='1' c=\"3\"/>", inline("<p a='1'/>", t -> XsltBlockEdits.setAttribute(t, find("p"), "c", "3")));
        assertEquals("<p c=\"3\">x</p>", inline("<p>x</p>", t -> XsltBlockEdits.setAttribute(t, find("p"), "c", "3")));
        assertEquals("<p b=\"2\"/>", inline("<p a=\"1\" b=\"2\"/>", t -> XsltBlockEdits.setAttribute(t, find("p"), "a", null)));
        assertEquals("<p a=\"1\"/>", inline("<p a=\"1\" b=\"2\"/>", t -> XsltBlockEdits.setAttribute(t, find("p"), "b", null)));
    }

    @Test
    void theSameValueChangesNothing() {
        parse("<q a='b[1]'/>");
        assertTrue(XsltBlockEdits.setAttribute(tree, find("q"), "a", "b[1]").plan().isEmpty());
        parse("<p a=\"&#65;\">&#66;<![CDATA[<c>]]></p>");
        assertTrue(XsltBlockEdits.setAttribute(tree, find("p"), "a", "A").plan().isEmpty());
        assertTrue(XsltBlockEdits.setText(tree, find("#text"), "B<c>").plan().isEmpty());
        assertTrue(XsltBlockEdits.rename(tree, find("p"), "p").plan().isEmpty());
    }

    @Test
    void textKeepsTheWhiteSpaceAroundIt() {
        assertEquals("        <p>\n          a &amp; b]]&gt;\n        </p>\n", lines("        <p>\n          old\n        </p>\n",
                t -> XsltBlockEdits.setText(t, find("#text"), "a & b]]>")));
        assertEquals("<xsl:text>new</xsl:text>", inline("<xsl:text/>", t -> XsltBlockEdits.setText(t, find("xsl:text"), "new")));
        assertEquals("<!-- new --><p/>", inline("<!-- old --><p/>", t -> XsltBlockEdits.setText(t, find("#comment"), " new ")));
    }

    @Test
    void blankTextBecomesXslText() {
        assertEquals("<p><xsl:text> </xsl:text></p>", inline("<p>a</p>", t -> XsltBlockEdits.setText(t, find("#text"), " ")));
    }

    @Test
    void aCdataEndStaysEscapedWhereverTheChangeIs() {
        assertEquals("<p>a]]&gt;b</p>", inline("<p>a]]b</p>", t -> XsltBlockEdits.setText(t, find("#text"), "a]]>b")));
        assertEquals("<p>a]]&gt;b</p>", inline("<p>a&gt;b</p>", t -> XsltBlockEdits.setText(t, find("#text"), "a]]>b")));
    }

    @Test
    void codeIsReplacedAsSource() {
        assertEquals("<xsl:message>b</xsl:message>", inline("<xsl:message>a</xsl:message>",
                t -> XsltBlockEdits.setText(t, find("xsl:message"), "<xsl:message>b</xsl:message>")));
        parse("<xsl:message/>");
        blocked(() -> XsltBlockEdits.setText(tree, find("xsl:message"), "<xsl:message>"));
    }

    @Test
    void renamesTheTagsOrTheNameAttribute() {
        assertEquals("<x:q a=\"1\"><p/></x:q>", inline("<p a=\"1\"><p/></p>", t -> XsltBlockEdits.rename(t, find("p"), "x:q")));
        assertEquals("<q/>", inline("<p/>", t -> XsltBlockEdits.rename(t, find("p"), "q")));
        assertEquals("<xsl:variable name=\"w\"/>",
                inline("<xsl:variable name=\"v\"/>", t -> XsltBlockEdits.rename(t, find("xsl:variable"), "w")));
    }

    // ----- insert -----------------------------------------------------------

    @Test
    void aBlockOnItsOwnLineGetsANeighbourOnItsOwnLine() {
        String source = "        <p/>\n";
        assertEquals("        <xsl:value-of select=\"A\"/>\n        <p/>\n",
                lines(source, t -> XsltBlockEdits.insert(t, find("p"), BEFORE, NewBlock.value("A"))));
        assertEquals("xsl:value-of", selected);
        assertEquals("        <p/>\n        <xsl:value-of select=\"A\"/>\n",
                lines(source, t -> XsltBlockEdits.insert(t, find("p"), AFTER, NewBlock.value("A"))));
        assertEquals("xsl:value-of", selected);
    }

    @Test
    void aBlockWithinALineGetsItsNeighbourInTheLine() {
        assertEquals("<b/><xsl:text> </xsl:text><i/>",
                inline("<b/><i/>", t -> XsltBlockEdits.insert(t, find("b"), AFTER, NewBlock.text(" "))));
        assertEquals("a<xsl:text>b</xsl:text>",
                inline("a", t -> XsltBlockEdits.insert(t, find("#text"), AFTER, NewBlock.text("b"))));
        assertEquals("xsl:text", selected);
    }

    @Test
    void anEmptyParentIsOpened() {
        assertEquals("        <div>\n            <xsl:for-each select=\"A\">\n                <q/>\n            </xsl:for-each>\n        </div>\n",
                lines("        <div/>\n", t -> XsltBlockEdits.insert(t, find("div"), INTO,
                        NewBlock.loop("A", NewBlock.element("q")))));
        assertEquals("xsl:for-each", selected);
        assertEquals("<div><q/></div>",
                inline("<div></div>", t -> XsltBlockEdits.insert(t, find("div"), INTO, NewBlock.element("q"))));
        assertEquals("        <div>\n            <q/>\n        </div>\n", lines("        <div>\n        </div>\n",
                t -> XsltBlockEdits.insert(t, find("div"), INTO, NewBlock.element("q"))));
        assertEquals("q", selected);
    }

    @Test
    void insideAParentABlockGoesWhereItBelongs() {
        String loop = "<xsl:for-each select=\"A\"><xsl:sort select=\"B\"/><p/></xsl:for-each>";
        assertEquals("<xsl:for-each select=\"A\"><xsl:sort select=\"B\"/><xsl:sort select=\"C\"/><p/></xsl:for-each>",
                inline(loop, t -> XsltBlockEdits.insert(t, find("xsl:for-each"), INTO,
                        NewBlock.instruction("sort", Map.of("select", "C")))));
        assertEquals("<xsl:param name=\"p\"/><!-- c --><q/>", inline("<!-- c --><q/>", t -> XsltBlockEdits.insert(t,
                find("xsl:template"), INTO, NewBlock.instruction("param", Map.of("name", "p")))));
        assertEquals("<p><xsl:attribute name=\"a\"/>x</p>", inline("<p>x</p>", t -> XsltBlockEdits.insert(t, find("p"), INTO,
                NewBlock.instruction("attribute", Map.of("name", "a")))));
        assertEquals("<xsl:choose><xsl:when test=\"A\"/><xsl:when test=\"B\"/><xsl:otherwise/></xsl:choose>",
                inline("<xsl:choose><xsl:when test=\"A\"/><xsl:otherwise/></xsl:choose>", t -> XsltBlockEdits.insert(t,
                        find("xsl:choose"), INTO, NewBlock.instruction("when", Map.of("test", "B")))));
    }

    @Test
    void copiedSourceIsIndentedForItsNewPlaceButItsTextIsNot() {
        String copied = "<div>\n    <pre>a\n    b</pre>\n    <p\n      a=\"1\"/>\n</div>\n";
        assertEquals("        <q/>\n        <div>\n            <pre>a\n    b</pre>\n            <p\n              a=\"1\"/>\n        </div>\n",
                lines("        <q/>\n", t -> XsltBlockEdits.insert(t, find("q"), AFTER, NewBlock.code(copied))));
        // cut from a deeper place: the end tag shows the old indentation
        assertEquals("        <q/>\n        <div>\n          <p/>\n        </div>\n", lines("        <q/>\n",
                t -> XsltBlockEdits.insert(t, find("q"), AFTER, NewBlock.code("<div>\n                  <p/>\n                </div>"))));
    }

    @Test
    void theStyleOfTheStylesheetIsUsed() {
        String source = "<t:transform version='3.0' xmlns:t='http://www.w3.org/1999/XSL/Transform'>\r\n\t<t:template match='/'>\r\n"
                + "\t\t<p/>\r\n\t</t:template>\r\n</t:transform>";
        tree = XsltBlockParser.parse(source);
        Edit edit = XsltBlockEdits.insert(tree, find("p"), INTO, NewBlock.condition("A = 'x'", NewBlock.text("y")));
        assertEquals(source.replace("<p/>", "<p>\r\n\t\t\t<t:if test='A = &apos;x&apos;'>\r\n\t\t\t\t<t:text>y</t:text>\r\n"
                + "\t\t\t</t:if>\r\n\t\t</p>"), edit.plan().applyTo(source));
    }

    // ----- delete, duplicate ------------------------------------------------

    @Test
    void deletingTakesTheLinesWithIt() {
        String source = "        <p/>\n        <q>\n            <a/><b/>\n        </q>\n        <r/>\n";
        assertEquals("        <p/>\n        <r/>\n", lines(source, t -> XsltBlockEdits.delete(t, List.of(find("q")))));
        assertEquals("r", selected);
        assertEquals("        <p/>\n        <q>\n            <a/>\n        </q>\n        <r/>\n",
                lines(source, t -> XsltBlockEdits.delete(t, List.of(find("b")))));
        assertEquals("a", selected);
        assertEquals("        <p/>\n        <q/>\n        <r/>\n",
                lines(source, t -> XsltBlockEdits.delete(t, List.of(find("a"), find("b")))));
        assertEquals("q", selected);
        assertEquals("        <q>\n            <a/><b/>\n        </q>\n",
                lines(source, t -> XsltBlockEdits.delete(t, List.of(find("r"), find("p")))));
    }

    @Test
    void deletingEveryBranchDeletesTheChoice() {
        assertEquals("<p/>", inline("<xsl:choose><xsl:when test=\"A\"/><xsl:otherwise/></xsl:choose><p/>",
                t -> XsltBlockEdits.delete(t, List.of(find("xsl:when"), find("xsl:otherwise")))));
    }

    @Test
    void aCopyStandsBehindItsOriginal() {
        assertEquals("        <p>\n          a\n        </p>\n        <p>\n          a\n        </p>\n",
                lines("        <p>\n          a\n        </p>\n", t -> XsltBlockEdits.duplicate(t, find("p"))));
        assertEquals("p", selected);
    }

    // ----- move -------------------------------------------------------------

    @Test
    void movingChangesOnlyTheIndentation() {
        String source = "        <a>\n            <b x=\"1\"\n               y=\"2\">\n                <!-- c -->\n\n                <xsl:text>\n"
                + "                t</xsl:text>\n            </b>\n        </a>\n        <d/>\n";
        assertEquals("        <a/>\n        <d/>\n        <b x=\"1\"\n           y=\"2\">\n            <!-- c -->\n\n            <xsl:text>\n"
                + "                t</xsl:text>\n        </b>\n",
                lines(source, t -> XsltBlockEdits.move(t, List.of(find("b")), find("d"), AFTER)));
        assertEquals("b", selected);
    }

    @Test
    void severalBlocksMoveTogetherInDocumentOrder() {
        String source = "        <a/>\n        <b/>\n        <c/>\n        <d/>\n";
        assertEquals("        <b/>\n        <a/>\n        <c/>\n        <d/>\n",
                lines(source, t -> XsltBlockEdits.move(t, List.of(find("b")), find("a"), BEFORE)));
        assertEquals("b", selected);
        assertEquals("        <b/>\n        <d/>\n        <a/>\n        <c/>\n",
                lines(source, t -> XsltBlockEdits.move(t, List.of(find("c"), find("a")), find("d"), AFTER)));
        assertEquals("a", selected);
        assertEquals("        <a/>\n        <b/>\n        <d>\n            <c/>\n        </d>\n",
                lines(source, t -> XsltBlockEdits.move(t, List.of(find("c")), find("d"), INTO)));
    }

    @Test
    void movingWithinALineAndOutOfTheOnlyParent() {
        assertEquals("<b/><a/>c", inline("<a/><b/>c", t -> XsltBlockEdits.move(t, List.of(find("a")), find("b"), AFTER)));
        assertEquals("a", selected);
        assertEquals("<a></a><b/>", inline("<a><b/></a>", t -> XsltBlockEdits.move(t, List.of(find("b")), find("a"), AFTER)));
        assertEquals("b", selected);
    }

    @Test
    void movingToTheSamePlaceChangesNothing() {
        parse("<a>\n<b/>\n</a>");
        assertTrue(XsltBlockEdits.move(tree, List.of(find("b")), find("a"), INTO).plan().isEmpty());
        parse("\n<a/>\n<b/>\n");
        assertTrue(XsltBlockEdits.move(tree, List.of(find("b")), find("a"), AFTER).plan().isEmpty());
    }

    // ----- wrap, unwrap -----------------------------------------------------

    @Test
    void neighboursAreWrapped() {
        assertEquals("        <xsl:choose>\n            <xsl:when test=\"A\">\n                <a>\n                    <c/>\n                </a>\n"
                + "                <b/>\n            </xsl:when>\n        </xsl:choose>\n",
                lines("        <a>\n            <c/>\n        </a>\n        <b/>\n",
                        t -> XsltBlockEdits.wrap(t, List.of(find("a"), find("b")), NewBlock.choice("A"))));
        assertEquals("xsl:choose", selected);
        assertEquals("a<span class=\"k\"><i/></span>b", inline("a<i/>b",
                t -> XsltBlockEdits.wrap(t, List.of(find("i")), NewBlock.element("span").with("class", "k"))));
    }

    @Test
    void theContentTakesThePlaceOfItsWrapper() {
        assertEquals("        <p/>\n        <q>\n            <r/>\n        </q>\n", lines("        <xsl:for-each select=\"A\">\n"
                + "            <xsl:sort/>\n            <p/>\n            <q>\n                <r/>\n            </q>\n        </xsl:for-each>\n",
                t -> XsltBlockEdits.unwrap(t, find("xsl:for-each"))));
        assertEquals("p", selected);
        assertEquals("a b c", inline("a<i> b </i>c", t -> XsltBlockEdits.unwrap(t, find("i"))));
    }

    @Test
    void aBlockedEditIsRefusedWithTheReason() {
        parse("<xsl:choose><xsl:when test=\"A\"/></xsl:choose>");
        assertEquals("A choice only holds cases ('when' and 'otherwise'), not 'p'.",
                blocked(() -> XsltBlockEdits.insert(tree, find("xsl:choose"), INTO, NewBlock.element("p"))));
        assertEquals("The stylesheet itself cannot be changed this way.",
                blocked(() -> XsltBlockEdits.delete(tree, List.of(tree.root()))));
    }

    // ----- helpers ----------------------------------------------------------

    private String blocked(org.junit.jupiter.api.function.Executable edit) {
        return assertThrows(IllegalArgumentException.class, edit).getMessage();
    }

    private void parse(String content) {
        tree = XsltBlockParser.parse(HEAD + content + TAIL);
        assertEquals(null, tree.error());
    }

    /** Applies an edit to lines of the template and returns them. */
    private String lines(String content, Function<XsltBlockTree, Edit> operation) {
        parse(content);
        Edit edit = operation.apply(tree);
        String result = edit.plan().applyTo(tree.text());
        assertEquals(result, tree.text().substring(0, edit.plan().minStart()) + edit.plan().mergedRegion(tree.text())
                + tree.text().substring(edit.plan().maxEnd()));
        XsltBlockTree after = XsltBlockParser.parse(result);
        assertEquals(null, after.error(), result);
        selected = after.blockAt(edit.selectOffset()).orElseThrow().name();
        assertTrue(result.startsWith(HEAD) && result.endsWith(TAIL), result);
        return result.substring(HEAD.length(), result.length() - TAIL.length());
    }

    private String inline(String content, Function<XsltBlockTree, Edit> operation) {
        String result = lines("        <root>" + content + "</root>\n", t -> operation.apply(t));
        return result.replaceFirst("^ *<root>", "").replaceFirst("</root>\n$", "")
                .replaceFirst("(?s)^ *(<xsl:param .*?/>)\n *<root>", "$1");
    }

    /** The first block with the name; the stand-in {@code root} counts as the template. */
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
