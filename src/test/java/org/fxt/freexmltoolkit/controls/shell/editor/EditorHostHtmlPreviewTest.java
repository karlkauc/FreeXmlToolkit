package org.fxt.freexmltoolkit.controls.shell.editor;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

import javafx.scene.Scene;
import javafx.stage.Stage;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.testfx.framework.junit5.ApplicationExtension;
import org.testfx.framework.junit5.Start;
import org.testfx.util.WaitForAsyncUtils;

/**
 * Verifies the read-only HTML Preview view: HTML documents open rendered in
 * {@link ViewMode#PREVIEW} (backed by a WebView), offer no Tree/Graphic modes,
 * and re-render the current text when switching back from a Text-mode edit.
 * Non-HTML documents never enter Preview (the mode clamps to Text).
 */
@ExtendWith(ApplicationExtension.class)
class EditorHostHtmlPreviewTest {

    /** Generous FX-thread timeout: the full suite runs one JVM per class and is often under load. */
    private static final long FX_TIMEOUT_MS = 10_000;

    private static final String HTML = """
            <!DOCTYPE html>
            <html>
            <head><title>Report</title></head>
            <body><h1>Hello Preview</h1></body>
            </html>
            """;

    private static final String XML = "<greeting>Hello</greeting>";

    private EditorHost host;

    @Start
    void start(Stage stage) {
        host = new EditorHost();
        stage.setScene(new Scene(host, 900, 600));
        stage.show();
    }

    @Test
    void htmlFileOpensInPreviewByDefault(@TempDir Path tmp) throws Exception {
        openHtml(tmp);

        assertEquals(ViewMode.PREVIEW, host.activeViewModeProperty().get(),
                "an HTML file must open rendered, in Preview mode");
        if (webViewAvailable()) {
            boolean hasWebView = WaitForAsyncUtils.waitForAsyncFx(FX_TIMEOUT_MS, () ->
                    host.lookupAll("*").stream()
                            .anyMatch(n -> n instanceof javafx.scene.web.WebView));
            assertTrue(hasWebView, "Preview mode must embed a WebView");
        }
    }

    @Test
    void htmlOffersPreviewButNotTreeOrGraphic(@TempDir Path tmp) throws Exception {
        openHtml(tmp);

        assertTrue(WaitForAsyncUtils.waitForAsyncFx(FX_TIMEOUT_MS, () -> host.activeSupportsView(ViewMode.PREVIEW)),
                "HTML must offer the Preview view");
        assertFalse(WaitForAsyncUtils.waitForAsyncFx(FX_TIMEOUT_MS, () -> host.activeSupportsView(ViewMode.TREE)),
                "HTML output is often not well-formed XML — no Tree view");
        assertFalse(WaitForAsyncUtils.waitForAsyncFx(FX_TIMEOUT_MS, () -> host.activeSupportsView(ViewMode.GRAPHIC)),
                "HTML output is often not well-formed XML — no Graphic/grid view");
    }

    @Test
    void aLargeReportSuggestsTheBrowserAndASmallOneDoesNot() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeTrue(webViewAvailable(), "needs javafx.scene.web");
        StringBuilder big = new StringBuilder("<html><body><table>");
        while (big.length() < EditorTab.LARGE_PREVIEW_CHARS) {
            big.append("<tr><td><span style=\"border-radius:999px\">OK</span></td><td>row</td></tr>\n");
        }
        big.append("</table></body></html>");
        WaitForAsyncUtils.waitForAsyncFx(FX_TIMEOUT_MS, () -> {
            host.openGeneratedDocument(HTML, EditorFileType.HTML, "small.html");
            host.setActiveViewMode(ViewMode.PREVIEW);
            return null;
        });
        WaitForAsyncUtils.waitForFxEvents();
        assertFalse(hintShown(), "a small report gets no hint");

        WaitForAsyncUtils.waitForAsyncFx(FX_TIMEOUT_MS, () -> {
            host.openGeneratedDocument(big.toString(), EditorFileType.HTML, "big-pruefbericht.html");
            host.setActiveViewMode(ViewMode.PREVIEW);
            return null;
        });
        WaitForAsyncUtils.waitFor(FX_TIMEOUT_MS, TimeUnit.MILLISECONDS, this::hintShown);
        assertTrue(WaitForAsyncUtils.waitForAsyncFx(FX_TIMEOUT_MS,
                () -> host.lookupAll("#preview-open-in-browser").stream().anyMatch(javafx.scene.Node::isVisible)),
                "the hint offers Open in Browser");
    }

    private boolean hintShown() {
        return WaitForAsyncUtils.waitForAsyncFx(FX_TIMEOUT_MS, () -> host.lookupAll("#preview-large-hint").stream()
                .anyMatch(n -> n.isVisible() && n.getScene() != null && n.isManaged()
                        && n.getParent() != null && n.getParent().isVisible()));
    }

    @Test
    void nonHtmlDoesNotOfferPreviewAndClampsToText(@TempDir Path tmp) throws Exception {
        Path xml = tmp.resolve("greeting.xml");
        Files.writeString(xml, XML);
        WaitForAsyncUtils.waitForAsyncFx(FX_TIMEOUT_MS, () -> host.openFile(xml));
        WaitForAsyncUtils.waitFor(FX_TIMEOUT_MS, TimeUnit.MILLISECONDS,
                () -> host.getActiveText().map(t -> t.contains("greeting")).orElse(false));

        assertFalse(WaitForAsyncUtils.waitForAsyncFx(FX_TIMEOUT_MS, () -> host.activeSupportsView(ViewMode.PREVIEW)),
                "XML must not offer the Preview view");
        WaitForAsyncUtils.waitForAsyncFx(FX_TIMEOUT_MS, () -> {
            host.setActiveViewMode(ViewMode.PREVIEW);
            return null;
        });
        assertEquals(ViewMode.TEXT, host.activeViewModeProperty().get(),
                "requesting Preview for a non-HTML document must clamp to Text");
    }

    @Test
    void previewRefreshesOnSwitchAfterTextEdit(@TempDir Path tmp) throws Exception {
        openHtml(tmp);
        WaitForAsyncUtils.waitFor(FX_TIMEOUT_MS, TimeUnit.MILLISECONDS,
                () -> HTML.equals(host.activePreviewedTextForTest()));

        String edited = HTML.replace("Hello Preview", "Edited Content");
        WaitForAsyncUtils.waitForAsyncFx(FX_TIMEOUT_MS, () -> {
            host.setActiveViewMode(ViewMode.TEXT);
            host.activeEditorView().setText(edited);
            host.setActiveViewMode(ViewMode.PREVIEW);
            return null;
        });
        WaitForAsyncUtils.waitFor(FX_TIMEOUT_MS, TimeUnit.MILLISECONDS,
                () -> edited.equals(host.activePreviewedTextForTest()));
    }

    @Test
    void anAppReportRunsItsScriptAndOtherHtmlDoesNot() throws Exception {
        String page = "<html><head><title>before</title></head><body><script>document.title = 'ran';</script></body></html>";
        WaitForAsyncUtils.waitForAsyncFx(FX_TIMEOUT_MS, () -> {
            host.openGeneratedReport(page, "rules-pruefbericht.html");
            host.setActiveViewMode(ViewMode.PREVIEW);
            return null;
        });
        WaitForAsyncUtils.waitFor(FX_TIMEOUT_MS, TimeUnit.MILLISECONDS, () -> "ran".equals(previewTitle()));
        assertTrue(WaitForAsyncUtils.waitForAsyncFx(FX_TIMEOUT_MS, () -> host.getActiveDocument().orElseThrow().isAppReport()));

        WaitForAsyncUtils.waitForAsyncFx(FX_TIMEOUT_MS, () -> {
            host.openGeneratedDocument(page, EditorFileType.HTML, "transform-result.html");
            host.setActiveViewMode(ViewMode.PREVIEW);
            return null;
        });
        WaitForAsyncUtils.waitFor(FX_TIMEOUT_MS, TimeUnit.MILLISECONDS, () -> "before".equals(previewTitle()));
        Thread.sleep(500);
        assertEquals("before", previewTitle(), "other HTML previews without its script");
    }

    /** @return the title of the WebView of the active tab's preview */
    private String previewTitle() throws Exception {
        return WaitForAsyncUtils.waitForAsyncFx(FX_TIMEOUT_MS, () -> host.lookupAll("*").stream()
                .filter(n -> n instanceof javafx.scene.web.WebView && n.isVisible() && n.getScene() != null
                        && n.localToScene(n.getBoundsInLocal()).getWidth() > 0 && n.isVisible() && isShowing(n))
                .map(n -> String.valueOf(((javafx.scene.web.WebView) n).getEngine().getTitle()))
                .reduce((a, b) -> b).orElse(null));
    }

    private static boolean isShowing(javafx.scene.Node node) {
        for (javafx.scene.Node n = node; n != null; n = n.getParent()) {
            if (!n.isVisible()) {
                return false;
            }
        }
        return true;
    }

    private void openHtml(Path tmp) throws Exception {
        Path html = tmp.resolve("report.html");
        Files.writeString(html, HTML);
        WaitForAsyncUtils.waitForAsyncFx(FX_TIMEOUT_MS, () -> host.openFile(html));
        WaitForAsyncUtils.waitFor(FX_TIMEOUT_MS, TimeUnit.MILLISECONDS,
                () -> host.getActiveText().map(t -> t.contains("Hello Preview")).orElse(false));
    }

    private static boolean webViewAvailable() {
        try {
            Class.forName("javafx.scene.web.WebView");
            return true;
        } catch (Throwable t) {
            return false;
        }
    }
}
