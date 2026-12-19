package org.fxt.freexmltoolkit.controls.v2.xmleditor.view;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;

import javafx.scene.Scene;
import javafx.scene.control.CheckMenuItem;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.stage.Stage;

import org.fxt.freexmltoolkit.controls.jsoneditor.editor.JsonEditorContext;
import org.fxt.freexmltoolkit.controls.jsoneditor.grid.JsonCanvasView;
import org.fxt.freexmltoolkit.controls.v2.xmleditor.editor.XmlEditorContext;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.testfx.framework.junit5.ApplicationExtension;
import org.testfx.framework.junit5.Start;
import org.testfx.util.WaitForAsyncUtils;

/**
 * The filter row of grid tables: Ctrl+Shift+L opens the filter cell of the selected column, typing
 * narrows the table, Esc puts the text back, the filters survive edits, the menu offers the row and
 * clearing; the JSON grid filters the same way.
 */
@ExtendWith(ApplicationExtension.class)
class GridColumnFilterRowTest {

    private static final String XML = """
            <orders>
              <order><name>alpha</name><amount>5</amount><date>2026-01-10</date></order>
              <order><name>beta</name><amount>12</amount><date>2026-02-20</date></order>
              <order><name>gamma</name><amount>40</amount><date>2026-03-30</date></order>
              <order><name>alphabet</name><amount>11</amount><date>2026-04-01</date></order>
            </orders>
            """;

    private XmlCanvasView view;
    private XmlEditorContext context;

    @Start
    void start(Stage stage) {
        RepeatingElementsTable.clearAllCaches();
        context = new XmlEditorContext();
        context.loadDocumentFromString(XML);
        view = new XmlCanvasView(context);
        stage.setScene(new Scene(view, 1000, 600));
        stage.show();
    }

    private <T> T fx(java.util.concurrent.Callable<T> c) {
        T result = WaitForAsyncUtils.waitForAsyncFx(5000, c);
        WaitForAsyncUtils.waitForFxEvents();
        return result;
    }

    /** Polls a condition (read on the FX thread) for up to three seconds. */
    private void await(java.util.function.BooleanSupplier condition) throws InterruptedException {
        long end = System.currentTimeMillis() + 3000;
        while (!condition.getAsBoolean() && System.currentTimeMillis() < end) {
            Thread.sleep(50);
        }
    }

    private FlatRow orderRow() {
        return view.visibleRowList().stream().filter(r -> r.getRepeatingTable() != null).findFirst().orElseThrow();
    }

    private RepeatingElementsTable table() {
        return fx(() -> orderRow().getRepeatingTable());
    }

    private List<String> names() {
        return fx(() -> orderRow().getRepeatingTable().getRows().stream().map(r -> r.getValue("name")).toList());
    }

    /** Selects a cell of the table (as a right-click does) and closes the menu again. */
    private void selectCell(int row, String column) {
        fx(() -> {
            view.expandAll();
            FlatRow owner = orderRow();
            view.showTableContextMenu(0, 0, owner, owner.getRepeatingTable(), row, column);
            view.contextMenu().hide();
            return null;
        });
    }

    private TextField filterField() {
        return fx(() -> view.canvasContainer.getChildren().stream()
                .filter(n -> n instanceof TextField t && t.getStyleClass().contains("fxt-grid-filter-field"))
                .map(TextField.class::cast).findFirst().orElse(null));
    }

    private void press(TextField field, KeyCode code) {
        fx(() -> {
            field.fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", code, false, false, false, false));
            return null;
        });
    }

    @Test
    void ctrlShiftLOpensTheFilterCellOfTheSelectedColumnAndTypingFilters() throws Exception {
        selectCell(0, "amount");
        fx(() -> {
            view.tables.setCellRange(0, 1, 0, 1); // a click on the amount cell
            view.canvasContainer.getChildren().getFirst().fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "",
                    KeyCode.L, true, true, false, false));
            return null;
        });
        assertTrue(table().isFilterRowShown(), "Ctrl+Shift+L shows the filter row");
        await(() -> filterField() != null);
        TextField field = filterField();
        RepeatingElementsTable.CellRect rect = fx(() -> table().filterCellRect(1));
        assertEquals(fx(() -> table().drawnColumnX(2)), rect.x(), 0.001, "the amount column's filter cell");

        fx(() -> {
            field.setText("> 10");
            return null;
        });
        await(() -> names().size() == 3);
        assertEquals(List.of("beta", "gamma", "alphabet"), names(), "the table narrows while typing");

        press(field, KeyCode.ENTER);
        assertNull(filterField(), "Enter closes the field");

        fx(() -> {
            view.editor.startEditingFilterCell(table(), 1, 0, view.tableOrigin(table())[1]);
            return null;
        });
        TextField again = filterField();
        fx(() -> {
            again.setText("> 30");
            return null;
        });
        await(() -> names().size() == 1);
        press(again, KeyCode.ESCAPE);
        assertNull(filterField(), "Esc closes the field");
        assertEquals(List.of("beta", "gamma", "alphabet"), names(), "and puts the text back it started with");
        assertEquals("> 10", fx(() -> view.columnFiltersOf(table()).get("amount")));
    }

    @Test
    void enterKeepsTheTextAndAnEmptyTextClearsTheFilter() throws Exception {
        fx(() -> {
            view.expandAll();
            view.setFilterRowShown(table(), true);
            view.editor.startEditingFilterCell(table(), 0, 0, view.tableOrigin(table())[1]);
            return null;
        });
        TextField field = filterField();
        assertNotNull(field);
        fx(() -> {
            field.setText("alpha*");
            return null;
        });
        press(field, KeyCode.ENTER);
        assertNull(filterField());
        assertEquals(List.of("alpha", "alphabet"), names(), "Enter applies at once");

        fx(() -> {
            view.editor.startEditingFilterCell(table(), 0, 0, view.tableOrigin(table())[1]);
            return null;
        });
        TextField again = filterField();
        assertEquals("alpha*", fx(again::getText), "the field shows the current filter");
        fx(() -> {
            again.setText("");
            return null;
        });
        press(again, KeyCode.ENTER);
        assertEquals(4, names().size());
        assertTrue(fx(() -> view.columnFiltersOf(table()).isEmpty()));
    }

    @Test
    void filtersSurviveAnEditAndCombineAcrossColumns() throws Exception {
        fx(() -> {
            view.expandAll();
            view.setColumnFilter(table(), "amount", "> 10");
            view.setColumnFilter(table(), "date", ">= 01.03.2026");
            return null;
        });
        assertEquals(List.of("gamma", "alphabet"), names());

        // a cell edit as the inline editor commits it: the table is built again, filtered again
        fx(() -> {
            assertTrue(view.adapter.commitCellEdit(table(), 0, "amount", "8"));
            view.rebuildTree();
            return null;
        });
        await(() -> names().size() == 1);
        assertEquals(List.of("alphabet"), names(), "gamma (now 8) is filtered out after the rebuild");
        assertEquals("8", context.getDocument().getRootElement().getChildElements("order").get(2)
                .getChildElements("amount").getFirst().getTextContent(), "the edit hit the shown row's element");

        fx(() -> {
            view.clearColumnFilters(table());
            return null;
        });
        assertEquals(4, names().size());
    }

    @Test
    void theMenuOffersTheFilterRowAndClearing() {
        selectCell(1, "name");
        fx(() -> {
            view.setColumnFilter(table(), "name", "a");
            return null;
        });
        selectCell(0, "name");
        List<MenuItem> items = fx(() -> {
            FlatRow owner = orderRow();
            view.showTableContextMenu(0, 0, owner, owner.getRepeatingTable(), 0, "name");
            javafx.scene.control.ContextMenu menu = javafx.stage.Window.getWindows().stream()
                    .filter(w -> w instanceof javafx.scene.control.ContextMenu cm && cm.isShowing())
                    .map(w -> (javafx.scene.control.ContextMenu) w).findFirst().orElseThrow();
            List<MenuItem> all = List.copyOf(menu.getItems());
            view.contextMenu().hide();
            return all;
        });
        CheckMenuItem filterRow = items.stream().filter(i -> "Filter Row".equals(i.getText()))
                .map(CheckMenuItem.class::cast).findFirst().orElseThrow();
        assertTrue(filterRow.isVisible());
        assertFalse(filterRow.isSelected());
        MenuItem clear = items.stream().filter(i -> "Clear Column Filters".equals(i.getText())).findFirst().orElseThrow();
        assertTrue(clear.isVisible(), "a column filter hides rows");

        fx(() -> {
            clear.fire();
            return null;
        });
        assertEquals(4, names().size());
    }

    @Test
    void theJsonGridFiltersItsTablesToo() {
        JsonEditorContext json = new JsonEditorContext();
        JsonCanvasView jsonView = fx(() -> {
            json.loadDocumentFromString("""
                    {"orders": [{"name": "alpha", "amount": 5}, {"name": "beta", "amount": 12},
                                {"name": "gamma", "amount": 40}]}
                    """);
            JsonCanvasView v = new JsonCanvasView(json);
            new Stage().setScene(new Scene(v, 800, 400));
            v.expandAll();
            return v;
        });
        RepeatingElementsTable jsonTable = fx(() -> ((GridCanvasView<?>) jsonView).visibleRowList().stream()
                .filter(r -> r.getRepeatingTable() != null).findFirst().orElseThrow().getRepeatingTable());
        fx(() -> {
            jsonView.setFilterRowShown(jsonTable, true);
            jsonView.setColumnFilter(jsonTable, "amount", "10..20");
            return null;
        });
        assertTrue(jsonTable.isFilterRowShown());
        assertEquals(List.of("beta"), fx(() -> jsonTable.getRows().stream().map(r -> r.getValue("name")).toList()));
    }
}
