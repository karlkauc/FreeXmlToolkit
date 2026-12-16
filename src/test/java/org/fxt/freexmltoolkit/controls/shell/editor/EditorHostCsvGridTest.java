package org.fxt.freexmltoolkit.controls.shell.editor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.Callable;

import javafx.scene.Scene;
import javafx.stage.Stage;

import org.fxt.freexmltoolkit.di.ServiceRegistry;
import org.fxt.freexmltoolkit.service.PropertiesService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.testfx.framework.junit5.ApplicationExtension;
import org.testfx.framework.junit5.Start;
import org.testfx.util.WaitForAsyncUtils;

/**
 * CSV documents in the editor: they offer the Graphic view (the grid) and open in it, files and untitled documents
 * named {@code .csv} (an Excel sheet opened as CSV) alike; problems published for the document mark its cells; an
 * edit in the grid is one undo step of the text; the setting {@code csv.openAsGrid=false} keeps the Text view.
 */
@ExtendWith(ApplicationExtension.class)
class EditorHostCsvGridTest {

    private static final long TIMEOUT = 10_000;

    private EditorHost host;

    @Start
    void start(Stage stage) {
        host = new EditorHost();
        stage.setScene(new Scene(host, 1000, 600));
        stage.show();
    }

    @AfterEach
    void resetSetting() {
        setting(null);
    }

    private static void setting(String value) {
        PropertiesService properties = ServiceRegistry.get(PropertiesService.class);
        if (value == null) {
            properties.set(EditorHost.CSV_OPEN_AS_GRID, "true");
        } else {
            properties.set(EditorHost.CSV_OPEN_AS_GRID, value);
        }
    }

    private <T> T fx(Callable<T> action) {
        T result = WaitForAsyncUtils.waitForAsyncFx(TIMEOUT, action);
        WaitForAsyncUtils.waitForFxEvents();
        return result;
    }

    private EditorTab active() {
        return fx(() -> (EditorTab) host.lookupAll(".tab-pane").stream()
                .map(n -> ((javafx.scene.control.TabPane) n).getSelectionModel().getSelectedItem())
                .filter(t -> t instanceof EditorTab).findFirst().orElseThrow());
    }

    private void openGenerated(String csv, String name) {
        fx(() -> host.openGeneratedDocument(csv, EditorFileType.OTHER, name));
        WaitForAsyncUtils.waitForFxEvents();
    }

    @Test
    void aGeneratedCsvDocumentOpensInTheGrid() {
        openGenerated("a;b\n1;2\n", "sheet.csv");

        assertEquals(ViewMode.GRAPHIC, fx(() -> host.activeViewModeProperty().get()));
        EditorTab tab = active();
        assertNotNull(tab.csvGridView);
        assertEquals(1, fx(() -> tab.csvGridView.table().getItems().size()));
    }

    @Test
    void aCsvFileOpensInTheGrid(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("data.csv");
        Files.writeString(file, "a;b\n1;2\n");
        fx(() -> {
            host.openFile(file.toFile());
            return null;
        });
        WaitForAsyncUtils.waitFor(TIMEOUT, java.util.concurrent.TimeUnit.MILLISECONDS,
                () -> host.activeViewModeProperty().get() == ViewMode.GRAPHIC);

        assertTrue(fx(() -> host.activeSupportsView(ViewMode.GRAPHIC)));
        assertFalse(fx(() -> host.activeSupportsView(ViewMode.TREE)));
    }

    @Test
    void theSettingKeepsTheTextView() {
        setting("false");
        openGenerated("a;b\n1;2\n", "sheet.csv");

        assertEquals(ViewMode.TEXT, fx(() -> host.activeViewModeProperty().get()));
        assertTrue(fx(() -> host.activeSupportsView(ViewMode.GRAPHIC)), "the grid is still offered");
    }

    @Test
    void otherTextDocumentsHaveNoGrid() {
        openGenerated("a;b\n1;2\n", "notes.txt");

        assertEquals(ViewMode.TEXT, fx(() -> host.activeViewModeProperty().get()));
        assertFalse(fx(() -> host.activeSupportsView(ViewMode.GRAPHIC)));
    }

    @Test
    void publishedProblemsMarkTheCells() {
        openGenerated("a;b\n1;x\n", "sheet.csv");
        fx(() -> {
            host.setActiveProblems(List.of(new ValidationProblem("FinDatEx", "error", 2, "not a number", "FORMAT/2",
                    null, List.of(), 3)));
            return null;
        });

        EditorTab tab = active();
        long marked = fx(() -> tab.csvGridView.table().lookupAll(".fxt-csv-mark-error").stream()
                .filter(n -> n instanceof javafx.scene.control.TableCell<?, ?> c && "x".equals(c.getText())).count());
        assertEquals(1, marked);
    }

    @Test
    void aGridEditIsOneUndoStepOfTheText() {
        openGenerated("a;b\n1;2\n", "sheet.csv");
        EditorTab tab = active();
        fx(() -> {
            tab.view.getCodeArea().getUndoManager().preventMerge(); // the opening is no part of the edit
            CsvGridView grid = tab.csvGridView;
            grid.write(java.util.Map.of(grid.index().rows().get(1), java.util.Map.of(0, "7")));
            return null;
        });
        assertEquals("a;b\n7;2\n", fx(() -> tab.view.getText()));
        assertEquals("7", fx(() -> tab.csvGridView.index().rows().get(1).fields().get(0).value()),
                "the grid shows the new text");

        fx(() -> {
            host.undoActive();
            return null;
        });
        assertEquals("a;b\n1;2\n", fx(() -> tab.view.getText()));
    }

    @Test
    void switchingViewsKeepsTheCell() {
        openGenerated("a;b\n1;2\n3;4\n", "sheet.csv");
        EditorTab tab = active();
        fx(() -> {
            tab.csvGridView.revealPlace(3, 3);
            host.setActiveViewMode(ViewMode.TEXT);
            return null;
        });
        assertEquals(10, fx(() -> tab.view.getCodeArea().getCaretPosition()), "the caret is on the cell \"4\"");

        fx(() -> {
            host.setActiveViewMode(ViewMode.GRAPHIC);
            return null;
        });
        assertEquals(10, fx(() -> tab.csvGridView.focusedOffset()));
    }
}
