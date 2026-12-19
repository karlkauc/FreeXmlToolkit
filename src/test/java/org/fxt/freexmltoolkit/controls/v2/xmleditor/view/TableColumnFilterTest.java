package org.fxt.freexmltoolkit.controls.v2.xmleditor.view;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import java.util.Map;

import org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlElement;
import org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlText;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * The filter row of a table: rows filtered by per-column conditions, the extra drawn row (flipped:
 * column) under the header, and the logical cells behind every drawn cell with and without it.
 */
class TableColumnFilterTest {

    private RepeatingElementsTable table;

    private static XmlElement item(String name, String amount, String date) {
        XmlElement el = new XmlElement("item");
        for (String[] child : new String[][] {{"name", name}, {"amount", amount}, {"date", date}}) {
            XmlElement c = new XmlElement(child[0]);
            c.addChild(new XmlText(child[1]));
            el.addChild(c);
        }
        return el;
    }

    @BeforeEach
    void setUp() {
        RepeatingElementsTable.clearAllCaches();
        table = new RepeatingElementsTable("item", List.of(
                item("alpha", "5", "2026-01-10"),
                item("beta", "12", "2026-02-20"),
                item("gamma", "40", "2026-03-30"),
                item("alphabet", "11", "2026-04-01")), 0, () -> { });
        table.setX(0);
        table.setY(0);
    }

    private List<String> names() {
        return table.getRows().stream().map(r -> r.getValue("name")).toList();
    }

    @Test
    void columnFiltersCombineAndKeepTheRowOrder() {
        table.setColumnFilters(Map.of("amount", "> 10"));
        assertEquals(List.of("beta", "gamma", "alphabet"), names());
        table.setColumnFilters(Map.of("amount", "> 10", "name", "alpha*"));
        assertEquals(List.of("alphabet"), names(), "all columns must match");
        table.setColumnFilters(Map.of("date", "< 01.03.2026"));
        assertEquals(List.of("alpha", "beta"), names());
        assertEquals(4, table.getAllRows().size());
        assertTrue(table.hasActiveColumnFilters());

        table.setColumnFilters(Map.of());
        assertEquals(List.of("alpha", "beta", "gamma", "alphabet"), names());
        assertFalse(table.hasActiveColumnFilters());
    }

    @Test
    void anInvalidFilterHidesNothingAndKeepsItsMessage() {
        table.setColumnFilters(Map.of("name", "/[/"));
        assertEquals(4, table.getRows().size());
        assertNotNull(table.getColumnFilter("name").error());
        assertFalse(table.hasActiveColumnFilters());
    }

    @Test
    void aTableFilteredToNothingKeepsHeaderAndFilterRow() {
        table.setFilterRowShown(true);
        table.setColumnFilters(Map.of("name", "zzz"));
        assertTrue(table.getRows().isEmpty());
        assertEquals(3, table.getColumns().size(), "the columns stay");
        assertEquals(2, table.drawnRowCount(), "header + filter row");
        assertEquals(RepeatingElementsTable.CellKind.FILTER, table.cellAt(1, 2).kind());
        assertTrue(table.getHeight() >= 2 * RepeatingElementsTable.ROW_HEIGHT);
    }

    @Test
    void theFilterRowSitsUnderTheHeader() {
        assertEquals(5, table.drawnRowCount());
        table.setFilterRowShown(true);
        assertEquals(6, table.drawnRowCount(), "header + filter row + 4 rows");
        assertEquals(RepeatingElementsTable.CellKind.FILTER_CORNER, table.cellAt(1, 0).kind());
        RepeatingElementsTable.DrawnCell filter = table.cellAt(1, 2);
        assertEquals(RepeatingElementsTable.CellKind.FILTER, filter.kind());
        assertEquals(1, filter.columnIndex());
        RepeatingElementsTable.DrawnCell data = table.cellAt(2, 1);
        assertEquals(RepeatingElementsTable.CellKind.DATA, data.kind());
        assertEquals(0, data.rowIndex(), "the first data row moved down by one");
        assertEquals(RepeatingElementsTable.CellKind.ROW_NUMBER, table.cellAt(5, 0).kind());
        assertEquals(3, table.cellAt(5, 0).rowIndex());

        // rows and rectangles agree with the drawn grid
        RepeatingElementsTable.CellRect rect = table.cellRect(0, 0);
        assertEquals(table.drawnRowTop(2), rect.y(), 0.001);
        assertEquals(table.getY() + table.drawnRowTop(2), table.getRowY(0), 0.001);
        assertEquals(0, table.getRowIndexAtY(table.getRowY(0) + 1));
        RepeatingElementsTable.CellRect filterRect = table.filterCellRect(1);
        assertEquals(table.drawnRowTop(1), filterRect.y(), 0.001);
        assertEquals(table.drawnColumnX(2), filterRect.x(), 0.001);

        table.setFilterRowShown(false);
        assertEquals(RepeatingElementsTable.CellKind.DATA, table.cellAt(1, 1).kind());
    }

    @Test
    void flippedTheFilterRowIsAColumnBesideTheHeaders() {
        table.setFlipped(true);
        table.setFilterRowShown(true);
        assertEquals(6, table.drawnColumnCount(), "headers + filters + 4 records");
        assertEquals(RepeatingElementsTable.CellKind.FILTER_CORNER, table.cellAt(0, 1).kind());
        RepeatingElementsTable.DrawnCell filter = table.cellAt(2, 1);
        assertEquals(RepeatingElementsTable.CellKind.FILTER, filter.kind());
        assertEquals(1, filter.columnIndex(), "drawn row 2 is the second column");
        RepeatingElementsTable.DrawnCell data = table.cellAt(1, 2);
        assertEquals(RepeatingElementsTable.CellKind.DATA, data.kind());
        assertEquals(0, data.rowIndex(), "the first record moved right by one");
        assertEquals(RepeatingElementsTable.CellKind.ROW_NUMBER, table.cellAt(0, 5).kind());
        assertEquals(3, table.cellAt(0, 5).rowIndex());
        assertEquals(table.drawnColumnX(2), table.cellRect(0, 0).x(), 0.001);
        assertEquals(table.drawnColumnX(1), table.filterCellRect(0).x(), 0.001);

        table.setColumnFilters(Map.of("amount", ">= 40"));
        assertEquals(3, table.drawnColumnCount(), "headers + filters + 1 record");
    }

    @Test
    void reorderingKeepsTheFilter() {
        table.setColumnFilters(Map.of("amount", "> 10"));
        List<RepeatingElementsTable.TableRow> reversed = new java.util.ArrayList<>(table.getAllRows());
        java.util.Collections.reverse(reversed);
        assertTrue(table.reorderRows(reversed));
        assertEquals(List.of("alphabet", "gamma", "beta"), names());
        assertFalse(table.reorderRows(List.copyOf(table.getRows())), "only a permutation of all rows");
    }
}
