package org.fxt.freexmltoolkit.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.StringReader;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;

import javax.xml.transform.stream.StreamSource;

import org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlElement;
import org.fxt.freexmltoolkit.controls.v2.xmleditor.serialization.StreamingXmlParser;
import org.fxt.freexmltoolkit.controls.v2.xmleditor.view.XmlGridQuery;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.sun.net.httpserver.HttpServer;

import net.sf.saxon.s9api.Processor;
import net.sf.saxon.s9api.SaxonApiException;
import net.sf.saxon.s9api.XdmNode;

/**
 * Saxon processors that evaluate expressions from documents or the user (Query Console XPath mode,
 * grid formulas and filters) neither reach the network nor let a document read local files or
 * exhaust memory through entities.
 */
class SaxonResourceAccessTest {

    @TempDir
    Path tmp;

    private HttpServer server;
    private final AtomicInteger requests = new AtomicInteger();
    private String remote;

    @BeforeEach
    void startServer() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            requests.incrementAndGet();
            byte[] body = "<remote>leaked</remote>".getBytes();
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        remote = "http://127.0.0.1:" + server.getAddress().getPort() + "/data.xml";
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
    }

    private static String billionLaughs() {
        StringBuilder xml = new StringBuilder("<?xml version=\"1.0\"?>\n<!DOCTYPE lolz [\n<!ENTITY lol \"lol\">\n");
        String previous = "lol";
        for (int i = 1; i <= 9; i++) {
            String name = "lol" + i;
            xml.append("<!ENTITY ").append(name).append(" \"").append(("&" + previous + ";").repeat(10)).append("\">\n");
            previous = name;
        }
        return xml.append("]>\n<lolz>&").append(previous).append(";</lolz>\n").toString();
    }

    private static XdmNode parse(Processor processor, String xml) throws SaxonApiException {
        return processor.newDocumentBuilder().build(new StreamSource(new StringReader(xml)));
    }

    @Test
    void entityExpansionIsBounded() {
        Processor processor = SaxonResourceAccess.restrictedProcessor();
        // Unbounded, Saxon's parser ran out of memory after two minutes
        SaxonApiException e = assertTimeoutPreemptively(Duration.ofSeconds(30),
                () -> assertThrows(SaxonApiException.class, () -> parse(processor, billionLaughs())));
        assertTrue(e.getMessage().contains("entity expansions"), e.getMessage());
    }

    @Test
    void externalEntitiesDoNotReadLocalFiles() throws Exception {
        Path secret = Files.writeString(tmp.resolve("secret.txt"), "TOP-SECRET");
        String xxe = "<?xml version=\"1.0\"?><!DOCTYPE d [<!ENTITY s SYSTEM \"" + secret.toUri() + "\">]><d>&s;</d>";
        XdmNode doc = parse(SaxonResourceAccess.restrictedProcessor(), xxe);
        assertFalse(doc.getStringValue().contains("TOP-SECRET"));
    }

    @Test
    void internalEntitiesStillWork() throws Exception {
        XdmNode doc = parse(SaxonResourceAccess.restrictedProcessor(),
                "<?xml version=\"1.0\"?><!DOCTYPE d [<!ENTITY co \"ACME\">]><d>&co; Inc.</d>");
        assertEquals("ACME Inc.", doc.getStringValue());
    }

    @Test
    void theXPathModeRefusesRemoteDocButReadsLocalFiles() throws Exception {
        XmlServiceImpl service = new XmlServiceImpl();
        RuntimeException refused = assertThrows(RuntimeException.class,
                () -> service.getXmlFromXpath("<r/>", "string(doc('" + remote + "'))"));
        assertTrue(refused.getMessage().contains("Blocked remote resource"), refused.getMessage());
        assertEquals(0, requests.get(), "no request reached the server");

        Path local = Files.writeString(tmp.resolve("local.xml"), "<l>local value</l>");
        assertEquals("local value", service.getXmlFromXpath("<r/>", "string(doc('" + local.toUri() + "'))"));
    }

    @Test
    void gridFormulasRefuseRemoteDoc() throws Exception {
        XmlElement root = new StreamingXmlParser().parse("<r><a>1</a></r>").getRootElement();
        assertThrows(IllegalArgumentException.class,
                () -> XmlGridQuery.evaluate(root, "string(doc('" + remote + "'))"));
        assertEquals(0, requests.get(), "no request reached the server");
        assertEquals("1", XmlGridQuery.evaluate(root, "string(a)").text(), "ordinary formulas still work");
    }

    /** {@code jar:http://…!/x} made Java download the archive: a document could put a file's content into the URL. */
    @Test
    void anArchiveUrlAroundARemoteOneIsRefused() throws Exception {
        String jar = "jar:" + remote + "!/x";
        XmlServiceImpl service = new XmlServiceImpl();
        for (String expression : new String[] {"unparsed-text('" + jar + "')", "string(doc('" + jar + "'))",
            "string-join(unparsed-text-lines('" + jar + "'))", "string(count(collection('" + jar + "')))"}) {
            assertThrows(RuntimeException.class, () -> service.getXmlFromXpath("<r/>", expression), expression);
        }
        assertEquals(0, requests.get(), "no request reached the server");
    }

    @Test
    void aCollectionCatalogCannotListRemoteDocuments() throws Exception {
        Path catalog = Files.writeString(tmp.resolve("catalog.xml"),
                "<collection stable=\"true\"><doc href=\"" + remote + "\"/></collection>");
        Processor processor = SaxonResourceAccess.restrictedProcessor();
        assertThrows(SaxonApiException.class, () -> processor.newXPathCompiler()
                .evaluate("collection('" + catalog.toUri() + "') ! string(.)", null));
        assertEquals(0, requests.get(), "no request reached the server");
    }

    @Test
    void collectionsOfLocalFilesStillWork() throws Exception {
        Files.writeString(tmp.resolve("a.xml"), "<v>1</v>");
        Files.writeString(tmp.resolve("b.xml"), "<v>2</v>");
        Processor processor = SaxonResourceAccess.restrictedProcessor();
        assertEquals("3", processor.newXPathCompiler()
                .evaluateSingle("sum(collection('" + tmp.toUri() + "?select=*.xml')/v)", null).getStringValue());
        assertThrows(SaxonApiException.class, () -> processor.newXPathCompiler()
                .evaluate("collection('" + tmp.toUri() + "?select=*.xml;parser=java.util.ArrayList')", null));
    }

    /** A formula is saved in the document and runs when the grid shows it: it reads no other file at all. */
    @Test
    void gridFormulasReadNoFiles() throws Exception {
        Path secret = Files.writeString(tmp.resolve("secret.txt"), "TOP-SECRET");
        XmlElement root = new StreamingXmlParser().parse("<r><a>1</a></r>").getRootElement();
        for (String expression : new String[] {"unparsed-text('" + secret.toUri() + "')",
            "string(doc('" + secret.toUri() + "'))", "count(uri-collection('" + tmp.toUri() + "'))"}) {
            assertThrows(IllegalArgumentException.class, () -> XmlGridQuery.evaluate(root, expression), expression);
        }
        assertEquals("false", XmlGridQuery.evaluate(root, "unparsed-text-available('" + secret.toUri() + "')").text());
        assertEquals("0", XmlGridQuery.evaluate(root, "count(available-environment-variables())").text());
    }

    /** Opening a stylesheet checks it: its static expressions must neither read files nor reach the network. */
    @Test
    void checkingAStylesheetEvaluatesNoReads() throws Exception {
        Path secret = Files.writeString(tmp.resolve("secret.txt"), "TOP-SECRET");
        String xslt = """
                <xsl:stylesheet version="3.0" xmlns:xsl="http://www.w3.org/1999/XSL/Transform">
                  <xsl:variable name="s" static="yes" select="unparsed-text('%s')"/>
                  <xsl:variable name="x" static="yes" select="unparsed-text-available('jar:%s!/' || $s)"/>
                  <xsl:template match="/"/>
                </xsl:stylesheet>
                """;
        XsltTransformationEngine engine = XsltTransformationEngine.getInstance();
        assertEquals(java.util.List.of(), engine.checkStylesheet(xslt.formatted(secret.toUri(), remote), null, null),
                "a read that was not made is no error of the stylesheet");
        assertEquals(0, requests.get(), "no request reached the server");

        Files.writeString(tmp.resolve("module.xsl"), """
                <xsl:stylesheet version="3.0" xmlns:xsl="http://www.w3.org/1999/XSL/Transform">
                  <xsl:template name="t"/>
                </xsl:stylesheet>
                """);
        String main = """
                <xsl:stylesheet version="3.0" xmlns:xsl="http://www.w3.org/1999/XSL/Transform">
                  <xsl:include href="module.xsl"/>
                  <xsl:template match="/"><xsl:call-template name="%s"/></xsl:template>
                </xsl:stylesheet>
                """;
        String systemId = tmp.resolve("main.xsl").toUri().toString();
        assertEquals(0, engine.checkStylesheet(main.formatted("t"), systemId, null).size(), "modules still load");
        assertEquals(1, engine.checkStylesheet(main.formatted("missing"), systemId, null).size());
    }

    /** The sandbox of the MCP server: static expressions run while the stylesheet compiles. */
    @Test
    void theSandboxHoldsWhileTheStylesheetCompiles() throws Exception {
        Path root = Files.createDirectory(tmp.resolve("root"));
        Path secret = Files.writeString(tmp.resolve("secret.txt"), "TOP-SECRET");
        Files.writeString(tmp.resolve("secret.xml"), "<s>TOP-SECRET</s>");
        String home = System.getProperty("user.home");
        for (String expression : new String[] {"unparsed-text('" + secret.toUri() + "')",
            "string(doc('" + tmp.resolve("secret.xml").toUri() + "'))",
            "string-join(uri-collection('" + tmp.toUri() + "'))", "system-property('user.home')",
            "string(unparsed-text-available('jar:" + remote + "!/x'))",
            "function-lookup(xs:QName('fn:system-property'), 1)('user.home')"}) {
            String xslt = """
                    <xsl:stylesheet version="3.0" xmlns:xsl="http://www.w3.org/1999/XSL/Transform"
                        xmlns:xs="http://www.w3.org/2001/XMLSchema" xmlns:fn="http://www.w3.org/2005/xpath-functions">
                      <xsl:variable name="s" static="yes" select="%s"/>
                      <xsl:template match="/"><out><xsl:value-of select="$s"/></out></xsl:template>
                    </xsl:stylesheet>
                    """.formatted(expression);
            var run = XsltTransformationEngine.getInstance().transformSandboxed("<r/>", xslt, null, null,
                    java.util.Map.of(), XsltTransformationEngine.OutputFormat.XML, Duration.ofSeconds(20),
                    java.util.List.of(root));
            String text = run.result().getOutputContent() + run.result().getErrorMessage();
            assertFalse(String.valueOf(run.result().getOutputContent()).contains("TOP-SECRET"), expression + ": " + text);
            assertFalse(String.valueOf(run.result().getOutputContent()).contains(home), expression + ": " + text);
        }
        assertEquals(0, requests.get(), "no request reached the server");
    }

    @Test
    void aCatalogInsideTheSandboxRootsDoesNotLeadOutside() throws Exception {
        Path root = Files.createDirectory(tmp.resolve("root"));
        Path secret = Files.writeString(tmp.resolve("secret.xml"), "<s>TOP-SECRET</s>");
        Path catalog = Files.writeString(root.resolve("c.xml"), "<collection><doc href=\"" + secret.toUri() + "\"/></collection>");
        Files.createDirectory(root.resolve("links"));
        Files.createSymbolicLink(root.resolve("links").resolve("l.xml"), secret);
        for (String collection : new String[] {catalog.toUri().toString(), root.resolve("links").toUri() + "?select=*.xml"}) {
            Processor processor = XsltSandbox.newProcessor();
            XsltSandbox.lockDown(processor);
            XsltSandbox.readOnlyWithin(processor, XsltSandbox.realRoots(java.util.List.of(root)));
            assertThrows(SaxonApiException.class, () -> processor.newXPathCompiler()
                    .evaluate("collection('" + collection + "') ! string(.)", null), collection);
        }
    }

    @Test
    void formattingObjectsLoadNoRemoteArchive() throws Exception {
        String fo = """
                <fo:root xmlns:fo="http://www.w3.org/1999/XSL/Format"><fo:layout-master-set>
                <fo:simple-page-master master-name="p"><fo:region-body/></fo:simple-page-master></fo:layout-master-set>
                <fo:page-sequence master-reference="p"><fo:flow flow-name="xsl-region-body"><fo:block>
                <fo:external-graphic src="url('jar:%s!/a.png')"/>x</fo:block></fo:flow></fo:page-sequence></fo:root>
                """.formatted(remote);
        try {
            new FOPService().renderFo(fo, tmp.resolve("out.pdf").toFile(), null, "s", false, e -> { }, java.util.List.of(tmp));
        } catch (FOPServiceException e) {
            // a refused image may also stop the rendering
        }
        assertEquals(0, requests.get(), "no request reached the server");
    }
}
