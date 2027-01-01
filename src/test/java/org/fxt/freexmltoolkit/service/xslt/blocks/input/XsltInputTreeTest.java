package org.fxt.freexmltoolkit.service.xslt.blocks.input;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.TreeSet;
import java.util.stream.Collectors;

import org.fxt.freexmltoolkit.service.xslt.blocks.XsltBlock;
import org.fxt.freexmltoolkit.service.xslt.blocks.XsltBlockParser;
import org.fxt.freexmltoolkit.service.xslt.blocks.XsltBlockTree;
import org.junit.jupiter.api.Test;

/** The structure of the input, what the stylesheet uses of it, and the paths from one to the other. */
class XsltInputTreeTest {

    private static final String XML = """
            <F v="1"><Funds><Fund id="a"><Names><Official>One</Official></Names>
              <Ps><P><Id>1</Id><Cur>EUR</Cur></P><P><Id>2</Id><Cur/></P></Ps></Fund>
              <Fund id="b"><Names><Official>Two</Official></Names></Fund></Funds><Assets><A><Id>1</Id></A></Assets></F>
            """;

    @Test
    void siblingsOfOneNameAreOneNodeWithCountAndFirstValue() throws Exception {
        InputStructure input = InputStructure.of(XML);
        InputNode position = node(input, "F/Funds/Fund/Ps/P");
        assertEquals(2, position.count());
        assertTrue(position.repeats());
        assertFalse(position.isLeaf());
        assertEquals("EUR", node(input, "F/Funds/Fund/Ps/P/Cur").firstValue());
        assertEquals("a", node(input, "F/Funds/Fund/@id").firstValue());
        assertFalse(node(input, "F/Funds/Fund/Names").repeats());
        assertEquals(2, node(input, "F/Funds/Fund/Names").count());
        assertTrue(input.complete());
    }

    @Test
    void tooManyPlacesAreCut() throws Exception {
        StringBuilder xml = new StringBuilder("<r>");
        for (int i = 0; i < InputStructure.MAX_NODES + 10; i++) {
            xml.append("<e").append(i).append("><x/></e").append(i).append('>');
        }
        InputStructure input = InputStructure.of(xml.append("</r>").toString());
        assertFalse(input.complete());
        assertTrue(input.document().children().getFirst().children().size() < InputStructure.MAX_NODES);
    }

    @Test
    void pathsStartAtTheContextOfThePlace() throws Exception {
        XsltBlockTree tree = sheet("", """
                <xsl:template match="/"><a/></xsl:template>
                <xsl:template match="Fund"><b/><xsl:for-each select="Ps/P[Id = 1]"><c/></xsl:for-each>
                  <xsl:variable name="ps" select="Ps"/><xsl:for-each select="$ps/P"><d/></xsl:for-each>
                  <xsl:for-each select="key('x', 1)"><e/></xsl:for-each>
                  <xsl:for-each-group select="Ps/P" group-by="Cur"><xsl:for-each select="current-group()"><g/></xsl:for-each></xsl:for-each-group>
                </xsl:template>
                """);
        InputStructure input = InputStructure.of(XML);
        InputPaths paths = new InputPaths(tree, input);
        InputNode id = node(input, "F/Funds/Fund/Ps/P/Id");

        assertEquals("/F/Funds/Fund/Ps/P/Id", paths.path(block(tree, "<a"), id));
        assertEquals("Ps/P/Id", paths.path(block(tree, "<b"), id));
        assertEquals("Id", paths.path(block(tree, "<c"), id));
        assertEquals("Id", paths.path(block(tree, "<d"), id));
        assertEquals("/F/Funds/Fund/Ps/P/Id", paths.path(block(tree, "<e"), id), "the context is not known");
        assertEquals("Id", paths.path(block(tree, "<g"), id));
        assertEquals("../../Names/Official", paths.path(block(tree, "<c"), node(input, "F/Funds/Fund/Names/Official")));
        assertEquals("../../@id", paths.path(block(tree, "<c"), node(input, "F/Funds/Fund/@id")));
        assertEquals(".", paths.path(block(tree, "<b"), node(input, "F/Funds/Fund")));
        assertEquals("../..", paths.path(block(tree, "<c"), node(input, "F/Funds/Fund")));
        assertEquals("/F/Assets/A", paths.path(block(tree, "<c"), node(input, "F/Assets/A")), "not below the fund");
    }

    @Test
    void aFilterSeesTheInputFromWhatItFilters() throws Exception {
        XsltBlockTree tree = sheet("", "<xsl:template match=\"Fund\"><b/></xsl:template>");
        InputStructure input = InputStructure.of(XML);
        InputPaths paths = new InputPaths(tree, input);
        XsltBlock at = block(tree, "<b");
        InputNode id = node(input, "F/Funds/Fund/Ps/P/Id");
        assertEquals(java.util.Set.of(id), paths.find(at, java.util.List.of("Ps/P", "Id")));
        assertEquals("Id", paths.path(paths.find(at, java.util.List.of("Ps/P")), at, id));
        assertEquals(java.util.Set.of(), paths.find(at, java.util.List.of("count(Ps)", "Id")));
    }

    @Test
    void onlyFewDifferentValuesAreOffered() throws Exception {
        InputStructure input = InputStructure.of("<r><c>USD</c><c>EUR</c><c>USD</c><one>1</one></r>");
        assertEquals(java.util.List.of("EUR", "USD"), node(input, "r/c").choices(2));
        assertEquals(java.util.List.of(), node(input, "r/c").choices(1));
        assertEquals(java.util.List.of(), node(input, "r/one").choices(5), "one value is no choice");
    }

    @Test
    void aFunctionHasNoContext() throws Exception {
        XsltBlockTree tree = sheet("xmlns:f=\"u:f\"", "<xsl:function name=\"f:x\"><a/><xsl:for-each select=\"//P\"><b/></xsl:for-each></xsl:function>");
        InputPaths paths = new InputPaths(tree, InputStructure.of(XML));
        assertFalse(paths.hasContext(block(tree, "<a")));
        assertTrue(paths.hasContext(block(tree, "<b")));
    }

    @Test
    void namesTakeThePrefixOfTheStylesheet() throws Exception {
        InputStructure input = InputStructure.of("<r xmlns='u:r' xmlns:p='u:p' p:at='1'><p:x/><y xmlns=''/></r>");
        InputNode x = node(input, "r/x");
        InputNode y = node(input, "r/y");
        String template = "<xsl:template match=\"/\"><a/></xsl:template>";
        XsltBlockTree plain = sheet("", template);
        assertEquals("/*:r/*:x", new InputPaths(plain, input).path(block(plain, "<a"), x));
        assertEquals("/*:r/y", new InputPaths(plain, input).path(block(plain, "<a"), y));
        XsltBlockTree declared = sheet("xmlns:q=\"u:p\" xpath-default-namespace=\"u:r\"", template);
        InputPaths paths = new InputPaths(declared, input);
        assertEquals("/r/q:x", paths.path(block(declared, "<a"), x));
        assertEquals("/r/*:y", paths.path(block(declared, "<a"), y));
        assertEquals("/r/@q:at", paths.path(block(declared, "<a"), node(input, "r/@at")));
    }

    @Test
    void whatTheStylesheetUsesIsFound() throws Exception {
        XsltBlockTree tree = sheet("", """
                <xsl:template match="Fund"><a href="{@id}"/><xsl:value-of select="concat(Names/Official, 'Cur')"/>
                  <xsl:if test="count(Ps/P[Id = 1]) gt 0"><b/></xsl:if></xsl:template>
                """);
        InputStructure input = InputStructure.of(XML);
        assertEquals(new TreeSet<>(List.of("Fund", "id", "Names", "Official", "Ps", "P", "Id")),
                new InputPaths(tree, input).used().stream().map(InputNode::name).collect(Collectors.toCollection(TreeSet::new)));
        assertFalse(new InputPaths(tree, input).used().contains(node(input, "F/Assets/A/Id")));
    }

    @Test
    void brokenExpressionsDoNoHarm() throws Exception {
        InputStructure input = InputStructure.of(XML);
        for (String expression : List.of("", "(", "a[", "a[b(", "@", "$", "::", "'x", "(: ", "//", "a//", "/", "..", "a::", "]])", "$a[", "a:", "*:*", "é/1")) {
            new InputPaths(sheet("", "<xsl:template match=\"/\"><xsl:value-of select=\"" + expression + "\"/></xsl:template>"), input);
        }
    }

    @Test
    void theExampleReportUsesTheExampleFund() throws Exception {
        InputStructure input = InputStructure.of(Files.readString(Path.of("release/examples/xml/FundsXML_422_Bond_Fund.xml")));
        XsltBlockTree tree = XsltBlockParser.parse(Files.readString(Path.of("release/examples/xslt/Check_FundsXML_File.xslt")));
        var used = new InputPaths(tree, input).used().stream().map(InputNode::name).collect(Collectors.toSet());
        assertTrue(used.containsAll(List.of("Fund", "Position", "Asset", "Currency")), used.toString());
    }

    static XsltBlockTree sheet(String attributes, String declarations) {
        XsltBlockTree tree = XsltBlockParser.parse("<xsl:stylesheet version=\"3.0\" xmlns:xsl=\"http://www.w3.org/1999/XSL/Transform\" "
                + attributes + ">" + declarations + "</xsl:stylesheet>");
        assertNull(tree.error());
        return tree;
    }

    static XsltBlock block(XsltBlockTree tree, String source) {
        return tree.blockAt(tree.text().indexOf(source)).orElseThrow();
    }

    static InputNode node(InputStructure input, String path) {
        InputNode node = input.document();
        for (String step : path.split("/")) {
            InputNode parent = node;
            boolean attribute = step.startsWith("@");
            String name = attribute ? step.substring(1) : step;
            node = parent.children().stream().filter(c -> c.isAttribute() == attribute && c.name().equals(name)).findFirst()
                    .orElseThrow(() -> new AssertionError(path));
        }
        return node;
    }
}
