package org.fxt.freexmltoolkit.controls.shell.inspector;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

import javafx.scene.Scene;
import javafx.scene.layout.HBox;
import javafx.stage.Stage;

import org.fxt.freexmltoolkit.controls.shell.editor.EditorHost;
import org.fxt.freexmltoolkit.controls.shell.editor.ViewMode;
import org.fxt.freexmltoolkit.di.ServiceRegistry;
import org.fxt.freexmltoolkit.service.markdown.MarkdownIndexTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.testfx.framework.junit5.ApplicationExtension;
import org.testfx.framework.junit5.Start;
import org.testfx.util.WaitForAsyncUtils;

/**
 * The Properties pane for Markdown: the element at the caret with its properties edited in the
 * text, where a link points, the outline, the check while typing, and the Preview whose click
 * selects the element.
 */
@ExtendWith(ApplicationExtension.class)
class InspectorMarkdownTest {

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

    private void open(Path dir) throws Exception {
        Files.writeString(dir.resolve("other.md"), "# Other\n");
        Path file = dir.resolve("guide.md");
        Files.writeString(file, MarkdownIndexTest.MD);
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> host.openFile(file));
        WaitForAsyncUtils.waitFor(8, TimeUnit.SECONDS, () -> host.getActiveText().map(t -> t.contains("Intro")).orElse(false));
    }

    private void caret(String marker, int plus, String name) throws Exception {
        int caret = host.getActiveText().orElseThrow().indexOf(marker) + plus;
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> host.moveActiveCaretTo(caret));
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS, () -> name.equals(inspector.getNodeNameText()));
        WaitForAsyncUtils.waitForFxEvents();
    }

    private String text() {
        return host.getActiveText().orElse("");
    }

    @Test
    void elementsAreShownAndEdited(@TempDir Path dir) throws Exception {
        open(dir);
        caret("## Setup", 3, "Setup");
        assertEquals("Heading 2 · #setup", inspector.getHeaderSubtitleText());
        assertTrue(inspector.getXsltTexts().contains("Linked from (1)"), inspector.getXsltTexts().toString());
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> inspector.commitAttributeForTest("level", "3"));
        WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS, () -> text().contains("\n### Setup {#setup}\n"));

        caret("[link]", 2, "link");
        WaitForAsyncUtils.waitFor(15, TimeUnit.SECONDS, () -> inspector.getProblemTexts().stream().anyMatch(t -> t.contains("#missing")));
        assertTrue(inspector.getProblemTexts().stream().noneMatch(t -> t.contains("logo.png")), "the image's problem is the image's");
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> inspector.commitAttributeForTest("url", "other.md#other"));
        WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS, () -> text().contains("[link](other.md#other)"));

        caret("- [ ]", 4, "task");
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> inspector.commitAttributeForTest("done", "true"));
        WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS, () -> text().contains("- [x] task"));

        caret("| a |", 2, "a");
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> inspector.commitAttributeForTest("align", "right"));
        WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS, () -> text().contains("|-----:|-------|"));

        caret("title: Guide", 2, "Front matter");
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> inspector.commitAttributeForTest("fm:title", "Handbook"));
        WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS, () -> text().contains("title: Handbook\n"));
    }

    @Test
    void theOutlineAndThePreview(@TempDir Path dir) throws Exception {
        open(dir);
        caret("\n\nIntro", 1, "guide.md");
        assertTrue(inspector.getXsltTexts().contains("Headings (3)"), inspector.getXsltTexts().toString());
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> host.setActiveViewMode(ViewMode.PREVIEW));
        WaitForAsyncUtils.waitFor(15, TimeUnit.SECONDS, () -> WaitForAsyncUtils.waitForAsyncFx(2000,
                () -> host.clickActivePreviewElement("setup")));
        WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS, () -> "Setup".equals(inspector.getNodeNameText()));
    }
}
