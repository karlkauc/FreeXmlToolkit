package org.fxt.freexmltoolkit.controls.v2.xmleditor.view;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import javafx.event.Event;
import javafx.scene.Scene;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.stage.Stage;

import org.fxt.freexmltoolkit.controls.v2.xmleditor.editor.XmlEditorContext;
import org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlElement;
import org.fxt.freexmltoolkit.controls.v2.xmleditor.view.stats.ColumnValues;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.testfx.framework.junit5.ApplicationExtension;
import org.testfx.framework.junit5.Start;
import org.testfx.util.WaitForAsyncUtils;

/**
 * Selection from several ranges, as in a spreadsheet: Ctrl+click adds and removes cells, Ctrl+click on a heading adds
 * the column, a plain click starts over; the values feed the key figures, copy as one column and Delete clears every
 * range in one undo step.
 */
@ExtendWith(ApplicationExtension.class)
class XmlCanvasViewMultiRangeTest {

    private static final String XML = """
            <products>
              <product><name>A</name><preis>10.50</preis><kaufdatum>2026-01-03</kaufdatum></product>
              <product><name>B</name><preis>20</preis><kaufdatum>2026-02-10</kaufdatum></product>
              <product><name>C</name><preis>4.25</preis><kaufdatum>2026-03-01</kaufdatum></product>
            </products>
            """;

    private XmlCanvasView view;
    private XmlEditorContext context;
    private int selectionEvents;

    @Start
    void start(Stage stage) {
        RepeatingElementsTable.clearAllCaches();
        context = new XmlEditorContext();
        context.loadDocumentFromString(XML);
        view = new XmlCanvasView(context);
        view.addCellSelectionListener(() -> selectionEvents++);
        stage.setScene(new Scene(view, 900, 600));
        stage.show();
    }

    private void fx(Runnable r) {
        WaitForAsyncUtils.waitForAsyncFx(5000, () -> {
            r.run();
            return null;
        });
        WaitForAsyncUtils.waitForFxEvents();
    }

    private void click(double x, double y, boolean shift, boolean ctrl) {
        fx(() -> Event.fireEvent(view.canvasNode(), new MouseEvent(MouseEvent.MOUSE_CLICKED, x, y, x, y,
                MouseButton.PRIMARY, 1, shift, ctrl, false, false,
                true, false, false, true, false, true, null)));
    }

    private FlatRow owner() {
        return view.visibleRowList().stream().filter(r -> "product".equals(r.getLabel())).findFirst().orElseThrow();
    }

    private RepeatingElementsTable table() {
        return owner().getRepeatingTable();
    }

    private double tableTop() {
        return view.rowTopAt(view.visibleRowList().indexOf(owner()));
    }

    private void clickCell(int row, int col, boolean shift, boolean ctrl) {
        RepeatingElementsTable.CellRect rect = table().cellRect(row, col);
        click(rect.x() + rect.width() / 2, tableTop() + rect.y() + rect.height() / 2, shift, ctrl);
    }

    private int column(String name) {
        List<RepeatingElementsTable.TableColumn> columns = table().getColumns();
        for (int i = 0; i < columns.size(); i++) {
            if (name.equals(columns.get(i).getName())) {
                return i;
            }
        }
        throw new AssertionError("no column " + name);
    }

    private List<ColumnValues> values() {
        return WaitForAsyncUtils.waitForAsyncFx(5000, () -> view.selectedCellValues());
    }

    @Test
    void ctrlClickAddsAndRemovesCells() {
        fx(view::expandAll);
        int preis = column("preis");
        clickCell(0, preis, false, false);
        clickCell(2, preis, false, true);
        assertEquals(List.of(new ColumnValues("preis", "preis", List.of("10.50", "4.25"))), values());

        clickCell(1, preis, false, true);
        assertEquals(3, values().get(0).values().size(), "three single cells");

        clickCell(2, preis, false, true);
        assertEquals(List.of("10.50", "20"), values().get(0).values(), "Ctrl+click on a selected cell removes it");

        clickCell(1, column("name"), false, false);
        assertEquals(List.of("B"), values().get(0).values(), "a plain click starts over");
        assertTrue(selectionEvents > 0, "the selection listeners heard of it");
    }

    /** The menu took over the cell ranges of the table selected before: rows a shorter table does not have. */
    @Test
    void theContextMenuOfAnotherTableDropsTheCellRange() {
        fx(() -> {
            context.loadDocumentFromString("""
                    <shop>
                      <product><name>A</name></product><product><name>B</name></product><product><name>C</name></product>
                      <product><name>D</name></product><product><name>E</name></product>
                      <store><city>X</city></store><store><city>Y</city></store>
                    </shop>
                    """);
            view.expandAll();
        });
        RepeatingElementsTable products = table();
        FlatRow storeRow = view.visibleRowList().stream().filter(r -> "store".equals(r.getLabel())).findFirst()
                .orElseThrow();
        fx(() -> view.selectCellRangeForTest(products, 4, 0, 4, 0));
        assertEquals(List.of("E"), values().get(0).values());

        fx(() -> view.showTableContextMenu(10, 10, storeRow, storeRow.getRepeatingTable(), 0, "city"));

        assertEquals(List.of(), values(), "the range belonged to the other table");
    }

    @Test
    void ctrlShiftExtendsTheActiveRangeOnly() {
        fx(view::expandAll);
        int preis = column("preis");
        int name = column("name");
        clickCell(0, name, false, false);
        clickCell(0, preis, false, true);
        clickCell(1, preis, true, true);

        List<ColumnValues> selected = values();
        assertEquals(List.of("A"), selected.stream().filter(c -> c.name().equals("name")).findFirst()
                .orElseThrow().values());
        assertEquals(List.of("10.50", "20"), selected.stream().filter(c -> c.name().equals("preis")).findFirst()
                .orElseThrow().values());
    }

    @Test
    void ctrlClickOnAHeadingAddsTheWholeColumn() {
        fx(view::expandAll);
        clickCell(0, column("name"), false, false);
        fx(() -> view.addColumnForTest(table(), column("kaufdatum")));

        List<ColumnValues> selected = values();
        assertEquals(2, selected.size());
        assertEquals(List.of("2026-01-03", "2026-02-10", "2026-03-01"), selected.stream()
                .filter(c -> c.name().equals("kaufdatum")).findFirst().orElseThrow().values());
    }

    @Test
    void severalRangesCopyAsOneColumn() {
        fx(view::expandAll);
        int preis = column("preis");
        clickCell(0, preis, false, false);
        clickCell(2, preis, false, true);

        assertEquals("10.50\n4.25\n", view.selectedCellsAsTsv());
    }

    @Test
    void deleteClearsEveryRangeAsOneUndoStep() {
        fx(view::expandAll);
        int preis = column("preis");
        clickCell(0, preis, false, false);
        clickCell(2, preis, false, true);
        fx(() -> Event.fireEvent(view.canvasNode(), new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.DELETE,
                false, false, false, false)));

        XmlElement root = context.getDocument().getRootElement();
        List<XmlElement> products = root.getChildElements("product");
        assertNull(products.get(0).getChildElement("preis"));
        assertNull(products.get(2).getChildElement("preis"));
        assertEquals("20", products.get(1).getChildElement("preis").getTextContent(), "unselected cells stay");

        fx(() -> {
            context.undo();
            view.rebuild();
        });
        products = root.getChildElements("product");
        assertEquals("10.50", products.get(0).getChildElement("preis").getTextContent(), "one undo restores both");
        assertEquals("4.25", products.get(2).getChildElement("preis").getTextContent());
    }
}
