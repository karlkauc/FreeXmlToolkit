package org.fxt.freexmltoolkit.controls.v2.xmleditor.view.stats;

import java.util.ArrayList;
import java.util.List;

/**
 * The key figures of the selected grid cells: over all of them, and per column.
 *
 * @param cells   the selected cells
 * @param total   the figures over every selected value ({@code null} while {@link #pending})
 * @param columns the figures per column, in column order (empty while pending)
 * @param values  the selected values per column
 * @param pending whether the figures of a large selection are still being computed
 */
public record GridSelectionStatistics(int cells, ValueStatistics.Result total, List<ColumnResult> columns,
                                      List<ColumnValues> values, boolean pending) {

    /** From this many selected cells on, the figures are computed off the FX thread. */
    public static final int BACKGROUND_CELLS = 20_000;

    /**
     * The figures of one column.
     *
     * @param name   the column heading
     * @param result its figures
     */
    public record ColumnResult(String name, ValueStatistics.Result result) {
    }

    public GridSelectionStatistics {
        columns = columns == null ? List.of() : List.copyOf(columns);
        values = values == null ? List.of() : List.copyOf(values);
    }

    /** @return the figures of the selected values */
    public static GridSelectionStatistics of(List<ColumnValues> selected) {
        List<String> all = new ArrayList<>();
        List<ColumnResult> columns = new ArrayList<>();
        for (ColumnValues column : selected) {
            all.addAll(column.values());
            columns.add(new ColumnResult(column.displayName(), ValueStatistics.of(column.values())));
        }
        return new GridSelectionStatistics(all.size(), ValueStatistics.of(all), columns, selected, false);
    }

    /** @return a placeholder for a large selection whose figures are being computed */
    public static GridSelectionStatistics pending(List<ColumnValues> selected) {
        return new GridSelectionStatistics(cellCount(selected), null, List.of(), selected, true);
    }

    /** @return the number of selected cells */
    public static int cellCount(List<ColumnValues> selected) {
        int n = 0;
        for (ColumnValues column : selected) {
            n += column.values().size();
        }
        return n;
    }
}
