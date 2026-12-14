package org.fxt.freexmltoolkit.controls.shell.editor;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

import javafx.scene.Scene;
import javafx.stage.Stage;

import org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlElement;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.testfx.framework.junit5.ApplicationExtension;
import org.testfx.framework.junit5.Start;
import org.testfx.util.WaitForAsyncUtils;

/**
 * For a large document, edits on the shared XML model are not serialized into the text after
 * every change (seconds per edit on a 170-MB file): the text follows when it is read, when the
 * Text view is shown and when the file is saved.
 */
@ExtendWith(ApplicationExtension.class)
class EditorHostXmlDeferredRoundTripTest {

    private EditorHost host;
    private final int defaultThreshold = EditorTab.deferredXmlRoundTripChars;

    @Start
    void start(Stage stage) {
        org.fxt.freexmltoolkit.di.ServiceRegistry.initialize();
        host = new EditorHost();
        stage.setScene(new Scene(host, 900, 600));
        stage.show();
    }

    @AfterEach
    void restoreThreshold() {
        EditorTab.deferredXmlRoundTripChars = defaultThreshold;
    }

    @Test
    void largeDocumentTextFollowsOnReadViewSwitchAndSave(@TempDir Path tmp) throws Exception {
        EditorTab.deferredXmlRoundTripChars = 1; // every document counts as large
        Path xml = tmp.resolve("doc.xml");
        Files.writeString(xml, "<root a=\"1\"/>\n");
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> host.openFile(xml));
        WaitForAsyncUtils.waitFor(3, TimeUnit.SECONDS,
                () -> host.getActiveText().map(t -> t.contains("root")).orElse(false));
        showGrid();

        editRoot("b", "2");
        String raw = WaitForAsyncUtils.waitForAsyncFx(2000, () -> host.getActiveCodeArea().getText());
        assertFalse(raw.contains("b=\"2\""), "not written into the text right after the edit");
        assertTrue(WaitForAsyncUtils.waitForAsyncFx(2000, () -> host.getActiveDocument().orElseThrow().isDirty()));

        // a reader gets the edited text
        assertTrue(WaitForAsyncUtils.waitForAsyncFx(2000, () -> host.getActiveText().orElse("")).contains("b=\"2\""));

        // the Text view shows it
        editRoot("c", "3");
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> {
            host.setActiveViewMode(ViewMode.TEXT);
            return null;
        });
        // written back off the FX thread, the editor read-only meanwhile
        WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS, () -> WaitForAsyncUtils.waitForAsyncFx(2000,
                () -> host.getActiveCodeArea().getText().contains("c=\"3\"") && host.getActiveCodeArea().isEditable()));
        assertTrue(WaitForAsyncUtils.waitForAsyncFx(2000, () -> host.getActiveCodeArea().getText()).contains("c=\"3\""));

        // saving writes it
        showGrid();
        editRoot("d", "4");
        assertTrue(WaitForAsyncUtils.waitForAsyncFx(2000, () -> host.saveActive()).get(5, TimeUnit.SECONDS));
        String saved = Files.readString(xml);
        assertTrue(saved.contains("b=\"2\"") && saved.contains("c=\"3\"") && saved.contains("d=\"4\""), saved);
    }

    @Test
    void caretReadersDoNotWriteBackAndARunWaitsForTheWriteBackOffTheFxThread(@TempDir Path tmp) throws Exception {
        EditorTab.deferredXmlRoundTripChars = 1;
        Path xml = tmp.resolve("doc.xml");
        Files.writeString(xml, "<root a=\"1\"/>\n");
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> host.openFile(xml));
        WaitForAsyncUtils.waitFor(3, TimeUnit.SECONDS,
                () -> host.getActiveText().map(t -> t.contains("root")).orElse(false));
        showGrid();
        editRoot("b", "2");

        // the Inspector's caret reader sees the text as shown and leaves the edit deferred
        String shown = WaitForAsyncUtils.waitForAsyncFx(2000, () -> host.getActiveViewText().orElse(""));
        assertFalse(shown.contains("b=\"2\""), shown);
        EditorTab tab = WaitForAsyncUtils.waitForAsyncFx(2000,
                () -> (EditorTab) host.lookupAll(".tab-pane").stream()
                        .map(n -> ((javafx.scene.control.TabPane) n).getSelectionModel().getSelectedItem())
                        .filter(EditorTab.class::isInstance).findFirst().orElseThrow());
        assertTrue(WaitForAsyncUtils.waitForAsyncFx(2000, tab::isXmlTextBehindModel));
        // the head for hints (Query Console default namespace, badges) neither (telemetry 3.9.0: 10-18 s per check)
        String head = WaitForAsyncUtils.waitForAsyncFx(2000, () -> host.getActiveTextHead(16_384).orElse(""));
        assertTrue(head.startsWith("<root"), head);
        assertTrue(WaitForAsyncUtils.waitForAsyncFx(2000, tab::isXmlTextBehindModel), "still deferred");

        // a run waits for the write-back instead of serializing on the FX thread
        var doc = WaitForAsyncUtils.waitForAsyncFx(2000, () -> host.getActiveDocument().orElseThrow());
        var current = WaitForAsyncUtils.waitForAsyncFx(2000, () -> host.whenDocumentTextCurrent(doc));
        current.get(5, TimeUnit.SECONDS);
        assertFalse(WaitForAsyncUtils.waitForAsyncFx(2000, tab::isXmlTextBehindModel));
        assertTrue(WaitForAsyncUtils.waitForAsyncFx(2000, () -> host.getActiveViewText().orElse("")).contains("b=\"2\""));

        // nothing deferred, or no document: at once
        assertTrue(WaitForAsyncUtils.waitForAsyncFx(2000, () -> host.whenDocumentTextCurrent(doc)).isDone());
        assertTrue(WaitForAsyncUtils.waitForAsyncFx(2000, () -> host.whenDocumentTextCurrent(null)).isDone());
    }

    @Test
    void schemaRedetectionLeavesTheEditsDeferred(@TempDir Path tmp) throws Exception {
        EditorTab.deferredXmlRoundTripChars = 1;
        Path xml = tmp.resolve("doc.xml");
        Files.writeString(xml, "<root a=\"1\"/>\n");
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> host.openFile(xml));
        WaitForAsyncUtils.waitFor(3, TimeUnit.SECONDS,
                () -> host.getActiveText().map(t -> t.contains("root")).orElse(false));
        showGrid();
        editRoot("b", "2");
        EditorTab tab = WaitForAsyncUtils.waitForAsyncFx(2000,
                () -> (EditorTab) host.lookupAll(".tab-pane").stream()
                        .map(n -> ((javafx.scene.control.TabPane) n).getSelectionModel().getSelectedItem())
                        .filter(EditorTab.class::isInstance).findFirst().orElseThrow());
        assertTrue(WaitForAsyncUtils.waitForAsyncFx(2000, tab::isXmlTextBehindModel));

        // the Validation panel re-detects the schema on every tab switch: that reads the root start tag
        // only and must not write a large model back on the FX thread (telemetry 3.10.0: 2.9 s, 1 M lines)
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> {
            host.redetectSchemaForActiveDocument();
            return null;
        });
        WaitForAsyncUtils.waitForFxEvents();
        assertTrue(WaitForAsyncUtils.waitForAsyncFx(2000, tab::isXmlTextBehindModel), "still deferred");
    }

    @Test
    void validationWaitsForTheWriteBackOffTheFxThread(@TempDir Path tmp) throws Exception {
        EditorTab.deferredXmlRoundTripChars = 1;
        Path xml = tmp.resolve("doc.xml");
        Files.writeString(xml, "<root a=\"1\"/>\n");
        ValidationPanel panel = WaitForAsyncUtils.waitForAsyncFx(2000, () -> new ValidationPanel(host));
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> host.openFile(xml));
        WaitForAsyncUtils.waitFor(3, TimeUnit.SECONDS,
                () -> host.getActiveText().map(t -> t.contains("root")).orElse(false));
        showGrid();
        editRoot("b", "2");
        EditorTab tab = WaitForAsyncUtils.waitForAsyncFx(2000,
                () -> (EditorTab) host.lookupAll(".tab-pane").stream()
                        .map(n -> ((javafx.scene.control.TabPane) n).getSelectionModel().getSelectedItem())
                        .filter(EditorTab.class::isInstance).findFirst().orElseThrow());

        // validating does not serialize the model on the FX thread: right after the call the edit still waits
        boolean behindAfterCall = WaitForAsyncUtils.waitForAsyncFx(2000, () -> {
            panel.revalidate();
            return tab.isXmlTextBehindModel();
        });
        assertTrue(behindAfterCall, "written back off the FX thread, not inside revalidate()");
        // ... and the text follows once the worker is done
        WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS,
                () -> WaitForAsyncUtils.waitForAsyncFx(2000, () -> !tab.isXmlTextBehindModel()));
        assertTrue(WaitForAsyncUtils.waitForAsyncFx(2000, () -> host.getActiveViewText().orElse("")).contains("b=\"2\""));
    }

    @Test
    void savingFromTheGridWritesTheDeferredEditsFirst(@TempDir Path tmp) throws Exception {
        EditorTab.deferredXmlRoundTripChars = 1;
        Path xml = tmp.resolve("doc.xml");
        Files.writeString(xml, "<root a=\"1\">\n  <child/>\n</root>\n");
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> host.openFile(xml));
        WaitForAsyncUtils.waitFor(3, TimeUnit.SECONDS,
                () -> host.getActiveText().map(t -> t.contains("root")).orElse(false));
        showGrid();
        editRoot("b", "2");

        assertTrue(WaitForAsyncUtils.waitForAsyncFx(2000, () -> host.saveActive()).get(5, TimeUnit.SECONDS));
        String saved = Files.readString(xml);
        assertTrue(saved.contains("b=\"2\""), saved);
        assertTrue(saved.contains("\n  <child/>"), "the document keeps its two-space indentation: " + saved);
        assertFalse(WaitForAsyncUtils.waitForAsyncFx(2000, () -> host.getActiveDocument().orElseThrow().isDirty()));
    }

    @Test
    void smallDocumentTextFollowsEveryEditAtOnce(@TempDir Path tmp) throws Exception {
        Path xml = tmp.resolve("doc.xml");
        Files.writeString(xml, "<root a=\"1\"/>\n");
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> host.openFile(xml));
        WaitForAsyncUtils.waitFor(3, TimeUnit.SECONDS,
                () -> host.getActiveText().map(t -> t.contains("root")).orElse(false));
        showGrid();

        editRoot("b", "2");
        assertTrue(WaitForAsyncUtils.waitForAsyncFx(2000, () -> host.getActiveCodeArea().getText()).contains("b=\"2\""));
    }

    @Test
    void aGridEditKeepsTheDocumentsIndentation(@TempDir Path tmp) throws Exception {
        Path xml = tmp.resolve("doc.xml");
        Files.writeString(xml, "<root a=\"1\">\n  <child>\n    <leaf>x</leaf>\n  </child>\n</root>\n");
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> host.openFile(xml));
        WaitForAsyncUtils.waitFor(3, TimeUnit.SECONDS,
                () -> host.getActiveText().map(t -> t.contains("root")).orElse(false));
        showGrid();

        editRoot("b", "2");
        String text = WaitForAsyncUtils.waitForAsyncFx(2000, () -> host.getActiveCodeArea().getText());
        assertTrue(text.contains("b=\"2\""), text);
        assertTrue(text.contains("\n  <child>\n    <leaf>x</leaf>\n  </child>"),
                "two-space indentation kept (the configured four spaces would rewrite every line): " + text);
    }

    @Test
    void afterAWriteBackTheModelMapsTheCaretWithoutAParse(@TempDir Path tmp) throws Exception {
        EditorTab.deferredXmlRoundTripChars = 1;
        String source = "<root a=\"1\">\n  <child/>\n  <other x=\"2\"/>\n</root>\n";
        Path xml = tmp.resolve("doc.xml");
        Files.writeString(xml, source);
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> host.openFile(xml));
        WaitForAsyncUtils.waitFor(3, TimeUnit.SECONDS,
                () -> host.getActiveText().map(t -> t.contains("root")).orElse(false));
        showGrid();
        editRoot("b", "2");
        XmlElement other = WaitForAsyncUtils.waitForAsyncFx(2000, () -> ((XmlGridView) host.lookupAll("*").stream()
                .filter(n -> n instanceof XmlGridView && n.isVisible()).findFirst().orElseThrow())
                .getContext().getDocument().getRootElement().getChildElements("other").getFirst());

        WaitForAsyncUtils.waitForAsyncFx(2000, () -> {
            host.setActiveViewMode(ViewMode.TEXT);
            return null;
        });
        WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS, () -> WaitForAsyncUtils.waitForAsyncFx(2000,
                () -> host.getActiveCodeArea().getText().contains("b=\"2\"") && host.getActiveCodeArea().isEditable()));
        int caret = WaitForAsyncUtils.waitForAsyncFx(2000, () -> host.getActiveCodeArea().getText().indexOf("<other") + 2);
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> host.moveActiveCaretTo(caret));

        // the edited model itself (same node, grid undo history kept), not a new parse of the text
        WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS, () -> host.activeXmlNodeProperty().get() == other);
        assertSame(other, host.activeXmlNodeProperty().get());
    }

    private void showGrid() {
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> {
            host.setActiveViewMode(ViewMode.GRAPHIC);
            return null;
        });
        WaitForAsyncUtils.waitForFxEvents();
    }

    /** Selects the root in the visible grid and sets an attribute, once the grid is ready. */
    private void editRoot(String name, String value) throws Exception {
        WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS, () -> WaitForAsyncUtils.waitForAsyncFx(2000, () -> {
            XmlGridView grid = (XmlGridView) host.lookupAll("*").stream()
                    .filter(n -> n instanceof XmlGridView && n.isVisible()).findFirst().orElse(null);
            if (grid == null || grid.getContext() == null) {
                return false;
            }
            XmlElement root = grid.getContext().getDocument().getRootElement();
            // a view switch drops the tab's selection while the grid keeps its own: select anew
            grid.getContext().getSelectionModel().setSelectedNode(null);
            grid.getContext().getSelectionModel().setSelectedNode(root);
            return host.setActiveXmlAttribute(name, value);
        }));
    }
}
