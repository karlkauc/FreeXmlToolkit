package org.fxt.freexmltoolkit.controls.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.input.Clipboard;
import javafx.scene.layout.StackPane;
import javafx.stage.Stage;

import org.fxt.freexmltoolkit.controls.v2.editor.statistics.report.ReportFormat;
import org.fxt.freexmltoolkit.controls.v2.xmleditor.view.stats.ColumnValues;
import org.fxt.freexmltoolkit.controls.v2.xmleditor.view.stats.GridSelectionStatistics;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.testfx.framework.junit5.ApplicationExtension;
import org.testfx.framework.junit5.Start;
import org.testfx.util.WaitForAsyncUtils;

/** The popup behind the status bar's grid figures: the figure table, copying and the export. */
@ExtendWith(ApplicationExtension.class)
class GridStatisticsPopupTest {

    private Button anchor;
    private GridStatisticsPopup popup;

    @Start
    void start(Stage stage) {
        anchor = new Button("figures");
        stage.setScene(new Scene(new StackPane(anchor), 900, 600));
        stage.show();
        popup = new GridStatisticsPopup();
    }

    private static GridSelectionStatistics stats() {
        return GridSelectionStatistics.of(List.of(
                new ColumnValues("preis", "preis", List.of("10.50", "20", "4.25")),
                new ColumnValues("kaufdatum", "kaufdatum", List.of("2026-01-03", "2026-03-01"))));
    }

    private <T> T fx(java.util.concurrent.Callable<T> c) {
        T result = WaitForAsyncUtils.waitForAsyncFx(5000, c);
        WaitForAsyncUtils.waitForFxEvents();
        return result;
    }

    @Test
    void showsTheTotalAndOneRowPerColumnLeavingOutUnusedFigures() {
        fx(() -> {
            popup.show(anchor, stats(), "products.xml");
            return null;
        });
        assertTrue(popup.isShowing());
        var table = popup.tableForTest();
        assertEquals(3, table.getItems().size(), "total + 2 columns");
        assertEquals("preis", table.getItems().get(1).get(0));
        List<String> headings = table.getColumns().stream().map(c -> c.getText()).toList();
        assertTrue(headings.contains("Sum") && headings.contains("Earliest"), headings.toString());
        assertTrue(!headings.contains("Empty"), "a counter that is 0 everywhere has no column: " + headings);
        assertTrue(headings.contains("Not matching"), "the total mixes numbers and dates: " + headings);
    }

    @Test
    void copiesTheFiguresAndTheValuesAsTsvAndHtml() {
        fx(() -> {
            popup.show(anchor, stats(), "products.xml");
            popup.onCopyFigures();
            return null;
        });
        String figures = fx(() -> Clipboard.getSystemClipboard().getString());
        assertTrue(figures.startsWith("Column\tKind\tCount"), figures);
        assertTrue(figures.contains("preis\tNumbers\t3\t0\t3\t0\t34.75\t"), "the copy keeps every figure: " + figures);
        assertTrue(fx(() -> Clipboard.getSystemClipboard().getHtml()).contains("<td>34.75</td>"));

        fx(() -> {
            popup.onCopyValues();
            return null;
        });
        assertEquals("preis\tkaufdatum\n10.50\t2026-01-03\n20\t2026-03-01\n4.25\t\n",
                fx(() -> Clipboard.getSystemClipboard().getString()));
    }

    @Test
    void exportsAWorkbook(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("figures.xlsx");
        fx(() -> {
            popup.exportTo(stats(), "products.xml", ReportFormat.XLSX, file, null);
            return null;
        });
        for (int i = 0; i < 100 && !(Files.exists(file) && Files.size(file) > 0); i++) {
            Thread.sleep(100);
        }
        WaitForAsyncUtils.waitForFxEvents();
        assertTrue(Files.size(file) > 0);
    }
}
