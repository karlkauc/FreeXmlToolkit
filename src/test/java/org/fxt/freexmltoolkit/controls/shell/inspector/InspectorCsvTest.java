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
import org.fxt.freexmltoolkit.service.csv.CsvIndexTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.testfx.framework.junit5.ApplicationExtension;
import org.testfx.framework.junit5.Start;
import org.testfx.util.WaitForAsyncUtils;

/**
 * The Properties pane for a CSV file: the cell at the caret, its value and row edited (quoted as
 * needed), the column's profile, the problems of the cell, a column renamed.
 */
@ExtendWith(ApplicationExtension.class)
class InspectorCsvTest {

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

    private void open(Path dir, String name, String text) throws Exception {
        Path file = dir.resolve(name);
        Files.writeString(file, text);
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> host.openFile(file));
        WaitForAsyncUtils.waitFor(8, TimeUnit.SECONDS, () -> host.getActiveText().map(t -> t.equals(text)).orElse(false));
    }

    private void caret(String marker, String name) throws Exception {
        int caret = host.getActiveText().orElseThrow().indexOf(marker) + 1;
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> host.moveActiveCaretTo(caret));
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS, () -> name.equals(inspector.getNodeNameText()));
        WaitForAsyncUtils.waitForFxEvents();
    }

    @Test
    void aCellIsShownAndEdited(@TempDir Path dir) throws Exception {
        open(dir, "items.csv", CsvIndexTest.CSV);
        caret("7,99", "price");
        assertEquals("Column C · Record 2 · decimal (1.5)", inspector.getHeaderSubtitleText());
        assertEquals("7,99", inspector.getJsonValueText());
        assertTrue(inspector.getXsltTexts().contains("3 of 4 (75 %)"), inspector.getXsltTexts().toString());
        List<String> ids = inspector.getVisibleSectionIds();
        assertTrue(ids.indexOf("inspector-value-section") < ids.indexOf("inspector-attributes-section")
                && ids.indexOf("inspector-attributes-section") < ids.indexOf("inspector-xslt-section"), ids.toString());
        WaitForAsyncUtils.waitFor(15, TimeUnit.SECONDS, () -> inspector.getProblemTexts().stream().anyMatch(t -> t.contains("7,99")));

        WaitForAsyncUtils.waitForAsyncFx(2000, () -> inspector.setJsonValueTextForTest("7.99"));
        WaitForAsyncUtils.waitForAsyncFx(2000, inspector::commitValueTextForTest);
        WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS, () -> host.getActiveText().orElse("").contains("2;Gadget;7.99;"));

        WaitForAsyncUtils.waitForAsyncFx(2000, () -> inspector.commitAttributeForTest("1", "Gadget; small"));
        WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS, () -> host.getActiveText().orElse("").contains("2;\"Gadget; small\";7.99;"));
    }

    @Test
    void aColumnIsRenamedInTheHeaderRow(@TempDir Path dir) throws Exception {
        open(dir, "plain.csv", "a,b\n1,2\n");
        caret("a,b", "a");
        assertEquals("Column name · Column A", inspector.getHeaderSubtitleText());
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> inspector.commitAttributeForTest("1", "beta"));
        WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS, () -> host.getActiveText().orElse("").startsWith("a,beta\n"));
    }
}
