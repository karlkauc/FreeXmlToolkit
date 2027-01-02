package org.fxt.freexmltoolkit.controls.shell.editor;

import java.io.File;
import java.util.concurrent.Callable;
import java.util.concurrent.TimeUnit;

import javax.imageio.ImageIO;

import javafx.embed.swing.SwingFXUtils;
import javafx.fxml.FXMLLoader;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.stage.Stage;

import org.fxt.freexmltoolkit.controls.shell.ThemeManager;
import org.fxt.freexmltoolkit.controls.shell.UnifiedShellView;
import org.fxt.freexmltoolkit.di.ServiceRegistry;
import org.fxt.freexmltoolkit.i18n.I18n;
import org.fxt.freexmltoolkit.service.PropertiesService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.testfx.framework.junit5.ApplicationExtension;
import org.testfx.framework.junit5.Start;
import org.testfx.util.WaitForAsyncUtils;

/**
 * Writes {@code docs/img/xslt-expression-*.png}: the expression builder with a value and with a condition. Lies in
 * the package of the dialog to open it. Run with the {@code docScreenshots} task; {@code -Dfxt.docs.img} writes elsewhere.
 */
@ExtendWith(ApplicationExtension.class)
class ExpressionBuilderDocScreenshotGenerator {

    private static final File IMG_DIR = new File(System.getProperty("fxt.docs.img", "docs/img"));
    private static final String XML = """
            <Report>
              <Position><Name>Government Bond 2031</Name><Type>Bond</Type><Value>1284500.5</Value><Share>41.28</Share></Position>
              <Position><Name>Global Equity</Name><Type>Equity</Type><Value>962310</Value><Share>30.93</Share></Position>
              <Position><Name>Green Bond 2029</Name><Type>Bond</Type><Value>745020.75</Value><Share>23.94</Share></Position>
              <Position><Name>Cash</Name><Type>Cash</Type><Value>119800</Value><Share>3.85</Share></Position>
            </Report>
            """;
    private static final String XSLT = """
            <xsl:stylesheet xmlns:xsl="http://www.w3.org/1999/XSL/Transform" version="3.0">
              <xsl:output method="html"/>
              <xsl:template match="/">
                <table>
                  <xsl:for-each select="Report/Position[Type = 'Bond']">
                    <tr>
                      <td><xsl:value-of select="Name"/></td>
                      <td><xsl:value-of select="Share"/></td>
                    </tr>
                  </xsl:for-each>
                  <xsl:for-each select="Report/Position">
                    <xsl:if test="Share &gt; 25 and (Type = 'Bond' or Type = 'Equity')"><b>Large</b></xsl:if>
                  </xsl:for-each>
                </table>
              </xsl:template>
            </xsl:stylesheet>
            """;

    private Parent root;
    private EditorTab tab;

    @Start
    void start(Stage stage) throws Exception {
        I18n.initialize(null); // -Dfxt.locale
        ServiceRegistry.initialize();
        for (String font : new String[]{"Inter-Regular", "Inter-Medium", "Inter-SemiBold", "Inter-Bold",
                "JetBrainsMono-Regular", "JetBrainsMono-Medium", "JetBrainsMono-Bold"}) {
            javafx.scene.text.Font.loadFont(getClass().getResourceAsStream("/css/fonts/" + font + ".ttf"), 10);
        }
        root = new FXMLLoader(getClass().getResource("/pages/tab_unified_shell.fxml")).load();
        stage.setScene(new Scene(root, 1600, 960));
        stage.show();
    }

    @Test
    void generatePictures() throws Exception {
        IMG_DIR.mkdirs();
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS, () -> root.lookup(".fxt-shell") != null);
        EditorHost host = ((UnifiedShellView) root.lookup(".fxt-shell")).getEditorHost();
        ServiceRegistry.get(PropertiesService.class).set(XsltGraphicPreferences.SUBVIEW, "blocks");
        fx(() -> {
            ThemeManager.apply(root.getScene(), false);
            host.openGeneratedDocument(XML, EditorFileType.XML, "report.xml");
            host.openGeneratedDocument(XSLT, EditorFileType.XSLT, "report.xslt");
            tab = (EditorTab) host.selectedTab();
            host.setActiveViewMode(ViewMode.GRAPHIC);
            return null;
        });
        WaitForAsyncUtils.waitFor(15, TimeUnit.SECONDS, () -> fx(() -> tab.showsXsltBlocks() && tab.xsltBlockView.tree() != null));

        open("Share");
        fx(() -> {
            this.<Button>find("#xslt-expr-add-format-number").fire();
            this.<ComboBox<?>>find("#xslt-expr-number-style").getSelectionModel().select(0);
            this.<Button>find("#xslt-expr-add-join").fire();
            this.<TextField>find("#xslt-expr-after").setText(" %");
            return null;
        });
        shoot("xslt-expression-value");
        open("Share > 25 and (Type = 'Bond' or Type = 'Equity')");
        shoot("xslt-expression-condition");
    }

    private void open(String expression) throws Exception {
        fx(() -> {
            XsltBlockView view = tab.xsltBlockView;
            view.reveal(find(view.tree().root(), expression));
            view.editing().build();
            return null;
        });
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS, () -> fx(() -> tab.xsltBlockView.editing().builder() != null));
    }

    private static org.fxt.freexmltoolkit.service.xslt.blocks.XsltBlock find(
            org.fxt.freexmltoolkit.service.xslt.blocks.XsltBlock block, String expression) {
        if (block.attribute("select").or(() -> block.attribute("test")).filter(a -> a.value().equals(expression)).isPresent()) {
            return block;
        }
        return block.children().stream().map(c -> find(c, expression)).filter(java.util.Objects::nonNull).findFirst().orElse(null);
    }

    /** Light and dark, each once the values are there. */
    private void shoot(String name) throws Exception {
        for (boolean dark : new boolean[]{false, true}) {
            fx(() -> {
                ThemeManager.apply(root.getScene(), dark);
                ThemeManager.apply(dialog().getScene(), dark);
                return null;
            });
            WaitForAsyncUtils.sleep(1500, TimeUnit.MILLISECONDS);
            WaitForAsyncUtils.waitFor(15, TimeUnit.SECONDS, () -> fx(() -> !find("#xslt-expr-progress").isVisible()));
            File out = new File(IMG_DIR, name + (dark ? "-dark" : "") + ".png");
            ImageIO.write(SwingFXUtils.fromFXImage(fx(() -> dialog().snapshot(null, null)), null), "png", out);
            System.out.println("wrote " + out + ": " + fx(() -> this.<Label>find("#xslt-expr-status").getText()));
        }
        fx(() -> {
            ThemeManager.apply(root.getScene(), false);
            tab.xsltBlockView.editing().builder().close();
            return null;
        });
    }

    private Parent dialog() {
        return tab.xsltBlockView.editing().builder().getDialogPane();
    }

    @SuppressWarnings("unchecked")
    private <T extends Node> T find(String selector) {
        return (T) dialog().lookup(selector);
    }

    private static <T> T fx(Callable<T> call) {
        T result = WaitForAsyncUtils.waitForAsyncFx(20_000, call);
        WaitForAsyncUtils.waitForFxEvents();
        return result;
    }
}
