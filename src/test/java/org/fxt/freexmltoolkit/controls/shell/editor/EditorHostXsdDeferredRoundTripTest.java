package org.fxt.freexmltoolkit.controls.shell.editor;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

import javafx.scene.Scene;
import javafx.stage.Stage;

import org.fxt.freexmltoolkit.controls.v2.editor.commands.RenameNodeCommand;
import org.fxt.freexmltoolkit.controls.v2.model.XsdNode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.testfx.framework.junit5.ApplicationExtension;
import org.testfx.framework.junit5.Start;
import org.testfx.util.WaitForAsyncUtils;

/**
 * Edits of a large schema are written into the text on a worker (serializing and merging took up to 2 s per edit on the
 * FX thread); whoever reads, saves or shows the text still gets every edit.
 */
@ExtendWith(ApplicationExtension.class)
class EditorHostXsdDeferredRoundTripTest {

    private static final String XSD = """
            <?xml version="1.0" encoding="UTF-8"?>
            <xs:schema xmlns:xs="http://www.w3.org/2001/XMLSchema">
              <!-- kept -->
              <xs:element name="first" type="xs:string"/>
              <xs:element name="second"   type="xs:string"/>
            </xs:schema>
            """;

    private EditorHost host;
    private final int defaultThreshold = EditorTab.deferredXsdRoundTripChars;

    @Start
    void start(Stage stage) {
        org.fxt.freexmltoolkit.di.ServiceRegistry.initialize();
        host = new EditorHost();
        stage.setScene(new Scene(host, 900, 600));
        stage.show();
    }

    @AfterEach
    void restoreThreshold() {
        EditorTab.deferredXsdRoundTripChars = defaultThreshold;
    }

    private EditorTab open(Path tmp, ViewMode mode) throws Exception {
        EditorTab.deferredXsdRoundTripChars = 1; // every schema counts as large
        Path xsd = Files.writeString(tmp.resolve("s.xsd"), XSD);
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> host.openFile(xsd));
        WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS,
                () -> host.getActiveText().map(t -> t.contains("schema")).orElse(false));
        EditorTab tab = fx(() -> (EditorTab) host.selectedTab());
        fx(() -> {
            host.setActiveViewMode(mode);
            tab.ensureModelParsed();
            return null;
        });
        return tab;
    }

    private static <T> T fx(java.util.concurrent.Callable<T> work) {
        return WaitForAsyncUtils.waitForAsyncFx(5000, work);
    }

    private static XsdNode element(EditorTab tab, int index) {
        return tab.editorContext.getSchema().getChildren().stream()
                .filter(org.fxt.freexmltoolkit.controls.v2.model.XsdElement.class::isInstance).toList().get(index);
    }

    private static boolean rename(EditorTab tab, int index, String name) {
        return tab.executeAndApply(new RenameNodeCommand(element(tab, index), name));
    }

    private static void awaitCurrent(EditorTab tab) throws Exception {
        WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS, () -> !fx(tab::isTextBehindModel));
    }

    @Test
    void anEditIsWrittenOnAWorkerAndKeepsTheFormatting(@TempDir Path tmp) throws Exception {
        EditorTab tab = open(tmp, ViewMode.TREE);
        String rightAfter = fx(() -> {
            assertTrue(rename(tab, 0, "renamed"));
            assertTrue(tab.document.isDirty());
            return tab.view.getText();
        });
        assertEquals(XSD, rightAfter, "not serialized inside the edit");
        awaitCurrent(tab);
        assertEquals(XSD.replace("\"first\"", "\"renamed\""), fx(tab.view::getText));
        assertTrue(fx(tab::isModelCurrent), "the text is the model's: no second parse");
    }

    @Test
    void quickEditsUndoAndReadersSeeTheLatestState(@TempDir Path tmp) throws Exception {
        EditorTab tab = open(tmp, ViewMode.TREE);
        // a reader in the same pulse
        assertTrue(fx(() -> {
            rename(tab, 0, "a1");
            return tab.text();
        }).contains("\"a1\""));
        // several edits while the first is still written, one of them taken back
        fx(() -> {
            rename(tab, 0, "a2");
            rename(tab, 1, "b2");
            rename(tab, 0, "a3");
            return tab.undoStructured();
        });
        awaitCurrent(tab);
        String text = fx(tab.view::getText);
        assertTrue(text.contains("\"a2\"") && text.contains("\"b2\"") && !text.contains("a3"), text);
        assertEquals(XSD.replace("\"first\"", "\"a2\"").replace("\"second\"", "\"b2\""), text);
    }

    @Test
    void savingWritesTheWaitingEdit(@TempDir Path tmp) throws Exception {
        EditorTab tab = open(tmp, ViewMode.TREE);
        var saved = fx(() -> {
            rename(tab, 1, "saved");
            return host.saveActive();
        });
        assertTrue(saved.get(5, TimeUnit.SECONDS));
        assertTrue(Files.readString(tmp.resolve("s.xsd")).contains("<xs:element name=\"saved\"   type"));
        assertFalse(fx(tab.document::isDirty));
    }

    @Test
    void theTextViewIsReadOnlyUntilTheEditIsInTheTextAndThenShowsTheNode(@TempDir Path tmp) throws Exception {
        EditorTab tab = open(tmp, ViewMode.TREE);
        fx(() -> {
            rename(tab, 1, "shown");
            tab.reselect(element(tab, 1));
            host.setActiveViewMode(ViewMode.TEXT);
            assertFalse(tab.view.getCodeArea().isEditable(), "typing now would win over the edit");
            return null;
        });
        awaitCurrent(tab);
        WaitForAsyncUtils.waitForFxEvents();
        assertTrue(fx(tab.view.getCodeArea()::isEditable));
        assertTrue(fx(tab.view::getText).contains("\"shown\""));
        assertEquals(4, fx(tab.view.getCodeArea()::getCurrentParagraph), "the caret is on the edited element");
    }

    @Test
    void anEditInTheTextViewPutsTheCaretOnTheNodeAfterwards(@TempDir Path tmp) throws Exception {
        EditorTab tab = open(tmp, ViewMode.TEXT);
        fx(() -> {
            XsdNode second = element(tab, 1);
            rename(tab, 1, "typed");
            assertTrue(tab.placeCaretOnXsdNode(second));
            assertSame(second, tab.currentSelection);
            return null;
        });
        awaitCurrent(tab);
        WaitForAsyncUtils.waitForFxEvents();
        assertEquals(4, fx(tab.view.getCodeArea()::getCurrentParagraph));
        assertTrue(fx(tab.view.getCodeArea()::isEditable));
    }

    @Test
    void aReloadFromDiskWinsOverAWaitingEdit(@TempDir Path tmp) throws Exception {
        EditorTab tab = open(tmp, ViewMode.TREE);
        String fromDisk = XSD.replace("second", "disk");
        fx(() -> {
            rename(tab, 0, "lost");
            tab.replaceContentFromDisk(fromDisk);
            return null;
        });
        awaitCurrent(tab);
        Thread.sleep(300); // the overtaken write-back must not come in late
        assertEquals(fromDisk, fx(tab.view::getText));
    }
}
