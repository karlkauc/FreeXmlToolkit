package org.fxt.freexmltoolkit.controls.v2.xmleditor.view.stats;

import java.util.List;

/**
 * The selected values of one table column, top to bottom; every selected cell once.
 *
 * @param name        the column's name (attribute or element name)
 * @param displayName the column's heading as the grid shows it
 * @param values      the cell values ({@code null} for a cell without value)
 */
public record ColumnValues(String name, String displayName, List<String> values) {

    public ColumnValues {
        name = name == null ? "" : name;
        displayName = displayName == null || displayName.isEmpty() ? name : displayName;
        values = values == null ? List.of() : java.util.Collections.unmodifiableList(new java.util.ArrayList<>(values));
    }
}
