package org.fxt.freexmltoolkit.controls.v2.xmleditor.view;

/** Test bridge: selects grid table cells from tests outside this package (the hooks are package-private). */
public final class GridSelectionTestAccess {

    private GridSelectionTestAccess() {
    }

    /**
     * Selects the whole column {@code columnName} of the first table whose rows are named {@code rowLabel}, expanding
     * the grid first. Call on the FX thread.
     */
    public static void selectColumn(GridCanvasView<?> view, String rowLabel, String columnName) {
        view.expandAll();
        RepeatingElementsTable table = view.visibleRowList().stream()
                .filter(r -> rowLabel.equals(r.getLabel()) && r.getRepeatingTable() != null)
                .findFirst().orElseThrow().getRepeatingTable();
        int column = -1;
        for (int i = 0; i < table.getColumns().size(); i++) {
            if (columnName.equals(table.getColumns().get(i).getName())) {
                column = i;
            }
        }
        view.selectCellRangeForTest(table, 0, column, table.getRows().size() - 1, column);
        view.render();
    }
}
