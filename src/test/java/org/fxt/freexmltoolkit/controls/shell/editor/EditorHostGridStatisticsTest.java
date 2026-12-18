package org.fxt.freexmltoolkit.controls.shell.editor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

import javafx.scene.Scene;
import javafx.stage.Stage;

import org.fxt.freexmltoolkit.controls.v2.xmleditor.view.GridSelectionTestAccess;
import org.fxt.freexmltoolkit.controls.v2.xmleditor.view.stats.GridSelectionStatistics;
import org.fxt.freexmltoolkit.controls.v2.xmleditor.view.stats.StatisticsFormat;
import org.fxt.freexmltoolkit.di.ServiceRegistry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.testfx.framework.junit5.ApplicationExtension;
import org.testfx.framework.junit5.Start;
import org.testfx.util.WaitForAsyncUtils;

/**
 * The status bar's grid figures: selecting a column in the Graphic view of an XML document publishes its figures
 * through {@link EditorHost#activeGridStatisticsProperty()}; leaving Graphic mode clears them.
 */
@ExtendWith(ApplicationExtension.class)
class EditorHostGridStatisticsTest {

    private static final String XML = """
            <products>
              <product><name>A</name><preis>10.50</preis><kaufdatum>2026-01-03</kaufdatum></product>
              <product><name>B</name><preis>20</preis><kaufdatum>2026-02-10</kaufdatum></product>
              <product><name>C</name><preis>4.25</preis><kaufdatum>2026-03-01</kaufdatum></product>
            </products>
            """;

    private EditorHost host;

    @Start
    void start(Stage stage) {
        ServiceRegistry.initialize();
        host = new EditorHost();
        stage.setScene(new Scene(host, 1000, 700));
        stage.show();
    }

    private GridSelectionStatistics stats() {
        return WaitForAsyncUtils.waitForAsyncFx(2000, () -> host.activeGridStatisticsProperty().get());
    }

    private void selectColumn(String column) {
        WaitForAsyncUtils.waitForAsyncFx(5000, () -> {
            GridSelectionTestAccess.selectColumn(
                    host.editorTabOf(host.getActiveDocument().orElseThrow()).xmlGridView.getCanvasView(),
                    "product", column);
            return null;
        });
        WaitForAsyncUtils.waitForFxEvents();
    }

    @Test
    void aSelectedColumnShowsItsFiguresUntilGraphicModeIsLeft(@TempDir Path tmp) throws Exception {
        Path file = tmp.resolve("products.xml");
        Files.writeString(file, XML);
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> host.openFile(file));
        WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS,
                () -> host.getActiveText().map(t -> t.contains("kaufdatum")).orElse(false));
        WaitForAsyncUtils.waitForAsyncFx(5000, () -> host.setActiveViewMode(ViewMode.GRAPHIC));
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS, () -> WaitForAsyncUtils.waitForAsyncFx(2000,
                () -> host.editorTabOf(host.getActiveDocument().orElseThrow()).xmlGridView != null));
        WaitForAsyncUtils.waitForFxEvents();
        assertNull(stats(), "nothing selected");

        selectColumn("preis");
        WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS, () -> stats() != null);
        String line = WaitForAsyncUtils.waitForAsyncFx(2000, () -> StatisticsFormat.statusLine(stats()));
        assertEquals("Count 3 · Sum 34.75 · Avg 11.58 · Min 4.25 · Max 20.00", line);

        selectColumn("kaufdatum");
        WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS,
                () -> stats() != null && "2026-01-03".equals(stats().total().earliest()));
        assertEquals("2026-03-01", stats().total().latest());

        WaitForAsyncUtils.waitForAsyncFx(5000, () -> host.setActiveViewMode(ViewMode.TEXT));
        WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS, () -> stats() == null);
    }
}
