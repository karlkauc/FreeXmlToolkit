package org.fxt.freexmltoolkit.controls.shell.editor;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

import javafx.scene.Scene;
import javafx.scene.layout.HBox;
import javafx.stage.Stage;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.testfx.framework.junit5.ApplicationExtension;
import org.testfx.framework.junit5.Start;
import org.testfx.util.WaitForAsyncUtils;

/**
 * TestFX verification of the {@link XsltWorkbench}: XML, stylesheet and the live OUTPUT side by
 * side; edits in either editor re-run the transform; closing gives the area back.
 */
@ExtendWith(ApplicationExtension.class)
class XsltWorkbenchTest {

    private static final String XSLT = """
            <xsl:stylesheet version="2.0" xmlns:xsl="http://www.w3.org/1999/XSL/Transform">
              <xsl:output method="xml"/>
              <xsl:template match="/*"><out><xsl:value-of select="."/></out></xsl:template>
            </xsl:stylesheet>
            """;

    private EditorHost host;
    private TransformPanel panel;

    @Start
    void start(Stage stage) {
        org.fxt.freexmltoolkit.di.ServiceRegistry.initialize();
        host = new EditorHost();
        panel = new TransformPanel(host);
        host.setTransformPanelProvider(() -> panel);
        stage.setScene(new Scene(new HBox(host, panel), 1200, 700));
        stage.show();
    }

    @Test
    void opensThreeZonesAndRunsLive(@TempDir Path tmp) throws Exception {
        OpenDocument xml = open(tmp, "doc.xml", "<greeting>Hello</greeting>");
        OpenDocument xslt = open(tmp, "t.xslt", XSLT);
        boolean wasLive = fx(panel::isLivePreview);

        assertTrue(fx(() -> host.xsltWorkbench().open(xml, xslt)));

        assertTrue(fx(host::isXsltWorkbenchOpen));
        assertEquals(EditorLayout.TWO_COLUMNS, fx(host::getEditorLayout));
        assertEquals(0, (int) fx(() -> host.editorGroups().groupIndexOf(host.editorTabOf(xml))));
        assertEquals(1, (int) fx(() -> host.editorGroups().groupIndexOf(host.editorTabOf(xslt))));
        assertTrue(fx(host::isOutputInEditorArea), "OUTPUT is the third zone");
        assertTrue(fx(() -> host.editorGroups().hasPanel(TransformOutputPanel.DOCK_KEY)));
        assertFalse(fx(() -> host.bottomDock().isShowing()), "the bottom dock is empty meanwhile");
        assertTrue(fx(panel::isLivePreview));
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS, () -> panel.getOutputText().contains("<out>Hello</out>"));

        // an edit in the XML (stylesheet active) re-runs the transform
        fx(() -> {
            host.selectDocument(xslt);
            host.editorTabOf(xml).view.getCodeArea().replaceText("<greeting>Changed</greeting>");
            return null;
        });
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS, () -> panel.getOutputText().contains("<out>Changed</out>"));

        // an edit in the stylesheet (XML active) too
        fx(() -> {
            host.selectDocument(xml);
            host.editorTabOf(xslt).view.getCodeArea().replaceText(XSLT.replace("<out>", "<res>").replace("</out>", "</res>"));
            return null;
        });
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS, () -> panel.getOutputText().contains("<res>Changed</res>"));

        fx(() -> {
            host.xsltWorkbench().close();
            return null;
        });
        assertFalse(fx(host::isXsltWorkbenchOpen));
        assertEquals(EditorLayout.SINGLE, fx(host::getEditorLayout), "the previous layout comes back");
        assertFalse(fx(host::isOutputInEditorArea));
        assertTrue(fx(() -> host.bottomDock().isShowing(TransformOutputPanel.DOCK_KEY)), "OUTPUT is back in the dock");
        assertEquals(wasLive, fx(panel::isLivePreview), "live preview is restored");
    }

    @Test
    void waitsForFilesThatAreStillBeingRead(@TempDir Path tmp) throws Exception {
        Path xmlFile = Files.writeString(tmp.resolve("doc.xml"), "<greeting>Hello</greeting>");
        Path xsltFile = Files.writeString(tmp.resolve("t.xslt"), XSLT.replace("<xsl:output",
                "<xsl:param name=\"who\" select=\"'x'\"/><xsl:output"));
        fx(() -> {
            // as after "Browse…" and at the next start: both tabs are open, their text not there yet
            host.openFile(xmlFile);
            OpenDocument xml = host.getActiveDocument().orElseThrow();
            host.openFile(xsltFile);
            OpenDocument xslt = host.getActiveDocument().orElseThrow();
            assertTrue(host.editorTabOf(xslt).loading, "precondition: still being read");
            assertTrue(host.xsltWorkbench().open(xml, xslt));
            assertEquals(0, panel.runsStartedForTest(), "nothing runs on empty texts");
            return null;
        });
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS, () -> panel.getOutputText().contains("<out>Hello</out>"));
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS, () -> fx(() -> panel.parameterNamesForTest().contains("who")));
    }

    @Test
    void opensWithOneRun(@TempDir Path tmp) throws Exception {
        OpenDocument xml = open(tmp, "doc.xml", "<greeting>Hello</greeting>");
        OpenDocument xslt = open(tmp, "t.xslt", XSLT);
        assertEquals(1L, (long) fx(() -> {
            long before = panel.runsStartedForTest();
            host.xsltWorkbench().open(xml, xslt);
            return panel.runsStartedForTest() - before;
        }));
    }

    @Test
    void closingATabThatIsStillBeingReadReleasesThoseWaiting(@TempDir Path tmp) throws Exception {
        Path file = Files.writeString(tmp.resolve("doc.xml"), "<a/>");
        var ready = fx(() -> {
            host.openFile(file);
            OpenDocument document = host.getActiveDocument().orElseThrow();
            var waiting = host.whenDocumentReady(document);
            assertFalse(waiting.isDone(), "precondition: still being read");
            host.closeTab(host.editorTabOf(document));
            return waiting;
        });
        ready.get(5, TimeUnit.SECONDS);
    }

    @Test
    void closingOneOfTheDocumentsClosesTheWorkbench(@TempDir Path tmp) throws Exception {
        OpenDocument xml = open(tmp, "doc.xml", "<a/>");
        OpenDocument xslt = open(tmp, "t.xslt", XSLT);
        assertTrue(fx(() -> host.xsltWorkbench().open(xml, xslt)));
        fx(() -> {
            host.closeTab(host.editorTabOf(xml));
            return null;
        });
        assertFalse(fx(host::isXsltWorkbenchOpen));
        assertFalse(fx(host::isOutputInEditorArea));
        assertEquals(1, (int) fx(host::getEditorGroupCount));
    }

    @Test
    void startsFromTheStylesheetWithTheChosenInput(@TempDir Path tmp) throws Exception {
        OpenDocument xml = open(tmp, "doc.xml", "<a>x</a>");
        OpenDocument xslt = open(tmp, "t.xslt", XSLT);
        fx(() -> {
            panel.useInputDocument(xml);
            host.xsltWorkbench().openWith(xslt);
            return null;
        });
        assertTrue(fx(host::isXsltWorkbenchOpen));
        assertSame(xml, fx(() -> host.xsltWorkbench().getInput()));
        assertSame(xslt, fx(() -> host.xsltWorkbench().getStylesheet()));
        assertTrue(fx(() -> XsltWorkbench.canStartWith(xml)));
        assertTrue(fx(() -> XsltWorkbench.canStartWith(xslt)));
    }

    @Test
    void theOutputCanMoveBesideTheEditorWithoutTheWorkbench(@TempDir Path tmp) throws Exception {
        open(tmp, "doc.xml", "<a/>");
        assertTrue(fx(() -> host.setOutputInEditorArea(true)));
        assertTrue(fx(host::isOutputInEditorArea));
        assertEquals(1, (int) fx(host::getEditorGroupCount), "a panel zone is no editor group");
        TransformOutputPanel output = fx(host::transformOutputPanel);
        assertFalse(fx(output::isTitleShown), "the zone header names the panel, its own title goes");
        assertTrue(fx(() -> host.setOutputInEditorArea(false)));
        assertFalse(fx(host::isOutputInEditorArea));
        assertTrue(fx(output::isTitleShown), "back in the dock the title shows again");
        assertTrue(fx(() -> host.bottomDock().isShowing(TransformOutputPanel.DOCK_KEY)));
    }

    // ----- helpers ---------------------------------------------------------

    private OpenDocument open(Path dir, String name, String text) throws Exception {
        Path file = dir.resolve(name);
        Files.writeString(file, text);
        fx(() -> {
            host.openFile(file);
            return null;
        });
        WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS, () -> host.getActiveDocument()
                .map(d -> file.equals(d.getPath())).orElse(false)
                && host.getActiveText().map(t -> !t.isEmpty()).orElse(false));
        return fx(() -> host.getActiveDocument().orElseThrow());
    }

    private static <T> T fx(java.util.concurrent.Callable<T> action) throws Exception {
        return WaitForAsyncUtils.waitForAsyncFx(5000, action);
    }
}
