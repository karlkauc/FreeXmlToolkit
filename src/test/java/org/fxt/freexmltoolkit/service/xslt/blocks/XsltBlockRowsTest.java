package org.fxt.freexmltoolkit.service.xslt.blocks;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Stream;

import org.fxt.freexmltoolkit.service.xslt.blocks.InlinePart.Kind;
import org.fxt.freexmltoolkit.service.xslt.blocks.XsltBlock.Range;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/** The row rules of the design, one by one, and the rows of mock-up 06. */
class XsltBlockRowsTest {

    private static final Path LARGE = Path.of("release/examples/xslt/Check_FundsXML_File.xslt");

    // ----- rule 1: chains ---------------------------------------------------

    @Test
    void elementsThatOnlyWrapOneElementShareTheRow() {
        assertRows("<div><table class='positions-table wide'><tr/><tr/></table></div>", """
                v div › table.positions-table
                  tr
                  tr""");
    }

    @Test
    void aSecondChildEndsTheChain() {
        assertRows("<details><summary>Fund</summary><div><xsl:if test='A'/></div></details>", """
                v details
                  summary "Fund"
                  v div
                    If [A]""");
    }

    @Test
    void anElementShowsItsIdAndFirstClassUnlessTheyAreComputed() {
        assertRows("<p id='x' class='a b'/><p id='{@id}' class='{$c}'/><xsl:element name='q'/>", """
                p#x.a
                p
                q""");
    }

    // ----- rule 2: inline content -------------------------------------------

    @Test
    void textValuesAndInlineElementsAreOneRow() {
        assertRows("<h3>Portfolio &#8212; <xsl:value-of select='NavDate'/> (<b><xsl:value-of select='count(P)'/></b> Pos)<br/></h3>",
                "h3 \"Portfolio — \" [NavDate] \" (\" [count(P)] \" Pos)\" <br>");
    }

    @Test
    void aFormatPictureIsAPartOfItsOwn() {
        assertRows("<td><xsl:value-of select=\"format-number(T, '0.00')\"/>%</td>", "td [T] #0.00# \"%\"");
    }

    @Test
    void contentThatStartsInlineKeepsTheStartInItsRow() {
        assertRows("<td><xsl:value-of select='C'/><xsl:if test='D'><i>x</i></xsl:if></td>", """
                v td [C]
                  v If [D]
                    i "x\"""");
    }

    @Test
    void aSingleApplyTemplatesSharesTheRowOfItsElement() {
        assertRows("<td><xsl:apply-templates select='A' mode='m'><xsl:with-param name='p' select='1'/></xsl:apply-templates></td>",
                """
                v td {Apply templates} [A] {mode m}
                  $p [1]""");
    }

    @Test
    void whiteSpaceOfXslTextIsKeptAndCdataIsRead() {
        assertRows("<p>  a<xsl:text> </xsl:text><![CDATA[<b> &amp;]]>  </p>", "p \"a\" \" \" \"<b> &amp;\"");
    }

    // ----- rule 3: value table ----------------------------------------------

    @Test
    void aChoiceOverOneExpressionIsAValueTable() {
        String choice = "<xsl:choose><xsl:when test=\"T = 'BO'\">Bond</xsl:when><xsl:when test=\"T = 'AC'\"/>"
                + "<xsl:otherwise><xsl:value-of select='T'/></xsl:otherwise></xsl:choose>";
        assertRows(choice, "[T] (BO: Bond) (AC: ) (Otherwise: T)");
        assertRows("<td>" + choice + "</td>", "td [T] (BO: Bond) (AC: ) (Otherwise: T)");
    }

    @Test
    void anyOtherChoiceHasOneRowPerBranch() {
        assertRows("<xsl:choose><xsl:when test=\"T = 'BO'\">Bond</xsl:when><xsl:when test=\"U = 'AC'\">x</xsl:when>"
                + "<xsl:otherwise><p/></xsl:otherwise></xsl:choose>", """
                v If [T = 'BO']
                  "Bond"
                v Else if [U = 'AC']
                  "x"
                v Otherwise
                  p""");
    }

    // ----- rule 4: folding --------------------------------------------------

    @Test
    void aFoldedRowNamesItsHeadersOrCountsItsElements() {
        Predicate<XsltBlock> all = block -> true;
        assertRows("<thead><tr><th>#</th><th>Type</th></tr></thead>", "> thead › tr -- #, Type", all);
        assertRows("<details><summary>Names</summary><div><p/><p/></div></details>", "> details -- Names, 4 elements", all);
        assertRows("<tr><td>a</td><td/></tr>", "> tr -- 2 columns", all);
        assertRows("<xsl:if test='A'><p/></xsl:if>", "> If [A] -- 1 element", all);
    }

    @Test
    void aFoldedElementWithAChoiceShowsTheFirstTest() {
        String cell = "<td><xsl:choose><xsl:when test='A'><p/></xsl:when><xsl:otherwise><q/></xsl:otherwise></xsl:choose></td>";
        assertRows(cell, "> td [A] -- If / Otherwise, 5 elements", block -> true);
    }

    @Test
    void anOpenTableRowCountsItsColumns() {
        assertRows("<tr><td/></tr>", """
                v tr › td""".replace("v ", ""));
        assertRows("<tr><td/><td/></tr>", """
                v tr -- 2 columns
                  td
                  td""");
    }

    // ----- rule 5: opening state --------------------------------------------

    @Test
    void aLongTemplateOpensFoldedBelowTheSecondLevel() {
        String section = "<div>" + "<div><p/><p><li/><li/></p></div>".repeat(3) + "</div>";
        XsltBlockTree tree = template(section.repeat(8));
        XsltBlock template = tree.root().children().getFirst();
        Set<List<Integer>> folded = XsltBlockRows.initiallyFolded(tree, template);
        List<BlockRow> rows = XsltBlockRows.of(tree, template, b -> folded.contains(tree.indexPath(b)));
        assertEquals(8 + 24, rows.size());
        assertTrue(rows.stream().allMatch(r -> r.folded() == (r.depth() == 1)));
        // opening one shows its rows still folded
        assertTrue(folded.contains(List.of(0, 0, 0, 1)));

        XsltBlockTree small = template(section);
        assertEquals(Set.of(), XsltBlockRows.initiallyFolded(small, small.root().children().getFirst()));
    }

    // ----- rule 6: outline --------------------------------------------------

    @Test
    void commentsBeforeBlocksOfTheFirstTwoLevelsAreHeadings() {
        XsltBlockTree tree = template("<!-- == Head ==== --><div><!-- Second --><p/><section><!-- deep --><p/></section>"
                + "<!-- last --></div><!-- <p>old</p> --><p/>");
        XsltBlock template = tree.root().children().getFirst();
        List<XsltBlockRows.OutlineEntry> outline = XsltBlockRows.outline(tree, template);
        assertEquals(List.of("== Head", "Second"), outline.stream().map(XsltBlockRows.OutlineEntry::title).toList());
        assertEquals("div", outline.getFirst().block().name());
        assertEquals("""
                v div
                  p
                  v section
                    deep
                    p
                  last
                <p>old</p>
                p""", print(XsltBlockRows.of(tree, template, b -> false)));
    }

    // ----- instructions -----------------------------------------------------

    @Test
    void loopsShowTheirSortKeysAndMarkTheirRows() {
        XsltBlockTree tree = template("<xsl:for-each select='A'><xsl:sort select='B'/><xsl:sort/><p><xsl:for-each-group select='C'"
                + " group-by='D'><q/></xsl:for-each-group></p></xsl:for-each>");
        List<BlockRow> rows = XsltBlockRows.of(tree, tree.root().children().getFirst(), b -> false);
        assertEquals("""
                v For each [A] ^B^ ^.^
                  v p
                    v For each [C] *D*
                      q""", print(rows));
        assertEquals(List.of(List.of(), List.of(0), List.of(0), List.of(0, 2)),
                rows.stream().map(BlockRow::loopDepths).toList());
    }

    @Test
    void variablesCallsAndContainers() {
        assertRows("""
                <xsl:variable name='v' select='A'/><xsl:variable name='w'>text</xsl:variable>
                <xsl:call-template name='t'/><xsl:copy><xsl:attribute name='id' select='@id'/></xsl:copy>
                <xsl:result-document href='x.xml'><p/></xsl:result-document><xsl:on-empty><p/></xsl:on-empty>
                <xsl:message>hello</xsl:message>""", """
                $v [A]
                $w "text"
                Call template [t]
                v copy
                  id [@id]
                v result-document [x.xml]
                  p
                v When empty
                  p
                <xsl:message>hello</xsl:message>""");
    }

    @Test
    void theRootShowsTheDeclarations() {
        XsltBlockTree tree = XsltBlockParser.parse("<xsl:stylesheet xmlns:xsl='http://www.w3.org/1999/XSL/Transform'>"
                + "<xsl:output method='html'/><xsl:key name='k' match='A' use='@id'/>"
                + "<xsl:template match='A' mode='m'><p/></xsl:template></xsl:stylesheet>");
        assertEquals("""
                <xsl:output method='html'/>
                k [A] *@id*
                > A {mode m} -- 1 element""", print(XsltBlockRows.of(tree, tree.root(), b -> true)));
    }

    // ----- real stylesheets -------------------------------------------------

    /**
     * The rows of mock-up 06. Where it differs from the text of the design, the text holds: every element shows its first
     * class, {@code details} with a {@code summary} is no chain, comments deeper than the headings have rows, and every
     * folded row has a summary that counts what is hidden.
     */
    @Test
    void rowsOfTheFundTemplate() throws IOException {
        XsltBlockTree tree = XsltBlockParser.parse(Files.readString(LARGE));
        XsltBlock template = tree.root().children().stream()
                .filter(b -> b.attribute("match").filter(a -> a.value().equals("Fund")).isPresent()).findFirst().orElseThrow();
        assertEquals(List.of("Always-visible header", "Identifiers and Names", "FundStaticData", "FundDynamicData", "ShareClasses"),
                XsltBlockRows.outline(tree, template).stream().map(XsltBlockRows.OutlineEntry::title).toList());

        Set<Integer> folded = Set.of(899, 919, 952, 976, 1024, 1040, 1058, 1069, 1077, 1097);
        String rows = print(XsltBlockRows.of(tree, template, b -> folded.contains(b.line())));
        assertEquals(Files.readString(Path.of("src/test/resources/xslt/blocks/fund-template-rows.txt")).strip(), rows);
    }

    static Stream<Path> stylesheets() throws IOException {
        return XsltBlockParserExamplesTest.stylesheets();
    }

    @ParameterizedTest
    @MethodSource("stylesheets")
    void everyBlockHasAPlace(Path file) throws IOException {
        XsltBlockTree tree = XsltBlockParser.parse(Files.readString(file));
        for (XsltBlock template : tree.root().children()) {
            if (template.kind() != BlockKind.TEMPLATE && template.kind() != BlockKind.FUNCTION) {
                continue;
            }
            List<BlockRow> rows = XsltBlockRows.of(tree, template, b -> false);
            Set<Range> shown = new HashSet<>();
            for (BlockRow row : rows) {
                row.chain().forEach(b -> shown.add(b.range()));
                row.parts().forEach(p -> shown.add(p.block().range()));
                assertEquals(row.depth(), Math.max(row.depth(), row.loopDepths().stream().mapToInt(d -> d + 1).max().orElse(0)));
            }
            XsltBlockRows.outline(tree, template).forEach(e -> shown.add(e.block().range()));
            check(template, shown);
            assertTrue(rows.stream().mapToInt(BlockRow::depth).max().orElse(0) <= 20, "too deep");
        }
    }

    /** Hidden on purpose: headings, a choose around its branches, inline elements around their parts, value table results. */
    private static void check(XsltBlock parent, Set<Range> shown) {
        for (XsltBlock block : parent.children()) {
            boolean inside = block.kind() == BlockKind.COMMENT || block.kind() == BlockKind.CHOICE
                    || parent.kind() == BlockKind.BRANCH
                    || block.kind() == BlockKind.ELEMENT && !block.children().isEmpty()
                    || parent.kind() == BlockKind.TEXT;
            assertTrue(inside || shown.contains(block.range()), () -> "line " + block.line() + " " + block.name());
            check(block, shown);
        }
    }

    // ----- helpers ----------------------------------------------------------

    private static void assertRows(String content, String expected) {
        assertRows(content, expected, block -> false);
    }

    private static void assertRows(String content, String expected, Predicate<XsltBlock> folded) {
        XsltBlockTree tree = template(content);
        assertEquals(expected, print(XsltBlockRows.of(tree, tree.root().children().getFirst(), folded)));
    }

    private static XsltBlockTree template(String content) {
        XsltBlockTree tree = XsltBlockParser.parse("<xsl:stylesheet xmlns:xsl='http://www.w3.org/1999/XSL/Transform'>"
                + "<xsl:template match='/'>" + content + "</xsl:template></xsl:stylesheet>");
        assertEquals(null, tree.error());
        return tree;
    }

    /** One line per row: v open, > folded, [expression] #format# ^sort^ *group key* (case) {label} "text" -- summary. */
    static String print(List<BlockRow> rows) {
        List<String> lines = new ArrayList<>();
        for (BlockRow row : rows) {
            List<String> line = new ArrayList<>();
            if (row.foldable()) {
                line.add(row.folded() ? ">" : "v");
            }
            if (!row.label().isEmpty()) {
                line.add(row.label());
            }
            for (InlinePart part : row.parts()) {
                String marks = part.kind() == Kind.TEXT ? "\"\"" : part.kind() == Kind.EXPRESSION ? "[]"
                        : part.kind() == Kind.FORMAT ? "##" : part.kind() == Kind.SORT ? "^^"
                        : part.kind() == Kind.GROUP_KEY ? "**" : part.kind() == Kind.CASE ? "()"
                        : part.kind() == Kind.ELEMENT ? "<>" : "{}";
                line.add(marks.charAt(0) + part.label() + marks.charAt(1));
            }
            if (!row.summary().isEmpty()) {
                line.add("-- " + row.summary());
            }
            lines.add("  ".repeat(row.depth()) + String.join(" ", line));
        }
        return String.join("\n", lines);
    }
}
