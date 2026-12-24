package org.fxt.freexmltoolkit.controls.v2.xmleditor.view;


import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;

import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseEvent;


/**
 * Mouse, keyboard and clipboard interaction of a {@link GridCanvasView} with its embedded
 * repeating-element tables: clicks resolved through the drawn grid (corner, column header,
 * row number, data cell), the cell-range selection, hover, sorting and TSV copy / paste.
 *
 * @param <N> the model node type
 */
final class GridTableInteraction<N> {

    private static final org.apache.logging.log4j.Logger logger =
            org.apache.logging.log4j.LogManager.getLogger(GridTableInteraction.class);

    /** The view whose tables this handles. */
    private final GridCanvasView<N> view;

    GridTableInteraction(GridCanvasView<N> view) {
        this.view = view;
    }

    // Table selection/hover state (kept for repeating table integration)
    RepeatingElementsTable selectedTable = null;
    /** Whether the current table selection was made on the row numbers (whole rows, not cells). */
    boolean rowsSelected = false;
    /**
     * Cell range selected in {@link #selectedTable} (logical rows/columns, inclusive; anchor =
     * where the selection started, focus = where Shift+click extended it). -1 = none.
     */
    int selAnchorRow = -1;
    int selAnchorCol = -1;
    int selFocusRow = -1;
    int selFocusCol = -1;
    /**
     * Further ranges of {@link #selectedTable}, added with Ctrl+click (the active range above is
     * the one Shift extends and paste writes into), in the order they were selected.
     */
    final List<CellRange> extraRanges = new ArrayList<>();
    RepeatingElementsTable hoveredTable = null;

    /** A rectangular cell range of a table (logical rows/columns, inclusive, any corner order). */
    record CellRange(int r1, int c1, int r2, int c2) {
        int top() {
            return Math.min(r1, r2);
        }

        int bottom() {
            return Math.max(r1, r2);
        }

        int left() {
            return Math.min(c1, c2);
        }

        int right() {
            return Math.max(c1, c2);
        }

        boolean contains(int row, int col) {
            return row >= top() && row <= bottom() && col >= left() && col <= right();
        }

        boolean isCell(int row, int col) {
            return r1 == row && r2 == row && c1 == col && c2 == col;
        }
    }
    int hoveredTableRowIndex = -1;
    int hoveredTableColumnIndex = -1;
    /** The kind of the hovered table cell, or {@code null} outside a table. */
    RepeatingElementsTable.CellKind hoveredTableCellKind = null;

    /**
     * Forgets the selected rows and cells of a table whose shown rows changed (a column filter): the
     * row indices now name other rows. The table stays the selected one.
     */
    void clearSelectionIn(RepeatingElementsTable table) {
        if (selectedTable != table) {
            return;
        }
        table.setSelectedRowIndex(-1);
        selAnchorRow = -1;
        selFocusRow = -1;
        extraRanges.clear();
        rowsSelected = false;
    }

    // ==================== Table Interaction ====================

    /**
     * Handles a mouse click inside an inline repeating table, resolved through the table's
     * drawn grid (corner, column header, row number or data cell).
     */
    void handleTableClick(MouseEvent event, RepeatingElementsTable table,
                                   double mx, double my, double tableScreenTop, FlatRow tableOwner) {
        int dr = view.drawnRowAtView(table, my, tableScreenTop);
        if (dr == 0) {
            // A resize handle in the column-header row (the last column's lies on the table's
            // right edge, outside every drawn column): double-click returns to automatic width
            int sepIdx = table.getColumnSeparatorAt(mx, GridDragSupport.RESIZE_HANDLE);
            if (sepIdx >= 0) {
                if (event.getClickCount() == 2) {
                    table.setColumnUserWidth(table.getColumn(sepIdx).getName(), null);
                    view.recalculateVisibleRows();
                    view.updateScrollBars();
                    view.render();
                }
                return;
            }
        }
        int dc = table.drawnColumnAt(mx);
        if (dr < 0 || dc < 0) {
            return;
        }
        RepeatingElementsTable.DrawnCell cell = table.cellAt(dr, dc);

        switch (cell.kind()) {
            case CORNER -> {
                // The flip toggle (rows ↔ columns)
                if (event.getClickCount() == 1) {
                    view.flipTable(tableOwner);
                }
                return;
            }
            case COLUMN_HEADER -> {
                // Column header: a click on the arrow at the right sorts, elsewhere it selects the
                // whole column (Shift extends); a double-click renames the column
                RepeatingElementsTable.TableColumn col = table.getColumn(cell.columnIndex());
                if (col == null) {
                    return;
                }
                if (event.getClickCount() == 2) {
                    view.contextMenu().renameColumn(table, col.getName());
                    return;
                }
                if (event.getClickCount() != 1) {
                    return;
                }
                double headerRight = table.drawnColumnX(dc) + table.drawnColumnWidth(dc);
                if (mx >= headerRight - RepeatingElementsTable.SORT_ZONE) {
                    if (table.isColumnSortable(col.getName())) {
                        handleTableSort(table, col.getName(), tableOwner);
                    }
                    return;
                }
                if (event.isShortcutDown() && !event.isShiftDown() && selectedTable == table && selAnchorRow >= 0) {
                    addTableColumn(table, cell.columnIndex());
                } else {
                    selectTableColumn(table, cell.columnIndex(), event.isShiftDown());
                }
                view.render();
                return;
            }
            case ROW_NUMBER -> {
                boolean extend = event.isShiftDown() && selectedTable == table && selAnchorRow >= 0;
                selectTableRow(table, cell.rowIndex());
                int lastCol = Math.max(0, table.getColumns().size() - 1);
                if (extend) {
                    selFocusRow = cell.rowIndex();
                    selFocusCol = lastCol;
                    selAnchorCol = 0;
                } else {
                    setCellRange(cell.rowIndex(), 0, cell.rowIndex(), lastCol);
                }
                rowsSelected = true;
                view.render();
                return;
            }
            case FILTER_CORNER -> {
                // the funnel: clears the table's column filters
                if (event.getClickCount() == 1) {
                    view.clearColumnFilters(table);
                }
                return;
            }
            case FILTER -> {
                // the editor's coordinate system as for a data cell: an opened cell's grid or the viewport
                boolean nested = table.getOwnerRow() != null && table.getOwnerRow().getBlock() != null;
                double[] origin = nested ? view.tableOrigin(table) : null;
                if (nested && origin == null) {
                    return;
                }
                double xOffset = nested ? origin[0] : 0;
                double top = nested ? origin[1] : view.filterRowTableTop(table, my, tableScreenTop);
                view.editor.startEditingFilterCell(table, cell.columnIndex(), xOffset, top);
                return;
            }
            case DATA -> { /* handled below */ }
            default -> { }
        }

        int rowIdx = cell.rowIndex();
        if (rowIdx < 0 || rowIdx >= table.getRows().size()) {
            return;
        }
        RepeatingElementsTable.TableRow row = table.getRows().get(rowIdx);
        RepeatingElementsTable.TableColumn col = table.getColumn(cell.columnIndex());
        if (col == null) {
            return;
        }
        String colName = col.getName();
        RepeatingElementsTable.CellRect rect = table.cellRect(rowIdx, cell.columnIndex());
        double cellLeft = rect.x();

        // Click on a complex cell's expand arrow (first ~16px of the cell's summary line; below it
        // lies the opened cell's grid, whose own expand arrows sit in the same x range)
        RepeatingElementsTable.CellLayout summaryLayout = table.getCellLayout(row, colName);
        double summaryBottom = tableScreenTop + rect.y()
                + (summaryLayout != null ? summaryLayout.summaryHeight() : GridCanvasView.ROW_HEIGHT);
        if (event.getClickCount() == 1 && row.hasComplexChild(colName)
                && mx >= cellLeft && mx <= cellLeft + 16 && my < summaryBottom) {
            row.toggleColumnExpanded(colName);
            table.recalculateColumnWidths();
            view.recalculateVisibleRows();
            view.updateScrollBars();
            view.render();
            return;
        }

        // A click inside an opened cell goes to its grid (rows, nested tables, their cells …)
        RepeatingElementsTable.CellLayout cellLayout = table.getCellLayout(row, colName);
        if (cellLayout != null && cellLayout.grid() != null) {
            double gridTop = tableScreenTop + rect.y() + cellLayout.summaryHeight();
            double gridLeft = cellLeft + RepeatingElementsTable.CELL_PADDING;
            if (my >= gridTop && view.handleBlockClick(event, cellLayout.grid(), mx - gridLeft, my - gridTop)) {
                return;
            }
        }

        boolean extend = event.isShiftDown() && selectedTable == table && selAnchorRow >= 0;
        boolean add = event.isShortcutDown() && !event.isShiftDown() && selectedTable == table && selAnchorRow >= 0;
        selectTableRow(table, rowIdx);
        if (add) {
            toggleCell(rowIdx, cell.columnIndex());
        } else if (extend) {
            rowsSelected = false;
            selFocusRow = rowIdx;
            selFocusCol = cell.columnIndex();
        } else {
            setCellRange(rowIdx, cell.columnIndex(), rowIdx, cell.columnIndex());
        }

        // Double-click to edit cell
        if (event.getClickCount() == 2) {
            view.editor.startEditingTableCell(table, rowIdx, colName, tableScreenTop);
        }

        view.render();
    }

    /**
     * Selects a whole column of the table (all rows); with {@code extend} and a column selection
     * of the same table already present, the range grows to this column.
     */
    void selectTableColumn(RepeatingElementsTable table, int columnIndex, boolean extend) {
        int lastRow = table.getRows().size() - 1;
        if (lastRow < 0) {
            return;
        }
        boolean hadColumns = extend && selectedTable == table && selAnchorRow == 0 && selFocusRow == lastRow;
        int anchorCol = hadColumns ? selAnchorCol : columnIndex;
        selectTableRow(table, 0);
        setCellRange(0, anchorCol, lastRow, columnIndex);
    }

    /** Ctrl+click on a column header: adds the whole column as a further range. */
    void addTableColumn(RepeatingElementsTable table, int columnIndex) {
        int lastRow = table.getRows().size() - 1;
        if (lastRow < 0) {
            return;
        }
        addCellRange(0, columnIndex, lastRow, columnIndex);
    }

    /**
     * Ctrl+click on a data cell: a cell selected on its own leaves the selection again; any other
     * cell is added as the new active range (the previous one stays selected).
     */
    void toggleCell(int row, int col) {
        rowsSelected = false;
        for (int i = 0; i < extraRanges.size(); i++) {
            if (extraRanges.get(i).isCell(row, col)) {
                extraRanges.remove(i);
                return;
            }
        }
        if (new CellRange(selAnchorRow, selAnchorCol, selFocusRow, selFocusCol).isCell(row, col)
                && !extraRanges.isEmpty()) {
            CellRange previous = extraRanges.removeLast();
            selAnchorRow = previous.r1();
            selAnchorCol = previous.c1();
            selFocusRow = previous.r2();
            selFocusCol = previous.c2();
            return;
        }
        addCellRange(row, col, row, col);
    }

    /** Keeps the active range as a further one and makes the given range the active one. */
    void addCellRange(int anchorRow, int anchorCol, int focusRow, int focusCol) {
        if (selAnchorRow >= 0) {
            extraRanges.add(new CellRange(selAnchorRow, selAnchorCol, selFocusRow, selFocusCol));
        }
        rowsSelected = false;
        selAnchorRow = anchorRow;
        selAnchorCol = anchorCol;
        selFocusRow = focusRow;
        selFocusCol = focusCol;
    }

    /** @return every selected range of {@link #selectedTable}: the further ones first, the active one last */
    List<CellRange> selectedRanges() {
        if (selectedTable == null || selAnchorRow < 0) {
            return List.of();
        }
        List<CellRange> ranges = new ArrayList<>(extraRanges);
        ranges.add(new CellRange(selAnchorRow, selAnchorCol, selFocusRow, selFocusCol));
        return ranges;
    }

    /**
     * @return the selected values per column (column order, rows top to bottom), every cell once even
     *         where ranges overlap; empty without a cell selection
     */
    List<org.fxt.freexmltoolkit.controls.v2.xmleditor.view.stats.ColumnValues> selectedColumnValues() {
        RepeatingElementsTable table = selectedTable;
        List<CellRange> ranges = selectedRanges();
        if (table == null || ranges.isEmpty()) {
            return List.of();
        }
        int rows = table.getRows().size();
        int cols = table.getColumns().size();
        BitSet[] selected = new BitSet[cols];
        for (CellRange range : ranges) {
            if (range.top() >= rows) {
                continue; // rows that are gone
            }
            for (int c = Math.max(0, range.left()); c <= Math.min(cols - 1, range.right()); c++) {
                if (selected[c] == null) {
                    selected[c] = new BitSet(rows);
                }
                selected[c].set(Math.max(0, range.top()), Math.min(rows, range.bottom() + 1));
            }
        }
        List<org.fxt.freexmltoolkit.controls.v2.xmleditor.view.stats.ColumnValues> result = new ArrayList<>();
        for (int c = 0; c < cols; c++) {
            if (selected[c] == null || selected[c].isEmpty()) {
                continue;
            }
            RepeatingElementsTable.TableColumn column = table.getColumn(c);
            List<String> values = new ArrayList<>(selected[c].cardinality());
            for (int r = selected[c].nextSetBit(0); r >= 0; r = selected[c].nextSetBit(r + 1)) {
                values.add(table.getRows().get(r).getValue(column.getName()));
            }
            result.add(new org.fxt.freexmltoolkit.controls.v2.xmleditor.view.stats.ColumnValues(
                    column.getName(), column.getDisplayName(), values));
        }
        return result;
    }

    /**
     * @return a key that changes whenever the selected cells or their values may have changed (the
     *         table, the ranges, a rebuild of the grid after an edit)
     */
    long cellSelectionKey() {
        return java.util.Objects.hash(System.identityHashCode(selectedTable), selAnchorRow, selAnchorCol,
                selFocusRow, selFocusCol, extraRanges, view.rebuildCount);
    }

    /** @return whether every row of the column lies in a selected range */
    boolean isWholeColumnSelected(RepeatingElementsTable table, int col) {
        int rows = table.getRows().size();
        if (rows <= 0 || table != selectedTable || selAnchorRow < 0) {
            return false;
        }
        if (Math.min(selAnchorRow, selFocusRow) == 0 && Math.max(selAnchorRow, selFocusRow) == rows - 1
                && col >= Math.min(selAnchorCol, selFocusCol) && col <= Math.max(selAnchorCol, selFocusCol)) {
            return true;
        }
        for (CellRange range : extraRanges) {
            if (range.top() == 0 && range.bottom() == rows - 1 && col >= range.left() && col <= range.right()) {
                return true;
            }
        }
        return false;
    }

    /** @return whether every column of the row lies in the selected range */
    boolean isWholeRowSelected(RepeatingElementsTable table, int row) {
        int cols = table.getColumns().size();
        return cols > 0 && table == selectedTable && selAnchorRow >= 0
                && Math.min(selAnchorCol, selFocusCol) == 0 && Math.max(selAnchorCol, selFocusCol) == cols - 1
                && row >= Math.min(selAnchorRow, selFocusRow) && row <= Math.max(selAnchorRow, selFocusRow);
    }

    void setCellRange(int anchorRow, int anchorCol, int focusRow, int focusCol) {
        rowsSelected = false;
        extraRanges.clear();
        selAnchorRow = anchorRow;
        selAnchorCol = anchorCol;
        selFocusRow = focusRow;
        selFocusCol = focusCol;
    }

    /** @return whether the logical cell lies in the selected cell range of the table */
    boolean inCellRange(RepeatingElementsTable table, int row, int col) {
        if (table != selectedTable || selAnchorRow < 0) {
            return false;
        }
        if (row >= Math.min(selAnchorRow, selFocusRow) && row <= Math.max(selAnchorRow, selFocusRow)
                && col >= Math.min(selAnchorCol, selFocusCol) && col <= Math.max(selAnchorCol, selFocusCol)) {
            return true;
        }
        for (CellRange range : extraRanges) {
            if (range.contains(row, col)) {
                return true;
            }
        }
        return false;
    }

    // ==================== TSV clipboard ====================

    /**
     * @return the selected table cells as tab-separated text (the whole table with a header
     *         line when the selection covers every cell), or {@code null} without a cell selection
     */
    String selectedCellsAsTsv() {
        javafx.scene.input.ClipboardContent content = selectedCellsContent();
        return content == null ? null : content.getString();
    }

    /** @return the selected table cells as clipboard content (TSV + HTML), or {@code null} without a cell selection */
    private javafx.scene.input.ClipboardContent selectedCellsContent() {
        if (selectedTable == null || selAnchorRow < 0) {
            return null;
        }
        if (!extraRanges.isEmpty()) {
            return multiRangeContent();
        }
        int rows = selectedTable.getRows().size();
        int cols = selectedTable.getColumns().size();
        boolean all = Math.min(selAnchorRow, selFocusRow) == 0 && Math.max(selAnchorRow, selFocusRow) == rows - 1
                && Math.min(selAnchorCol, selFocusCol) == 0 && Math.max(selAnchorCol, selFocusCol) == cols - 1;
        return TsvClipboard.content(selectedTable, selAnchorRow, selAnchorCol, selFocusRow, selFocusCol, all && rows > 1);
    }

    /**
     * The values of several ranges for the clipboard, as a spreadsheet cannot take them as one block:
     * one value per line, in selection order, every cell once.
     */
    private javafx.scene.input.ClipboardContent multiRangeContent() {
        List<List<String>> cells = new ArrayList<>();
        java.util.Set<Long> seen = new java.util.HashSet<>();
        int rows = selectedTable.getRows().size();
        int cols = selectedTable.getColumns().size();
        for (CellRange range : selectedRanges()) {
            for (int r = Math.max(0, range.top()); r <= Math.min(rows - 1, range.bottom()); r++) {
                for (int c = Math.max(0, range.left()); c <= Math.min(cols - 1, range.right()); c++) {
                    if (seen.add(((long) r << 32) | c)) {
                        String value = selectedTable.getRows().get(r).getValue(selectedTable.getColumn(c).getName());
                        cells.add(List.of(value == null ? "" : value));
                    }
                }
            }
        }
        javafx.scene.input.ClipboardContent content = new javafx.scene.input.ClipboardContent();
        content.putString(TsvClipboard.toTsv(cells));
        content.putHtml(TsvClipboard.toHtml(cells, false));
        return content;
    }

    /** Selects every cell of the table (the corner-cell / Ctrl+A target). */
    private void selectAllCells(RepeatingElementsTable table) {
        if (table.getRows().isEmpty()) {
            return;
        }
        selectTableRow(table, 0);
        setCellRange(0, 0, table.getRows().size() - 1, Math.max(0, table.getColumns().size() - 1));
        view.render();
    }

    /**
     * Pastes a tab-separated block into the selected table, starting at the top-left selected
     * cell (rows beyond the table become new members where the model allows it).
     *
     * @param text the clipboard text
     * @return whether anything was pasted
     */
    boolean pasteTsvIntoSelection(String text) {
        if (selectedTable == null || selAnchorRow < 0 || text == null) {
            return false;
        }
        List<List<String>> values = TsvClipboard.parse(text);
        if (values.isEmpty()) {
            return false;
        }
        int startRow = Math.min(selAnchorRow, selFocusRow);
        int startCol = Math.min(selAnchorCol, selFocusCol);
        if (!view.adapter.pasteCells(selectedTable, startRow, startCol, values)) {
            return false;
        }
        view.rebuildTree();
        view.notifyDocumentModified();
        return true;
    }

    /**
     * Ctrl+C / Ctrl+V / Ctrl+A while table cells are selected: copy them as TSV, paste a TSV
     * block, select the whole table. Handled before the context-menu shortcuts (which would
     * copy/paste the row's element node instead).
     *
     * @return whether the event was handled
     */
    boolean handleTableClipboardKeys(KeyEvent event) {
        if (!event.isShortcutDown() || event.isShiftDown() || event.isAltDown()
                || selectedTable == null || selAnchorRow < 0) {
            return false;
        }
        javafx.scene.input.Clipboard clipboard = javafx.scene.input.Clipboard.getSystemClipboard();
        switch (event.getCode()) {
            case C -> {
                javafx.scene.input.ClipboardContent content = selectedCellsContent();
                if (content != null) {
                    clipboard.setContent(content);
                    event.consume();
                    return true;
                }
                return false;
            }
            case V -> {
                String text = clipboard.hasString() ? clipboard.getString() : null;
                boolean multiCell = selAnchorRow != selFocusRow || selAnchorCol != selFocusCol;
                if (text != null && (TsvClipboard.isBlock(text) || multiCell || !view.contextMenu().hasClipboard())) {
                    pasteTsvIntoSelection(text);
                    event.consume();
                    return true;
                }
                return false;
            }
            case A -> {
                selectAllCells(selectedTable);
                event.consume();
                return true;
            }
            default -> {
                return false;
            }
        }
    }

    /**
     * Delete (no modifier) while table cells are selected: removes the selected cells' nodes,
     * or the whole rows when they were selected on their row numbers. Handled before the context-menu
     * shortcut, which would delete the row's element for a single cell.
     *
     * @return whether the event was handled
     */
    boolean handleTableDeleteKey(KeyEvent event) {
        if (event.getCode() != javafx.scene.input.KeyCode.DELETE || event.isShortcutDown() || event.isShiftDown()
                || event.isAltDown() || selectedTable == null || selAnchorRow < 0) {
            return false;
        }
        if (!view.adapter.supportsCellDelete()) {
            return false;
        }
        event.consume();
        RepeatingElementsTable table = selectedTable;
        boolean deleted = extraRanges.isEmpty()
                ? view.adapter.deleteCells(table, selAnchorRow, selAnchorCol, selFocusRow, selFocusCol, rowsSelected)
                : view.adapter.deleteCellRanges(table, selectedRanges().stream()
                        .map(r -> new int[]{r.r1(), r.c1(), r.r2(), r.c2()}).toList());
        if (!deleted) {
            return true; // empty cells: nothing to delete, and never the row instead
        }
        table.setSelectedRowIndex(-1);
        selectedTable = null;
        setCellRange(-1, -1, -1, -1);
        view.adapter.select(null);
        view.fireSelectionChanged();
        view.rebuildTree();
        view.notifyDocumentModified();
        return true;
    }

    /** Selects a table row (clearing the tree-row selection) and tells the selection model. */
    void selectTableRow(RepeatingElementsTable table, int rowIdx) {
        if (rowIdx < 0 || rowIdx >= table.getRows().size()) {
            return;
        }
        if (selectedTable != null && selectedTable != table) {
            // the cell ranges name rows and columns of the table that is left
            clearSelectionIn(selectedTable);
        }
        table.setSelectedRowIndex(rowIdx);
        selectedTable = table;

        // Clear normal row selection (visual only, to avoid dual highlight)
        if (view.selectedRow != null) {
            view.selectedRow.setSelected(false);
            view.selectedRow = null;
        }

        // Notify SelectionModel so sidebar properties pane updates
        view.adapter.select(view.adapter.nodeOf(table.getRows().get(rowIdx)));
        view.fireSelectionChanged();
    }

    /**
     * Handles sorting of a table column.
     * Toggles sort direction if clicking the same column again.
     */
    private void handleTableSort(RepeatingElementsTable table, String columnName, FlatRow tableOwner) {
        // Toggle direction if already sorted by this column
        boolean ascending;
        if (table.isSortedBy(columnName)) {
            ascending = !table.isSortAscending();
        } else {
            ascending = true;
        }
        sortTable(table, columnName, ascending);
    }

    /** From this many rows on a table is sorted on a worker thread; smaller ones at once. */
    static final int BACKGROUND_SORT_ROWS = 20_000;
    /** Test hook: the threshold in use. */
    static int backgroundSortRows = BACKGROUND_SORT_ROWS;

    /** True while a table is being sorted in the background; further sort requests wait for it. */
    private boolean sorting;

    boolean isSorting() {
        return sorting;
    }

    /**
     * Sorts a table by a column. A large table is sorted in the background: the values are read
     * here, the order is computed on a worker thread while the grid stays usable (wait cursor), and
     * the result is applied as one undoable command. When the document changed meanwhile the order
     * is computed again (once); the table's rows are then put into the new order without a rebuild.
     */
    void sortTable(RepeatingElementsTable table, String columnName, boolean ascending) {
        if (sorting) {
            return;
        }
        if (table.getRows().size() < backgroundSortRows) {
            view.adapter.sortTable(table, columnName, ascending);
            view.rebuildTree();
            view.notifyDocumentModified();
            return;
        }
        sortInBackground(table, columnName, ascending, 1);
    }

    private void sortInBackground(RepeatingElementsTable table, String columnName, boolean ascending, int attempt) {
        java.util.concurrent.Callable<java.util.function.Supplier<GridModelAdapter.SortOutcome>> job =
                view.adapter.prepareSort(table, columnName, ascending);
        int rebuilds = view.rebuildCount;
        sorting = true;
        view.setBusy(true);
        org.fxt.freexmltoolkit.FxtGui.executorService.submit(() -> {
            java.util.function.Supplier<GridModelAdapter.SortOutcome> apply;
            try {
                apply = job.call();
            } catch (Exception | OutOfMemoryError e) {
                logger.warn("Sorting the table failed: {}", e.toString());
                apply = () -> null;
            }
            java.util.function.Supplier<GridModelAdapter.SortOutcome> step = apply;
            javafx.application.Platform.runLater(() -> {
                sorting = false;
                view.setBusy(false);
                GridModelAdapter.SortOutcome outcome = step.get();
                if (outcome == null) {
                    return;
                }
                switch (outcome) {
                    case STALE -> {
                        if (attempt < 2) {
                            sortInBackground(table, columnName, ascending, attempt + 1);
                        }
                    }
                    case REORDERED -> {
                        if (view.rebuildCount == rebuilds) {
                            view.markLayoutDirty(); // the table is still shown: only its row positions changed
                        } else {
                            view.rebuildTree(); // the grid rebuilt its rows meanwhile from the old order
                        }
                        view.notifyDocumentModified();
                    }
                    default -> {
                        view.rebuildTree();
                        view.notifyDocumentModified();
                    }
                }
            });
        });
    }

    /**
     * Updates table hover state.
     */
    void updateTableHover(RepeatingElementsTable table, double mx, double my, double tableScreenTop) {
        if (hoveredTable != table) {
            if (hoveredTable != null) {
                hoveredTable.setHoveredRowIndex(-1);
                hoveredTable.setHoveredColumnIndex(-1);
                hoveredTable.setHovered(false);
            }
            hoveredTable = table;
            table.setHovered(true);
            hoveredTableRowIndex = -1;
            hoveredTableColumnIndex = -1;
        }

        int dr = view.drawnRowAtView(table, my, tableScreenTop);
        int dc = table.drawnColumnAt(mx);
        int rowIdx = -1;
        int colIdx = -1;
        hoveredTableCellKind = null;
        if (dr >= 0 && dc >= 0) {
            RepeatingElementsTable.DrawnCell cell = table.cellAt(dr, dc);
            rowIdx = cell.rowIndex();
            colIdx = cell.columnIndex();
            hoveredTableCellKind = cell.kind();
        }

        if (rowIdx != hoveredTableRowIndex || colIdx != hoveredTableColumnIndex) {
            hoveredTableRowIndex = rowIdx;
            hoveredTableColumnIndex = colIdx;
            table.setHoveredRowIndex(rowIdx);
            table.setHoveredColumnIndex(colIdx);
            view.render();
        }
    }
}
