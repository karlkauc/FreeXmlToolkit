package org.fxt.freexmltoolkit.screenshots;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

import javax.imageio.ImageIO;

import javafx.embed.swing.SwingFXUtils;
import javafx.fxml.FXMLLoader;
import javafx.geometry.Orientation;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.SnapshotParameters;
import javafx.stage.Stage;

import org.fxt.freexmltoolkit.controls.shell.Activity;
import org.fxt.freexmltoolkit.controls.shell.UnifiedShellView;
import org.fxt.freexmltoolkit.controls.shell.editor.EditorHost;
import org.fxt.freexmltoolkit.controls.shell.editor.EditorLayout;
import org.fxt.freexmltoolkit.controls.shell.editor.OpenDocument;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.testfx.framework.junit5.ApplicationExtension;
import org.testfx.framework.junit5.Start;
import org.testfx.util.WaitForAsyncUtils;

/**
 * Writes {@code docs/img/unified-shell-xslt-workbench.png} (+ dark): input XML, stylesheet and the
 * live HTML result side by side, and {@code unified-shell-split-editor.png}: an XML and its XSD in two
 * columns. Run with the {@code docScreenshots} task (see {@link ShellDocScreenshotGenerator}).
 */
@ExtendWith(ApplicationExtension.class)
class XsltWorkbenchDocScreenshotGenerator {

    private static final File IMG_DIR = new File("docs/img");

    private Parent root;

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
    void generateWorkbenchScreenshots() throws Exception {
        IMG_DIR.mkdirs();
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS, () -> root.lookup(".fxt-shell") != null);
        UnifiedShellView shell = (UnifiedShellView) root.lookup(".fxt-shell");
        EditorHost host = shell.getEditorHost();
        onFx(() -> org.fxt.freexmltoolkit.controls.shell.ThemeManager.apply(root.getScene(), false));

        Path dir = DocFiles.work("xslt-workbench");
        Path books = dir.resolve("books.xml");
        Files.writeString(books, """
                <?xml version="1.0" encoding="UTF-8"?>
                <library>
                  <book year="1999"><title>XSLT Programmer's Reference</title><author>Michael Kay</author></book>
                  <book year="2003"><title>Beginning XSLT</title><author>Jeni Tennison</author></book>
                  <book year="2017"><title>XSLT 3.0 in Practice</title><author>A. Developer</author></book>
                </library>
                """);
        Path xsl = dir.resolve("books-to-html.xsl");
        Files.writeString(xsl, """
                <xsl:stylesheet version="3.0" xmlns:xsl="http://www.w3.org/1999/XSL/Transform">
                  <xsl:output method="html" indent="yes"/>
                  <xsl:template match="/library">
                    <html>
                      <body style="font-family: sans-serif">
                        <h2>Library (<xsl:value-of select="count(book)"/> books)</h2>
                        <table border="1" cellpadding="4">
                          <tr><th>Year</th><th>Title</th><th>Author</th></tr>
                          <xsl:for-each select="book">
                            <xsl:sort select="@year" order="descending"/>
                            <tr>
                              <td><xsl:value-of select="@year"/></td>
                              <td><xsl:value-of select="title"/></td>
                              <td><xsl:value-of select="author"/></td>
                            </tr>
                          </xsl:for-each>
                        </table>
                      </body>
                    </html>
                  </xsl:template>
                </xsl:stylesheet>
                """);

        onFx(() -> host.openFile(books));
        WaitForAsyncUtils.waitFor(8, TimeUnit.SECONDS, () -> host.getActiveText().map(t -> t.contains("library")).orElse(false));
        OpenDocument xml = host.getActiveDocument().orElseThrow();
        onFx(() -> host.openFile(xsl));
        WaitForAsyncUtils.waitFor(8, TimeUnit.SECONDS, () -> host.getActiveText().map(t -> t.contains("xsl:sort")).orElse(false));
        OpenDocument xslt = host.getActiveDocument().orElseThrow();

        onFx(() -> shell.getSelectionModel().select(Activity.TRANSFORM));
        onFx(() -> host.xsltWorkbench().open(xml, xslt));
        WaitForAsyncUtils.waitFor(15, TimeUnit.SECONDS,
                () -> host.transformOutputPanel().getOutputText().contains("XSLT 3.0 in Practice"));
        onFx(() -> shell.setInspectorVisible(false));
        settle(2000);
        shot(shell, "unified-shell-xslt-workbench");
        onFx(() -> org.fxt.freexmltoolkit.controls.shell.ThemeManager.apply(root.getScene(), true));
        settle(1000);
        shot(shell, "unified-shell-xslt-workbench-dark");
        onFx(() -> org.fxt.freexmltoolkit.controls.shell.ThemeManager.apply(root.getScene(), false));
        onFx(() -> host.xsltWorkbench().close());

        // the plain split: two documents side by side
        onFx(() -> {
            host.setEditorLayout(EditorLayout.SINGLE);
            host.selectDocument(xslt);
            host.splitActiveTab(Orientation.HORIZONTAL);
        });
        onFx(() -> shell.getSelectionModel().select(Activity.EXPLORER));
        settle(1200);
        shot(shell, "unified-shell-split-editor");
        onFx(() -> host.setEditorLayout(EditorLayout.SINGLE));
    }

    private void onFx(Runnable action) {
        ScreenshotFx.run("workbench-screenshot", action);
        WaitForAsyncUtils.waitForFxEvents();
    }

    private static void settle(long millis) {
        WaitForAsyncUtils.sleep(millis, TimeUnit.MILLISECONDS);
        WaitForAsyncUtils.waitForFxEvents();
    }

    private static void shot(javafx.scene.Node target, String name) throws Exception {
        var img = ScreenshotFx.call("workbench-screenshot", () -> target.snapshot(new SnapshotParameters(), null));
        File out = new File(IMG_DIR, name + ".png");
        ImageIO.write(SwingFXUtils.fromFXImage(img, null), "png", out);
        System.out.println("[workbench-screenshot] wrote " + out.getAbsolutePath());
    }
}
