package org.fxt.freexmltoolkit.service.xslt.blocks;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.stream.Collectors;

import org.fxt.freexmltoolkit.service.xslt.blocks.XsltBlock.Attr;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class XsltBlockParserTest {

    private static final String NS = "xmlns:xsl=\"http://www.w3.org/1999/XSL/Transform\"";

    /** The blocks inside a template of an otherwise empty stylesheet. */
    private static List<XsltBlock> body(XsltBlockTree tree) {
        assertNull(tree.error(), () -> tree.error().toString());
        return tree.root().children().getFirst().children();
    }

    private static XsltBlockTree template(String content) {
        return XsltBlockParser.parse("<xsl:stylesheet version=\"3.0\" " + NS + "><xsl:template match=\"/\">" + content
                + "</xsl:template></xsl:stylesheet>");
    }

    private static String kinds(List<XsltBlock> blocks) {
        return blocks.stream().map(b -> b.kind().name()).collect(Collectors.joining(" "));
    }

    // ----- markup -----------------------------------------------------------

    @Test
    void attributeValuesKeepTheirSourceRange() {
        XsltBlockTree tree = template("<xsl:if test='a > 1 and b = \"x\"' ><xsl:value-of\n  select = \"'&lt;&#65;&#x42;'\"/></xsl:if>");
        XsltBlock condition = body(tree).getFirst();
        Attr test = condition.attributes().getFirst();
        assertEquals("a > 1 and b = \"x\"", test.value());
        assertEquals('\'', test.quote());
        assertEquals("test", test.nameRange().of(tree.text()));

        Attr select = condition.children().getFirst().attribute("select").orElseThrow();
        assertEquals("'<AB'", select.value(), "references are replaced");
        assertEquals("'&lt;&#65;&#x42;'", select.valueRange().of(tree.text()), "the range is the source");
        assertEquals('"', select.quote());
    }

    @Test
    void rangesOfAnElement() {
        XsltBlockTree tree = template("<p class=\"a\">x<br/></p>");
        XsltBlock p = body(tree).getFirst();
        assertEquals("<p class=\"a\">x<br/></p>", p.range().of(tree.text()));
        assertEquals("<p class=\"a\">", p.startTag().of(tree.text()));
        assertEquals("x<br/>", p.content().of(tree.text()));
        assertFalse(p.isSelfClosing());
        XsltBlock br = p.children().get(1);
        assertTrue(br.isSelfClosing());
        assertTrue(br.content().isEmpty());
        assertEquals("<br/>", br.startTag().of(tree.text()));
    }

    @Test
    void textIsOneRunWithItsWhiteSpace() {
        XsltBlockTree tree = template("<h3>\n  Portfolio &amp; <![CDATA[<b>]]> x <xsl:value-of select=\"a\"/> <i/></h3>");
        List<XsltBlock> parts = body(tree).getFirst().children();
        assertEquals("TEXT VALUE ELEMENT", kinds(parts), "white space between tags is no block");
        XsltBlock text = parts.getFirst();
        assertEquals("\n  Portfolio &amp; <![CDATA[<b>]]> x ", text.range().of(tree.text()));
        assertEquals("Portfolio &amp; <![CDATA[<b>]]> x", text.content().of(tree.text()));
        assertEquals(2, text.line(), "the line of the first visible character");
        assertFalse(text.isElement());
    }

    @Test
    void aNoBreakSpaceIsText() {
        assertEquals("TEXT", kinds(body(template("\u00A0"))));
        assertEquals("TEXT", kinds(body(template("&#160;"))));
        assertEquals("", kinds(body(template(" \r\n\t<![CDATA[ ]]>"))));
    }

    @Test
    void markupInCommentsAndInstructionsIsNotRead() {
        XsltBlockTree tree = template("<!-- <p> & \" --><?target <p> & ?><p/>");
        List<XsltBlock> blocks = body(tree);
        assertEquals("COMMENT CODE ELEMENT", kinds(blocks));
        assertEquals(" <p> & \" ", blocks.getFirst().content().of(tree.text()));
        assertEquals(XsltBlock.PI_NAME, blocks.get(1).name());
        assertEquals("target <p> & ", blocks.get(1).content().of(tree.text()));
    }

    @Test
    void windowsLineEndsAndByteOrderMark() {
        XsltBlockTree tree = XsltBlockParser.parse("\uFEFF<?xml version=\"1.0\"?>\r\n<!-- top -->\r\n<xsl:transform version=\"3.0\" "
                + NS + ">\r\n  <xsl:template match=\"a\"/>\r\n</xsl:transform>\r\n");
        assertNull(tree.error());
        assertEquals(BlockKind.STYLESHEET, tree.root().kind());
        assertEquals(3, tree.root().line());
        XsltBlock template = tree.root().children().getFirst();
        assertEquals(4, template.line());
        assertEquals("<xsl:template match=\"a\"/>", template.range().of(tree.text()));
    }

    @Test
    void documentTypeWithInternalSubset() {
        XsltBlockTree tree = XsltBlockParser.parse("""
                <!DOCTYPE xsl:stylesheet [
                  <!-- ]> ' -->
                  <!ENTITY nbsp "&#160;">
                  <!ENTITY gt2 "]>">
                ]>
                <xsl:stylesheet version="1.0" %s><xsl:template match="/">a&nbsp;b</xsl:template></xsl:stylesheet>""".formatted(NS));
        assertEquals("TEXT", kinds(body(tree)));
        assertEquals(6, tree.root().line());
    }

    // ----- namespaces -------------------------------------------------------

    @Test
    void thePrefixOfXsltIsFree() {
        XsltBlockTree tree = XsltBlockParser.parse("""
                <x:stylesheet version="3.0" xmlns:x="http://www.w3.org/1999/XSL/Transform" xmlns:xsl="urn:other">
                  <x:template match="/"><xsl:if/><x:if test="a"/></x:template>
                </x:stylesheet>""");
        assertEquals("x", tree.xsltPrefix());
        assertEquals("ELEMENT CONDITION", kinds(body(tree)));
    }

    @Test
    void xsltAsDefaultNamespace() {
        XsltBlockTree tree = XsltBlockParser.parse("""
                <stylesheet version="3.0" xmlns="http://www.w3.org/1999/XSL/Transform">
                  <template match="/"><p xmlns=""><if/></p><if test="a"/></template>
                </stylesheet>""");
        assertEquals("", tree.xsltPrefix());
        assertEquals("ELEMENT CONDITION", kinds(body(tree)));
        assertEquals("ELEMENT", kinds(body(tree).getFirst().children()), "the inner default namespace counts");
    }

    @Test
    void simplifiedStylesheet() {
        XsltBlockTree tree = XsltBlockParser.parse("<html xsl:version=\"3.0\" " + NS
                + "><body><xsl:value-of select=\"a\"/></body></html>");
        assertEquals(BlockKind.ELEMENT, tree.root().kind());
        assertEquals("xsl", tree.xsltPrefix());
        assertEquals("VALUE", kinds(tree.root().children().getFirst().children()));
    }

    @Test
    void extensionInstructionsAreCode() {
        XsltBlockTree tree = XsltBlockParser.parse("<xsl:stylesheet version=\"3.0\" " + NS
                + " xmlns:my=\"urn:my\" xmlns:ns=\"urn:ns\" extension-element-prefixes=\"my\"><xsl:template match=\"/\">"
                + "<my:do><p/></my:do><ns:e/><ns:e xmlns:o=\"urn:o\" xsl:extension-element-prefixes=\"o\"><o:do/></ns:e>"
                + "</xsl:template></xsl:stylesheet>");
        assertEquals("CODE ELEMENT ELEMENT", kinds(body(tree)));
        assertEquals("CODE", kinds(body(tree).get(2).children()));
    }

    // ----- kinds ------------------------------------------------------------

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "<xsl:element name='e'/>|ELEMENT", "<p/>|ELEMENT", "<xsl:text> </xsl:text>|TEXT",
            "<xsl:attribute name='a'/>|ATTRIBUTE",
            "<xsl:value-of select='a'/>|VALUE", "<xsl:sequence select='a'/>|VALUE", "<xsl:copy-of select='a'/>|VALUE",
            "<xsl:value-of>a</xsl:value-of>|CONTAINER", "<xsl:value-of/>|CODE",
            "<xsl:for-each select='a'/>|LOOP", "<xsl:iterate select='a'/>|LOOP",
            "<xsl:for-each-group select='a' group-by='b'/>|GROUP", "<xsl:if test='a'/>|CONDITION",
            "<xsl:choose><xsl:when test='a'/></xsl:choose>|CHOICE", "<xsl:apply-templates/>|APPLY",
            "<xsl:call-template name='a'/>|CALL", "<xsl:variable name='a'/>|VARIABLE", "<xsl:param name='a'/>|PARAM",
            "<xsl:copy><p/></xsl:copy>|CONTAINER", "<xsl:result-document/>|CONTAINER", "<xsl:document/>|CONTAINER",
            "<xsl:try/>|CONTAINER", "<xsl:catch/>|CONTAINER", "<xsl:map/>|CONTAINER", "<xsl:map-entry key='1'/>|CONTAINER",
            "<xsl:perform-sort/>|CONTAINER", "<xsl:where-populated/>|CONTAINER", "<xsl:on-empty/>|PART",
            "<xsl:message>a</xsl:message>|CODE", "<xsl:analyze-string/>|CODE", "<xsl:not-xslt/>|CODE"})
    void kindOfAnInstruction(String source, BlockKind kind) {
        assertEquals(kind, body(template(source)).getFirst().kind());
    }

    @Test
    void kindOfADeclaration() {
        XsltBlockTree tree = XsltBlockParser.parse("<xsl:stylesheet version=\"3.0\" " + NS + "><xsl:output/><xsl:param name=\"p\"/>"
                + "<xsl:variable name=\"v\"/><xsl:key name=\"k\"/><!-- c --><xsl:function name=\"f\"/><xsl:template name=\"t\"/>"
                + "</xsl:stylesheet>");
        assertEquals("CODE PARAM VARIABLE KEY COMMENT FUNCTION TEMPLATE", kinds(tree.root().children()));
    }

    @Test
    void branchesAndParametersBelongToTheirParent() {
        List<XsltBlock> blocks = body(template("<xsl:choose><xsl:when test=\"a\">1</xsl:when><xsl:otherwise/></xsl:choose>"
                + "<xsl:apply-templates><xsl:sort/><xsl:with-param name=\"p\"/></xsl:apply-templates>"
                + "<xsl:copy><p/></xsl:copy><xsl:message><p/></xsl:message>"));
        assertEquals("BRANCH BRANCH", kinds(blocks.getFirst().children()));
        assertEquals("PART PARAM", kinds(blocks.get(1).children()));
        assertEquals("ELEMENT", kinds(blocks.get(2).children()));
        assertEquals("", kinds(blocks.get(3).children()), "code is shown as a whole");
    }

    // ----- finding ----------------------------------------------------------

    @Test
    void blockAtAnOffsetAndItsPath() {
        XsltBlockTree tree = template("<!-- c --><p/>text<div><i/><b>x</b></div>");
        String text = tree.text();
        XsltBlock b = tree.blockAt(text.indexOf("<b>")).orElseThrow();
        assertEquals("b", b.name());
        assertEquals(List.of(0, 1, 1), tree.indexPath(b));
        assertEquals(List.of("xsl:stylesheet", "xsl:template", "div", "b"), tree.path(b).stream().map(XsltBlock::name).toList());

        XsltBlock x = tree.blockAt(text.indexOf("x</b>")).orElseThrow();
        assertEquals(BlockKind.TEXT, x.kind());
        assertEquals(tree.indexPath(b), tree.indexPath(x), "text leads to its element");
        assertEquals(List.of(), tree.indexPath(tree.root()));
        assertEquals("div", tree.blockAt(text.indexOf("</div>")).orElseThrow().name());
        assertTrue(tree.blockAt(text.length()).isEmpty());
        assertTrue(tree.blockAt(-1).isEmpty());
        assertEquals(List.of(), template("<q/>").path(b), "a block of another text");
    }

    // ----- malformed text ---------------------------------------------------

    /** {@code ^} marks the place that is reported. */
    @ParameterizedTest
    @ValueSource(strings = {
            "^", "  ^", "<a>^<b></a>^", "^text", "<a/>^x", "<a/>^<b/>", "^</a>", "^<a", "^<a b='1'", "<a>^<b </a>",
            "<a ^b></a>", "<a ^b=1/>", "<a ^b='1/>", "<a ^b='<'/>", "<a b='1'^c='2'/>", "<a b='1' ^b='2'/>",
            "<a b=\"1pt \"^#ff\"/>", "<a>^& b</a>", "<a>^&nbsp;</a>", "<a b='^&x'/>", "<a>^&#xZZ;</a>", "<a>1 ^< 2</a>",
            "<a>^<!-- x</a>", "<a><!-- x ^-- y --></a>", "<a>^<![CDATA[ x</a>", "<a>x^]]></a>", "<a>^<? x</a>",
            "^<!DOCTYPE a [ <a/>", "<a>^<!DOCTYPE a></a>", "^<![CDATA[x]]><a/>", "<a>^</a", "^<a>"})
    void malformedTextSaysWhere(String marked) {
        // two marks: the second one is where the parser notices, the end tag that does not match
        String only = marked.equals("<a>^<b></a>^") ? "<a><b>^</a>" : marked;
        int offset = only.indexOf('^');
        XsltBlockTree tree = XsltBlockParser.parse(only.replace("^", ""));
        assertNull(tree.root());
        assertNotNull(tree.error());
        assertEquals(offset, tree.error().offset(), tree.error().message());
        assertFalse(tree.error().message().startsWith("XsltBlockParser."), "has a text: " + tree.error().message());
        assertTrue(tree.blockAt(0).isEmpty());
    }

    @Test
    void theErrorHasItsLine() {
        XsltBlockTree tree = XsltBlockParser.parse("<a>\n  <b border=\"1pt solid \"#ff9800\"\n  c=\"1\"/>\n</a>");
        assertEquals(2, tree.error().line());
        assertTrue(tree.error().message().contains("'b'"), tree.error().message());
    }

    @Test
    void noTextIsNoStylesheet() {
        assertNotNull(XsltBlockParser.parse(null).error());
        assertEquals("", XsltBlockParser.parse(null).text());
    }

    /** Typing passes through every one of these texts. */
    @Test
    void anyBeginningOfAStylesheetIsRead() {
        String text = template("<!-- c --><p a='1' b=\"&amp;\">x &lt; <![CDATA[y]]><xsl:if test=\"a\"/></p><?pi x?>").text();
        for (int end = 0; end < text.length(); end++) {
            XsltBlockTree tree = XsltBlockParser.parse(text.substring(0, end));
            assertNotNull(tree.error(), "cut at " + end);
            assertTrue(tree.error().offset() <= end);
        }
        assertNull(XsltBlockParser.parse(text).error());
    }

    @Test
    void deepNestingIsNoProblem() {
        int depth = 20_000;
        XsltBlockTree tree = XsltBlockParser.parse("<a>".repeat(depth) + "</a>".repeat(depth));
        assertNull(tree.error());
        assertEquals(depth - 1, tree.indexPath(tree.blockAt(3 * depth - 1).orElseThrow()).size());
    }
}
