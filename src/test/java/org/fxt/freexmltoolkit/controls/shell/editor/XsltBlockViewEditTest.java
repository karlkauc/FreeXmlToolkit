package org.fxt.freexmltoolkit.controls.shell.editor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.TimeUnit;

import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TabPane;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.stage.Stage;

import org.fxt.freexmltoolkit.di.ServiceRegistry;
import org.fxt.freexmltoolkit.service.PropertiesService;
import org.fxt.freexmltoolkit.service.xslt.blocks.BlockRow;
import org.fxt.freexmltoolkit.service.xslt.blocks.XsltBlock;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.testfx.framework.junit5.ApplicationExtension;
import org.testfx.framework.junit5.Start;
import org.testfx.util.WaitForAsyncUtils;

/** Editing a stylesheet in its blocks: every action is one undo step, and the selection follows the block. */
@ExtendWith(ApplicationExtension.class)
class XsltBlockViewEditTest {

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
                <hr/>
              </xsl:template>
            </xsl:stylesheet>
            """;
    /** The rows of {@link #XSLT}. */
    private static final int H1 = 0;
    private static final int TABLE = 1;
    private static final int LOOP = 2;
    private static final int NAME = 4;
    private static final int HR = 6;

    private EditorHost host;
    private EditorTab tab;

    @Start
    void start(Stage stage) {
        host = new EditorHost();
        stage.setScene(new Scene(host, 1000, 600));
        stage.show();
    }

    @AfterEach
    void reset() {
        ServiceRegistry.get(PropertiesService.class).set(XsltGraphicPreferences.SUBVIEW, "grid");
    }

    // ----- the actions ----------------------------------------------------------

    @Test
    void theRowsAreAsTheTestsExpect() {
        open(XSLT);
        assertEquals(List.of("h1", "table", "For each", "tr", "td", "td", "hr"), labels());
    }

    @Test
    void deleteDuplicateAndMoveAreOneUndoStepEach() {
        open(XSLT);
        changes(HR, () -> key(KeyCode.DELETE), XSLT.replace("    <hr/>\n", ""));
        changes(HR, () -> shortcut(KeyCode.D), XSLT.replace("    <hr/>\n", "    <hr/>\n    <hr/>\n"));
        assertEquals("hr", selected());
        changes(HR, () -> alt(KeyCode.UP), XSLT.replace("    <hr/>\n", "")
                .replace("    <!-- Positions -->\n", "    <hr/>\n    <!-- Positions -->\n"));
        assertEquals("hr", selected());
        changes(TABLE, () -> alt(KeyCode.UP), moved());
        assertEquals("table", selected(), "the heading moved along, the block stays selected");
        changes(H1, () -> alt(KeyCode.DOWN), moved());
    }

    /** The table with its heading before the h1. */
    private static String moved() {
        String h1 = "    <h1>Report</h1>\n";
        return XSLT.replace(h1, "").replace("    <hr/>\n", h1 + "    <hr/>\n");
    }

    @Test
    void theFirstBlockCannotMoveUp() {
        open(XSLT);
        select(H1);
        run(() -> alt(KeyCode.UP));
        assertEquals(XSLT, text());
        assertFalse(fx(() -> editing().canMove(false)));
        assertTrue(fx(() -> editing().canMove(true)));
    }

    @Test
    void wrapAndUnwrapKeepTheContent() {
        open(XSLT);
        changes(HR, () -> editing().wrap(XsltNewBlock.CONDITION),
                XSLT.replace("    <hr/>\n", "    <xsl:if test=\"true()\">\n      <hr/>\n    </xsl:if>\n"));
        select(LOOP);
        run(() -> editing().unwrap());
        assertFalse(text().contains("for-each"));
        assertTrue(text().contains("      <tr><td>"), text());
        undo();
        assertEquals(XSLT, text());
    }

    @Test
    void copyCutAndPasteUseSourceAsText() {
        open(XSLT);
        select(TABLE);
        run(() -> shortcut(KeyCode.C));
        String copied = fx(() -> Clipboard.getSystemClipboard().getString());
        assertTrue(copied.startsWith("<table>\n  <xsl:for-each"), copied);
        assertTrue(copied.endsWith("\n</table>"), copied);

        changes(HR, () -> shortcut(KeyCode.X), XSLT.replace("    <hr/>\n", ""));
        clipboard("<p>\n  <b/>\n</p>");
        changes(H1, () -> shortcut(KeyCode.V),
                XSLT.replace("</h1>\n", "</h1>\n    <p>\n      <b/>\n    </p>\n"));
        assertEquals("p", selected());
    }

    @Test
    void whatIsNotAllowedSaysWhyAndChangesNothing() {
        open(XSLT);
        clipboard("<p>");
        select(H1);
        run(() -> shortcut(KeyCode.V));
        assertEquals(XSLT, text());
        assertFalse(status().isBlank());
        select(HR);
        run(() -> editing().insert(XsltNewBlock.OTHERWISE, org.fxt.freexmltoolkit.service.xslt.blocks.XsltBlockEdits.Place.AFTER));
        assertEquals(XSLT, text());
        assertFalse(status().isBlank());
    }

    @Test
    void severalRowsAreDeletedAndMovedTogether() {
        open(XSLT);
        run(() -> list().getSelectionModel().clearAndSelect(H1));
        run(() -> list().getSelectionModel().select(TABLE));
        run(() -> alt(KeyCode.DOWN));
        assertTrue(text().indexOf("<hr/>") < text().indexOf("<h1>"), text());
        assertTrue(text().indexOf("<h1>") < text().indexOf("<!-- Positions"), text());
        assertEquals(2, fx(() -> list().getSelectionModel().getSelectedIndices().size()));
        run(() -> key(KeyCode.DELETE));
        assertFalse(text().contains("<h1>") || text().contains("<table>"), text());
        undo();
        undo();
        assertEquals(XSLT, text());
    }

    @Test
    void twoQuickActionsUseTheTextOfTheFirst() {
        open(XSLT);
        select(HR);
        run(() -> {
            shortcut(KeyCode.D);
            shortcut(KeyCode.D);
            editing().wrap(XsltNewBlock.CONDITION);
        });
        assertEquals(3, text().split("<hr/>", -1).length - 1);
        undo();
        undo();
        undo();
        assertEquals(XSLT, text());
    }

    @Test
    void largeStylesheetsWaitForTheirBlocks() throws Exception {
        String large = XSLT.replace("Report", "Report " + "x".repeat(300_000));
        open(large);
        until(() -> list().getItems().size() == 7);
        select(HR);
        run(() -> {
            shortcut(KeyCode.D);
            shortcut(KeyCode.D); // the blocks of the first are still being read
        });
        until(() -> tab.view.getText().split("<hr/>", -1).length == 4);
        undo();
        undo();
        assertEquals(large, text());
    }

    @Test
    void anEditInTheTextRefreshesTheBlocks() throws Exception {
        open(XSLT);
        run(() -> {
            int at = tab.view.getText().indexOf("    <hr/>");
            tab.view.getCodeArea().insertText(at, "    <footer/>\n");
        });
        until(() -> labels(list()).contains("footer"));
        select(H1);
        run(() -> key(KeyCode.DELETE));
        assertEquals(XSLT.replace("    <h1>Report</h1>\n", "").replace("    <hr/>", "    <footer/>\n    <hr/>"), text());
    }

    // ----- editing in place -----------------------------------------------------------

    @Test
    void enterEditsTheExpressionAndTabGoesOn() {
        open(XSLT);
        select(NAME);
        run(() -> key(KeyCode.ENTER));
        assertEquals("Name", fx(() -> editor().area().getText()));
        type("Title");
        editorKey(KeyCode.ENTER, false);
        assertNull(fx(this::editor));
        assertEquals(XSLT.replace("select=\"Name\"", "select=\"Title\""), text());

        run(() -> key(KeyCode.F2));
        editorKey(KeyCode.TAB, true); // back to the element
        assertEquals("td", fx(() -> editor().area().getText()));
        type("th");
        editorKey(KeyCode.TAB, false);
        assertEquals("Title", fx(() -> editor().area().getText()));
        assertTrue(text().contains("<th><xsl:value-of select=\"Title\"/></th>"), text());
        editorKey(KeyCode.ESCAPE, false);
        undo();
        undo();
        assertEquals(XSLT, text());
    }

    @Test
    void escapeLeavesTheValueAndTheSelection() {
        open(XSLT);
        select(LOOP);
        run(() -> key(KeyCode.ENTER));
        type("//Other");
        editorKey(KeyCode.ESCAPE, false);
        assertEquals(XSLT, text());
        assertEquals("xsl:for-each", selected());
        assertTrue(fx(() -> list().isFocused()));
    }

    @Test
    void aMistakeInAnExpressionIsShownButCanBeWritten() throws Exception {
        open(XSLT);
        select(LOOP);
        run(() -> key(KeyCode.ENTER));
        assertNull(fx(() -> editor().problem()));
        type("//Position)");
        until(() -> editor().problem() != null);
        editorKey(KeyCode.ENTER, false);
        assertTrue(text().contains("select=\"//Position)\""), text());
    }

    @Test
    void aNameThatIsNoneStaysOpenWithTheReason() {
        open(XSLT);
        select(HR);
        run(() -> key(KeyCode.F2));
        type("not a name");
        editorKey(KeyCode.ENTER, false);
        assertNotNull(fx(() -> editor().problem()));
        assertEquals(XSLT, text());
        type("br");
        editorKey(KeyCode.ENTER, false);
        assertEquals(XSLT.replace("<hr/>", "<br/>"), text());
    }

    @Test
    void goingElsewhereWritesTheValue() {
        open(XSLT);
        select(LOOP);
        run(() -> key(KeyCode.ENTER));
        type("//Item");
        run(() -> list().requestFocus());
        assertNull(fx(this::editor));
        assertEquals(XSLT.replace("//Position", "//Item"), text());
    }

    @Test
    void aChangeOfTheTextClosesTheField() {
        open(XSLT);
        select(LOOP);
        run(() -> key(KeyCode.ENTER));
        run(() -> tab.view.getCodeArea().insertText(0, "<!-- x -->"));
        assertNull(fx(this::editor));
        assertEquals("<!-- x -->" + XSLT, text());
    }

    @Test
    void anActionOnBlocksOfTheTextBeforeIsDropped() {
        open(XSLT);
        run(() -> {
            XsltBlock hr = list().getItems().get(HR).block();
            XsltBlock h1 = list().getItems().get(H1).block();
            list().getSelectionModel().clearAndSelect(H1);
            key(KeyCode.F2);
            editor().area().replaceText("a-much-longer-name"); // written by the next action, which moves all places
            editing().moveTo(List.of(hr), h1, org.fxt.freexmltoolkit.service.xslt.blocks.XsltBlockEdits.Place.BEFORE);
        });
        String renamed = fx(() -> tab.view.getText());
        assertTrue(renamed.contains("a-much-longer-name"), renamed);
        assertTrue(renamed.indexOf("<hr/>") > renamed.indexOf("</table>"), renamed);
        assertNull(fx(this::editor));
    }

    // ----- palette, placeholder ---------------------------------------------------------

    @Test
    void thePaletteInsertsBehindTheSelectionAndOpensTheField() {
        open(XSLT);
        select(H1);
        palette("element");
        assertEquals("div", fx(() -> editor().area().getText()));
        type("section");
        editorKey(KeyCode.ENTER, false);
        assertTrue(text().contains("</h1>\n    <section/>\n"), text());
        assertEquals("section", selected());
        undo();
        undo();
        assertEquals(XSLT, text());
    }

    @Test
    void everyBlockOfThePaletteFitsBehindAnElement() {
        for (XsltNewBlock kind : XsltNewBlock.PALETTE) {
            open(XSLT);
            select(HR);
            palette(kind.key());
            assertNotNull(fx(this::editor), kind.name());
            if (kind == XsltNewBlock.CODE) {
                assertEquals(XSLT, text());
                type("<xsl:copy-of select=\"x\"/>");
            }
            editorKey(KeyCode.ENTER, false);
            assertTrue(text().length() > XSLT.length(), kind.name());
            undo();
            assertEquals(XSLT, text(), kind.name());
        }
    }

    @Test
    void codeIsInsertedOnlyWhenItIsWellFormed() {
        open(XSLT);
        select(HR);
        palette("code");
        type("<p>");
        editorKey(KeyCode.ENTER, false);
        assertNotNull(fx(() -> editor().problem()));
        editorKey(KeyCode.ESCAPE, false);
        assertEquals(XSLT, text());
    }

    @Test
    void anEmptyStylesheetOffersItsFirstTemplate() {
        open("<xsl:stylesheet xmlns:xsl=\"http://www.w3.org/1999/XSL/Transform\" version=\"3.0\">\n</xsl:stylesheet>\n");
        Button add = fx(() -> (Button) host.lookup("#xslt-blocks-add-template"));
        assertTrue(fx(add::isVisible));
        run(add::fire);
        assertTrue(text().contains("<xsl:template match=\"/\""), text());
        assertEquals("/", fx(() -> tab.xsltBlockView.state().scope().attribute("match").orElseThrow().value()));
        palette("element");
        type("html");
        editorKey(KeyCode.ENTER, false);
        assertEquals(List.of("html"), labels());
    }

    @Test
    void aNewTemplateStaysInTheListOfTheStylesheet() {
        open(XSLT);
        run(() -> {
            var scopes = (javafx.scene.control.ComboBox<?>) host.lookup("#xslt-blocks-scope");
            scopes.getSelectionModel().selectFirst();
        });
        assertEquals(1, labels().size());
        select(0);
        run(() -> editing().insert(XsltNewBlock.TEMPLATE,
                org.fxt.freexmltoolkit.service.xslt.blocks.XsltBlockEdits.Place.AFTER));
        assertEquals("*", fx(() -> editor().area().getText()));
        type("Fund");
        editorKey(KeyCode.ENTER, false);
        assertTrue(text().contains("<xsl:template match=\"Fund\""), text());
        assertEquals(2, labels().size());
    }

    // ----- menu ------------------------------------------------------------------------------

    @Test
    void theMenuHasAnIconForEveryActionAndGreysWhatIsBlocked() {
        open(XSLT);
        select(H1);
        ContextMenu menu = fx(() -> list().getContextMenu());
        run(() -> menu.show(list(), 200, 200));
        for (MenuItem item : menu.getItems()) {
            assertTrue(item instanceof javafx.scene.control.SeparatorMenuItem
                    || item.getGraphic() != null && !item.getText().isBlank(), item.getId());
        }
        assertTrue(item(menu, "xslt-blocks-ctx-move-up").isDisable());
        assertFalse(item(menu, "xslt-blocks-ctx-move-down").isDisable());
        assertFalse(item(menu, "xslt-blocks-ctx-delete").isDisable());
        Menu after = (Menu) item(menu, "xslt-blocks-ctx-insert-after");
        run(() -> after.getOnShowing().handle(new javafx.event.Event(after, after, Menu.ON_SHOWING)));
        assertFalse(item(after.getItems(), "xslt-blocks-ctx-insert-after-loop").isDisable());
        assertFalse(item(after.getItems(), "xslt-blocks-ctx-insert-after-otherwise").isVisible());
        run(menu::hide);
        run(() -> item(menu, "xslt-blocks-ctx-delete").fire());
        assertFalse(text().contains("<h1>"));
    }

    // ----- dragging ----------------------------------------------------------------------------

    @Test
    void aRowIsDroppedWhereTheLineIs() {
        open(XSLT);
        select(HR);
        run(() -> {
            XsltBlockDragging dragging = tab.xsltBlockView.dragging();
            dragging.start(null, tab.xsltBlockView.selectedBlocks());
            assertTrue(dragging.over(H1, 0.1));
            assertTrue(host.lookup(".fxt-block-drop-line").isVisible());
            assertTrue(dragging.drop());
        });
        assertEquals(XSLT.replace("    <hr/>\n", "").replace("    <h1>", "    <hr/>\n    <h1>"), text());
        assertEquals("hr", selected());
        undo();
        assertEquals(XSLT, text());
    }

    @Test
    void aBlockedPlaceHasNoLineButAReason() {
        open(XSLT);
        select(TABLE);
        run(() -> {
            XsltBlockDragging dragging = tab.xsltBlockView.dragging();
            dragging.start(null, tab.xsltBlockView.selectedBlocks());
            assertFalse(dragging.over(LOOP, 0.5), "into itself");
            Node line = host.lookup(".fxt-block-drop-line");
            assertTrue(line == null || !line.isVisible());
            assertFalse(dragging.drop());
        });
        assertFalse(status().isBlank());
        assertEquals(XSLT, text());
    }

    @Test
    void aNewBlockIsDroppedIntoARow() {
        open(XSLT);
        run(() -> {
            XsltBlockDragging dragging = tab.xsltBlockView.dragging();
            dragging.start(XsltNewBlock.TEXT, List.of());
            assertTrue(dragging.over(HR, 0.5));
            assertTrue(dragging.drop());
        });
        type("end");
        editorKey(KeyCode.ENTER, false);
        assertEquals(XSLT.replace("<hr/>", "<hr>\n      <xsl:text>end</xsl:text>\n    </hr>"), text());
    }

    // ----- helpers -------------------------------------------------------------------------------

    /** Runs an action on a row, compares the text and takes it back with one undo step. */
    private void changes(int row, Runnable action, String expected) {
        select(row);
        run(action);
        assertEquals(expected, text());
        selectedAfter = null;
        String after = selected();
        run(() -> editing().closeEditor(false));
        undo();
        assertEquals(XSLT, text());
        run(host::redoActive);
        assertEquals(expected, text());
        undo();
        selectedAfter = after;
    }

    private String selectedAfter;

    private String selected() {
        if (selectedAfter != null) {
            String after = selectedAfter;
            selectedAfter = null;
            return after;
        }
        return fx(() -> {
            XsltBlock block = tab.xsltBlockView.selectedBlock();
            return block == null ? null : block.name();
        });
    }

    private void open(String text) {
        ServiceRegistry.get(PropertiesService.class).set(XsltGraphicPreferences.SUBVIEW, "blocks");
        fx(() -> host.openGeneratedDocument(text, EditorFileType.XSLT, "report.xslt"));
        tab = fx(() -> (EditorTab) host.lookupAll(".tab-pane").stream()
                .map(n -> ((TabPane) n).getSelectionModel().getSelectedItem())
                .filter(EditorTab.class::isInstance).findFirst().orElseThrow());
        run(() -> host.setActiveViewMode(ViewMode.GRAPHIC));
    }

    private <T> T fx(Callable<T> action) {
        T result = WaitForAsyncUtils.waitForAsyncFx(TIMEOUT, action);
        WaitForAsyncUtils.waitForFxEvents();
        return result;
    }

    private void run(Runnable action) {
        fx(() -> {
            action.run();
            return null;
        });
    }

    private void until(Callable<Boolean> condition) throws Exception {
        WaitForAsyncUtils.waitFor(TIMEOUT, TimeUnit.MILLISECONDS,
                () -> WaitForAsyncUtils.waitForAsyncFx(TIMEOUT, condition));
    }

    private ListView<BlockRow> list() {
        return tab.xsltBlockView.list();
    }

    private XsltBlockEditing editing() {
        return tab.xsltBlockView.editing();
    }

    private XsltBlockFieldEditor editor() {
        return editing().editor();
    }

    private List<String> labels() {
        return fx(() -> labels(list()));
    }

    private static List<String> labels(ListView<BlockRow> list) {
        return list.getItems().stream().map(BlockRow::label).toList();
    }

    private void select(int row) {
        run(() -> list().getSelectionModel().clearAndSelect(row));
    }

    private String text() {
        return fx(() -> tab.view.getText());
    }

    private String status() {
        return fx(() -> {
            Label status = (Label) host.lookup("#xslt-blocks-status");
            return status.isVisible() ? status.getText() : "";
        });
    }

    private void undo() {
        run(host::undoActive);
    }

    private static void clipboard(String text) {
        WaitForAsyncUtils.waitForAsyncFx(TIMEOUT, () -> {
            ClipboardContent content = new ClipboardContent();
            content.putString(text);
            return Clipboard.getSystemClipboard().setContent(content);
        });
    }

    private void palette(String key) {
        run(() -> ((Button) host.lookup("#xslt-blocks-add-" + key)).fire());
    }

    private void type(String value) {
        run(() -> editor().area().replaceText(value));
    }

    private void editorKey(KeyCode code, boolean shift) {
        run(() -> editor().area().fireEvent(press(code, shift, false, false)));
    }

    private void key(KeyCode code) {
        list().fireEvent(press(code, false, false, false));
    }

    private void shortcut(KeyCode code) {
        list().fireEvent(press(code, false, true, false));
    }

    private void alt(KeyCode code) {
        list().fireEvent(press(code, false, false, true));
    }

    private static KeyEvent press(KeyCode code, boolean shift, boolean control, boolean alt) {
        return new KeyEvent(KeyEvent.KEY_PRESSED, "", "", code, shift, control, alt, false);
    }

    private static MenuItem item(ContextMenu menu, String id) {
        return item(menu.getItems(), id);
    }

    private static MenuItem item(List<MenuItem> items, String id) {
        return items.stream().filter(i -> id.equals(i.getId())).findFirst().orElseThrow();
    }
}
