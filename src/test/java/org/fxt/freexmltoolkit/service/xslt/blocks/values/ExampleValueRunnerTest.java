package org.fxt.freexmltoolkit.service.xslt.blocks.values;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Stream;

import org.fxt.freexmltoolkit.controls.shell.editor.TransformRunner;
import org.fxt.freexmltoolkit.service.XsltTransformationEngine;
import org.fxt.freexmltoolkit.service.XsltTransformationEngine.OutputFormat;
import org.fxt.freexmltoolkit.service.xslt.blocks.XsltBlock;
import org.fxt.freexmltoolkit.service.xslt.blocks.XsltBlockParser;
import org.fxt.freexmltoolkit.service.xslt.blocks.XsltBlockTree;
import org.fxt.freexmltoolkit.service.xslt.blocks.values.ExampleValues.Passes;
import org.fxt.freexmltoolkit.service.xslt.blocks.values.ExampleValues.Status;
import org.fxt.freexmltoolkit.service.xslt.blocks.values.ExampleValues.Tally;
import org.fxt.freexmltoolkit.service.xslt.blocks.values.ExampleValues.Value;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/** The values belong to the right block and the right pass, whatever way the stylesheet takes. */
class ExampleValueRunnerTest {

    private static final Path INPUT = Path.of("release/examples/xml/FundsXML_422_Bond_Fund.xml").toAbsolutePath();

    private String text;

    @Test
    void nestedLoopsKeepTheirPassesApart() {
        ExampleValues values = run("""
                <xsl:template match="/"><xsl:for-each select="r/g"><xsl:sort select="@n" order="descending"/>
                  <xsl:variable name="n" select="@n"/>
                  <xsl:for-each select="i"><xsl:value-of select="concat($n, .)"/></xsl:for-each>
                </xsl:for-each></xsl:template>
                """, "<r><g n='a'><i>1</i></g><g n='b'><i>2</i><i>3</i></g></r>");

        assertEquals(Status.DONE, values.status());
        assertEquals("b2", value(values, "concat($n, .)"));
        assertEquals("b", value(values, "name=\"n\""));
        Passes inner = values.passes(block("concat($n, .)")).orElseThrow();
        assertEquals(block("select=\"i\""), inner.loop());
        assertEquals(2, inner.size());
        assertEquals(List.of("b2", "b3"), texts(values, "concat($n, .)", inner.loop()));

        values.choose(inner.loop(), 1);
        assertEquals("b3", value(values, "concat($n, .)"));
        values.choose(block("select=\"r/g\""), 1);
        assertEquals("a", value(values, "name=\"n\""));
        assertEquals("a1", value(values, "concat($n, .)"), "the inner loop has only one pass here");
        assertEquals(1, values.value(block("select=\"i\"")).orElseThrow().items());
        assertEquals(new Tally(3, 0, 0), values.tally(block("concat($n, .)")).orElseThrow());
    }

    @Test
    void aRecursionReturnsToTheRightPass() {
        ExampleValues values = run("""
                <xsl:template match="/"><xsl:apply-templates select="n"/></xsl:template>
                <xsl:template match="n"><xsl:value-of select="@v"/><xsl:for-each select="n"><xsl:apply-templates select="."/>
                  <xsl:value-of select="concat('in ', @v)"/></xsl:for-each><xsl:value-of select="concat('end ', @v)"/></xsl:template>
                """, "<n v='1'><n v='2'><n v='3'/></n><n v='4'/></n>");

        XsltBlock template = block("match=\"n\"");
        assertEquals(List.of("1", "2", "3", "4"), texts(values, "\"@v\"", template));
        assertEquals(List.of("end 1", "end 2", "end 3", "end 4"), texts(values, "'end '", template));
        assertEquals(List.of("in 2", "in 4"), texts(values, "'in '", block("select=\"n\"><xsl:apply")));
        values.choose(template, 1);
        assertEquals("in 3", value(values, "'in '"));
        values.choose(template, 2);
        assertEquals(Optional.empty(), values.value(block("'in '")));
    }

    @Test
    void parametersAlsoTunneledOnes() {
        ExampleValues values = run("""
                <xsl:template match="/"><xsl:apply-templates select="r"><xsl:with-param name="t" select="'T'" tunnel="yes"/></xsl:apply-templates></xsl:template>
                <xsl:template match="r"><xsl:apply-templates select="i"/></xsl:template>
                <xsl:template match="i"><xsl:param name="t" tunnel="yes"/><xsl:value-of select="concat($t, .)"/></xsl:template>
                """, "<r><i>1</i></r>");

        assertEquals("T", value(values, "select=\"'T'\""));
        assertEquals("T", value(values, "<xsl:param name=\"t\""));
        assertEquals("T1", value(values, "concat($t, .)"));
    }

    @Test
    void aFunctionHasNoContextItem() {
        ExampleValues values = run("""
                <xsl:function name="f:twice" xmlns:f="u:f"><xsl:param name="a"/><xsl:variable name="b" select="$a * 2"/><xsl:sequence select="$b"/></xsl:function>
                <xsl:template match="/"><xsl:for-each select="1 to 3"><xsl:value-of xmlns:f="u:f" select="f:twice(.)"/></xsl:for-each></xsl:template>
                """, "<r/>");

        assertEquals(Status.DONE, values.status(), values.message());
        assertEquals("2", value(values, "select=\"$b\""));
        assertEquals("1", value(values, "name=\"a\""));
        assertEquals(List.of("2", "4", "6"), texts(values, "f:twice(.)", block("1 to 3")));
    }

    @Test
    void groupsAreCountedNotWhatIsGrouped() {
        ExampleValues values = run("""
                <xsl:template match="/"><xsl:for-each-group select="r/i" group-by="@k"><xsl:value-of select="current-grouping-key()"/>
                  <xsl:value-of select="count(current-group())"/></xsl:for-each-group></xsl:template>
                """, "<r><i k='x'/><i k='y'/><i k='x'/></r>");

        XsltBlock group = block("group-by");
        assertEquals(2, values.value(group).orElseThrow().items());
        assertEquals(List.of("x", "y"), texts(values, "current-grouping-key()", group));
        assertEquals(List.of("2", "1"), texts(values, "count(current-group())", group));
        assertEquals(List.of("x", "y"), texts(values, "group-by", group), "a pass is described by its first value");
    }

    @Test
    void conditionsAndTheBranchThatApplies() {
        ExampleValues values = run("""
                <xsl:template match="/"><xsl:for-each select="r/i"><xsl:if test="@a"><xsl:value-of select="@a"/></xsl:if>
                  <xsl:choose><xsl:when test=". = 1">one</xsl:when><xsl:when test=". = 2">two</xsl:when><xsl:otherwise>many</xsl:otherwise></xsl:choose>
                </xsl:for-each></xsl:template>
                """, "<r><i>2</i><i a='x'>3</i></r>");

        XsltBlock loop = block("select=\"r/i\"");
        XsltBlock choice = block("<xsl:choose>");
        assertEquals(0, values.value(block("test=\"@a\"")).orElseThrow().items());
        assertEquals(Optional.empty(), values.value(block("select=\"@a\"")), "not reached");
        assertEquals(block("test=\". = 2\""), values.branch(choice).orElseThrow());
        assertEquals(0, values.value(block("<xsl:otherwise>")).orElseThrow().items());
        values.choose(loop, 1);
        assertEquals("x", value(values, "select=\"@a\""));
        assertEquals(block("<xsl:otherwise>"), values.branch(choice).orElseThrow());
    }

    @Test
    void emptyValuesAreCounted() {
        ExampleValues values = run("""
                <xsl:template match="/"><xsl:for-each select="r/i"><xsl:value-of select="@k"/><xsl:value-of select="nothing"/></xsl:for-each></xsl:template>
                """, "<r><i k='x'/><i k=''/><i/></r>");

        assertEquals(new Tally(3, 2, 1), values.tally(block("@k")).orElseThrow());
        assertEquals(new Tally(3, 3, 3), values.tally(block("nothing")).orElseThrow());
        assertEquals(new Value(0, ""), values.value(block("nothing")).orElseThrow());
    }

    @Test
    void whatHasNoTextIsNamedAndLongTextIsCut() {
        ExampleValues values = run("""
                <xsl:template match="/"><xsl:variable name="m" select="map{'a': 1}, [1, 2], 5"/><xsl:variable name="l" select="string-join((1 to 500))"/></xsl:template>
                """, "<r/>");

        assertEquals(new Value(3, "(map) (array) 5"), values.value(block("name=\"m\"")).orElseThrow());
        assertEquals(201, value(values, "name=\"l\"").length());
        assertTrue(value(values, "name=\"l\"").endsWith("…"));
    }

    @Test
    void theOwnMessagesOfTheStylesheetAreKeptAndProbesAreNot() {
        String xslt = sheet("<xsl:template match=\"/\"><xsl:message select=\"'mine'\"/><xsl:value-of select=\"1\"/></xsl:template>");
        ProbeInstrumenter.Instrumented copy = ProbeInstrumenter.instrument(XsltBlockParser.parse(xslt));
        ProbeCollector collector = new ProbeCollector(copy);
        var run = XsltTransformationEngine.getInstance().transformSandboxed("<r/>", null, copy.text(), null, Map.of(),
                OutputFormat.XML, ExampleValueRunner.LIMIT, List.of(), collector::accept, null);

        assertEquals(List.of("mine"), run.result().getMessages().stream().map(m -> m.getMessage()).toList());
        assertFalse(collector.passes().isEmpty());
    }

    @Test
    void aMessageThatTerminatesKeepsTheValuesBefore() {
        ExampleValues values = run("""
                <xsl:template match="/"><xsl:value-of select="r"/>
                <xsl:message terminate="yes" select="'enough'"/><xsl:value-of select="2"/></xsl:template>
                """, "<r>first</r>");

        assertEquals(Status.FAILED, values.status());
        assertEquals(block("terminate").line(), values.line(), values.message());
        assertEquals("first", value(values, "select=\"r\""));
        assertEquals(Optional.empty(), values.value(block("select=\"2\"")));
    }

    @Test
    void anErrorNamesTheLineOfTheStylesheet() {
        ExampleValues values = run("""
                <xsl:template match="/">
                <xsl:value-of select="xs:integer(r)" xmlns:xs="http://www.w3.org/2001/XMLSchema"/></xsl:template>
                """, "<r>x</r>");

        assertEquals(Status.FAILED, values.status());
        assertEquals(block("xs:integer(r)").line(), values.line());
        assertEquals(Optional.empty(), values.value(block("xs:integer(r)")), "the failed probe says nothing");
    }

    @Test
    void onlyTheFirstPassesAreKeptButAllAreCounted() {
        ExampleValues values = run("""
                <xsl:template match="/"><xsl:for-each select="1 to 30000"><xsl:value-of select="."/></xsl:for-each><xsl:value-of select="'after'"/></xsl:template>
                """, "<r/>");

        assertEquals(Status.DONE, values.status());
        Passes passes = values.passes(block("select=\".\"")).orElseThrow();
        assertEquals(ProbeCollector.MAX_PASSES, passes.kept());
        assertEquals(30000, passes.size());
        assertEquals(30000, values.tally(block("select=\".\"")).orElseThrow().evaluated());
        assertEquals("after", value(values, "'after'"), "what follows a long loop has its value too");
    }

    @Test
    void theTimeLimitAndARequestToStopEndTheRun() {
        String endless = """
                <xsl:template match="/"><xsl:value-of select="'start'"/><xsl:for-each select="1 to 20000000"><xsl:value-of select="."/></xsl:for-each></xsl:template>
                """;
        XsltBlockTree tree = parse(endless);
        ExampleValues early = ExampleValueRunner.run(request(tree, "<r/>"), () -> false, Duration.ofNanos(1));
        assertEquals(Status.LIMIT, early.status());
        assertEquals(Optional.empty(), early.value(block("'start'")), "the time was up before the first value");

        // the time also counts while the stylesheet is compiled, which takes long on a busy computer
        ExampleValues limited = early;
        for (int seconds = 1; seconds <= 32 && limited.value(block("'start'")).isEmpty(); seconds *= 2) {
            limited = ExampleValueRunner.run(request(tree, "<r/>"), () -> false, Duration.ofSeconds(seconds));
            assertEquals(Status.LIMIT, limited.status());
        }
        assertEquals("start", value(limited, "'start'"));

        AtomicBoolean stop = new AtomicBoolean();
        long start = System.nanoTime();
        ExampleValueRunner.run(request(tree, "<r/>"), () -> stop.getAndSet(true));
        assertTrue(System.nanoTime() - start < Duration.ofSeconds(3).toNanos(), "stopped at once");
    }

    @Test
    void nothingIsWritten(@TempDir Path folder) throws Exception {
        text = sheet("<xsl:template match=\"/\"><xsl:result-document href=\"out.xml\"><a><xsl:value-of select=\"r\"/></a>"
                + "</xsl:result-document></xsl:template>");
        Path xslt = Files.writeString(folder.resolve("s.xslt"), text);
        Path xml = Files.writeString(folder.resolve("i.xml"), "<r>v</r>");
        ExampleValues values = ExampleValueRunner.run(new ExampleValueRunner.Request(XsltBlockParser.parse(text),
                xslt.toUri().toString(), "<r>v</r>", xml.toUri().toString(), Map.of(), OutputFormat.XML), () -> false);

        assertEquals("v", value(values, "select=\"r\""));
        try (Stream<Path> files = Files.list(folder)) {
            assertEquals(2, files.count());
        }
    }

    @Test
    void theGivenParametersAreUsed() {
        XsltBlockTree tree = parse("<xsl:param name=\"p\" select=\"'default'\"/><xsl:template match=\"/\"><xsl:value-of select=\"$p\"/></xsl:template>");
        ExampleValues values = ExampleValueRunner.run(new ExampleValueRunner.Request(tree, null, "<r/>", null,
                Map.of("p", "given"), OutputFormat.XML), () -> false);
        assertEquals("given", value(values, "\"$p\""));
    }

    /** The bundled stylesheets with the bundled example; one selects every node again and again and reaches the time limit. */
    @ParameterizedTest(name = "{0}")
    @MethodSource("org.fxt.freexmltoolkit.service.xslt.blocks.values.ProbeFeasibilityTest#stylesheets")
    void theExamplesGiveValues(Path file) throws Exception {
        text = Files.readString(file);
        boolean slow = file.getFileName().toString().equals("xpath_list.xslt");
        ExampleValues values = ExampleValueRunner.run(new ExampleValueRunner.Request(XsltBlockParser.parse(text),
                file.toUri().toString(), Files.readString(INPUT), INPUT.toUri().toString(), Map.of(),
                TransformRunner.detectXsltOutputFormat(text)), () -> false,
                slow ? Duration.ofSeconds(2) : Duration.ofSeconds(60)); // the usual limit depends on the load of the computer

        assertTrue(values.status() == Status.DONE || slow, () -> values.status() + " " + values.message());
    }

    // ----- helpers --------------------------------------------------------------

    private ExampleValues run(String declarations, String xml) {
        return ExampleValueRunner.run(request(parse(declarations), xml), () -> false);
    }

    private XsltBlockTree parse(String declarations) {
        text = sheet(declarations);
        XsltBlockTree tree = XsltBlockParser.parse(text);
        assertEquals(null, tree.error());
        return tree;
    }

    private static ExampleValueRunner.Request request(XsltBlockTree tree, String xml) {
        return new ExampleValueRunner.Request(tree, null, xml, null, Map.of(), OutputFormat.XML);
    }

    private static String sheet(String declarations) {
        return "<xsl:stylesheet version=\"3.0\" xmlns:xsl=\"http://www.w3.org/1999/XSL/Transform\">\n" + declarations
                + "</xsl:stylesheet>";
    }

    /** The innermost block at the first occurrence of {@code source}. */
    private XsltBlock block(String source) {
        int at = text.indexOf(source);
        assertTrue(at >= 0, source);
        return XsltBlockParser.parse(text).blockAt(at).orElseThrow();
    }

    private String value(ExampleValues values, String source) {
        return values.value(block(source)).map(Value::text).orElse(null);
    }

    private List<String> texts(ExampleValues values, String source, XsltBlock loop) {
        return values.values(block(source), loop).stream().map(v -> v.map(Value::text).orElse("-")).toList();
    }
}
