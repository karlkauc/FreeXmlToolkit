package org.fxt.freexmltoolkit.service.xslt.blocks.values;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.StringReader;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.transform.stream.StreamSource;

import org.fxt.freexmltoolkit.controls.shell.editor.TransformRunner;
import org.fxt.freexmltoolkit.service.XsltTransformationEngine;
import org.fxt.freexmltoolkit.service.XsltTransformationEngine.OutputFormat;
import org.fxt.freexmltoolkit.service.XsltTransformationEngine.SandboxedTransformation;
import org.fxt.freexmltoolkit.service.XsltTransformationResult;
import org.fxt.freexmltoolkit.service.xmledit.EditPlan;
import org.fxt.freexmltoolkit.service.xmledit.TextEdit;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.xml.sax.InputSource;
import org.xml.sax.SAXException;
import org.xml.sax.helpers.DefaultHandler;

import net.sf.saxon.s9api.Processor;
import net.sf.saxon.s9api.XsltTransformer;

/**
 * Proves the idea behind the example values of the XSLT block view (decision D6 in
 * {@code docs/superpowers/specs/2026-12-31-xslt-graphic-editor-design.md}): a copy of a stylesheet with an
 * {@code xsl:message} in front of its instructions reports their values and does not change the result. The probes are
 * inserted into the text; the scanner here is as small as this test needs, the application gets its own.
 */
class ProbeFeasibilityTest {

    private static final Path EXAMPLES = Path.of("release/examples").toAbsolutePath();
    private static final Path INPUT = EXAMPLES.resolve("xml/FundsXML_422_Bond_Fund.xml");
    private static final Duration LIMIT = Duration.ofSeconds(10);

    /** Selects every node of the input again and again; runs into the time limit with probes. */
    private static final String REACHES_THE_LIMIT = "xpath_list.xslt";
    private static final String MALFORMED = "FundsXML_TechnicalReport.xsl";

    private static final String XSLT_NS = "http://www.w3.org/1999/XSL/Transform";
    private static final List<String> REPORT = Collections.synchronizedList(new ArrayList<>());
    private static String input;

    @BeforeAll
    static void readInput() throws IOException {
        input = Files.readString(INPUT);
    }

    @AfterAll
    static void writeReport() throws IOException {
        Path report = Path.of("build/reports/probe-feasibility.tsv");
        Files.createDirectories(report.getParent());
        Collections.sort(REPORT);
        Files.writeString(report, "file\tprobes\tmessages\toriginal ms\twith probes ms\textra ms\tresult\n"
                + String.join("\n", REPORT) + "\n");
    }

    static Stream<Path> wellFormedStylesheets() throws IOException {
        return stylesheets().stream().filter(ProbeFeasibilityTest::isWellFormed);
    }

    @Test
    void onlyTheKnownExampleIsMalformed() throws IOException {
        List<String> malformed = stylesheets().stream().filter(p -> !isWellFormed(p))
                .map(p -> p.getFileName().toString()).toList();
        assertEquals(List.of(MALFORMED), malformed);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("wellFormedStylesheets")
    void probesDoNotChangeTheResult(Path file) throws Exception {
        String xslt = Files.readString(file);
        Probed probed = Prober.probe(xslt);

        SandboxedTransformation original = run(file, xslt, LIMIT);
        SandboxedTransformation copy = run(file, probed.text(), LIMIT);
        SandboxedTransformation again = run(file, xslt, LIMIT); // the first run also warms the JVM up
        long originalMs = Math.min(original.result().getExecutionTime(), again.result().getExecutionTime());
        long copyMs = copy.result().getExecutionTime();
        String name = file.getFileName().toString();

        if (name.equals(REACHES_THE_LIMIT)) {
            record(file, probed, "-", originalMs, copyMs, copy.timedOut() ? "time limit" : "finished");
            assertFalse(original.timedOut(), "the stylesheet itself finishes");
            assertTrue(copy.timedOut(), "the copy is stopped at the time limit");
            assertFalse(copy.result().isSuccess());
            assertTrue(copyMs < LIMIT.toMillis() + 5_000, "stopped soon after the limit, not after " + copyMs + " ms");
            return;
        }

        boolean same = original.result().isSuccess() && copy.result().isSuccess()
                && normalise(original).equals(normalise(copy));
        record(file, probed, same ? String.valueOf(countMessages(file, probed.text())) : "-", originalMs, copyMs,
                same ? "same" : copy.timedOut() ? "time limit" : "DIFFERENT");
        assertTrue(original.result().isSuccess(), () -> "original: " + original.result().getErrorMessage());
        assertFalse(copy.timedOut(), "time limit reached with probes");
        assertTrue(copy.result().isSuccess(), () -> "with probes: " + copy.result().getErrorMessage());
        assertEquals(normalise(original), normalise(copy));
    }

    @Test
    void messagesOfALoopArrivePassByPass() {
        String xslt = """
                <xsl:stylesheet version="3.0" xmlns:xsl="http://www.w3.org/1999/XSL/Transform">
                  <xsl:template match="/">
                    <out><xsl:for-each select="r/g">
                      <xsl:sort select="@n" order="descending"/>
                      <xsl:variable name="n" select="@n"/>
                      <xsl:for-each select="i"><xsl:value-of select="concat($n, .)"/></xsl:for-each>
                    </xsl:for-each></out>
                  </xsl:template>
                </xsl:stylesheet>
                """;
        SandboxedTransformation run = runSmall("<r><g n='a'><i>1</i></g><g n='b'><i>2</i><i>3</i></g></r>",
                Prober.probe(xslt).text());

        assertEquals(List.of(
                "for-each=2",
                "pass 1/2", "variable=b", "for-each=2", "pass 1/2", "value-of=b2", "pass 2/2", "value-of=b3",
                "pass 2/2", "variable=a", "for-each=1", "pass 1/1", "value-of=a1"), probeTexts(run));
    }

    /** A test behind an earlier branch may only be valid because that branch was not taken. */
    @Test
    void anErrorInAProbeDoesNotStopTheRun() {
        String xslt = """
                <xsl:stylesheet version="3.0" xmlns:xsl="http://www.w3.org/1999/XSL/Transform">
                  <xsl:template match="/">
                    <out><xsl:choose>
                      <xsl:when test="not(r/@n castable as xs:integer)" xmlns:xs="http://www.w3.org/2001/XMLSchema">no number</xsl:when>
                      <xsl:when test="xs:integer(r/@n) gt 5" xmlns:xs="http://www.w3.org/2001/XMLSchema">big</xsl:when>
                    </xsl:choose></out>
                  </xsl:template>
                </xsl:stylesheet>
                """;
        SandboxedTransformation original = runSmall("<r n='x'/>", xslt);
        SandboxedTransformation copy = runSmall("<r n='x'/>", Prober.probe(xslt).text());

        assertTrue(original.result().isSuccess(), original.result().getErrorMessage());
        assertTrue(copy.result().isSuccess(), copy.result().getErrorMessage());
        assertEquals(original.result().getOutputContent(), copy.result().getOutputContent());
    }

    // ----- running ----------------------------------------------------------

    private static SandboxedTransformation run(Path file, String xslt, Duration limit) {
        return XsltTransformationEngine.getInstance().transformSandboxed(input, INPUT.toUri().toString(), xslt,
                file.toUri().toString(), Map.of(), TransformRunner.detectXsltOutputFormat(xslt), limit,
                List.of(file.getParent(), INPUT.getParent()));
    }

    private static SandboxedTransformation runSmall(String xml, String xslt) {
        return XsltTransformationEngine.getInstance().transformSandboxed(xml, null, xslt, null, Map.of(),
                OutputFormat.XML, LIMIT, List.of());
    }

    private static List<String> probeTexts(SandboxedTransformation run) {
        assertTrue(run.result().isSuccess(), run.result().getErrorMessage());
        return run.result().getMessages().stream().map(XsltTransformationResult.TransformationMessage::getMessage)
                .map(m -> m.substring(m.indexOf('|') + 1)).toList();
    }

    /**
     * Counts the probe messages of a run. {@code transformSandboxed} keeps the first 1,000 messages and only their text,
     * so this uses the engine library directly.
     */
    private static long countMessages(Path file, String xslt) throws Exception {
        Processor processor = new Processor(false);
        var compiler = processor.newXsltCompiler();
        compiler.setErrorReporter(e -> { });
        StreamSource source = new StreamSource(new StringReader(xslt), file.toUri().toString());
        XsltTransformer transformer = compiler.compile(source).load();
        transformer.setSource(new StreamSource(new StringReader(input), INPUT.toUri().toString()));
        transformer.setDestination(processor.newSerializer(new StringWriter()));
        transformer.setResultDocumentHandler(uri -> processor.newSerializer(new StringWriter()));
        transformer.setErrorReporter(e -> { });
        long[] count = {0};
        transformer.setMessageHandler(message -> {
            var first = message.getContent().children().iterator();
            if (first.hasNext() && first.next().getNodeName() instanceof net.sf.saxon.s9api.QName name
                    && Prober.PROBE_NS.equals(name.getNamespace())) {
                count[0]++;
            }
        });
        transformer.transform();
        return count[0];
    }

    private static void record(Path file, Probed probed, String messages, long originalMs, long copyMs, String result) {
        REPORT.add(String.format(Locale.ROOT, "%s/%s\t%d\t%s\t%d\t%d\t%d\t%s", file.getParent().getFileName(),
                file.getFileName(), probed.probes(), messages, originalMs, copyMs, copyMs - originalMs, result));
    }

    // ----- comparing --------------------------------------------------------

    private static final Pattern DATE_TIME = Pattern.compile(
            "\\d{4}-\\d\\d-\\d\\d[T ]\\d\\d:\\d\\d(:\\d\\d(\\.\\d+)?)?(Z|[+-]\\d\\d:\\d\\d)?");
    private static final Pattern TIME = Pattern.compile("\\b\\d\\d:\\d\\d(:\\d\\d(\\.\\d+)?)?\\b");
    private static final Pattern GENERATED_ID = Pattern.compile("\\bd\\d+e\\d+\\b");

    /** Output and result documents, without what differs between any two runs. */
    private static String normalise(SandboxedTransformation run) {
        StringBuilder all = new StringBuilder(String.valueOf(run.result().getOutputContent()));
        run.resultDocuments().forEach((uri, text) -> all.append("\n== ").append(uri).append('\n').append(text));
        String text = TIME.matcher(DATE_TIME.matcher(all).replaceAll("DATETIME")).replaceAll("TIME");
        // the same node must still get the same id everywhere
        Map<String, String> ids = new LinkedHashMap<>();
        return GENERATED_ID.matcher(text)
                .replaceAll(m -> ids.computeIfAbsent(m.group(), k -> "ID" + (ids.size() + 1)));
    }

    // ----- files ------------------------------------------------------------

    private static List<Path> stylesheets() throws IOException {
        List<Path> files = new ArrayList<>();
        for (String folder : List.of("xslt", "xsl")) {
            try (Stream<Path> list = Files.list(EXAMPLES.resolve(folder))) {
                list.filter(p -> p.getFileName().toString().matches(".*\\.xslt?")).sorted().forEach(files::add);
            }
        }
        return files;
    }

    private static boolean isWellFormed(Path file) {
        try (var in = Files.newInputStream(file)) {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            var builder = factory.newDocumentBuilder();
            builder.setErrorHandler(new DefaultHandler()); // throws on a fatal error, prints nothing
            builder.parse(new InputSource(in));
            return true;
        } catch (SAXException e) {
            return false;
        } catch (Exception e) {
            throw new IllegalStateException(file.toString(), e);
        }
    }

    // ----- inserting probes -------------------------------------------------

    /** A stylesheet with probes. */
    private record Probed(String text, int probes) {
    }

    private static final class Prober {

        static final String PROBE_NS = "urn:fxt:probe";
        private static final Pattern MARKUP = Pattern.compile(
                "<!--.*?-->|<!\\[CDATA\\[.*?]]>|<\\?.*?\\?>|<!DOCTYPE[^\\[>]*(?:\\[.*?]\\s*)?>"
                        + "|</([^\\s>]+)\\s*>|<([^\\s/>!?]+)((?:[^\"'>]|\"[^\"]*\"|'[^']*')*)>", Pattern.DOTALL);
        private static final Pattern ATTRIBUTE = Pattern.compile("([^\\s=]+)\\s*=\\s*(\"[^\"]*\"|'[^']*')");

        private static final class Element {
            private final String name;
            private final int start;
            private final int startTagEnd;
            private final Map<String, String> attributes;
            private final List<Element> children = new ArrayList<>();
            private int end;

            Element(String name, int start, int startTagEnd, Map<String, String> attributes) {
                this.name = name;
                this.start = start;
                this.startTagEnd = startTagEnd;
                this.attributes = attributes;
            }
        }

        private final String prefix;
        /** One insertion per offset: {@link EditPlan} would reverse several at the same place. */
        private final Map<Integer, StringBuilder> insertions = new LinkedHashMap<>();
        private int count;

        private Prober(String prefix) {
            this.prefix = prefix;
        }

        static Probed probe(String xslt) {
            Matcher ns = Pattern.compile("xmlns:([\\w.-]+)\\s*=\\s*[\"']" + Pattern.quote(XSLT_NS) + "[\"']")
                    .matcher(xslt);
            assertTrue(ns.find(), "a prefix for XSLT");
            Prober prober = new Prober(ns.group(1) + ":");
            prober.visit(scan(xslt), null);
            List<TextEdit> edits = new ArrayList<>();
            prober.insertions.forEach((at, text) -> edits.add(new TextEdit(at, at, text.toString())));
            return new Probed(new EditPlan(edits).applyTo(xslt), prober.count);
        }

        private static Element scan(String text) {
            Deque<Element> open = new ArrayDeque<>();
            Element root = null;
            Matcher m = MARKUP.matcher(text);
            while (m.find()) {
                if (m.group(1) != null) {
                    Element closed = open.pop();
                    assertEquals(closed.name, m.group(1));
                    closed.end = m.end();
                } else if (m.group(2) != null) {
                    Map<String, String> attributes = new LinkedHashMap<>();
                    Matcher a = ATTRIBUTE.matcher(m.group(3));
                    while (a.find()) {
                        attributes.put(a.group(1), a.group(2)); // with its quotes
                    }
                    Element element = new Element(m.group(2), m.start(), m.end(), attributes);
                    if (open.isEmpty()) {
                        root = element;
                    } else {
                        open.peek().children.add(element);
                    }
                    if (m.group(3).endsWith("/")) {
                        element.end = m.end();
                    } else {
                        open.push(element);
                    }
                }
            }
            assertTrue(open.isEmpty() && root != null, "every element is closed");
            return root;
        }

        private void visit(Element e, Element parent) {
            String kind = e.name.startsWith(prefix) ? e.name.substring(prefix.length()) : "";
            String select = e.attributes.get("select");
            switch (kind) {
                case "value-of", "sequence", "copy-of" -> {
                    if (select != null) {
                        insert(e, e.start, kind + "=", select, "%s");
                    }
                }
                case "for-each" -> {
                    insert(e, e.start, "for-each=", select, "count(%s)");
                    int body = e.startTagEnd;
                    for (Element child : e.children) {
                        if (child.name.equals(prefix + "sort")) {
                            body = child.end;
                        }
                    }
                    if (body < e.end) {
                        insert(e, body, "pass ", "\"\"", "concat(position(), '/', last())");
                    }
                }
                case "apply-templates" -> insert(e, e.start, "apply-templates=",
                        select == null ? "\"node()\"" : select, "count(%s)");
                case "if" -> insert(e, e.start, "if=", e.attributes.get("test"), "boolean(%s)");
                case "choose" -> e.children.stream().filter(c -> c.name.equals(prefix + "when"))
                        .forEach(when -> insert(when, e.start, "when=", when.attributes.get("test"), "boolean(%s)"));
                case "variable" -> {
                    // a declaration at the top level has no place for an instruction beside it
                    if (select != null && parent != null && !parent.name.matches(
                            Pattern.quote(prefix) + "(stylesheet|transform|package|override)")) {
                        insert(e, e.end, "variable=", "\"$" + unquote(e.attributes.get("name")) + "\"", "%s");
                    }
                }
                default -> { }
            }
            for (Element child : e.children) {
                visit(child, e);
            }
        }

        /**
         * Copies the expression as it is written, so it keeps its quote character and its escapes, and the namespaces
         * declared on its own element: the probe stands outside of it, and one undeclared prefix would stop the whole
         * copy from compiling.
         */
        private void insert(Element source, int at, String label, String quoted, String pattern) {
            char quote = quoted.charAt(0);
            char other = quote == '"' ? '\'' : '"';
            String value = pattern.replace("%s", "(" + unquote(quoted) + ")");
            String select = "substring(string-join(for $fxt-i in subsequence((" + value + "), 1, 20) return string($fxt-i), "
                    + other + " " + other + "), 1, 200)";
            count++;
            insertions.computeIfAbsent(at, k -> new StringBuilder()).append("<").append(prefix)
                    .append("message").append(namespaces(source)).append("><p xmlns=\"").append(PROBE_NS).append("\" b=\"").append(count).append("\">")
                    .append(count).append('|').append(label).append("<").append(prefix).append("value-of select=")
                    .append(quote).append(select).append(quote).append("/></p></").append(prefix).append("message>");
        }

        private static String namespaces(Element source) {
            StringBuilder sb = new StringBuilder();
            source.attributes.forEach((name, quoted) -> {
                if (name.startsWith("xmlns:") || name.equals("xpath-default-namespace")) {
                    sb.append(' ').append(name).append('=').append(quoted);
                }
            });
            return sb.toString();
        }

        private static String unquote(String quoted) {
            return quoted.substring(1, quoted.length() - 1);
        }
    }
}
