package org.fxt.freexmltoolkit.controls.v2.xmleditor.view;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

import javax.imageio.ImageIO;

import javafx.embed.swing.SwingFXUtils;
import javafx.fxml.FXMLLoader;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.SnapshotParameters;
import javafx.scene.control.TextField;
import javafx.stage.Stage;

import org.fxt.freexmltoolkit.controls.shell.UnifiedShellView;
import org.fxt.freexmltoolkit.controls.shell.editor.EditorHost;
import org.fxt.freexmltoolkit.controls.shell.editor.ViewMode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.testfx.framework.junit5.ApplicationExtension;
import org.testfx.framework.junit5.Start;
import org.testfx.util.WaitForAsyncUtils;

/**
 * Documentation screenshots of the grid's filter row ({@code docs/img/unified-shell-grid-column-filter*.png}):
 * a table of orders (text, number, date) with the filter row under its header, filtered by two columns
 * while a third filter cell is being typed into; and the same table flipped.
 * Run with {@code xvfb-run ./gradlew docScreenshots}.
 */
@ExtendWith(ApplicationExtension.class)
class GridColumnFilterDocScreenshotGenerator {

    private static final File IMG_DIR = new File("docs/img");

    private Parent root;
    private UnifiedShellView shell;

    @Start
    void start(Stage stage) throws Exception {
        org.fxt.freexmltoolkit.di.ServiceRegistry.initialize();
        org.fxt.freexmltoolkit.di.ServiceRegistry.get(org.fxt.freexmltoolkit.service.PropertiesService.class)
                .set(org.fxt.freexmltoolkit.controls.shell.editor.FundsXmlHint.SHOWN_KEY, "true");
        FXMLLoader loader = new FXMLLoader(getClass().getResource("/pages/tab_unified_shell.fxml"));
        root = loader.load();
        stage.setScene(new Scene(root, 1680, 1000));
        stage.setX(0);
        stage.setY(0);
        stage.show();
    }

    /** Made-up orders: customer (text), amount (number), order date (date), status. */
    private static String sample() {
        String[][] rows = {
            {"Alpine Tools GmbH", "1250.00", "2026-01-12", "shipped"},
            {"Baltic Freight AB", "89.90", "2026-01-28", "open"},
            {"Atlas Components", "4310.50", "2026-02-03", "shipped"},
            {"Coastal Labs Ltd", "640.00", "2026-02-17", "cancelled"},
            {"Amber Systems", "15.20", "2026-02-21", "open"},
            {"Delta Marine SA", "2290.00", "2026-03-02", "shipped"},
            {"Arcadia Foods", "312.75", "2026-03-09", "open"},
            {"Evergreen Paper", "980.00", "2026-03-15", "shipped"},
            {"Apex Logistics", "7020.40", "2026-03-27", "open"},
            {"Northwind Traders", "455.00", "2026-04-04", "shipped"},
            {"Aurora Textiles", "128.60", "2026-04-11", "open"},
            {"Sapphire Optics", "3105.00", "2026-04-19", "shipped"},
        };
        StringBuilder xml = new StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<orders>\n");
        for (String[] r : rows) {
            xml.append("  <order><customer>").append(r[0]).append("</customer><amount>").append(r[1])
                    .append("</amount><date>").append(r[2]).append("</date><status>").append(r[3])
                    .append("</status></order>\n");
        }
        return xml.append("</orders>\n").toString();
    }

    @Test
    void generateColumnFilterScreenshots() throws Exception {
        IMG_DIR.mkdirs();
        Path file = Path.of("build/doc-samples/orders.xml");
        Files.createDirectories(file.getParent());
        Files.writeString(file, sample());

        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS, () -> root.lookup(".fxt-shell") != null);
        shell = (UnifiedShellView) root.lookup(".fxt-shell");
        EditorHost host = shell.getEditorHost();
        settle(800);
        onFx(() -> shell.setInspectorVisible(false));
        try {
            onFx(() -> host.openFile(file));
            settle(1500);
            onFx(() -> host.setActiveViewMode(ViewMode.GRAPHIC));
            settle(1200);
            XmlCanvasView view = call(() -> host.lookupAll("*").stream()
                    .filter(n -> n instanceof XmlCanvasView && n.isVisible() && n.getScene() != null)
                    .map(XmlCanvasView.class::cast).findFirst().orElseThrow());

            onFx(() -> {
                view.expandAll();
                RepeatingElementsTable table = table(view);
                view.setFilterRowShown(table, true);
                view.setColumnFilter(table, "customer", "a*");
                view.setColumnFilter(table, "amount", "> 300");
            });
            settle(500);
            onFx(() -> view.editor.startEditingFilterCell(table(view), 2, 0, view.tableOrigin(table(view))[1]));
            settle(300);
            onFx(() -> {
                TextField field = (TextField) view.canvasContainer.getChildren().stream()
                        .filter(n -> n instanceof TextField).findFirst().orElseThrow();
                field.setText(">= 01.02.2026");
            });
            settle(900);
            shot("unified-shell-grid-column-filter");

            onFx(() -> {
                view.editor.cancelEditing();
                view.flipTable(table(view).getOwnerRow());
            });
            settle(800);
            shot("unified-shell-grid-column-filter-flipped");
        } finally {
            onFx(() -> shell.setInspectorVisible(true));
        }
    }

    private static RepeatingElementsTable table(XmlCanvasView view) {
        return view.visibleRowList().stream().filter(r -> r.getRepeatingTable() != null)
                .findFirst().orElseThrow().getRepeatingTable();
    }

    private <T> T call(java.util.concurrent.Callable<T> action) {
        T result = WaitForAsyncUtils.waitForAsyncFx(60_000, action);
        WaitForAsyncUtils.waitForFxEvents();
        return result;
    }

    private void onFx(Runnable action) {
        call(() -> {
            action.run();
            return null;
        });
    }

    private void settle(long millis) {
        WaitForAsyncUtils.sleep(millis, TimeUnit.MILLISECONDS);
        WaitForAsyncUtils.waitForFxEvents();
    }

    private void shot(String name) throws Exception {
        var img = call(() -> {
            Node target = shell != null ? shell : root;
            return target.snapshot(new SnapshotParameters(), null);
        });
        File out = new File(IMG_DIR, name + ".png");
        ImageIO.write(SwingFXUtils.fromFXImage(img, null), "png", out);
        System.out.println("[grid-screenshot] wrote " + out.getAbsolutePath()
                + " (" + (int) img.getWidth() + "x" + (int) img.getHeight() + ")");
    }
}
