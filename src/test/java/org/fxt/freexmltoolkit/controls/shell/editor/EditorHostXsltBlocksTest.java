package org.fxt.freexmltoolkit.controls.shell.editor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.TimeUnit;

import javafx.scene.Scene;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.ToggleButton;
import javafx.scene.input.KeyCode;
import javafx.stage.Stage;

import org.fxt.freexmltoolkit.di.ServiceRegistry;
import org.fxt.freexmltoolkit.service.PropertiesService;
import org.fxt.freexmltoolkit.service.xslt.blocks.BlockRow;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.testfx.api.FxRobot;
import org.testfx.framework.junit5.ApplicationExtension;
import org.testfx.framework.junit5.Start;
import org.testfx.util.WaitForAsyncUtils;

/** The blocks of a stylesheet in the Graphic view: sub-switch, selection, caret, folding, search, problems and states. */
@ExtendWith(ApplicationExtension.class)
class EditorHostXsltBlocksTest {

    private static final long TIMEOUT = 10_000;
    private static final String XSLT = """
            <xsl:stylesheet xmlns:xsl="http://www.w3.org/1999/XSL/Transform" version="3.0">
              <xsl:template match="/">
                <h1>Report</h1>
                <!-- Positions -->
                <table>
                  <xsl:for-each select="//Position">
                    <tr><td><xsl:value-of select="Name"/></td><td><xsl:value-of select="Amount"/></td></tr>
                  </xsl:for-each>
                </table>
              </xsl:template>
              <xsl:template match="Fund"><p>fund</p></xsl:template>
            </xsl:stylesheet>
            """;

    private EditorHost host;

    @Start
    void start(Stage stage) {
        host = new EditorHost();
        stage.setScene(new Scene(host, 1000, 600));
        stage.show();
    }

    @AfterEach
    void reset() {
        choose("grid");
        EditorTab.xsltBlocksMaxChars = 2_000_000;
    }

    private static void choose(String subview) {
        ServiceRegistry.get(PropertiesService.class).set(XsltGraphicPreferences.SUBVIEW, subview);
    }

    private <T> T fx(Callable<T> action) {
        T result = WaitForAsyncUtils.waitForAsyncFx(TIMEOUT, action);
        WaitForAsyncUtils.waitForFxEvents();
        return result;
    }

    private void until(Callable<Boolean> condition) throws Exception {
        WaitForAsyncUtils.waitFor(TIMEOUT, TimeUnit.MILLISECONDS,
                () -> WaitForAsyncUtils.waitForAsyncFx(TIMEOUT, condition));
    }

    private EditorTab open(String text) {
        fx(() -> host.openGeneratedDocument(text, EditorFileType.XSLT, "report.xslt"));
        return fx(() -> (EditorTab) host.lookupAll(".tab-pane").stream()
                .map(n -> ((javafx.scene.control.TabPane) n).getSelectionModel().getSelectedItem())
                .filter(t -> t instanceof EditorTab).findFirst().orElseThrow());
    }

    private EditorTab openBlocks(String text) {
        choose("blocks");
        EditorTab tab = open(text);
        mode(ViewMode.GRAPHIC);
        return tab;
    }

    private void mode(ViewMode mode) {
        fx(() -> {
            host.setActiveViewMode(mode);
            return null;
        });
    }

    private List<String> labels(EditorTab tab) {
        return fx(() -> tab.xsltBlockView.list().getItems().stream().map(BlockRow::label).toList());
    }

    private String selected(EditorTab tab) {
        return fx(() -> tab.xsltBlockView.selectedBlock() == null ? null : tab.xsltBlockView.selectedBlock().name());
    }

    private void select(EditorTab tab, int row) {
        fx(() -> {
            tab.xsltBlockView.list().getSelectionModel().select(row);
            return null;
        });
    }

    private void replace(EditorTab tab, String old, String now) {
        fx(() -> {
            int at = tab.view.getText().indexOf(old);
            tab.view.getCodeArea().replaceText(at, at + old.length(), now);
            return null;
        });
    }

    @Test
    void blocksAreTheDefaultAndTheSwitchIsRemembered() throws Exception {
        choose(""); // nothing chosen yet
        EditorTab tab = open(XSLT);
        mode(ViewMode.GRAPHIC);
        assertTrue(tab.showsXsltBlocks());
        assertEquals(List.of("h1", "table", "For each", "tr", "td", "td"), labels(tab));

        fx(() -> {
            ((ToggleButton) tab.xsltBlockView.lookup(".xslt-graphic-grid")).fire();
            return null;
        });
        until(() -> !tab.showsXsltBlocks() && tab.xmlGridView.isVisible());
        assertFalse(XsltGraphicPreferences.blocksChosen());

        fx(() -> {
            ((ToggleButton) tab.xmlGridView.lookup(".xslt-graphic-blocks")).fire();
            return null;
        });
        assertTrue(tab.showsXsltBlocks());
        assertTrue(fx(() -> tab.xsltBlockView.isVisible() && !tab.xmlGridView.isVisible()));
        assertTrue(XsltGraphicPreferences.blocksChosen());
    }

    @Test
    void otherXmlDocumentsHaveNoSwitch() {
        choose("blocks");
        fx(() -> host.openGeneratedDocument("<a><b/></a>", EditorFileType.XML, "a.xml"));
        mode(ViewMode.GRAPHIC);
        assertNull(fx(() -> host.lookup(".fxt-xslt-graphic-switch")));
    }

    @Test
    void selectingABlockMovesTheCaretAndShowsItInTheInspector() throws Exception {
        EditorTab tab = openBlocks(XSLT);
        select(tab, 2);
        assertEquals(XSLT.indexOf("<xsl:for-each") + 1, fx(() -> tab.view.getCodeArea().getCaretPosition()));
        until(() -> host.activeXmlNodeProperty().get()
                instanceof org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlElement e
                && e.getQualifiedName().equals("xsl:for-each"));

        assertTrue(fx(() -> host.setActiveXmlAttribute("select", "//Other")));
        until(() -> tab.xsltBlockView.list().getItems().get(2).parts().getFirst().text().equals("//Other"));
        assertEquals("xsl:for-each", selected(tab));
    }

    @Test
    void theSelectionIsHandedToAndFromTheOtherViews() throws Exception {
        choose("blocks");
        EditorTab tab = open(XSLT);
        fx(() -> {
            tab.view.getCodeArea().moveTo(XSLT.indexOf("Amount"));
            return null;
        });
        mode(ViewMode.GRAPHIC);
        assertEquals("xsl:value-of", selected(tab));
        assertEquals(5, fx(() -> tab.xsltBlockView.list().getSelectionModel().getSelectedIndex()));

        select(tab, 3);
        mode(ViewMode.TREE);
        until(() -> host.activeXmlNodeProperty().get()
                instanceof org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlElement e && e.getName().equals("tr"));

        mode(ViewMode.GRAPHIC);
        assertEquals("tr", selected(tab));
        select(tab, 1);
        mode(ViewMode.TEXT);
        assertEquals(7, fx(() -> 2 + tab.view.getCodeArea().getCurrentParagraph()) + 1);
    }

    @Test
    void aChangeOfTheTextKeepsFoldedRowsAndSelection() {
        EditorTab tab = openBlocks(XSLT);
        fx(() -> {
            tab.xsltBlockView.list().getSelectionModel().select(2);
            tab.xsltBlockView.list().requestFocus();
            return null;
        });
        new FxRobot().type(KeyCode.LEFT);
        assertEquals(List.of("h1", "table", "For each"), labels(tab));

        replace(tab, "<h1>", "<h2>new</h2><h1>");
        assertEquals(List.of("h2", "h1", "table", "For each"), labels(tab));
        assertEquals(3, fx(() -> tab.xsltBlockView.list().getSelectionModel().getSelectedIndex()));

        fx(() -> {
            host.undoActive();
            return null;
        });
        assertEquals(XSLT, fx(() -> tab.view.getText()));
        assertEquals(List.of("h1", "table", "For each"), labels(tab));
    }

    @Test
    void theArrowKeysFoldAndMoveBetweenLevels() {
        EditorTab tab = openBlocks(XSLT);
        fx(() -> {
            tab.xsltBlockView.list().getSelectionModel().select(3);
            tab.xsltBlockView.list().requestFocus();
            return null;
        });
        FxRobot robot = new FxRobot();
        robot.type(KeyCode.LEFT, 2); // folds the row, then goes to the loop
        assertEquals("xsl:for-each", selected(tab));
        robot.type(KeyCode.RIGHT, 2); // to the row, unfolds it
        assertEquals("tr", selected(tab));
        assertEquals(6, labels(tab).size());
        robot.type(KeyCode.DOWN);
        assertEquals("td", selected(tab));
    }

    @Test
    void theScopeSelectorAndTheOutlineLeadToTheBlocks() {
        EditorTab tab = openBlocks(XSLT);
        ListView<?> outline = (ListView<?>) fx(() -> tab.xsltBlockView.lookup("#xslt-blocks-outline"));
        assertEquals(1, outline.getItems().size());
        fx(() -> {
            outline.getSelectionModel().select(0);
            return null;
        });
        assertEquals("table", selected(tab));

        fx(() -> {
            ((javafx.scene.control.ComboBox<?>) tab.xsltBlockView.lookup("#xslt-blocks-scope")).getSelectionModel().select(2);
            return null;
        });
        assertEquals(List.of("p"), labels(tab));
        assertEquals("match=\"Fund\"", fx(() -> ((Label) tab.xsltBlockView.lookup("#xslt-blocks-subtitle")).getText()));
    }

    @Test
    void theLineAboveTheRowsNamesTheBlocksAroundTheFirstVisibleOne() throws Exception {
        String rows = "<li><xsl:value-of select=\"V\"/></li>\n".repeat(60); // below the size from which a template opens folded
        EditorTab tab = openBlocks(XSLT.replace("<tr>", "<ul>" + rows + "</ul><tr>"));
        assertEquals(List.of("/"), scopeLine(tab));
        fx(() -> {
            tab.xsltBlockView.list().scrollTo(40);
            return null;
        });
        assertEquals(List.of("/", "table", "For each //Position", "ul"), scopeLine(tab));

        // an edit above keeps the same rows in view
        replace(tab, "<h1>", "<h2>new</h2><h1>");
        until(() -> scopeTexts(tab).size() == 4);
        assertTrue(fx(() -> tab.xsltBlockView.list().lookupAll(".list-cell").stream()
                .anyMatch(c -> ((javafx.scene.control.ListCell<?>) c).getIndex() == 41)));

        fx(() -> {
            ((Hyperlink) tab.xsltBlockView.lookupAll("#xslt-blocks-scope-line .hyperlink").toArray()[1]).fire();
            return null;
        });
        assertEquals("table", selected(tab));
    }

    private List<String> scopeLine(EditorTab tab) {
        return fx(() -> scopeTexts(tab));
    }

    private static List<String> scopeTexts(EditorTab tab) {
        return tab.xsltBlockView.lookupAll("#xslt-blocks-scope-line .hyperlink").stream()
                .map(n -> ((Hyperlink) n).getText()).toList();
    }

    @Test
    void searchFindsNamesExpressionsAndTextInEveryTemplate() {
        EditorTab tab = openBlocks(XSLT);
        assertSame(tab.xsltBlockView, fx(() -> host.getActiveSearchTarget()));
        assertEquals(1, fx(() -> tab.xsltBlockView.findAll("amount")));
        assertEquals("xsl:value-of", selected(tab));
        assertEquals(2, fx(() -> tab.xsltBlockView.countMatches("fund")));
        assertTrue(fx(() -> tab.xsltBlockView.find("fund", true)));
        assertTrue(fx(() -> tab.xsltBlockView.find("fund", true)));
        assertEquals("#text", selected(tab));
        assertEquals(List.of("p"), labels(tab));
        assertFalse(fx(() -> tab.xsltBlockView.find("nowhere", true)));
    }

    @Test
    void problemsMarkTheirRowAndCanBeShown() {
        EditorTab tab = openBlocks(XSLT);
        fx(() -> {
            host.setActiveProblems(List.of(new ValidationProblem("XSLT", "error", 6, "bad path", null, null, List.of())));
            return null;
        });
        assertEquals(1, fx(() -> tab.xsltBlockView.lookupAll(".fxt-block-mark-error").size()));
        fx(() -> {
            host.revealProblem(6, 0, "bad path");
            return null;
        });
        assertEquals("xsl:for-each", selected(tab));
        assertEquals(ViewMode.GRAPHIC, fx(() -> host.activeViewModeProperty().get()));
    }

    @Test
    void malformedTextKeepsTheLastBlocksAndLinksToTheLine() {
        EditorTab tab = openBlocks(XSLT);
        replace(tab, "</h1>", "</h9>");
        assertEquals(6, labels(tab).size());
        assertNull(selected(tab), "nothing to act on while the offsets belong to another text");
        assertTrue(fx(() -> tab.xsltBlockView.lookup("#xslt-blocks-error").isVisible()));
        fx(() -> {
            ((Hyperlink) tab.xsltBlockView.lookup("#xslt-blocks-error-link")).fire();
            return null;
        });
        assertEquals(ViewMode.TEXT, fx(() -> host.activeViewModeProperty().get()));
        assertEquals(2, fx(() -> tab.view.getCodeArea().getCurrentParagraph()));

        replace(tab, "</h9>", "</h1>");
        mode(ViewMode.GRAPHIC);
        assertFalse(fx(() -> tab.xsltBlockView.lookup("#xslt-blocks-error").isVisible()));
    }

    @Test
    void anEmptiedDocumentForgetsTheStylesheet() {
        EditorTab tab = openBlocks(XSLT);
        replace(tab, XSLT, "");
        Label text = (Label) fx(() -> tab.xsltBlockView.lookup("#xslt-blocks-placeholder"));
        assertEquals("The document is empty.", text.getText());
        assertEquals(List.of(), scopeLine(tab));
        assertTrue(labels(tab).isEmpty());
        replace(tab, "", "<xsl:styl");
        assertEquals("The blocks appear once the stylesheet is well-formed.", text.getText());
        replace(tab, "<xsl:styl", XSLT);
        assertTrue(fx(() -> tab.xsltBlockView.list().isVisible()));
        assertEquals(6, labels(tab).size());
    }

    @Test
    void theFirstLinkAboveTheRowsSelectsTheTemplate() {
        EditorTab tab = openBlocks(XSLT);
        select(tab, 2);
        fx(() -> {
            ((Hyperlink) tab.xsltBlockView.lookup("#xslt-blocks-scope-line .hyperlink")).fire();
            return null;
        });
        assertEquals("xsl:template", selected(tab));
    }

    @Test
    void withoutBlocksAPlaceholderSaysWhy() {
        EditorTab tab = openBlocks("<xsl:stylesheet xmlns:xsl=\"http://www.w3.org/1999/XSL/Transform\" version=\"3.0\"/>");
        Label text = (Label) fx(() -> tab.xsltBlockView.lookup("#xslt-blocks-placeholder"));
        assertNotNull(text);
        assertTrue(text.getText().startsWith("The stylesheet has no templates"), text.getText());
        replace(tab, "/>", "><xsl:template match=\"/\"><p/><q/></xsl:template></xsl:stylesheet>");
        assertTrue(fx(() -> tab.xsltBlockView.list().isVisible()));
    }

    @Test
    void aLargeStylesheetIsScannedInTheBackgroundAtTheCaret() throws Exception {
        String filler = "<xsl:template match=\"X\"><p>text</p><q/></xsl:template>\n".repeat(6000);
        choose("blocks");
        EditorTab tab = open(XSLT.replace("</xsl:stylesheet>", filler + "</xsl:stylesheet>"));
        fx(() -> {
            tab.view.getCodeArea().moveTo(XSLT.indexOf("Amount"));
            return null;
        });
        mode(ViewMode.GRAPHIC);
        until(() -> tab.xsltBlockView.selectedBlock() != null);
        assertEquals("xsl:value-of", selected(tab));
    }

    @Test
    void aStylesheetAboveTheLimitOpensInTheGridAndSaysWhy() throws Exception {
        EditorTab.xsltBlocksMaxChars = 100;
        EditorTab tab = openBlocks(XSLT);
        assertFalse(tab.showsXsltBlocks());
        until(() -> tab.xmlGridView != null && tab.xmlGridView.lookup(".xslt-graphic-blocks") != null);
        assertTrue(fx(() -> tab.xmlGridView.lookup(".xslt-graphic-blocks").isDisabled()));
    }
}
