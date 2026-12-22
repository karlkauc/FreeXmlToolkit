package org.fxt.freexmltoolkit.service.fo.conformance;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import javax.imageio.ImageIO;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.apache.pdfbox.text.PDFTextStripper;
import org.fxt.freexmltoolkit.controls.shell.editor.FopRunner;
import org.fxt.freexmltoolkit.controls.shell.editor.FopRunner.FopResult;
import org.fxt.freexmltoolkit.controls.shell.editor.FopRunner.PdfOptions;
import org.fxt.freexmltoolkit.controls.shell.editor.FopRunner.RenderContext;
import org.fxt.freexmltoolkit.service.FOPService;
import org.fxt.freexmltoolkit.service.FopEvent;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The parts of the PDF render path that are FreeXmlToolkit's own and that FOP's test cases do not reach:
 * where relative references resolve, input encodings, DTDs and entities, and what a failed run leaves behind.
 */
class FoRenderPathTest {

    @TempDir
    Path tmp;

    private static final String PAGE_START = """
            <fo:root xmlns:fo="http://www.w3.org/1999/XSL/Format">
              <fo:layout-master-set>
                <fo:simple-page-master master-name="p" page-height="297mm" page-width="210mm">
                  <fo:region-body margin="20mm"/>
                </fo:simple-page-master>
              </fo:layout-master-set>
              <fo:page-sequence master-reference="p">
                <fo:flow flow-name="xsl-region-body">
            """;
    private static final String PAGE_END = """
                </fo:flow>
              </fo:page-sequence>
            </fo:root>
            """;

    private static String page(String body) {
        return PAGE_START + body + PAGE_END;
    }

    /** A stylesheet that places {@code logo.png} (relative) and the document's text. */
    private static String stylesheet(String encoding) {
        return "<?xml version=\"1.0\" encoding=\"" + encoding + "\"?>\n" + """
                <xsl:stylesheet version="1.0" xmlns:xsl="http://www.w3.org/1999/XSL/Transform"
                                xmlns:fo="http://www.w3.org/1999/XSL/Format">
                  <xsl:template match="/">
                    <fo:root>
                      <fo:layout-master-set>
                        <fo:simple-page-master master-name="p" page-height="297mm" page-width="210mm">
                          <fo:region-body margin="20mm"/>
                        </fo:simple-page-master>
                      </fo:layout-master-set>
                      <fo:page-sequence master-reference="p">
                        <fo:flow flow-name="xsl-region-body">
                          <fo:block><fo:external-graphic src="logo.png"/></fo:block>
                          <fo:block>Stylesheet: Größe</fo:block>
                          <fo:block><xsl:value-of select="/doc"/></fo:block>
                        </fo:flow>
                      </fo:page-sequence>
                    </fo:root>
                  </xsl:template>
                </xsl:stylesheet>
                """;
    }

    private static void writePng(Path file) throws Exception {
        Files.createDirectories(file.getParent());
        BufferedImage image = new BufferedImage(20, 10, BufferedImage.TYPE_INT_RGB);
        ImageIO.write(image, "png", file.toFile());
    }

    private static Path write(Path file, String text, Charset charset) throws Exception {
        Files.createDirectories(file.getParent());
        Files.writeString(file, text, charset);
        return file;
    }

    private static boolean imageMissing(FopResult result) {
        return result.events().stream().map(FopEvent::id).anyMatch(id -> id.endsWith("imageNotFound"));
    }

    private static String text(File pdf) throws Exception {
        try (PDDocument document = Loader.loadPDF(pdf)) {
            return new PDFTextStripper().getText(document);
        }
    }

    private static int imageCount(File pdf) throws Exception {
        int count = 0;
        try (PDDocument document = Loader.loadPDF(pdf)) {
            for (PDPage page : document.getPages()) {
                for (var name : page.getResources().getXObjectNames()) {
                    if (page.getResources().getXObject(name) instanceof PDImageXObject) {
                        count++;
                    }
                }
            }
        }
        return count;
    }

    @Test
    @DisplayName("an image next to the stylesheet is found although XML and working directory are elsewhere")
    void relativeImageNextToTheStylesheet() throws Exception {
        Path xsl = write(tmp.resolve("styles/report.xsl"), stylesheet("UTF-8"), StandardCharsets.UTF_8);
        writePng(tmp.resolve("styles/logo.png"));
        Path xml = write(tmp.resolve("data/in.xml"), "<doc>Daten</doc>", StandardCharsets.UTF_8);
        File pdf = tmp.resolve("out/report.pdf").toFile();

        FopResult result = FopRunner.generateResult(xml.toFile(), xsl.toFile(), pdf, PdfOptions.none());

        assertTrue(result.ok(), result.error());
        assertFalse(imageMissing(result), result.events().toString());
        assertTrue(imageCount(pdf) > 0, "the logo is in the PDF");
    }

    @Test
    @DisplayName("a stylesheet's \"../img/logo.png\" resolves against the stylesheet, not the XML's folder")
    void parentRelativeImageOfTheStylesheet() throws Exception {
        Path xsl = write(tmp.resolve("project/styles/report.xsl"),
                stylesheet("UTF-8").replace("src=\"logo.png\"", "src=\"../img/logo.png\""), StandardCharsets.UTF_8);
        writePng(tmp.resolve("project/img/logo.png"));
        Path xml = write(tmp.resolve("data/2026/in.xml"), "<doc>Daten</doc>", StandardCharsets.UTF_8);
        File pdf = tmp.resolve("out/report.pdf").toFile();

        FopResult result = FopRunner.generateResult(xml.toFile(), xsl.toFile(), pdf, PdfOptions.none());

        assertTrue(result.ok(), result.error());
        assertFalse(imageMissing(result), result.events().toString());
        assertTrue(imageCount(pdf) > 0);
    }

    @Test
    @DisplayName("an image next to the XML input is found (as with FOP's command line)")
    void relativeImageNextToTheXml() throws Exception {
        Path xsl = write(tmp.resolve("styles/report.xsl"), stylesheet("UTF-8"), StandardCharsets.UTF_8);
        Path xml = write(tmp.resolve("data/in.xml"), "<doc>Daten</doc>", StandardCharsets.UTF_8);
        writePng(tmp.resolve("data/logo.png"));
        File pdf = tmp.resolve("out/report.pdf").toFile();

        FopResult result = FopRunner.generateResult(xml.toFile(), xsl.toFile(), pdf, PdfOptions.none());

        assertTrue(result.ok(), result.error());
        assertFalse(imageMissing(result), result.events().toString());
    }

    @Test
    @DisplayName("a rendered FO file resolves its images against its own folder")
    void foFileResolvesAgainstItsFolder() throws Exception {
        Path fo = write(tmp.resolve("fo/doc.fo"),
                page("<fo:block><fo:external-graphic src=\"img/logo.png\"/></fo:block>"), StandardCharsets.UTF_8);
        writePng(tmp.resolve("fo/img/logo.png"));
        File pdf = tmp.resolve("doc.pdf").toFile();

        FopResult result = FopRunner.renderFo(Files.readString(fo), pdf, PdfOptions.none(),
                new RenderContext(null, null, fo));

        assertTrue(result.ok(), result.error());
        assertFalse(imageMissing(result), result.events().toString());
        assertTrue(imageCount(pdf) > 0);
    }

    @Test
    @DisplayName("ISO-8859-1 XML and stylesheet with umlauts render with the right characters")
    void latin1Inputs() throws Exception {
        Path xsl = write(tmp.resolve("l.xsl"), stylesheet("ISO-8859-1"), StandardCharsets.ISO_8859_1);
        Path xml = write(tmp.resolve("l.xml"), "<?xml version=\"1.0\" encoding=\"ISO-8859-1\"?>\n<doc>Grüße aus Österreich</doc>",
                StandardCharsets.ISO_8859_1);
        writePng(tmp.resolve("logo.png"));
        File pdf = tmp.resolve("l.pdf").toFile();

        FopResult result = FopRunner.generateResult(xml.toFile(), xsl.toFile(), pdf, PdfOptions.none());

        assertTrue(result.ok(), result.error());
        String text = text(pdf);
        assertTrue(text.contains("Grüße aus Österreich"), text);
        assertTrue(text.contains("Größe"), text);
    }

    @Test
    @DisplayName("UTF-16 XML and a UTF-8 stylesheet with BOM render")
    void utf16AndBom() throws Exception {
        byte[] bom = {(byte) 0xEF, (byte) 0xBB, (byte) 0xBF};
        Path xsl = tmp.resolve("b.xsl");
        Files.write(xsl, concat(bom, stylesheet("UTF-8").getBytes(StandardCharsets.UTF_8)));
        Path xml = write(tmp.resolve("b.xml"), "<?xml version=\"1.0\" encoding=\"UTF-16\"?>\n<doc>Zürich</doc>",
                StandardCharsets.UTF_16);
        writePng(tmp.resolve("logo.png"));
        File pdf = tmp.resolve("b.pdf").toFile();

        FopResult result = FopRunner.generateResult(xml.toFile(), xsl.toFile(), pdf, PdfOptions.none());

        assertTrue(result.ok(), result.error());
        assertTrue(text(pdf).contains("Zürich"));
    }

    private static byte[] concat(byte[] a, byte[] b) {
        byte[] out = new byte[a.length + b.length];
        System.arraycopy(a, 0, out, 0, a.length);
        System.arraycopy(b, 0, out, a.length, b.length);
        return out;
    }

    @Test
    @DisplayName("an FO file in ISO-8859-1 renders through fxt-cli's reading path")
    void latin1FoFile() throws Exception {
        String fo = "<?xml version=\"1.0\" encoding=\"ISO-8859-1\"?>\n" + page("<fo:block>Maß</fo:block>");
        Path file = write(tmp.resolve("l.fo"), fo, StandardCharsets.ISO_8859_1);
        File pdf = tmp.resolve("l.pdf").toFile();

        String read = org.fxt.freexmltoolkit.controls.shell.editor.search.EncodingSniffer.load(file).text();
        FopResult result = FopRunner.renderFo(read, pdf, PdfOptions.none(), new RenderContext(null, null, file));

        assertTrue(result.ok(), result.error());
        assertTrue(text(pdf).contains("Maß"));
    }

    @Test
    @DisplayName("entities of an internal DTD subset are expanded")
    void internalSubsetEntity() throws Exception {
        String fo = "<!DOCTYPE fo:root [ <!ENTITY company \"Muster GmbH\"> ]>\n"
                + page("<fo:block>&company;</fo:block>");
        File pdf = tmp.resolve("e.pdf").toFile();

        FopResult result = FopRunner.renderFo(fo, pdf, PdfOptions.none(), RenderContext.none());

        assertTrue(result.ok(), result.error());
        assertTrue(text(pdf).contains("Muster GmbH"));
    }

    @Test
    @DisplayName("an entity declared only in the unread external DTD is reported as a warning, once per name")
    void entityFromExternalDtd() throws Exception {
        write(tmp.resolve("ent.dtd"), "<!ENTITY nbsp \"&#160;\">", StandardCharsets.UTF_8);
        Path foFile = tmp.resolve("x.fo");
        String fo = "<!DOCTYPE fo:root SYSTEM \"ent.dtd\">\n"
                + page("<fo:block>a&nbsp;b</fo:block><fo:block>c&nbsp;d</fo:block>");
        write(foFile, fo, StandardCharsets.UTF_8);
        File pdf = tmp.resolve("x.pdf").toFile();

        FopResult result = FopRunner.renderFo(fo, pdf, PdfOptions.none(), new RenderContext(null, null, foFile));

        // The parser skips the entity without an error (XML 1.0 allows that with an unread external subset):
        // the PDF is written, and the loss must be visible among the warnings.
        assertTrue(result.ok(), result.error());
        List<FopEvent> skipped = result.events().stream()
                .filter(e -> FOPService.SKIPPED_ENTITY_EVENT_ID.equals(e.id())).toList();
        assertEquals(1, skipped.size(), result.events().toString());
        assertTrue(skipped.getFirst().isWarningOrWorse());
        assertTrue(skipped.getFirst().message().contains("&nbsp;"), skipped.getFirst().message());
        assertTrue(skipped.getFirst().message().contains("Line 10"), skipped.getFirst().message());
    }

    @Test
    @DisplayName("an external entity (XXE) is not read into the PDF")
    void externalEntityIsNotRead() throws Exception {
        Path secret = write(tmp.resolve("secret.txt"), "TOP-SECRET-CONTENT", StandardCharsets.UTF_8);
        String fo = "<!DOCTYPE fo:root [ <!ENTITY x SYSTEM \"" + secret.toUri() + "\"> ]>\n"
                + page("<fo:block>[&x;]</fo:block>");
        File pdf = tmp.resolve("xxe.pdf").toFile();

        FopResult result = FopRunner.renderFo(fo, pdf, PdfOptions.none(), RenderContext.none());

        if (result.ok()) {
            assertFalse(text(pdf).contains("TOP-SECRET-CONTENT"));
        } else {
            assertFalse(pdf.exists());
        }
    }

    @Test
    @DisplayName("FO with another prefix or as default namespace renders")
    void namespacePrefixes() throws Exception {
        String other = page("<fo:block>x</fo:block>").replace("fo:", "f:").replace("xmlns:fo=", "xmlns:f=");
        String defaultNs = page("<fo:block>x</fo:block>").replace("fo:", "").replace("xmlns:fo=", "xmlns=");
        for (String fo : new String[] {other, defaultNs, page("<fo:block>x</fo:block>").replace("\n", "\r\n")}) {
            File pdf = tmp.resolve("ns.pdf").toFile();
            FopResult result = FopRunner.renderFo(fo, pdf, PdfOptions.none(), RenderContext.none());
            assertTrue(result.ok(), result.error() + "\n" + fo);
        }
    }

    @Test
    @DisplayName("a run that fails while writing leaves no truncated PDF")
    void failedRunLeavesNoPdf() throws Exception {
        File pdf = tmp.resolve("broken.pdf").toFile();
        // FOP rejects a page-sequence without a known master only after the output was opened
        String fo = page("<fo:block>x</fo:block>").replace("master-reference=\"p\"", "master-reference=\"nope\"");

        FopResult result = FopRunner.renderFo(fo, pdf, PdfOptions.none(), RenderContext.none());

        assertFalse(result.ok());
        assertFalse(pdf.exists(), "truncated PDF removed");
    }

    @Test
    @DisplayName("a large FO (many pages) renders")
    void largeFo() throws Exception {
        StringBuilder body = new StringBuilder();
        for (int i = 0; i < 5_000; i++) {
            body.append("<fo:block>Zeile ").append(i).append(" – äöü ÄÖÜ ß €</fo:block>\n");
        }
        File pdf = tmp.resolve("big.pdf").toFile();

        FopResult result = FopRunner.renderFo(page(body.toString()), pdf, PdfOptions.none(), RenderContext.none());

        assertTrue(result.ok(), result.error());
        try (PDDocument document = Loader.loadPDF(pdf)) {
            assertTrue(document.getNumberOfPages() > 50);
        }
    }
}
