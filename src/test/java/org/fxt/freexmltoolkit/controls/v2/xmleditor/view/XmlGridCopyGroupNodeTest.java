package org.fxt.freexmltoolkit.controls.v2.xmleditor.view;

import static org.junit.jupiter.api.Assertions.*;

import javafx.event.Event;
import javafx.scene.Scene;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.MenuItem;
import javafx.scene.input.Clipboard;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.stage.Stage;
import javafx.stage.Window;

import org.fxt.freexmltoolkit.controls.v2.xmleditor.editor.XmlEditorContext;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.testfx.framework.junit5.ApplicationExtension;
import org.testfx.framework.junit5.Start;
import org.testfx.util.WaitForAsyncUtils;

/**
 * "Copy Node (XML)" on a repeating group shown as a table: the group's name cell (or the table
 * header) copies every member; a table row copies only its own element.
 */
@ExtendWith(ApplicationExtension.class)
class XmlGridCopyGroupNodeTest {

    private static final String USD = "<Amount ccy=\"USD\">7997968.25</Amount>";
    private static final String CHF = "<Amount ccy=\"CHF\">6749811.04</Amount>";
    private static final String EUR = "<Amount ccy=\"EUR\">7339942.41</Amount>";
    private static final String XML = "<Fund><TotalValue>" + USD + CHF + EUR + "</TotalValue>"
            + "<Name>Fund A</Name></Fund>";

    private XmlCanvasView view;

    @Start
    void start(Stage stage) {
        RepeatingElementsTable.clearAllCaches();
        XmlEditorContext context = new XmlEditorContext();
        context.loadDocumentFromString(XML);
        view = new XmlCanvasView(context);
        stage.setScene(new Scene(view, 1000, 600));
        stage.show();
        view.expandAll();
    }

    private <T> T fx(java.util.concurrent.Callable<T> action) {
        T result = WaitForAsyncUtils.waitForAsyncFx(5000, action);
        WaitForAsyncUtils.waitForFxEvents();
        return result;
    }

    private FlatRow row(String label) {
        return view.visibleRowList().stream().filter(r -> label.equals(r.getLabel())).findFirst().orElseThrow();
    }

    private void rightClickAt(double x, double y) {
        Event.fireEvent(view.canvasNode(), new MouseEvent(MouseEvent.MOUSE_CLICKED, x, y, x, y,
                MouseButton.SECONDARY, 1, false, false, false, false, false, false, true, true, false, true, null));
    }

    /** Right-clicks the name cell of the row with that label. */
    private void rightClickName(String label) {
        fx(() -> {
            FlatRow row = row(label);
            rightClickAt(view.rowIconX(row) + 4, view.rowTopAt(view.visibleRowList().indexOf(row)) + 8);
            return null;
        });
    }

    /** Right-clicks a cell of the Amount table ({@code -1} = header). */
    private void rightClickTable(int tableRow, String column) {
        fx(() -> {
            RepeatingElementsTable t = row("Amount").getRepeatingTable();
            double top = view.rowTopAt(view.visibleRowList().indexOf(t.getOwnerRow()));
            int col = t.getColumns().indexOf(t.getColumn(column));
            RepeatingElementsTable.CellRect cell = tableRow >= 0 ? t.cellRect(tableRow, col)
                    : t.cellRect(0, col);
            double x = cell.x() + cell.width() / 2;
            double y = tableRow >= 0 ? top + cell.y() + 8 : top + cell.y() - 8;
            rightClickAt(x, y);
            return null;
        });
    }

    /** Fires "Copy Node (XML)" of the shown menu and returns the clipboard text. */
    private String copyNode() {
        return fx(() -> {
            ContextMenu menu = Window.getWindows().stream()
                    .filter(w -> w instanceof ContextMenu cm && cm.isShowing())
                    .map(w -> (ContextMenu) w).findFirst().orElseThrow();
            MenuItem item = menu.getItems().stream().filter(i -> "Copy Node (XML)".equals(i.getText()))
                    .findFirst().orElseThrow();
            menu.hide();
            Clipboard.getSystemClipboard().clear();
            item.fire();
            return Clipboard.getSystemClipboard().getString();
        });
    }

    @Test
    void theGroupNameCellCopiesEveryMember() {
        rightClickName("Amount");
        assertEquals(USD + "\n" + CHF + "\n" + EUR, copyNode());
    }

    @Test
    void theTableHeaderCopiesEveryMember() {
        rightClickTable(-1, "ccy");
        assertEquals(USD + "\n" + CHF + "\n" + EUR, copyNode());
    }

    @Test
    void aTableRowCopiesOnlyItsElement() {
        rightClickTable(1, "ccy");
        assertEquals(CHF, copyNode());
    }

    @Test
    void aSingleElementCopiesItself() {
        rightClickName("Name");
        assertEquals("<Name>Fund A</Name>", copyNode());
    }
}
