package org.fxt.freexmltoolkit.service.fo.conformance;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.BufferedOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.io.StringReader;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;

import javax.xml.parsers.SAXParserFactory;

import org.apache.fop.apps.FOUserAgent;
import org.apache.fop.apps.Fop;
import org.apache.fop.apps.FopFactory;
import org.apache.fop.apps.FopFactoryBuilder;
import org.apache.fop.apps.MimeConstants;
import org.apache.fop.apps.io.ResourceResolverFactory;
import org.apache.fop.events.model.EventSeverity;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.xmlgraphics.io.Resource;
import org.apache.xmlgraphics.io.ResourceResolver;
import org.fxt.freexmltoolkit.controls.shell.editor.FopRunner;
import org.fxt.freexmltoolkit.controls.shell.editor.FopRunner.FopResult;
import org.fxt.freexmltoolkit.controls.shell.editor.FopRunner.PdfOptions;
import org.fxt.freexmltoolkit.controls.shell.editor.FopRunner.RenderContext;
import org.fxt.freexmltoolkit.service.FopEvent;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.xml.sax.InputSource;
import org.xml.sax.XMLReader;

/**
 * Differential test of the PDF render path against plain Apache FOP, over the FO documents of FOP's own
 * layout-engine test suite ({@code src/test/resources/fo/conformance/}, see {@code CORPUS.md} there).
 * <p>
 * FOP's layout is tested upstream; what can break here is FreeXmlToolkit's wrapper around it (secure
 * parser, restricted resource resolver, base URI, metadata, PDF/A). So each document is rendered twice:
 * by a plain {@link FopFactory} whose base URI is the FO file's folder, and by {@link FopRunner#renderFo}
 * with the file as {@link RenderContext}. What the plain run renders, ours must render too — same page
 * count, no extra warning or error events (a missing image is only an event in FOP, not an exception).
 * What the plain run rejects, ours must reject with a message (no crash, no PDF reported as written).
 * <p>
 * {@code -Dfxt.fo.corpus=<folder>} runs the same comparison over another folder of {@code .fo} files, such
 * as the full extraction of FOP's suite ({@code scripts/fo-corpus-extract.py}).
 */
class FoConformanceCorpusTest {

    @TempDir
    Path tmp;

    static Stream<Path> corpus() throws IOException, URISyntaxException {
        String override = System.getProperty("fxt.fo.corpus");
        Path root;
        if (override != null && !override.isBlank()) {
            root = Path.of(override);
        } else {
            URL url = FoConformanceCorpusTest.class.getResource("/fo/conformance/cases");
            assertTrue(url != null, "corpus folder /fo/conformance/cases is missing");
            root = Path.of(url.toURI());
        }
        try (Stream<Path> files = Files.walk(root)) {
            List<Path> list = files.filter(p -> p.toString().endsWith(".fo"))
                    .sorted(Comparator.comparing(Path::toString)).toList();
            assertFalse(list.isEmpty(), "no .fo files in " + root);
            return list.stream();
        }
    }

    @ParameterizedTest(name = "{index}: {0}")
    @MethodSource("corpus")
    void rendersLikePlainFop(Path foFile) throws Exception {
        String fo = Files.readString(foFile, StandardCharsets.UTF_8);
        Outcome reference = renderPlain(foFile, fo, tmp.resolve("reference.pdf"));
        assumeTrue(reference.pages() >= 0, () -> "FOP's own assertion fails with -ea: " + reference.error());

        File ours = tmp.resolve("ours.pdf").toFile();
        FopResult result = FopRunner.renderFo(fo, ours, PdfOptions.none(),
                new RenderContext(null, null, foFile));

        if (reference.error() != null) {
            assertFalse(result.ok(), "plain FOP rejects " + foFile.getFileName() + " (" + reference.error()
                    + "), FreeXmlToolkit reported success");
            assertTrue(result.error() != null && !result.error().isBlank(), "failure without a message");
            assertFalse(result.error().contains("NullPointerException"), result.error());
            return;
        }
        assertTrue(result.ok(), () -> "plain FOP renders " + foFile.getFileName() + ", FreeXmlToolkit fails: "
                + result.error());
        assertEquals(reference.pages(), pageCount(ours), "page count of " + foFile.getFileName());

        Set<String> extra = new TreeSet<>(problemIds(result.events()));
        extra.removeAll(reference.problemIds());
        assertTrue(extra.isEmpty(), () -> "events only in FreeXmlToolkit's run of " + foFile.getFileName() + ": "
                + extra + "\n" + result.events());
    }

    /** Result of the plain FOP run: page count and warning/error event ids, or the error. */
    record Outcome(int pages, Set<String> problemIds, String error) {
    }

    /** Renders with an unconfigured FOP, base URI = the FO file's folder, like FOP's command line. */
    static Outcome renderPlain(Path foFile, String fo, Path pdf) {
        Set<String> problems = new TreeSet<>();
        try {
            FopFactory factory = new FopFactoryBuilder(foFile.toAbsolutePath().getParent().toUri(),
                    new NoNetworkResolver()).build();
            FOUserAgent agent = factory.newFOUserAgent();
            agent.getEventBroadcaster().addEventListener(event -> {
                if (isProblem(event.getSeverity())) {
                    problems.add(event.getEventID());
                }
            });
            try (OutputStream out = new BufferedOutputStream(Files.newOutputStream(pdf))) {
                Fop fop = factory.newFop(MimeConstants.MIME_PDF, agent, out);
                SAXParserFactory spf = SAXParserFactory.newInstance();
                spf.setNamespaceAware(true);
                XMLReader reader = spf.newSAXParser().getXMLReader();
                reader.setContentHandler(fop.getDefaultHandler());
                reader.parse(new InputSource(new StringReader(fo)));
                return new Outcome(fop.getResults().getPageCount(), problems, null);
            }
        } catch (AssertionError e) {
            // FOP's own assert statements (tests run with -ea, the application does not)
            return new Outcome(-1, problems, "assert: " + e.getMessage());
        } catch (Exception | StackOverflowError e) {
            return new Outcome(0, problems, e.getClass().getSimpleName() + ": " + e.getMessage());
        }
    }

    /**
     * FOP's default resolver without network access: FreeXmlToolkit blocks remote resources on purpose
     * ({@code FOPServiceTest.testBlocksRemoteExternalGraphic}), and the test must not depend on the network.
     */
    private static final class NoNetworkResolver implements ResourceResolver {
        private final ResourceResolver delegate = ResourceResolverFactory.createDefaultResourceResolver();

        @Override
        public Resource getResource(URI uri) throws IOException {
            refuseRemote(uri);
            return delegate.getResource(uri);
        }

        @Override
        public OutputStream getOutputStream(URI uri) throws IOException {
            refuseRemote(uri);
            return delegate.getOutputStream(uri);
        }

        private static void refuseRemote(URI uri) throws IOException {
            String scheme = uri.getScheme();
            if (scheme != null && Set.of("http", "https", "ftp").contains(scheme.toLowerCase(java.util.Locale.ROOT))) {
                throw new IOException("no network in the reference run: " + uri);
            }
        }
    }

    private static boolean isProblem(EventSeverity severity) {
        return severity == EventSeverity.WARN || severity == EventSeverity.ERROR || severity == EventSeverity.FATAL;
    }

    static Set<String> problemIds(List<FopEvent> events) {
        Set<String> ids = new TreeSet<>();
        for (FopEvent event : events) {
            if (event.isWarningOrWorse()) {
                ids.add(event.id());
            }
        }
        return ids;
    }

    static int pageCount(File pdf) {
        try (PDDocument document = Loader.loadPDF(pdf)) {
            return document.getNumberOfPages();
        } catch (IOException e) {
            fail("not a readable PDF: " + pdf + " (" + e.getMessage() + ")");
            return -1;
        }
    }
}
