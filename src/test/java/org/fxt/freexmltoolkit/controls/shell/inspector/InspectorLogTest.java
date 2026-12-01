package org.fxt.freexmltoolkit.controls.shell.inspector;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;

import javafx.scene.Scene;
import javafx.scene.layout.HBox;
import javafx.stage.Stage;

import org.fxt.freexmltoolkit.controls.shell.editor.EditorHost;
import org.fxt.freexmltoolkit.di.ServiceRegistry;
import org.fxt.freexmltoolkit.service.text.LogFileTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.testfx.framework.junit5.ApplicationExtension;
import org.testfx.framework.junit5.Start;
import org.testfx.util.WaitForAsyncUtils;

/**
 * The Properties pane for a log: the entry with its fields and exception, the related entries and
 * times, the overview, the errors in PROBLEMS and the frames' sources.
 */
@ExtendWith(ApplicationExtension.class)
class InspectorLogTest {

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

    @Test
    void anEntryWithItsExceptionAndWhatIsRelated(@TempDir Path dir) throws Exception {
        Path source = dir.resolve("src/org/fxt/Service.java");
        Files.createDirectories(source.getParent());
        Files.writeString(source, "class Service {}\n");
        Path file = dir.resolve("logs/app.log");
        Files.createDirectories(file.getParent());
        Files.writeString(file, LogFileTest.LOG);
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> host.openFile(file));
        WaitForAsyncUtils.waitFor(8, TimeUnit.SECONDS, () -> host.getActiveText().map(t -> t.contains("Starting")).orElse(false));
        WaitForAsyncUtils.waitFor(15, TimeUnit.SECONDS, () -> WaitForAsyncUtils.waitForAsyncFx(2000,
                () -> host.getActiveProblems().stream().filter(p -> "Log".equals(p.source())).count() == 3));

        int caret = LogFileTest.LOG.indexOf("at org.fxt.Service.run") + 3;
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> host.moveActiveCaretTo(caret));
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS, () -> "ERROR · org.fxt.Service".equals(inspector.getNodeNameText()));
        WaitForAsyncUtils.waitForFxEvents();
        assertTrue(inspector.getSchemaDocText().contains("Root cause: java.io.IOException"), inspector.getSchemaDocText());
        List<String> texts = inspector.getXsltTexts();
        assertTrue(texts.contains("Same id ab12 (1)"), texts.toString());
        assertTrue(texts.contains("Library frames"), texts.toString());
        assertTrue(texts.contains("1.5 s · slow"), texts.toString());
        List<String> ids = inspector.getVisibleSectionIds();
        assertTrue(ids.indexOf("inspector-attributes-section") < ids.indexOf("inspector-doc-section")
                && ids.indexOf("inspector-doc-section") < ids.indexOf("inspector-xslt-section"), ids.toString());
        assertTrue(inspector.getProblemTexts().stream().anyMatch(t -> t.contains("Request failed")), inspector.getProblemTexts().toString());
        assertTrue(inspector.getSchemaKeywordChipsForTest().contains("Next error"), inspector.getSchemaKeywordChipsForTest().toString());

        // the frame's source is found once its folder is indexed: the pane refreshes by itself
        WaitForAsyncUtils.waitFor(15, TimeUnit.SECONDS, () -> org.fxt.freexmltoolkit.service.text.SourceFinder.indexed(dir)
                && WaitForAsyncUtils.waitForAsyncFx(2000, () -> inspector.getXsltTexts().contains("org.fxt.Service.run · Service.java:42")));
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> inspector.clickXsltLinkForTest("org.fxt.Service.run · Service.java:42"));
        WaitForAsyncUtils.waitFor(8, TimeUnit.SECONDS, () -> host.getActiveDocument()
                .map(d -> source.equals(d.getPath())).orElse(false));
    }
}
