package org.fxt.freexmltoolkit.screenshots;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

import javax.imageio.ImageIO;

import javafx.embed.swing.SwingFXUtils;
import javafx.geometry.Rectangle2D;
import javafx.scene.Scene;
import javafx.scene.SnapshotParameters;
import javafx.scene.layout.StackPane;
import javafx.stage.Stage;

import org.fxt.freexmltoolkit.controls.shell.ThemeManager;
import org.fxt.freexmltoolkit.controls.shell.editor.EditorHost;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.testfx.framework.junit5.ApplicationExtension;
import org.testfx.framework.junit5.Start;
import org.testfx.util.WaitForAsyncUtils;

/**
 * Captures the bar above a document whose schema was not found, for {@code docs/guides/validate/xsd.md}
 * ({@code missing-schema-bar.png}, {@code missing-schema-bar-dark.png}).
 *
 * <pre>{@code
 * xvfb-run -a -s "-screen 0 1680x1050x24" ./gradlew docScreenshots --tests "*MissingSchemaDocScreenshotGenerator*"
 * }</pre>
 */
@ExtendWith(ApplicationExtension.class)
class MissingSchemaDocScreenshotGenerator {

    private static final File IMG_DIR = new File("docs/img");
    private Stage stage;

    @Start
    void start(Stage stage) {
        this.stage = stage;
        org.fxt.freexmltoolkit.di.ServiceRegistry.initialize();
        for (String font : new String[] {"Inter-Regular", "Inter-Medium", "Inter-SemiBold", "Inter-Bold"}) {
            javafx.scene.text.Font.loadFont(getClass().getResourceAsStream("/css/fonts/" + font + ".ttf"), 10);
        }
        stage.setScene(new Scene(new StackPane(), 400, 300));
        stage.show();
    }

    @Test
    void generateMissingSchemaScreenshots(@TempDir Path tmp) throws Exception {
        IMG_DIR.mkdirs();
        Path xml = Files.writeString(tmp.resolve("order.xml"), """
                <?xml version="1.0" encoding="UTF-8"?>
                <order xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
                       xsi:noNamespaceSchemaLocation="schemas/order.xsd">
                  <customer>Ann</customer>
                  <item sku="A-100" quantity="2"/>
                </order>
                """);
        EditorHost host = ScreenshotFx.call("missing-schema-screenshot", () -> {
            EditorHost h = new EditorHost();
            Scene scene = new Scene(h, 1100, 330);
            // on the node like the shell's root: node sheets win over the scene's theme sheet
            for (String sheet : new String[] {"/css/design-tokens.css", "/css/unified-shell.css"}) {
                h.getStylesheets().add(getClass().getResource(sheet).toExternalForm());
            }
            ThemeManager.apply(scene, false);
            stage.setScene(scene);
            stage.sizeToScene();
            h.openFile(xml);
            return h;
        });
        WaitForAsyncUtils.waitFor(15, TimeUnit.SECONDS, () -> ScreenshotFx.call("missing-schema-screenshot",
                () -> host.lookup("#missing-schema-bar") != null));
        settle(800);
        write(host, "missing-schema-bar");
        ScreenshotFx.run("missing-schema-screenshot", () -> ThemeManager.apply(host.getScene(), true));
        settle(800);
        write(host, "missing-schema-bar-dark");
    }

    private void settle(long millis) {
        WaitForAsyncUtils.sleep(millis, TimeUnit.MILLISECONDS);
        WaitForAsyncUtils.waitForFxEvents();
    }

    private void write(EditorHost host, String name) throws Exception {
        var image = ScreenshotFx.call("missing-schema-screenshot", () -> {
            SnapshotParameters params = new SnapshotParameters();
            params.setViewport(new Rectangle2D(0, 0, host.getWidth(), Math.min(host.getHeight(), 220)));
            return host.snapshot(params, null);
        });
        File out = new File(IMG_DIR, name + ".png");
        ImageIO.write(SwingFXUtils.fromFXImage(image, null), "png", out);
        System.out.println("[missing-schema-screenshot] wrote " + out.getAbsolutePath());
    }
}
