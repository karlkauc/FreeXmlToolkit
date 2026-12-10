package org.fxt.freexmltoolkit.service.pdf;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.net.InetSocketAddress;
import java.util.concurrent.atomic.AtomicInteger;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;

import com.sun.net.httpserver.HttpServer;

/** {@link PdfA3Renderer}: PDF/A-3u by veraPDF, fonts embedded, paged-media margin boxes, nothing fetched. */
class PdfA3RendererTest {

    private static final String HTML = """
            <!DOCTYPE html><html lang="de"><head><meta charset="utf-8">
            <title>QMV-Prüfbericht PK 1</title>
            <meta name="author" content="FreeXmlToolkit"><meta name="subject" content="Prüfbericht">
            <style>
              @page { size: A4; margin: 18mm 14mm;
                @top-left { content: "QMV-Prüfbericht"; font-family: Inter; font-size: 8pt; }
                @bottom-right { content: "Seite " counter(page) " von " counter(pages); font-family: Inter; font-size: 8pt; }
              }
              body { font-family: Inter; color: #1b2733; }
              h1 { font-weight: 700; } .m { font-family: 'JetBrains Mono'; } .s { font-weight: 600; }
              p.break { page-break-before: always; }
            </style></head><body>
            <h1>Übersicht – Prüfbericht</h1><p class="s">Fehler: 7 · Warnungen: 0 · Größe ≥ 3 €</p>
            <p class="m">/pk:Meldung/pk:Position[3] = 42</p>
            <p class="break">Zweite Seite</p>
            </body></html>
            """;

    private static byte[] render(String html) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        PdfA3Renderer.render(html, "FreeXmlToolkit test", out);
        return out.toByteArray();
    }

    @Test
    void theResultIsPdfA3uWithEveryFontEmbedded() throws Exception {
        byte[] pdf = render(HTML);
        PdfAValidation.Outcome outcome = PdfAValidation.validate(pdf);
        assertEquals("3u", outcome.flavour());
        assertTrue(outcome.compliant(), "veraPDF: " + outcome.failures());

        try (PDDocument doc = Loader.loadPDF(pdf)) {
            assertEquals(2, doc.getNumberOfPages());
            assertEquals("QMV-Prüfbericht PK 1", doc.getDocumentInformation().getTitle());
            assertEquals("FreeXmlToolkit test", doc.getDocumentInformation().getProducer());
            assertFalse(doc.getDocumentCatalog().getOutputIntents().isEmpty(), "sRGB output intent");
            for (PDPage page : doc.getPages()) {
                for (var name : page.getResources().getFontNames()) {
                    PDFont font = page.getResources().getFont(name);
                    assertTrue(font.isEmbedded(), font.getName() + " embedded");
                }
            }
            String text = new PDFTextStripper().getText(doc);
            assertTrue(text.contains("Übersicht – Prüfbericht"), text);
            assertTrue(text.contains("Größe ≥ 3 €"), text);
            assertTrue(text.contains("Seite 1 von 2") && text.contains("Seite 2 von 2"), text);
        }
    }

    @Test
    void nothingOutsideTheDocumentIsFetched() throws Exception {
        AtomicInteger requests = new AtomicInteger();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            requests.incrementAndGet();
            exchange.sendResponseHeaders(404, -1);
            exchange.close();
        });
        server.start();
        try {
            String base = "http://127.0.0.1:" + server.getAddress().getPort();
            String html = HTML.replace("</head>", "<link rel=\"stylesheet\" href=\"" + base + "/x.css\">"
                    + "<link rel=\"stylesheet\" href=\"file:///etc/passwd\"></head>")
                    .replace("</body>", "<img src=\"" + base + "/i.png\"></body>");
            byte[] pdf = render(html);
            assertEquals(0, requests.get(), "no request to the server");
            assertTrue(PdfAValidation.validate(pdf).compliant());
        } finally {
            server.stop(0);
        }
    }
}
