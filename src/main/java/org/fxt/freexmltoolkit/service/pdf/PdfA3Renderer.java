package org.fxt.freexmltoolkit.service.pdf;

import java.awt.color.ColorSpace;
import java.awt.color.ICC_Profile;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.List;

import org.jsoup.Jsoup;
import org.jsoup.helper.W3CDom;

import com.openhtmltopdf.outputdevice.helper.BaseRendererBuilder.FontStyle;
import com.openhtmltopdf.outputdevice.helper.ExternalResourceControlPriority;
import com.openhtmltopdf.pdfboxout.PdfRendererBuilder;
import com.openhtmltopdf.pdfboxout.PdfRendererBuilder.PdfAConformance;

/**
 * Renders a self-contained HTML document as a PDF/A-3u file (ISO 19005-3, Unicode text): every font embedded (the
 * application's bundled Inter and JetBrains Mono), an sRGB output intent, XMP metadata, no scripts. Nothing outside the
 * document is loaded - no network, no local files.
 * <p>
 * The HTML may use CSS 2.1 and CSS paged media ({@code @page} with margin boxes, {@code counter(page)}); flexbox and grid
 * are not supported by the renderer (openhtmltopdf). Title, author, subject and keywords come from the document's
 * {@code <title>} and {@code <meta name="author|subject|keywords">}.
 */
public final class PdfA3Renderer {

    /** Font family names the HTML can use; both are embedded. */
    public static final String SANS = "Inter";
    public static final String MONO = "JetBrains Mono";

    private record FontFile(String family, int weight, FontStyle style, String resource) {
    }

    private static final List<FontFile> FONTS = List.of(
            new FontFile(SANS, 400, FontStyle.NORMAL, "/css/fonts/Inter-Regular.ttf"),
            new FontFile(SANS, 500, FontStyle.NORMAL, "/css/fonts/Inter-Medium.ttf"),
            new FontFile(SANS, 600, FontStyle.NORMAL, "/css/fonts/Inter-SemiBold.ttf"),
            new FontFile(SANS, 700, FontStyle.NORMAL, "/css/fonts/Inter-Bold.ttf"),
            new FontFile(MONO, 400, FontStyle.NORMAL, "/css/fonts/JetBrainsMono-Regular.ttf"),
            new FontFile(MONO, 400, FontStyle.ITALIC, "/css/fonts/JetBrainsMono-Italic.ttf"),
            new FontFile(MONO, 700, FontStyle.NORMAL, "/css/fonts/JetBrainsMono-Bold.ttf"));

    private PdfA3Renderer() {
    }

    /**
     * @param html     the document (HTML5; parsed leniently)
     * @param producer the PDF producer, e.g. {@code FreeXmlToolkit 3.9.2}
     * @param out      receives the PDF; not closed
     * @throws IOException when the PDF cannot be written
     */
    public static void render(String html, String producer, OutputStream out) throws IOException {
        org.w3c.dom.Document document = new W3CDom().fromJsoup(Jsoup.parse(html));
        PdfRendererBuilder builder = new PdfRendererBuilder()
                .usePdfAConformance(PdfAConformance.PDFA_3_U)
                .useColorProfile(srgbProfile())
                .withProducer(producer)
                // the document is complete in itself: no stylesheet, image or font is fetched from anywhere
                .useExternalResourceAccessControl((uri, type) -> false, ExternalResourceControlPriority.RUN_BEFORE_RESOLVING_URI)
                .useExternalResourceAccessControl((uri, type) -> false, ExternalResourceControlPriority.RUN_AFTER_RESOLVING_URI)
                .withW3cDocument(document, "about:blank")
                .toStream(out);
        for (FontFile font : FONTS) {
            builder.useFont(() -> open(font.resource()), font.family(), font.weight(), font.style(), true);
            // the generic families too: text without an explicit family (a default style, a margin box) must not
            // need a font that is not embedded - PDF/A refuses it
            String generic = SANS.equals(font.family()) ? "sans-serif" : "monospace";
            builder.useFont(() -> open(font.resource()), generic, font.weight(), font.style(), true);
        }
        builder.run();
    }

    /** The sRGB ICC profile of the Java runtime (the output intent PDF/A requires). */
    static byte[] srgbProfile() {
        return ICC_Profile.getInstance(ColorSpace.CS_sRGB).getData();
    }

    private static InputStream open(String resource) {
        InputStream in = PdfA3Renderer.class.getResourceAsStream(resource);
        if (in == null) {
            throw new IllegalStateException("Bundled font missing: " + resource);
        }
        return in;
    }
}
