package org.fxt.freexmltoolkit.screenshots;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

import javax.imageio.ImageIO;

import javafx.embed.swing.SwingFXUtils;
import javafx.fxml.FXMLLoader;
import javafx.geometry.Orientation;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.SnapshotParameters;
import javafx.stage.Stage;

import org.fxt.freexmltoolkit.controls.shell.Activity;
import org.fxt.freexmltoolkit.controls.shell.UnifiedShellView;
import org.fxt.freexmltoolkit.controls.shell.editor.EditorHost;
import org.fxt.freexmltoolkit.controls.shell.editor.EditorLayout;
import org.fxt.freexmltoolkit.controls.shell.editor.OpenDocument;
import org.fxt.freexmltoolkit.controls.shell.editor.TransformPanel;
import org.fxt.freexmltoolkit.controls.shell.editor.ViewMode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.testfx.framework.junit5.ApplicationExtension;
import org.testfx.framework.junit5.Start;
import org.testfx.util.WaitForAsyncUtils;

/**
 * Writes {@code docs/img/split-*.png}: the split editor with every kind of content an editor group can hold -
 * XML and XSD in each view mode, XSLT, JSON, CSV, HTML preview, Schematron, main-area pages (Settings, Schema
 * Library) and the OUTPUT panel beside the editor; layouts two columns, three columns and two rows. Run with the
 * {@code docScreenshots} task (see {@link ShellDocScreenshotGenerator}).
 */
@ExtendWith(ApplicationExtension.class)
class SplitEditorDocScreenshotGenerator {

    private static final File IMG_DIR = new File("docs/img");

    private Parent root;
    private UnifiedShellView shell;
    private EditorHost host;

    @Start
    void start(Stage stage) throws Exception {
        org.fxt.freexmltoolkit.di.ServiceRegistry.initialize();
        org.fxt.freexmltoolkit.di.ServiceRegistry.get(org.fxt.freexmltoolkit.service.PropertiesService.class)
                .set(org.fxt.freexmltoolkit.controls.shell.editor.FundsXmlHint.SHOWN_KEY, "true");
        for (String font : new String[]{"Inter-Regular", "Inter-Medium", "Inter-SemiBold", "Inter-Bold",
                "JetBrainsMono-Regular", "JetBrainsMono-Medium", "JetBrainsMono-Bold"}) {
            javafx.scene.text.Font.loadFont(getClass().getResourceAsStream("/css/fonts/" + font + ".ttf"), 10);
        }
        FXMLLoader loader = new FXMLLoader(getClass().getResource("/pages/tab_unified_shell.fxml"));
        root = loader.load();
        stage.setScene(new Scene(root, 1600, 900));
        stage.setX(0);
        stage.setY(0);
        stage.show();
    }

    @Test
    void generateSplitScreenshots() throws Exception {
        IMG_DIR.mkdirs();
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS, () -> root.lookup(".fxt-shell") != null);
        shell = (UnifiedShellView) root.lookup(".fxt-shell");
        host = shell.getEditorHost();
        onFx(() -> org.fxt.freexmltoolkit.controls.shell.ThemeManager.apply(root.getScene(), false));
        onFx(() -> shell.setInspectorVisible(false));

        Path orderXml = DocFiles.gettingStarted("order.xml");
        Path orderXsd = DocFiles.gettingStarted("order.xsd");
        Path orderXslt = DocFiles.gettingStarted("order-summary.xslt");
        File examples = DocFiles.examples();
        Path json = examples.toPath().resolve("json/products-invalid.json");
        Path sch = examples.toPath().resolve("schematron/example-rules.sch");
        Path schXml = examples.toPath().resolve("schematron/example_rules.xml");
        Path html = examples.toPath().resolve("html_prototypes/fund_factsheet_portfolio.html");
        Path csv = DocFiles.work("split-csv").resolve("positions.csv");
        Files.writeString(csv, """
                ISIN;Name;Currency;Quantity;Market value
                AT0000A0U3T4;Austria 2026 bond;EUR;150000;151230.50
                DE0001102580;Bund 2032;EUR;80000;76412.00
                US912828ZQ64;US Treasury 2030;USD;120000;109875.25
                FR0013508470;OAT 2030;EUR;60000;55120.80
                CH0224397213;Swiss Confed. 2029;CHF;50000;51840.10
                GB00BMGR2809;UK Gilt 2031;GBP;45000;39874.60
                """);

        // 1. XML text beside the schema diagram
        scene(() -> {
            open(orderXml);
            open(orderXsd);
            mode(ViewMode.GRAPHIC);
            fx(() -> host.splitActiveTab(Orientation.HORIZONTAL));
        }, Activity.EXPLORER, "split-xml-text-xsd-graphic");

        // 2. XML grid beside the schema overview
        scene(() -> {
            open(orderXml);
            mode(ViewMode.GRAPHIC);
            open(orderXsd);
            mode(ViewMode.OVERVIEW);
            fx(() -> host.splitActiveTab(Orientation.HORIZONTAL));
        }, Activity.EXPLORER, "split-xml-grid-xsd-overview");

        // 3. XML tree beside the XSD tree
        scene(() -> {
            open(orderXml);
            mode(ViewMode.TREE);
            open(orderXsd);
            mode(ViewMode.TREE);
            fx(() -> host.splitActiveTab(Orientation.HORIZONTAL));
        }, Activity.SCHEMA, "split-xml-tree-xsd-tree");

        // 4. three columns: input, stylesheet, schema
        scene(() -> {
            open(orderXml);
            open(orderXslt);
            fx(() -> host.splitActiveTab(Orientation.HORIZONTAL));
            open(orderXsd);
            mode(ViewMode.GRAPHIC);
            fx(() -> host.moveActiveTabToGroup(1));
        }, Activity.EXPLORER, "split-three-columns");

        // 5. two rows: CSV grid above, JSON below
        scene(() -> {
            open(json);
            open(csv);
            mode(ViewMode.GRAPHIC);
            fx(() -> host.splitActiveTab(Orientation.VERTICAL));
        }, Activity.EXPLORER, "split-two-rows-csv-json");

        // 6. JSON grid beside JSON text of another file
        scene(() -> {
            open(examples.toPath().resolve("json/product-schema.json"));
            open(json);
            mode(ViewMode.GRAPHIC);
            fx(() -> host.splitActiveTab(Orientation.HORIZONTAL));
        }, Activity.EXPLORER, "split-json-schema-json-grid");

        // 7. HTML preview beside the XSLT that writes HTML
        scene(() -> {
            open(examples.toPath().resolve("html_prototypes/FundsXML_Modern_Factsheet.xsl"));
            open(html);
            mode(ViewMode.PREVIEW);
            fx(() -> host.splitActiveTab(Orientation.HORIZONTAL));
        }, Activity.EXPLORER, "split-xslt-html-preview");

        // 8. Schematron rules beside the instance they check
        scene(() -> {
            open(schXml);
            open(sch);
            fx(() -> host.splitActiveTab(Orientation.HORIZONTAL));
        }, Activity.VALIDATION, "split-schematron-xml");

        // 9. a main-area page (Settings) beside a document
        scene(() -> {
            open(orderXml);
            fx(() -> shell.openSettings());
        }, null, null);
        onFx(() -> host.splitActiveTab(Orientation.HORIZONTAL));
        settle(1500);
        shot("split-settings-page");

        // 10. Schema Library page beside the schema
        scene(() -> {
            open(orderXsd);
            mode(ViewMode.GRAPHIC);
            fx(() -> shell.getSelectionModel().select(Activity.SCHEMA_LIBRARY));
        }, null, null);
        onFx(() -> host.splitActiveTab(Orientation.HORIZONTAL));
        settle(1500);
        shot("split-schema-library-page");

        // 11. the OUTPUT panel beside the editor (without the workbench)
        scene(() -> {
            open(orderXml);
            open(orderXslt);
            fx(() -> shell.getSelectionModel().select(Activity.TRANSFORM));
        }, null, null);
        TransformPanel panel = find(root, TransformPanel.class);
        OpenDocument xmlDoc = documentNamed("order.xml");
        OpenDocument xsltDoc = documentNamed("order-summary.xslt");
        onFx(() -> {
            host.setOutputInEditorArea(true);
            panel.useStylesheetDocument(xsltDoc);
            panel.useInputDocument(xmlDoc);
            panel.transform();
        });
        WaitForAsyncUtils.waitFor(20, TimeUnit.SECONDS, () -> !host.transformOutputPanel().getOutputText().isBlank());
        settle(2000);
        shot("split-output-beside-editor");
        onFx(() -> host.setOutputInEditorArea(false));
        onFx(() -> shell.setInspectorVisible(true));
    }

    /** One step of a scene, run on the test thread (each helper switches to the FX thread itself). */
    @FunctionalInterface
    private interface Step {
        void run() throws Exception;
    }

    /** Clears the editor area, runs {@code build}, shows {@code activity} and takes {@code name} (if given). */
    private void scene(Step build, Activity activity, String name) throws Exception {
        onFx(() -> {
            host.setEditorLayout(EditorLayout.SINGLE);
            for (int i = 0; i < 40 && host.closeActiveTab(); i++) {
                // close every tab
            }
        });
        settle(300);
        build.run();
        if (activity != null) {
            onFx(() -> shell.getSelectionModel().select(activity));
        }
        settle(2500);
        if (name != null) {
            shot(name);
        }
    }

    private void open(Path file) throws Exception {
        String name = file.getFileName().toString();
        onFx(() -> host.openFile(file));
        WaitForAsyncUtils.waitFor(15, TimeUnit.SECONDS,
                () -> host.getActiveDocument().map(d -> name.equals(d.getDisplayName())).orElse(false));
        settle(400);
    }

    private void mode(ViewMode mode) {
        onFx(() -> host.setActiveViewMode(mode));
        settle(600);
    }

    private void fx(Runnable action) {
        onFx(action);
        settle(300);
    }

    private OpenDocument documentNamed(String name) {
        return host.getOpenDocuments().stream().filter(d -> name.equals(d.getDisplayName())).findFirst().orElseThrow();
    }

    @SuppressWarnings("unchecked")
    private static <T> T find(Node node, Class<T> type) {
        if (type.isInstance(node)) {
            return (T) node;
        }
        if (node instanceof Parent p) {
            for (Node child : p.getChildrenUnmodifiable()) {
                T found = find(child, type);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private void onFx(Runnable action) {
        ScreenshotFx.run("split-screenshot", action);
        WaitForAsyncUtils.waitForFxEvents();
    }

    private static void settle(long millis) {
        WaitForAsyncUtils.sleep(millis, TimeUnit.MILLISECONDS);
        WaitForAsyncUtils.waitForFxEvents();
    }

    private void shot(String name) throws Exception {
        var img = ScreenshotFx.call("split-screenshot", () -> shell.snapshot(new SnapshotParameters(), null));
        File out = new File(IMG_DIR, name + ".png");
        ImageIO.write(SwingFXUtils.fromFXImage(img, null), "png", out);
        System.out.println("[split-screenshot] wrote " + out.getAbsolutePath());
    }
}
