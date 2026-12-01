package org.fxt.freexmltoolkit.controls.shell.inspector;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

import javafx.scene.Scene;
import javafx.scene.layout.HBox;
import javafx.stage.Stage;

import org.fxt.freexmltoolkit.controls.shell.editor.EditorHost;
import org.fxt.freexmltoolkit.di.ServiceRegistry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.testfx.framework.junit5.ApplicationExtension;
import org.testfx.framework.junit5.Start;
import org.testfx.util.WaitForAsyncUtils;

/**
 * Sections the shown document does not use stay out of the scene graph until they are first
 * shown: the inspector starts small (telemetry: its first CSS pass took 8-15 s on a slow
 * computer with all sections in the graph) and grows only by what a document type needs.
 */
@ExtendWith(ApplicationExtension.class)
class InspectorDeferredSectionsTest {

    private EditorHost host;
    private InspectorPanel inspector;

    @Start
    void start(Stage stage) {
        ServiceRegistry.initialize();
        host = new EditorHost();
        inspector = new InspectorPanel(host);
        stage.setScene(new Scene(new HBox(host, inspector), 1300, 900));
        stage.show();
    }

    private int nodes() throws Exception {
        WaitForAsyncUtils.waitForFxEvents();
        return WaitForAsyncUtils.waitForAsyncFx(2000, inspector::sceneGraphNodeCount);
    }

    @Test
    void sectionsJoinTheSceneGraphWhenFirstShown(@TempDir Path dir) throws Exception {
        int empty = nodes();
        System.out.println("[nodes] empty=" + empty);
        assertTrue(empty < 400, "empty inspector: " + empty + " nodes");

        Path xml = dir.resolve("a.xml");
        Files.writeString(xml, "<root a=\"1\"><item id=\"x\">text</item></root>\n");
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> host.openFile(xml));
        WaitForAsyncUtils.waitFor(8, TimeUnit.SECONDS, () -> host.getActiveText().map(t -> t.contains("item")).orElse(false));
        int caret = Files.readString(xml).indexOf("item") + 1;
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> host.moveActiveCaretTo(caret));
        WaitForAsyncUtils.waitFor(8, TimeUnit.SECONDS, () -> "item".equals(inspector.getNodeNameText()));
        int xmlNodes = nodes();
        System.out.println("[nodes] xml=" + xmlNodes);
        // the attributes are shown and can be edited: their section joined the graph
        assertTrue(inspector.getXmlAttributeBadges().containsKey("id"), inspector.getXmlAttributeBadges().toString());
        assertNotNull(inspector.lookup("#inspector-attributes-section .fxt-inspector-section-body"));

        Path log = dir.resolve("app.log");
        Files.writeString(log, "2026-12-01 10:00:00.000 [main] ERROR org.fxt.App - boom\n");
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> host.openFile(log));
        WaitForAsyncUtils.waitFor(8, TimeUnit.SECONDS, () -> host.getActiveText().map(t -> t.contains("boom")).orElse(false));
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> host.moveActiveCaretTo(30));
        WaitForAsyncUtils.waitFor(8, TimeUnit.SECONDS, () -> "ERROR · org.fxt.App".equals(inspector.getNodeNameText()));
        int logNodes = nodes();
        System.out.println("[nodes] xml+log=" + logNodes);
        assertTrue(logNodes < 800, "after XML and a log: " + logNodes + " nodes");
    }
}
