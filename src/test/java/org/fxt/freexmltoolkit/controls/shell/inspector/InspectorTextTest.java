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
 * The Properties pane for plain text: the character and value at the caret, a properties entry
 * edited, a cleanup, the check while typing and "open as" for text that is YAML.
 */
@ExtendWith(ApplicationExtension.class)
class InspectorTextTest {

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

    private void open(Path file, String text) throws Exception {
        Files.writeString(file, text);
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> host.openFile(file));
        WaitForAsyncUtils.waitFor(8, TimeUnit.SECONDS, () -> host.getActiveText().map(t -> t.equals(text)).orElse(false));
    }

    private void caret(int offset, String name) throws Exception {
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> host.moveActiveCaretTo(offset));
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS, () -> name.equals(inspector.getNodeNameText()));
        WaitForAsyncUtils.waitForFxEvents();
    }

    /** Waits until the pane (refreshed after the previous edit) shows the chip, then clicks it. */
    private void clickChip(String chip) throws Exception {
        WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS, () -> WaitForAsyncUtils.waitForAsyncFx(2000,
                () -> inspector.getSchemaKeywordChipsForTest().contains(chip)));
        WaitForAsyncUtils.waitForFxEvents();
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> inspector.clickSchemaKeywordChipForTest(chip));
    }

    @Test
    void theCharacterAndValueAtTheCaret(@TempDir Path dir) throws Exception {
        String text = "see AT0000A0E9W5 and more  \n";
        open(dir.resolve("notes.txt"), text);
        caret(text.indexOf("AT00") + 2, "AT0000A0E9W5");
        assertEquals("Line 1 of 2 · Column 7", inspector.getHeaderSubtitleText());
        assertTrue(inspector.getXsltTexts().contains("ISIN: AT0000A0E9W5"), inspector.getXsltTexts().toString());
        caret(text.indexOf(' '), "and");
        assertTrue(inspector.getXsltTexts().contains("NO-BREAK SPACE"), inspector.getXsltTexts().toString());
        WaitForAsyncUtils.waitFor(15, TimeUnit.SECONDS, () -> inspector.getProblemTexts().stream().anyMatch(t -> t.contains("U+00A0")));
        clickChip("Replace invisible characters");
        WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS, () -> host.getActiveText().orElse("").equals("see AT0000A0E9W5 and more  \n"));
        clickChip("Remove spaces at line ends");
        WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS, () -> host.getActiveText().orElse("").equals("see AT0000A0E9W5 and more\n"));
    }

    @Test
    void aPropertiesEntryIsEdited(@TempDir Path dir) throws Exception {
        String text = "name=shop\nport = 8080\nname=dup\n";
        open(dir.resolve("app.properties"), text);
        caret(text.indexOf("port") + 1, "port");
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> inspector.commitAttributeForTest("value", "9090"));
        WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS, () -> host.getActiveText().orElse("").contains("port = 9090\n"));
        caret(host.getActiveText().orElseThrow().indexOf("name=dup") + 1, "name");
        WaitForAsyncUtils.waitFor(15, TimeUnit.SECONDS, () -> inspector.getProblemTexts().stream().anyMatch(t -> t.contains("line 1")));
        assertTrue(inspector.getXsltTexts().contains("name = shop · line 1"), inspector.getXsltTexts().toString());
    }

    @Test
    void textThatIsYamlOpensAsYaml(@TempDir Path dir) throws Exception {
        // a .txt with XML content already opens as XML (its first bytes decide); YAML is not sniffed
        open(dir.resolve("config.txt"), "name: shop\nport: 8080\n");
        caret(2, "name");
        assertTrue(inspector.getSchemaKeywordChipsForTest().contains("Open as YAML"), inspector.getSchemaKeywordChipsForTest().toString());
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> inspector.clickSchemaKeywordChipForTest("Open as YAML"));
        WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS, () -> host.getActiveDocument()
                .map(d -> d.getFileType() == org.fxt.freexmltoolkit.controls.shell.editor.EditorFileType.YAML).orElse(false));
    }
}
