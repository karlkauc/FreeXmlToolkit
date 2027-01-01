package org.fxt.freexmltoolkit.service.xslt.blocks.values;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.fxt.freexmltoolkit.controls.shell.editor.TransformRunner;
import org.fxt.freexmltoolkit.service.XsltTransformationEngine.OutputFormat;
import org.fxt.freexmltoolkit.service.xslt.blocks.BlockKind;
import org.fxt.freexmltoolkit.service.xslt.blocks.XsltBlock;
import org.fxt.freexmltoolkit.service.xslt.blocks.XsltBlockParser;
import org.fxt.freexmltoolkit.service.xslt.blocks.XsltBlockTree;
import org.fxt.freexmltoolkit.service.xslt.blocks.expression.ValueExpression;
import org.fxt.freexmltoolkit.service.xslt.blocks.values.ExampleValues.Status;
import org.fxt.freexmltoolkit.service.xslt.blocks.values.ExampleValues.Tally;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/** The steps of the expression builder are run where their block stands. */
class StepValuesTest {

    private static final Path INPUT = Path.of("release/examples/xml/FundsXML_422_Bond_Fund.xml").toAbsolutePath();
    private static final String POSITIONS = "<r><p><n>A</n><s>0.125</s></p><p><n>B</n><s>0.5</s></p><p><n>C</n><s/></p></r>";
    private static final String TABLE = """
            <xsl:decimal-format name="de" decimal-separator="," grouping-separator="."/>
            <xsl:template match="/"><xsl:for-each select="r/p"><xsl:sort select="n" order="descending"/>
              <xsl:variable name="factor" select="100"/>
              <tr><td><xsl:value-of select="n"/></td><td><xsl:value-of select="s"/></td></tr></xsl:for-each></xsl:template>
            """;

    private String text;

    @Test
    void everyStepHasItsValueInEveryPass() {
        String expression = "format-number(s * $factor, '0,00', 'de') || ' %'";
        StepValues values = run(TABLE, "select=\"s\"", POSITIONS, ValueExpression.read(expression).results());

        assertEquals(Status.DONE, values.status(), values.message());
        assertEquals(4, values.usable());
        assertEquals(List.of("C", "B", "A"), values.rows().stream().map(StepValues.Row::name).toList(), "in sort order");
        assertEquals(List.of(1, 2, 3), values.rows().stream().map(StepValues.Row::position).toList());
        assertEquals(List.of("0.5", "50", "50,00", "50,00 %"), texts(values, 1));
        assertEquals(List.of("", "", "", ""), values.rows().get(1).values().stream().map(v -> v.error() == null ? "" : v.error())
                .toList());
        assertEquals(new StepValues.Result(new Tally(3, 1, 0), 0), values.results().getFirst(), "one s is empty");
    }

    @Test
    void anErrorInAStepHidesNoOtherValue() {
        StepValues values = run(TABLE, "select=\"s\"", POSITIONS, List.of("s", "xs:decimal(s)", "string-length(s)"));

        assertEquals(3, values.usable());
        assertEquals("0.125", values.rows().get(2).values().get(1).text());
        StepValues.Row empty = values.rows().getFirst();
        assertEquals("", empty.values().getFirst().text());
        assertTrue(empty.values().get(1).error().contains("decimal"), empty.toString());
        assertEquals("0", empty.values().get(2).text());
        assertEquals(new StepValues.Result(new Tally(2, 0, 0), 1), values.results().get(1));
        assertEquals(Status.DONE, values.status());
    }

    @Test
    void whatDoesNotCompileEndsTheStepsWithAReason() {
        StepValues syntax = run(TABLE, "select=\"s\"", POSITIONS, List.of("s", "count(s", "count(s) + 1"));
        assertEquals(1, syntax.usable());
        assertTrue(syntax.mistake().startsWith("XPST0003"), syntax.mistake());
        assertEquals(List.of("0.5"), texts(syntax, 1));

        StepValues unknown = run(TABLE, "select=\"s\"", POSITIONS, List.of("s", "s * $nothing", "string(s * $nothing)"));
        assertEquals(1, unknown.usable());
        assertTrue(unknown.mistake().contains("nothing"), unknown.mistake());
        assertEquals(List.of("0.5"), texts(unknown, 1));
        assertEquals(Status.DONE, unknown.status());
    }

    @Test
    void aStylesheetWithAnErrorSaysSo() {
        StepValues values = run("<xsl:template match=\"/\"><xsl:value-of select=\"r\"/><xsl:call-template name=\"none\"/></xsl:template>",
                "select=\"r\"", "<r/>", List.of("r", "string(r)"));
        assertEquals(Status.FAILED, values.status());
        assertTrue(values.message().contains("none"), values.message());
        assertEquals("", values.mistake(), "the steps are not to blame");
        assertEquals(List.of(), values.rows());
    }

    @Test
    void charactersThatMeanSomethingInXml() {
        StepValues values = run(TABLE, "select=\"s\"", POSITIONS,
                List.of("if (s < 1 and n != \"x\") then 'a & \"b\" {c}'\n else '<'"));
        assertEquals(List.of("a & \"b\" {c}"), texts(values, 1), values.toString());
    }

    @Test
    void conditionsBranchesLoopsParametersAndSorting() {
        String sheet = """
                <xsl:template match="/"><xsl:for-each select="r/p[1]"><xsl:variable name="v" select="n"/>
                  <xsl:if test="n = 'A'"><i/></xsl:if>
                  <xsl:choose><xsl:when test="$v = 'Z'"/><xsl:when test="$v = 'Y'"/></xsl:choose>
                  <xsl:for-each select="../p"><xsl:sort select="s"/><xsl:apply-templates select="n"><xsl:with-param name="w" select="$v"/></xsl:apply-templates></xsl:for-each>
                </xsl:for-each></xsl:template>
                <xsl:template match="n"><xsl:param name="w"/><xsl:value-of select="$w"/></xsl:template>
                """;
        List<String> expressions = List.of("$v", "$v = 'A'");
        for (String place : List.of("test=\"n = 'A'\"", "test=\"$v = 'Z'\"", "test=\"$v = 'Y'\"", "select=\"../p\"")) {
            assertEquals(List.of("A", "true"), first(run(sheet, place, POSITIONS, expressions)), place);
        }
        StepValues parameter = run(sheet, "name=\"w\" select", POSITIONS, expressions);
        assertEquals(3, parameter.rows().size());
        StepValues sort = run(sheet, "<xsl:sort", POSITIONS, List.of("s", "number(s)"));
        assertEquals(3, sort.rows().size(), "a sort key belongs to what is sorted");
        assertTrue(sort.rows().stream().anyMatch(r -> r.values().get(1).isNotANumber()));
        assertEquals(List.of("A"), texts(run(sheet, "select=\"n\"/>", POSITIONS, List.of("n")), 0), "before its own variable");
        assertEquals(List.of("A"), texts(run(sheet, "select=\"$w\"", POSITIONS, List.of("$w")), 2));
    }

    @Test
    void aBlockThatIsNeverReachedHasNoRows() {
        StepValues values = run("<xsl:template match=\"/\"><xsl:if test=\"false()\"><xsl:value-of select=\"r\"/></xsl:if></xsl:template>",
                "select=\"r\"", "<r/>", List.of("r"));
        assertEquals(Status.DONE, values.status());
        assertEquals(List.of(), values.rows());
        assertEquals(0, values.results().getFirst().tally().evaluated());
    }

    @Test
    void anOldVersionOfTheStylesheetMakesNoDifference() {
        text = sheet(TABLE).replace("version=\"3.0\"", "version=\"1.0\"");
        XsltBlockTree tree = XsltBlockParser.parse(text);
        StepValues values = ExampleValueRunner.runSteps(request(tree, POSITIONS), block(tree, "select=\"s\""),
                List.of("s", "concat(s, ' %')"), () -> false);
        assertEquals(List.of("0.5", "0.5 %"), texts(values, 1), values.toString());
    }

    /** Every value of the bundled stylesheets: its steps end in the value its own expression has in the same pass. */
    @ParameterizedTest(name = "{0}")
    @MethodSource("org.fxt.freexmltoolkit.service.xslt.blocks.values.ProbeFeasibilityTest#stylesheets")
    void theLastStepGivesWhatTheExpressionGives(Path file) throws Exception {
        XsltBlockTree tree = XsltBlockParser.parse(Files.readString(file));
        ExampleValueRunner.Request request = new ExampleValueRunner.Request(tree, file.toUri().toString(),
                Files.readString(INPUT), INPUT.toUri().toString(), Map.of(), TransformRunner.detectXsltOutputFormat(tree.text()));
        List<XsltBlock> blocks = new ArrayList<>();
        values(tree.root(), blocks);
        for (int i = 0; i < blocks.size(); i += Math.max(1, blocks.size() / 3)) {
            XsltBlock block = blocks.get(i);
            String expression = block.attribute("select").orElseThrow().value();
            List<String> steps = new ArrayList<>(ValueExpression.read(expression).results());
            steps.add(expression);
            StepValues values = ExampleValueRunner.runSteps(request, block, steps, () -> false);
            assertEquals(steps.size(), values.usable(), () -> expression + ": " + values.mistake() + values.message());
            for (StepValues.Row row : values.rows()) {
                assertEquals(row.values().getLast(), row.values().get(steps.size() - 2), expression);
            }
        }
    }

    private static void values(XsltBlock block, List<XsltBlock> found) {
        if (block.kind() == BlockKind.VALUE) {
            found.add(block);
        }
        block.children().forEach(child -> values(child, found));
    }

    // ----- helpers --------------------------------------------------------------

    private StepValues run(String declarations, String place, String xml, List<String> expressions) {
        text = sheet(declarations);
        XsltBlockTree tree = XsltBlockParser.parse(text);
        assertEquals(null, tree.error());
        StepValues values = ExampleValueRunner.runSteps(request(tree, xml), block(tree, place), expressions, () -> false);
        assertFalse(values.status() == Status.LIMIT);
        return values;
    }

    private XsltBlock block(XsltBlockTree tree, String source) {
        int at = text.indexOf(source);
        assertTrue(at >= 0, source);
        return tree.blockAt(at).orElseThrow();
    }

    private static List<String> first(StepValues values) {
        assertFalse(values.rows().isEmpty(), values.toString());
        return texts(values, 0);
    }

    private static List<String> texts(StepValues values, int row) {
        return values.rows().get(row).values().stream().map(StepValues.StepValue::text).toList();
    }

    private static ExampleValueRunner.Request request(XsltBlockTree tree, String xml) {
        return new ExampleValueRunner.Request(tree, null, xml, null, Map.of(), OutputFormat.XML);
    }

    private static String sheet(String declarations) {
        return "<xsl:stylesheet version=\"3.0\" xmlns:xsl=\"http://www.w3.org/1999/XSL/Transform\""
                + " xmlns:xs=\"http://www.w3.org/2001/XMLSchema\">\n" + declarations + "</xsl:stylesheet>";
    }
}
