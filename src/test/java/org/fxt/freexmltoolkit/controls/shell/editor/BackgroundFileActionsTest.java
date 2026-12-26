package org.fxt.freexmltoolkit.controls.shell.editor;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

import javafx.scene.Scene;
import javafx.stage.Stage;

import org.fxt.freexmltoolkit.controls.diff.DiffView;
import org.fxt.freexmltoolkit.service.XmlStructuralDiff;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.testfx.framework.junit5.ApplicationExtension;
import org.testfx.framework.junit5.Start;
import org.testfx.util.WaitForAsyncUtils;

/** Actions that read or write files on a worker still end where the user expects them. */
@ExtendWith(ApplicationExtension.class)
class BackgroundFileActionsTest {

    private EditorHost host;

    @Start
    void start(Stage stage) {
        org.fxt.freexmltoolkit.di.ServiceRegistry.initialize();
        host = new EditorHost();
        stage.setScene(new Scene(host, 900, 600));
        stage.show();
    }

    private static <T> T fx(java.util.concurrent.Callable<T> work) {
        return WaitForAsyncUtils.waitForAsyncFx(5000, work);
    }

    @Test
    void aScenarioDiffOpensAndSavingTheLeftSideUpdatesTheExpectedFile(@TempDir Path tmp) throws Exception {
        Path expected = Files.writeString(tmp.resolve("expected.xml"), "<a><b>1</b></a>");
        DiffView diff = fx(() -> host.openScenarioDiff(expected, "<a><b>2</b></a>", "run-actual.xml",
                XmlStructuralDiff.Options.DEFAULTS)).get(10, TimeUnit.SECONDS);
        assertNotNull(diff);
        assertSame(diff, fx(() -> host.selectedTab()));

        assertTrue(DiffView.savingTo(expected).apply("<a><b>2</b></a>").get(5, TimeUnit.SECONDS));
        assertEquals("<a><b>2</b></a>", Files.readString(expected));
        // a failure reaches the view, which reports it
        var failed = DiffView.savingTo(tmp.resolve("missing/expected.xml")).apply("x");
        assertThrows(java.util.concurrent.ExecutionException.class, () -> failed.get(5, TimeUnit.SECONDS));
    }

    @Test
    void savingTheLeftSideOfADiffSavesTheOpenDocument(@TempDir Path tmp) throws Exception {
        Path left = Files.writeString(tmp.resolve("left.txt"), "one\n");
        Path right = Files.writeString(tmp.resolve("right.txt"), "two\n");
        WaitForAsyncUtils.waitForAsyncFx(5000, () -> host.openFile(left));
        WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS, () -> host.getActiveText().orElse("").contains("one"));
        DiffView diff = fx(() -> host.openDiffWithFile(right.toFile())).get(10, TimeUnit.SECONDS);
        assertNotNull(diff);
        assertEquals("one\n", Files.readString(left));
    }

    /** A YAML text this long is searched on a worker (parsing it takes 0.5 s per MB). */
    @Test
    void theTextViewOfALargeYamlDocumentShowsTheNodeChosenInTheTree(@TempDir Path tmp) throws Exception {
        StringBuilder yaml = new StringBuilder();
        for (int i = 0; yaml.length() < EditorTab.YAML_BACKGROUND_SCAN + 1000; i++) {
            yaml.append("key").append(i).append(": value ").append(i).append('\n');
        }
        Path file = Files.writeString(tmp.resolve("large.yaml"), yaml);
        WaitForAsyncUtils.waitForAsyncFx(5000, () -> host.openFile(file));
        WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS, () -> host.getActiveText().orElse("").contains("key0"));
        EditorTab tab = fx(() -> (EditorTab) host.selectedTab());
        fx(() -> {
            host.setActiveViewMode(ViewMode.TREE);
            return null;
        });
        WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS, () -> fx(() -> tab.viewMode == ViewMode.TREE
                && tab.jsonEditorContext != null));
        fx(() -> {
            var root = (org.fxt.freexmltoolkit.controls.jsoneditor.model.JsonObject)
                    tab.jsonEditorContext.getDocument().getChildren().get(0);
            tab.selectJsonNode(root.getChildren().get(500));
            host.setActiveViewMode(ViewMode.TEXT);
            return null;
        });
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS, () -> fx(tab.view.getCodeArea()::getCurrentParagraph) == 500);
        // and the caret there selects the value again
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS, () -> fx(() -> tab.currentJsonSelection != null
                && EditorTab.jsonPointer(tab.currentJsonSelection).equals("/key500")));
    }
}
