package org.fxt.freexmltoolkit.controls.v2.xmleditor.view;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

import javax.imageio.ImageIO;

import javafx.embed.swing.SwingFXUtils;
import javafx.fxml.FXMLLoader;
import javafx.geometry.Rectangle2D;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.SnapshotParameters;
import javafx.scene.control.Button;
import javafx.scene.image.WritableImage;
import javafx.scene.robot.Robot;
import javafx.stage.Popup;
import javafx.stage.Stage;
import javafx.stage.Window;

import org.fxt.freexmltoolkit.controls.shell.ThemeManager;
import org.fxt.freexmltoolkit.controls.shell.UnifiedShellView;
import org.fxt.freexmltoolkit.controls.shell.editor.EditorHost;
import org.fxt.freexmltoolkit.controls.shell.editor.ViewMode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.testfx.framework.junit5.ApplicationExtension;
import org.testfx.framework.junit5.Start;
import org.testfx.util.WaitForAsyncUtils;

/**
 * Documentation screenshots of the grid figures ({@code docs/img/unified-shell-grid-statistics*.png}): a price column
 * and a few Ctrl+clicked dates selected in a product list, the figures in the status bar and the popup behind them.
 * The dark variants go to {@code build/doc-samples/} for a visual check only.
 *
 * <pre>{@code
 * xvfb-run -a -s "-screen 0 1680x1050x24" ./gradlew docScreenshots --tests "*GridStatisticsDocScreenshotGenerator*"
 * }</pre>
 * It lives in the grid's package to drive the canvas directly (cell selection).
 */
@ExtendWith(ApplicationExtension.class)
class GridStatisticsDocScreenshotGenerator {

    private static final File IMG_DIR = new File("docs/img");
    private static final File PROBE_DIR = new File("build/doc-samples");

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

    /** A made-up product list. */
    private static String sample() {
        String[][] rows = {
            {"Notebook 14", "Hardware", "899.00", "2026-01-12", "3"},
            {"Docking Station", "Hardware", "189.90", "2026-02-03", "5"},
            {"Office Suite", "Software", "129.00", "2026-02-18", "12"},
            {"Monitor 27", "Hardware", "319.50", "2026-03-04", "4"},
            {"Headset", "Accessories", "79.95", "2026-03-21", "9"},
            {"Backup Storage", "Services", "240.00", "2026-04-09", "1"},
            {"Keyboard", "Accessories", "59.90", "2026-05-14", "15"},
            {"Antivirus", "Software", "44.50", "2026-06-02", "20"},
        };
        StringBuilder xml = new StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<products>\n");
        for (String[] r : rows) {
            xml.append("  <product><name>").append(r[0]).append("</name><category>").append(r[1])
                    .append("</category><preis>").append(r[2]).append("</preis><kaufdatum>").append(r[3])
                    .append("</kaufdatum><menge>").append(r[4]).append("</menge></product>\n");
        }
        return xml.append("</products>\n").toString();
    }

    @Test
    void generateGridStatisticsScreenshots() throws Exception {
        IMG_DIR.mkdirs();
        PROBE_DIR.mkdirs();
        Path file = Path.of("build/doc-samples/products.xml");
        Files.createDirectories(file.getParent());
        Files.writeString(file, sample());

        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS, () -> root.lookup(".fxt-shell") != null);
        shell = (UnifiedShellView) root.lookup(".fxt-shell");
        EditorHost host = shell.getEditorHost();
        settle(800);
        onFx(() -> host.openFile(file));
        settle(1500);
        onFx(() -> host.setActiveViewMode(ViewMode.GRAPHIC));
        settle(1200);
        XmlCanvasView view = call(() -> host.lookupAll("*").stream()
                .filter(n -> n instanceof XmlCanvasView && n.isVisible() && n.getScene() != null)
                .map(XmlCanvasView.class::cast).findFirst().orElseThrow());

        // 1. The price column: sum, mean, min, max in the status bar
        onFx(() -> GridSelectionTestAccess.selectColumn(view, "product", "preis"));
        settle(600);
        shot(IMG_DIR, "unified-shell-grid-statistics");

        // 2. The popup with every figure, here with three Ctrl+clicked purchase dates added
        onFx(() -> {
            RepeatingElementsTable table = view.visibleRowList().stream()
                    .filter(r -> "product".equals(r.getLabel())).findFirst().orElseThrow().getRepeatingTable();
            int date = -1;
            for (int i = 0; i < table.getColumns().size(); i++) {
                if ("kaufdatum".equals(table.getColumns().get(i).getName())) {
                    date = i;
                }
            }
            for (int row : new int[] {1, 3, 6}) {
                view.toggleCellForTest(table, row, date);
            }
        });
        settle(600);
        openPopup();
        popupShot(IMG_DIR, "unified-shell-grid-statistics-popup");

        // Dark variants, for the visual check only
        onFx(() -> ThemeManager.apply(shell.getScene(), true));
        settle(600);
        closePopup();
        shot(PROBE_DIR, "grid-statistics-dark");
        openPopup();
        popupShot(PROBE_DIR, "grid-statistics-popup-dark");
        closePopup();
        onFx(() -> ThemeManager.apply(shell.getScene(), false));
    }

    private Button statusButton() {
        return (Button) shell.lookup("#status-grid-stats");
    }

    private void openPopup() {
        onFx(() -> statusButton().fire());
        settle(800);
    }

    private void closePopup() {
        onFx(() -> Window.getWindows().stream().filter(w -> w instanceof Popup && w.isShowing()).toList()
                .forEach(Window::hide));
        settle(300);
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

    private void shot(File dir, String name) throws Exception {
        var img = call(() -> shell.snapshot(new SnapshotParameters(), null));
        write(dir, name, img);
    }

    /** The lower part of the window with the popup over the status bar (the popup is a window of its own). */
    private void popupShot(File dir, String name) throws Exception {
        WritableImage img = call(() -> {
            Window popup = Window.getWindows().stream().filter(w -> w instanceof Popup && w.isShowing())
                    .findFirst().orElseThrow();
            Window main = shell.getScene().getWindow();
            double top = popup.getY() - 40;
            double bottom = main.getY() + main.getHeight();
            double width = Math.min(main.getWidth(), popup.getX() + popup.getWidth() + 260 - main.getX());
            return new Robot().getScreenCapture(null, new Rectangle2D(main.getX(), top, width, bottom - top));
        });
        write(dir, name, img);
    }

    private static void write(File dir, String name, javafx.scene.image.Image img) throws Exception {
        File out = new File(dir, name + ".png");
        ImageIO.write(SwingFXUtils.fromFXImage(img, null), "png", out);
        System.out.println("[grid-statistics-screenshot] wrote " + out.getAbsolutePath()
                + " (" + (int) img.getWidth() + "x" + (int) img.getHeight() + ")");
    }
}
