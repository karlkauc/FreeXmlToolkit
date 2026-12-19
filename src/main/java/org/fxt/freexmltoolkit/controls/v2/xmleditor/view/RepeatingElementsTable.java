package org.fxt.freexmltoolkit.controls.v2.xmleditor.view;

import java.beans.PropertyChangeListener;
import java.beans.PropertyChangeSupport;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlElement;
import org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlNode;

/**
 * Represents a table view for repeating XML elements with the same name.
 *
 * <p>When multiple child elements share the same tag name, they are displayed
 * as a table instead of individual nested grids. Columns are derived from:</p>
 * <ul>
 *   <li>Attributes of the elements</li>
 *   <li>First-level child elements (their text content)</li>
 * </ul>
 *
 * <p>Example: Multiple {@code <item>} elements become:</p>
 * <pre>
 * ┌───┬──────────┬───────┬───────────┬─────────┬─────────────┐
 * │ ⇄ │ = sku    │ = qty │ <> name   │ <> price│ <> description│
 * ├───┼──────────┼───────┼───────────┼─────────┼─────────────┤
 * │ 1 │ ABC-123  │ 5     │ Widget    │ 9.99    │ A widget    │
 * │ 2 │ DEF-456  │ 2     │ Gadget    │ 19.99   │ A gadget    │
 * │ 3 │ GHI-789  │ 10    │ Thing     │ 4.99    │ A thing     │
 * └───┴──────────┴───────┴───────────┴─────────┴─────────────┘
 *
 * <p>The first drawn column numbers the rows, the corner cell toggles the row/column flip;
 * the table sits beside its owner row's name cell (see {@code GridCanvasView}). Rendering and
 * hit-testing go through the "drawn grid" accessors ({@link #cellAt}, {@link #drawnColumnX}, …).</p>
 * </pre>
 *
 * @author Claude Code
 * @since 2.0
 */
public class RepeatingElementsTable {

    // ==================== Layout Constants ====================

    /**
     * The height of a single-line data row in pixels (alias of {@link GridMetrics#ROW_HEIGHT}).
     * This also applies to the column header row. Rows with wrapped text are taller.
     */
    public static final double ROW_HEIGHT = GridMetrics.ROW_HEIGHT;

    /**
     * The minimum width of a table column in pixels.
     * Columns will not be narrower than this value even if content is shorter.
     */
    public static final double MIN_COLUMN_WIDTH = 80;

    /** Minimum width of the filter column of a flipped table with its filter row shown. */
    public static final double FILTER_COLUMN_WIDTH = 110;

    /** The narrowest row-number column (numbered first column). */
    public static final double MIN_ROW_NUMBER_WIDTH = 22;

    /** Width reserved for the type icon ({@code =} / {@code <>}) in a column header. */
    public static final double HEADER_ICON_WIDTH = 18;
    /** Width of the sort arrow at the right of every column header (a click there sorts). */
    public static final double SORT_ZONE = 16;

    /**
     * The padding inside each cell in pixels (alias of {@link GridMetrics#CELL_PADDING}).
     * Applied horizontally to cell content.
     */
    public static final double CELL_PADDING = GridMetrics.CELL_PADDING;


    // ==================== Column Order Cache ====================
    // Caches the original column order per element name to maintain stability after sorting
    private static final Map<String, List<String>> columnOrderCache = new HashMap<>();

    /**
     * Clears the column order cache. Call this when loading a new document.
     */
    public static void clearColumnOrderCache() {
        columnOrderCache.clear();
    }

    // ==================== Sort State Cache ====================
    // Caches the sort state per element name to maintain indicator after rebuild
    private static final Map<String, SortState> sortStateCache = new HashMap<>();

    /**
     * Stores sort state (column and direction) for persistence across rebuilds.
     *
     * <p>This inner class holds the sorting configuration for a table, including
     * which column is sorted and the sort direction. It is used to restore
     * the sort state when the table is rebuilt (e.g., after editing).</p>
     */
    private static class SortState {
        /**
         * The name of the column that is sorted.
         */
        final String columnName;

        /**
         * True if sorting is ascending, false if descending.
         */
        final boolean ascending;

        /**
         * Constructs a new SortState with the specified column and direction.
         *
         * @param columnName the name of the sorted column
         * @param ascending  true for ascending sort, false for descending
         */
        SortState(String columnName, boolean ascending) {
            this.columnName = columnName;
            this.ascending = ascending;
        }
    }

    /**
     * Clears the sort state cache. Call this when loading a new document.
     */
    public static void clearSortStateCache() {
        sortStateCache.clear();
    }

    // ==================== Column Width Override Cache ====================
    // User-dragged column widths per element name, so they survive the table
    // rebuild that follows every edit/sort/undo (same idea as the sort-state cache).
    private static final Map<String, Map<String, Double>> columnWidthOverrideCache = new HashMap<>();

    /** @return the cached column-key order of the tables of the given element name, or {@code null} */
    public static List<String> cachedColumnOrder(String elementName) {
        List<String> order = columnOrderCache.get(elementName);
        return order == null ? null : List.copyOf(order);
    }

    /**
     * Replaces the cached column-key order of the tables of an element name (used when a column
     * is moved: the cache would otherwise keep the old order across the rebuild).
     */
    public static void setCachedColumnOrder(String elementName, List<String> keys) {
        if (keys == null) {
            columnOrderCache.remove(elementName);
        } else {
            columnOrderCache.put(elementName, new ArrayList<>(keys));
        }
    }

    /** @return the column key of a column: {@code @name} for attributes, {@code #text}, else the name */
    public static String columnKey(TableColumn col) {
        return switch (col.getType()) {
            case ATTRIBUTE -> "@" + col.getName();
            case TEXT_CONTENT -> XmlGridRecord.TEXT_KEY;
            case CHILD_ELEMENT -> col.getName();
        };
    }

    /** @return the keys of this table's columns, in display order */
    public List<String> columnKeys() {
        List<String> keys = new ArrayList<>(columns.size());
        for (TableColumn col : columns) {
            keys.add(columnKey(col));
        }
        return keys;
    }

    /** Forgets every user-dragged column width ("Optimal widths" for tables not built yet). */
    public static void clearColumnWidthOverrides() {
        columnWidthOverrideCache.clear();
    }

    /**
     * Clears all caches. Call this when loading a new document.
     */
    public static void clearAllCaches() {
        columnOrderCache.clear();
        sortStateCache.clear();
        columnWidthOverrideCache.clear();
    }

    // ==================== Data ====================

    private final String elementName;
    private final List<GridRecord> records;
    private final List<TableColumn> columns = new ArrayList<>();
    /** The rows shown: every row that passes the column filters (all rows without filters). */
    private final List<TableRow> rows = new ArrayList<>();
    /** Every row of the table, in row order, filtered or not. */
    private final List<TableRow> allRows = new ArrayList<>();
    private final int depth;

    // ==================== Filter row ====================

    /** Whether the filter row is shown under the column headers (flipped: beside them). */
    private boolean filterRowShown = false;
    /** Column name → its parsed filter; only non-blank texts are kept. */
    private Map<String, ColumnFilter> columnFilters = Map.of();
    private final Runnable onLayoutChangedCallback;

    // ==================== Layout ====================

    private double x;
    private double y;
    private double width;
    private double height;

    /** Measurer + wrap width; the estimating default keeps the class toolkit-free. */
    private GridMetrics metrics = GridMetrics.estimated();
    /** False whenever column widths, row heights or cell layouts must be recomputed. */
    private boolean layoutValid = false;
    /** Row top offsets relative to the first data row; {@code rowTops[rows.size()]} = total. */
    private double[] rowTops = new double[]{0};
    /** Width of the row-number column (drawn column 0), measured in the layout pass. */
    private double rowNumberWidth = MIN_ROW_NUMBER_WIDTH;
    /** Whether rows and columns are shown flipped ("Flip Rows/Columns"). */
    private boolean flipped = false;
    /** Drawn-grid geometry (relative to the table origin), filled by the layout pass. */
    private double[] drawnColX = {0};
    private double[] drawnColW = {MIN_ROW_NUMBER_WIDTH};
    private double[] drawnRowTop = {0};
    private double[] drawnRowH = {ROW_HEIGHT};

    // ==================== State ====================

    private boolean selected = false;
    private boolean hovered = false;
    private int hoveredRowIndex = -1;
    private int hoveredColumnIndex = -1;
    private int selectedRowIndex = -1;

    // ==================== Sort State ====================

    private String sortedColumnName = null;  // Column currently sorted by (null = none)
    private boolean sortAscending = true;    // Sort direction (true = ascending, false = descending)

    // ==================== Property Change Support ====================

    private final PropertyChangeSupport pcs = new PropertyChangeSupport(this);

    // ==================== Column Definition ====================

    /**
     * Represents a column in the repeating elements table.
     *
     * <p>Each column corresponds to either an attribute or a first-level child element
     * of the repeating XML elements. The column stores its name, type, and current width.</p>
     */
    public static class TableColumn {
        /**
         * The name of the column (attribute name or child element name).
         */
        private final String name;

        /**
         * The type of this column (attribute, child element, or text content).
         */
        private final ColumnType type;

        /**
         * The current (effective) width of this column in pixels.
         */
        private double width;

        /** The width the content would like (unwrapped), for auto-fit and diagnostics. */
        private double contentWidth;

        /** A user-dragged width, or {@code null} for automatic sizing. */
        private Double userWidth;

        /**
         * Constructs a new TableColumn with the specified name and type.
         *
         * @param name the column name (attribute name or element name)
         * @param type the type of data this column represents
         */
        public TableColumn(String name, ColumnType type) {
            this.name = name;
            this.type = type;
            this.width = MIN_COLUMN_WIDTH;
        }

        /** @return the unwrapped content width (values, header, expanded sub-rows) */
        public double getContentWidth() {
            return contentWidth;
        }

        /** @return the user-dragged width, or {@code null} when sized automatically */
        public Double getUserWidth() {
            return userWidth;
        }

        /** @return whether a user-dragged width overrides automatic sizing */
        public boolean hasUserWidth() {
            return userWidth != null;
        }

        /**
         * Returns the name of this column.
         *
         * @return the column name
         */
        public String getName() {
            return name;
        }

        /**
         * Returns the type of this column.
         *
         * @return the column type
         */
        public ColumnType getType() {
            return type;
        }

        /**
         * Returns the current width of this column in pixels.
         *
         * @return the column width
         */
        public double getWidth() {
            return width;
        }

        /**
         * Sets the width of this column.
         *
         * @param width the new width in pixels
         */
        public void setWidth(double width) {
            this.width = width;
        }

        /**
         * Returns the display name for this column header.
         * Attribute columns are prefixed with "@" to distinguish them from elements.
         *
         * @return the display name (e.g., "@id" for attributes, "name" for elements)
         */
        public String getDisplayName() {
            return type == ColumnType.ATTRIBUTE ? "@" + name : name;
        }
    }

    /**
     * Enumeration of column types in the repeating elements table.
     *
     * <p>Columns can represent different types of XML data:</p>
     * <ul>
     *   <li>{@link #ATTRIBUTE} - Data from an element's attribute</li>
     *   <li>{@link #CHILD_ELEMENT} - Text content from a first-level child element</li>
     *   <li>{@link #TEXT_CONTENT} - Direct text content of the element</li>
     * </ul>
     */
    public enum ColumnType {
        /**
         * Column data comes from an XML attribute.
         */
        ATTRIBUTE,

        /**
         * Column data comes from the text content of a first-level child element.
         */
        CHILD_ELEMENT,

        /**
         * Column data comes from the direct text content of the element.
         */
        TEXT_CONTENT
    }

    // ==================== Row Definition ====================

    /**
     * Represents a single row in the repeating elements table.
     *
     * <p>Each row corresponds to one XML element from the repeating group.
     * The row stores the column values extracted from the element's attributes
     * and child elements, as well as any expanded child grids for complex content.</p>
     */
    public static class TableRow {
        /**
         * The model-agnostic record this row was built from.
         */
        private final GridRecord record;

        /**
         * Map of column names to their string values (the record's own map: every key of a record
         * is a column, so copying it per row only cost time and memory for large tables).
         */
        private final Map<String, String> values;

        /**
         * Map of column names to complex child nodes (nodes with nested structure).
         */
        private final Map<String, Object> complexChildren;

        /**
         * Display-only attribute summaries per column (e.g. {@code ccy=EUR} for
         * {@code <Amount ccy="EUR">…</Amount>}). Kept SEPARATE from {@link #values}
         * so cell editing still round-trips the bare text value.
         */
        private final Map<String, String> attributeSuffixes;

        /**
         * Whether this row is expanded to show additional details.
         */
        private boolean expanded = false;

        /**
         * Per-column measured layout: filled by the layout pass for rows whose cells may wrap,
         * else on the first {@link RepeatingElementsTable#getCellLayout} (a table of 680,000 records
         * laid out 3.4 million cells up front).
         */
        private final Map<String, CellLayout> cellLayouts = new HashMap<>(4);

        /** Measured value width per column index, from the last column pass (see {@link #fitsOneLine}). */
        private double[] valueWidths;

        /** Measured attribute-suffix width per column index ({@code -1}: no suffix), from the last column pass. */
        private double[] suffixWidths;

        /** Bit c set: column c (< 64) has a complex child (measured with the widths). */
        private long complexColumns;

        /** Whether a value has a line break (such a row never fits one line). */
        private boolean multiLine;

        /**
         * The text measurer {@link #valueWidths} and {@link #suffixWidths} were measured with
         * ({@code null}: not measured). The row's texts never change, so the widths stay valid
         * for the same measurer; a new table of the same columns takes them over.
         */
        private TextMeasurer measuredBy;

        /** The row height from the last layout pass; {@code -1} = needs layout. */
        private double layoutHeight = -1;

        /** The table this row belongs to (set by the table while building rows). */
        private RepeatingElementsTable owner;

        /** @return the measured layout of the given column's cell (after the table laid out) */
        public CellLayout getCellLayout(String columnName) {
            return cellLayouts.get(columnName);
        }

        /** @return the row height from the last layout pass, or -1 if not laid out */
        public double getLayoutHeight() {
            return layoutHeight;
        }

        /** Marks this row's cell layouts stale; the owning table re-lays out on next query. */
        public void invalidateLayout() {
            layoutHeight = -1;
            if (owner != null) {
                owner.invalidateLayout();
            }
        }

        /**
         * Constructs a new TableRow for the specified XML element.
         *
         * @param element the XML element this row represents
         */
        public TableRow(XmlElement element) {
            this(new XmlGridRecord(element));
        }

        /**
         * Constructs a new TableRow for the specified record.
         *
         * @param record the record this row represents
         */
        public TableRow(GridRecord record) {
            this.record = record;
            this.values = record.values();
            this.complexChildren = record.complexChildren();
            this.attributeSuffixes = record.attributeSuffixes();
        }

        /**
         * Returns the record this row was built from.
         *
         * @return the underlying record
         */
        public GridRecord getRecord() {
            return record;
        }

        /**
         * Returns the model node this row represents (XmlElement or JsonObject).
         *
         * @return the underlying model node
         */
        public Object getNode() {
            return record.node();
        }

        /**
         * Returns the XML element that this row represents.
         *
         * @return the underlying XML element, or {@code null} for non-XML records
         */
        public XmlElement getElement() {
            return record.node() instanceof XmlElement el ? el : null;
        }

        /**
         * Returns the map of column names to their string values.
         *
         * @return the values map
         */
        public Map<String, String> getValues() {
            return values;
        }

        /**
         * Returns the map of column names to complex child nodes.
         *
         * @return the complex children map
         */
        public Map<String, Object> getComplexChildren() {
            return complexChildren;
        }

        /**
         * @return the display-only attribute summary for a column (e.g. {@code ccy=EUR}),
         * or {@code null} when the cell's element has no attributes
         */
        public String getAttributeSuffix(String columnName) {
            return attributeSuffixes.get(columnName);
        }

        /** @return the attribute-summary map (the record's). */
        public Map<String, String> getAttributeSuffixes() {
            return attributeSuffixes;
        }

        /**
         * Returns the value for a specific column.
         *
         * @param columnName the name of the column
         * @return the value for the column, or empty string if not found
         */
        public String getValue(String columnName) {
            return values.getOrDefault(columnName, "");
        }

        /**
         * Checks if this row has a complex child element for the specified column.
         *
         * @param columnName the column name to check
         * @return true if the column contains a complex child element
         */
        public boolean hasComplexChild(String columnName) {
            return complexChildren.containsKey(columnName);
        }

        /**
         * Returns the complex child node for the specified column.
         *
         * @param columnName the column name
         * @return the complex child node, or null if not found
         */
        public Object getComplexChild(String columnName) {
            return complexChildren.get(columnName);
        }

        /**
         * Checks if this row is expanded to show additional details.
         *
         * @return true if the row is expanded
         */
        public boolean isExpanded() {
            return expanded;
        }

        /**
         * Sets the expansion state of this row.
         *
         * @param expanded true to expand, false to collapse
         */
        public void setExpanded(boolean expanded) {
            this.expanded = expanded;
        }

        // ==================== Cell Expansion State ====================

        /**
         * Tracks which columns have their complex cells expanded inline.
         */
        private Set<String> expandedColumns = Set.of(); // mutable from the first opened cell (few rows have one)

        /** The content of every opened complex cell, shown as a grid of its own. */
        private Map<String, GridBlock> cellGrids = Map.of(); // mutable from the first opened cell

        /**
         * Checks if a column's complex cell is expanded for this row.
         *
         * @param columnName the column name to check
         * @return true if the column is expanded
         */
        public boolean isColumnExpanded(String columnName) {
            return expandedColumns.contains(columnName);
        }

        /**
         * Toggles the expansion state of a complex cell in this row.
         * Lazily creates FlatRows for the complex child on first expansion.
         *
         * @param columnName the column name to toggle
         */
        public void toggleColumnExpanded(String columnName) {
            if (expandedColumns.contains(columnName)) {
                // The grid is kept: reopening the cell shows it as it was
                expandedColumns.remove(columnName);
            } else {
                if (expandedColumns.isEmpty()) {
                    expandedColumns = new HashSet<>();
                }
                expandedColumns.add(columnName);
                if (!cellGrids.containsKey(columnName) && complexChildren.containsKey(columnName)) {
                    CellGridFactory factory = owner != null ? owner.cellGridFactory : DEFAULT_CELL_GRIDS;
                    if (cellGrids.isEmpty()) {
                        cellGrids = new LinkedHashMap<>();
                    }
                    cellGrids.put(columnName, factory.create(owner, this, columnName));
                }
            }
            invalidateLayout();
        }

        /**
         * Returns every row of an expanded complex cell (visible or not).
         *
         * @param columnName the column name
         * @return the cell's rows, or an empty list if not expanded
         */
        public List<FlatRow> getExpandedCellRows(String columnName) {
            GridBlock grid = getCellGrid(columnName);
            return grid == null ? List.of() : grid.rows();
        }

        /** @return the grid of an expanded complex cell, or {@code null} when the cell is closed */
        public GridBlock getCellGrid(String columnName) {
            return expandedColumns.contains(columnName) ? cellGrids.get(columnName) : null;
        }

        /** @return the grids of this row's opened cells, by column name */
        public Map<String, GridBlock> getCellGrids() {
            if (expandedColumns.isEmpty()) {
                return Map.of();
            }
            Map<String, GridBlock> open = new LinkedHashMap<>();
            for (String column : expandedColumns) {
                GridBlock grid = cellGrids.get(column);
                if (grid != null) {
                    open.put(column, grid);
                }
            }
            return Collections.unmodifiableMap(open);
        }

        /** @return the table this row belongs to, or {@code null} */
        public RepeatingElementsTable getOwner() {
            return owner;
        }

        /**
         * Returns the set of currently expanded column names.
         *
         * @return the set of expanded column names
         */
        public Set<String> getExpandedColumns() {
            return expandedColumns;
        }

    }

    // ==================== Constructor ====================

    /**
     * Constructs a new RepeatingElementsTable for a group of repeating XML elements.
     *
     * <p>The constructor analyzes the structure of all elements to determine columns,
     * builds table rows from the elements, calculates optimal column widths, and
     * restores any previously saved sort state from the cache.</p>
     *
     * @param elementName             the common name of all elements in this table
     * @param elements                the list of XML elements to display in the table
     * @param depth                   the nesting depth of this table
     * @param onLayoutChangedCallback callback to invoke when the layout changes
     */
    public RepeatingElementsTable(String elementName, List<XmlElement> elements,
                                   int depth, Runnable onLayoutChangedCallback) {
        this(elementName, elements, depth, onLayoutChangedCallback, null);
    }

    /**
     * Creates a table that takes over what is still valid from the table it replaces (the grid
     * rebuilds its rows after every edit and sort): the record of every element whose subtree is
     * unchanged, and, while the columns are the same, its measured cell widths. A sort or a cell
     * edit in a table of 680,000 records then re-analyses and re-measures only the changed rows.
     *
     * @param elementName             the common tag name
     * @param elements                the repeating elements, in document order
     * @param depth                   the nesting depth of the owning row
     * @param onLayoutChangedCallback callback to invoke when the layout changes
     * @param previous                the table this one replaces (same parent and name), or {@code null}
     */
    public RepeatingElementsTable(String elementName, List<XmlElement> elements, int depth,
                                  Runnable onLayoutChangedCallback, RepeatingElementsTable previous) {
        this(elementName, Kept.of(elements, previous), depth, onLayoutChangedCallback);
    }

    private RepeatingElementsTable(String elementName, Kept kept, int depth, Runnable onLayoutChangedCallback) {
        this(elementName, kept.records(), depth, onLayoutChangedCallback, true);
        inheritMeasurements(kept);
    }

    /**
     * The records of a table that replaces {@code previous}, with the predecessor's row per index
     * ({@code null} where the element is new). The rows are matched by position first (a cell
     * edit keeps every position); only a reordered group (a sort) needs a lookup by element.
     */
    private record Kept(List<GridRecord> records, TableRow[] previousRows, RepeatingElementsTable previous) {

        static Kept of(List<XmlElement> elements, RepeatingElementsTable previous) {
            int n = elements.size();
            TableRow[] old = new TableRow[n];
            if (previous != null) {
                List<TableRow> before = previous.allRows;
                boolean moved = false;
                for (int i = 0; i < n; i++) {
                    if (i < before.size() && before.get(i).record.node() == elements.get(i)) {
                        old[i] = before.get(i);
                    } else {
                        moved = true;
                    }
                }
                if (moved) {
                    Map<Object, TableRow> byNode = new java.util.IdentityHashMap<>(before.size());
                    for (TableRow row : before) {
                        byNode.put(row.record.node(), row);
                    }
                    for (int i = 0; i < n; i++) {
                        if (old[i] == null) {
                            old[i] = byNode.get(elements.get(i));
                        }
                    }
                }
            }
            GridRecord[] records = new GridRecord[n];
            java.util.function.IntConsumer analyse = i -> {
                TableRow row = old[i];
                records[i] = row != null && row.record instanceof XmlGridRecord xml && xml.isCurrent()
                        ? xml : new XmlGridRecord(elements.get(i));
            };
            if (n >= PARALLEL_RECORDS) {
                java.util.stream.IntStream.range(0, n).parallel().forEach(analyse);
            } else {
                for (int i = 0; i < n; i++) {
                    analyse.accept(i);
                }
            }
            return new Kept(new ArrayList<>(Arrays.asList(records)), old, previous);
        }
    }

    /**
     * Creates a table over model-agnostic records (used by the JSON grid for arrays of
     * objects; the XML grid goes through the {@code List<XmlElement>} constructor).
     *
     * @param name                    the common name of the repeating group (tag name / property key)
     * @param records                 one record per repeating node, in document order
     * @param depth                   nesting depth of the owning row
     * @param onLayoutChangedCallback invoked when the table's layout changes (may be {@code null})
     * @return the new table
     */
    public static RepeatingElementsTable ofRecords(String name, List<? extends GridRecord> records,
                                                   int depth, Runnable onLayoutChangedCallback) {
        return new RepeatingElementsTable(name, new ArrayList<>(records), depth, onLayoutChangedCallback, true);
    }

    /**
     * From this many records on they are analysed in parallel (see {@link Kept#of}): on all cores
     * while the calling (FX) thread waits for the result, so nothing edits the model meanwhile and
     * the analysis only reads it (680,000 records took 2.5 s on one thread).
     */
    static final int PARALLEL_RECORDS = 10_000;

    /**
     * Takes over the measured widths of the rows that kept their record, when the columns are the
     * same (name and order) as in {@code previous}; the layout then measures only the other rows.
     */
    private void inheritMeasurements(Kept kept) {
        RepeatingElementsTable previous = kept.previous();
        if (previous == null || previous.columns.size() != columns.size()) {
            return;
        }
        for (int c = 0; c < columns.size(); c++) {
            if (!previous.columns.get(c).getName().equals(columns.get(c).getName())) {
                return;
            }
        }
        for (int i = 0; i < rows.size(); i++) {
            TableRow row = rows.get(i);
            TableRow old = kept.previousRows()[i];
            if (old != null && old.record == row.record && old.measuredBy != null) {
                row.valueWidths = old.valueWidths; // never written in place (see measure)
                row.suffixWidths = old.suffixWidths;
                row.multiLine = old.multiLine;
                row.complexColumns = old.complexColumns;
                row.measuredBy = old.measuredBy;
            }
        }
    }

    private RepeatingElementsTable(String elementName, List<GridRecord> records,
                                   int depth, Runnable onLayoutChangedCallback, boolean fromRecords) {
        this.elementName = elementName;
        this.records = records;
        this.depth = depth;
        this.onLayoutChangedCallback = onLayoutChangedCallback;

        analyzeStructure();
        buildRows();

        // Restore sort state and user column widths from the caches. The layout runs on the first
        // query: the grid replaces the estimated metrics right after building the table, so laying
        // out here was thrown away (seconds for a table of 680,000 records).
        restoreSortStateFromCache();
        restoreColumnWidthsFromCache();
    }

    // ==================== Structure Analysis ====================

    /**
     * Analyzes all elements to determine columns.
     * Columns come from: attributes + first-level child elements.
     *
     * <p>Column order is determined by merging the document order from all elements.
     * When different elements have different children, the unified column order
     * respects the relative position of each column within each element.</p>
     *
     * <p>Example: If Element1 has [A, C, D] and Element2 has [A, B, C, D, E],
     * the merged order will be [A, B, C, D, E] because B appears before C in Element2.</p>
     */
    private void analyzeStructure() {
        // Per-record column keys (document order) for merging, plus the union of keys
        // actually present so stale cached columns are dropped.
        // Distinct orders only, first occurrence first: merging an order that was merged before
        // changes nothing, and the records of a large table nearly all share one order.
        // XML records take over the first equal list, so the next rebuild (records are kept while
        // unchanged) finds the same list as the record before and skips it by identity.
        Map<List<String>, List<String>> distinctOrders = new LinkedHashMap<>();
        Set<String> presentKeys = new LinkedHashSet<>();
        Map<String, GridRecord> keyOwner = new HashMap<>();
        List<String> last = null;
        for (GridRecord record : records) {
            List<String> keys = record.columnKeys();
            if (keys == last) {
                continue; // nothing new: the same order as the record before
            }
            // Mostly the order of the record before: one list comparison (its strings are shared
            // instances, so equals stops at identity) instead of hashing the list
            List<String> shared = last != null && last.equals(keys) ? last : distinctOrders.get(keys);
            if (shared == null) {
                shared = List.copyOf(keys);
                distinctOrders.put(shared, shared);
                for (String key : keys) {
                    if (presentKeys.add(key)) {
                        keyOwner.put(key, record);
                    }
                }
            }
            if (record instanceof XmlGridRecord xml) {
                xml.shareColumnKeys(shared);
            }
            last = record.columnKeys();
        }

        // Check if we have a cached column order for this element type
        List<String> cachedOrder = columnOrderCache.get(elementName);

        // Merge all element orders into a unified order respecting document order
        List<String> mergedOrder = mergeColumnOrders(new ArrayList<>(distinctOrders.keySet()));

        List<String> finalOrder;
        if (cachedOrder != null) {
            // Use cached order for known columns, but insert new columns at correct positions
            finalOrder = mergeCachedWithNew(cachedOrder, mergedOrder);
        } else {
            // First time - use merged order
            finalOrder = mergedOrder;
        }

        for (String key : finalOrder) {
            GridRecord owner = keyOwner.get(key);
            if (owner != null) {
                columns.add(new TableColumn(owner.columnName(key), owner.columnType(key)));
            }
        }

        // Cache the column order for future rebuilds
        columnOrderCache.put(elementName, finalOrder);
    }

    /**
     * Merges column orders from multiple elements into a single unified order.
     *
     * <p>The algorithm respects the relative order of columns within each element.
     * When a new column is encountered, it is inserted at a position that maintains
     * its relative order to columns that are already in the merged list.</p>
     *
     * @param perElementOrders list of column orders, one per element
     * @return unified column order respecting document order from all elements
     */
    private List<String> mergeColumnOrders(List<List<String>> perElementOrders) {
        List<String> merged = new ArrayList<>();

        for (List<String> elementOrder : perElementOrders) {
            int insertPosition = 0;

            for (String colName : elementOrder) {
                int existingIndex = merged.indexOf(colName);

                if (existingIndex >= 0) {
                    // Column already exists - update insert position to after it
                    insertPosition = existingIndex + 1;
                } else {
                    // New column - find the best position to insert it
                    // Look for the next column in this element's order that's already in merged
                    int bestPosition = findBestInsertPosition(merged, elementOrder, colName, insertPosition);
                    merged.add(bestPosition, colName);
                    insertPosition = bestPosition + 1;
                }
            }
        }

        return merged;
    }

    /**
     * Finds the best position to insert a new column in the merged list.
     *
     * <p>This looks at the columns that come after the new column in the element's
     * order and finds where they are in the merged list. The new column should be
     * inserted before the first of these columns.</p>
     *
     * @param merged the current merged column list
     * @param elementOrder the column order from the current element
     * @param colName the column to insert
     * @param minPosition the minimum position (must be >= this)
     * @return the best position to insert the column
     */
    private int findBestInsertPosition(List<String> merged, List<String> elementOrder,
                                        String colName, int minPosition) {
        int colIndex = elementOrder.indexOf(colName);

        // Look for subsequent columns in the element order that already exist in merged
        for (int i = colIndex + 1; i < elementOrder.size(); i++) {
            String laterCol = elementOrder.get(i);
            int laterIndex = merged.indexOf(laterCol);
            if (laterIndex >= 0 && laterIndex >= minPosition) {
                // Found a later column - insert before it
                return laterIndex;
            }
        }

        // No later columns found - append at end (but at least at minPosition)
        return Math.max(minPosition, merged.size());
    }

    /**
     * Merges a cached column order with a newly computed order.
     *
     * <p>This preserves the cached order for existing columns (important for
     * maintaining sort stability) while inserting new columns at their
     * correct positions based on document order.</p>
     *
     * @param cachedOrder the previously cached column order
     * @param newOrder the newly computed order from current elements
     * @return merged order with new columns inserted at correct positions
     */
    private List<String> mergeCachedWithNew(List<String> cachedOrder, List<String> newOrder) {
        List<String> result = new ArrayList<>(cachedOrder);

        for (String colName : newOrder) {
            if (!result.contains(colName)) {
                // New column - find correct position based on newOrder
                int insertPos = findInsertPositionFromNewOrder(result, newOrder, colName);
                result.add(insertPos, colName);
            }
        }

        return result;
    }

    /**
     * Finds where to insert a new column based on its position in the new order.
     *
     * @param result the current result list
     * @param newOrder the new order to use as reference
     * @param colName the column to insert
     * @return position to insert at
     */
    private int findInsertPositionFromNewOrder(List<String> result, List<String> newOrder, String colName) {
        int colIndex = newOrder.indexOf(colName);

        // Look for the first column after colName (in newOrder) that exists in result
        for (int i = colIndex + 1; i < newOrder.size(); i++) {
            String laterCol = newOrder.get(i);
            int laterIndex = result.indexOf(laterCol);
            if (laterIndex >= 0) {
                return laterIndex;
            }
        }

        // Look for the last column before colName (in newOrder) that exists in result
        for (int i = colIndex - 1; i >= 0; i--) {
            String earlierCol = newOrder.get(i);
            int earlierIndex = result.indexOf(earlierCol);
            if (earlierIndex >= 0) {
                return earlierIndex + 1;
            }
        }

        // No reference points - append at end
        return result.size();
    }

    /**
     * Builds table rows from the records: cell values, display-only attribute suffixes and
     * complex (expandable) children are copied for every column the record provides.
     */
    private void buildRows() {
        int n = records.size();
        if (n >= PARALLEL_RECORDS) {
            // 680,000 rows built again after every cell edit: allocated on all cores
            TableRow[] built = new TableRow[n];
            java.util.stream.IntStream.range(0, n).parallel().forEach(i -> {
                TableRow row = new TableRow(records.get(i));
                row.owner = this;
                built[i] = row;
            });
            allRows.addAll(Arrays.asList(built));
            rows.addAll(allRows);
            return;
        }
        for (GridRecord record : records) {
            TableRow row = new TableRow(record);
            row.owner = this;
            allRows.add(row);
        }
        rows.addAll(allRows);
    }


    // ==================== Layout ====================

    /**
     * The measured layout of one table cell.
     *
     * @param summary          the cell's (wrapped) summary text
     * @param suffixOnNewLine  whether the attribute suffix did not fit after the last summary line
     * @param suffixX          x offset of the suffix relative to the cell text start (when inline)
     * @param suffix           the laid-out attribute suffix (one line when inline, wrapped when on
     *                         its own lines), or {@code null} when the cell has none
     * @param summaryHeight    height of the summary block including the suffix lines, if any
     * @param grid             the opened cell's content (laid out), or {@code null} when the cell is closed
     * @param height           total cell height (summary + the grid)
     */
    public record CellLayout(TextBlock summary, boolean suffixOnNewLine, double suffixX, TextBlock suffix,
                             double summaryHeight, GridBlock grid, double height) {
    }

    /**
     * Replaces the metrics (measurer + wrap width) and re-lays out on next query.
     *
     * @param metrics the metrics to use
     */
    public void setMetrics(GridMetrics metrics) {
        if (metrics != null && metrics != this.metrics) {
            this.metrics = metrics;
            for (TableRow row : allRows) {
                for (GridBlock grid : row.cellGrids.values()) {
                    grid.invalidate(); // measured with the old metrics
                }
            }
            invalidateLayout();
        }
    }

    /** @return the metrics this table lays out with */
    public GridMetrics getMetrics() {
        return metrics;
    }

    /**
     * Marks column widths, row heights and cell layouts stale, and — for a table inside an opened
     * cell — the grid holding it.
     */
    public void invalidateLayout() {
        layoutValid = false;
        if (parentInvalidator != null) {
            parentInvalidator.run();
        }
    }

    // ==================== Opened cells (nested grids) ====================

    /** Builds the grid of an opened cell. */
    @FunctionalInterface
    public interface CellGridFactory {
        /**
         * @param table  the table (may be {@code null} for a row without one)
         * @param row    the table row
         * @param column the opened column
         * @return the cell's grid
         */
        GridBlock create(RepeatingElementsTable table, TableRow row, String column);
    }

    /** Without a canvas: the cell's rows as the record flattens them, collapsed descendants hidden. */
    static final CellGridFactory DEFAULT_CELL_GRIDS = (table, row, column) -> {
        List<FlatRow> cellRows = row.getRecord().flattenComplexChild(column);
        FlatRow.applyVisibility(cellRows);
        return new GridBlock(cellRows, row, column);
    };

    private CellGridFactory cellGridFactory = DEFAULT_CELL_GRIDS;
    /** Measures the rows of opened cells; the canvas replaces it with its own. */
    private GridBlockLayout.Measure cellMeasure = new EstimatingMeasure();
    /** The grid row this table is the embedded table of (null when unknown, e.g. in unit tests). */
    private FlatRow ownerRow;
    /** Run when this table's layout changes: invalidates the grid holding the owner row. */
    private Runnable parentInvalidator;

    /** @param factory builds the grids of opened cells ({@code null} = the default) */
    public void setCellGridFactory(CellGridFactory factory) {
        this.cellGridFactory = factory != null ? factory : DEFAULT_CELL_GRIDS;
    }

    /** @param measure measures the rows of opened cells ({@code null} = estimate with the table's metrics) */
    public void setCellMeasure(GridBlockLayout.Measure measure) {
        this.cellMeasure = measure != null ? measure : new EstimatingMeasure();
        for (TableRow row : allRows) {
            row.cellGrids.values().forEach(GridBlock::invalidate);
        }
        invalidateLayout();
    }

    /** @return how the rows of opened cells are measured */
    GridBlockLayout.Measure getCellMeasure() {
        return cellMeasure;
    }

    /** @param ownerRow the grid row this table belongs to */
    public void setOwnerRow(FlatRow ownerRow) {
        this.ownerRow = ownerRow;
    }

    /** @return the grid row this table belongs to, or {@code null} */
    public FlatRow getOwnerRow() {
        return ownerRow;
    }

    /** @param parentInvalidator run when this table's layout changes ({@code null} = nothing) */
    public void setParentInvalidator(Runnable parentInvalidator) {
        this.parentInvalidator = parentInvalidator;
    }

    /** Measures cell rows with the table's metrics alone (no formulas, previews or decorations). */
    private final class EstimatingMeasure implements GridBlockLayout.Measure {
        @Override
        public GridMetrics metrics() {
            return metrics;
        }

        @Override
        public double labelWidth(FlatRow row) {
            double w = row.getLabel() == null ? 0 : metrics.width(row.getLabel(), GridFont.ROW_BOLD);
            if (row.getInstanceIndex() > 0) {
                w += GridMetrics.CHILD_COUNT_GAP + metrics.width("<" + row.getInstanceIndex() + ">", GridFont.SMALL);
            }
            if (row.isExpandable()) {
                w += GridMetrics.CHILD_COUNT_GAP + metrics.width("(" + row.getChildCount() + ")", GridFont.SMALL);
            }
            return w;
        }

        @Override
        public GridModelAdapter.FormulaView formula(FlatRow row) {
            return null;
        }

        @Override
        public String leafValueText(FlatRow row) {
            return row.getValue();
        }

        @Override
        public String preview(FlatRow row) {
            return null;
        }

        @Override
        public Double nameColumnOverride(FlatRow parent) {
            return null;
        }

        @Override
        public double availableWidth() {
            return Double.MAX_VALUE;
        }
    }

    /**
     * Runs the layout pass if the table is stale. Rows invalidate the table through their
     * back-reference, so this is an O(1) flag check (it runs once per cell per render).
     */
    private void ensureLayout() {
        if (!layoutValid && !layingOut) {
            layingOut = true; // a query from inside the pass (an opened cell's grid) reads the current state
            try {
                layout();
            } finally {
                layingOut = false;
            }
        }
    }

    /** True while {@link #layout()} runs. */
    private boolean layingOut;

    /**
     * The layout pass: measured column widths (content-driven, capped at the wrap
     * width for values, user overrides win), then per-cell wrapped text blocks and
     * row heights, then the table's width/height.
     */
    private void layout() {
        GridMetrics m = metrics;
        double pad2 = CELL_PADDING * 2;
        double maxValueColumn = m.wrapWidth() + pad2;

        // -- Measure the rows not measured with this measurer yet (texts never change per row) --
        for (TableRow row : allRows) {
            if (row.measuredBy != m.measurer() || row.valueWidths == null
                    || row.valueWidths.length != columns.size()) {
                measure(row, m);
            }
        }

        // -- Column pass: content-driven logical column widths (user overrides win) --
        for (TableColumn col : columns) {
            String name = col.getName();
            // Header = type icon + name + sort arrow zone (always reserved: sorting keeps the width)
            double headerWidth = HEADER_ICON_WIDTH + m.width(name, GridFont.ROW_BOLD) + SORT_ZONE + pad2
                    + filterMarkWidth(name);
            if (filterRowShown && !flipped) {
                // the filter cell shows its whole text (the field grows while typing anyway)
                ColumnFilter filter = columnFilters.get(name);
                if (filter != null) {
                    headerWidth = Math.max(headerWidth, m.width(filter.text(), GridFont.ROW) + pad2 + 8);
                }
            }
            double contentWidth = 0;
            double maxGridWidth = 0;

            int c = columns.indexOf(col);
            for (TableRow row : allRows) {
                // = cellContentWidth, from the measured parts
                double cw = row.valueWidths[c];
                if (hasComplex(row, c, name)) {
                    cw += GridMetrics.COMPLEX_ARROW_OFFSET;
                }
                if (row.suffixWidths[c] >= 0) {
                    cw += GridMetrics.SUFFIX_GAP + row.suffixWidths[c];
                }
                contentWidth = Math.max(contentWidth, cw + pad2);
                GridBlock grid = !row.expandedColumns.isEmpty() && row.isColumnExpanded(name)
                        ? row.getCellGrid(name) : null;
                if (grid != null) {
                    maxGridWidth = Math.max(maxGridWidth, grid.geometry(cellMeasure).width());
                }
            }
            contentWidth = Math.max(contentWidth, pad2 + maxGridWidth);

            col.contentWidth = contentWidth;
            // Values are capped at the wrap width (they wrap); an opened cell's grid never is (its
            // values wrap inside it already).
            double natural = Math.max(
                    Math.max(MIN_COLUMN_WIDTH, headerWidth),
                    Math.max(Math.min(contentWidth, maxValueColumn), pad2 + maxGridWidth));
            col.setWidth(col.userWidth != null ? Math.max(col.userWidth, MIN_COLUMN_WIDTH) : natural);
        }

        rowNumberWidth = Math.max(MIN_ROW_NUMBER_WIDTH,
                m.width(String.valueOf(allRows.size()), GridFont.SMALL) + pad2);

        if (flipped) {
            layoutFlipped(m, pad2, maxValueColumn);
        } else {
            layoutStandard(m);
        }
        layoutValid = true;
    }

    /**
     * Measures the value and attribute-suffix width of every cell of the row into new arrays (a
     * table that took them over from its predecessor may still share the old ones).
     */
    private void measure(TableRow row, GridMetrics m) {
        double[] valueWidths = new double[columns.size()];
        double[] suffixWidths = new double[columns.size()];
        boolean multiLine = false;
        long complex = 0;
        for (int c = 0; c < columns.size(); c++) {
            String name = columns.get(c).getName();
            if (c < 64 && !row.complexChildren.isEmpty() && row.hasComplexChild(name)) {
                complex |= 1L << c;
            }
            String value = row.getValue(name);
            valueWidths[c] = m.width(value, GridFont.ROW);
            multiLine |= value.indexOf('\n') >= 0;
            String suffix = row.attributeSuffixes.isEmpty() ? null : row.getAttributeSuffix(name);
            suffixWidths[c] = suffix != null && !suffix.isEmpty() ? m.width(suffix, GridFont.ROW) : -1;
        }
        row.valueWidths = valueWidths;
        row.suffixWidths = suffixWidths;
        row.multiLine = multiLine;
        row.complexColumns = complex;
        row.measuredBy = m.measurer();
    }

    /** @return whether the measured row's column {@code c} has a complex child (bit mask up to 64 columns) */
    private static boolean hasComplex(TableRow row, int c, String name) {
        return c < 64 ? (row.complexColumns & (1L << c)) != 0
                : !row.complexChildren.isEmpty() && row.hasComplexChild(name);
    }

    /** @return the unwrapped width of a cell's content: value, complex-cell arrow and attribute suffix */
    private double cellContentWidth(TableRow row, String name, GridMetrics m) {
        double w = m.width(row.getValue(name), GridFont.ROW);
        if (row.hasComplexChild(name)) {
            w += GridMetrics.COMPLEX_ARROW_OFFSET;
        }
        String suffix = row.getAttributeSuffix(name);
        if (suffix != null && !suffix.isEmpty()) {
            w += GridMetrics.SUFFIX_GAP + m.width(suffix, GridFont.ROW);
        }
        return w;
    }

    /**
     * Standard orientation: drawn row 0 is the column-header row, drawn rows 1..n the data
     * rows; drawn column 0 numbers the rows, drawn columns 1..m are the logical columns.
     */
    private void layoutStandard(GridMetrics m) {
        rowTops = new double[rows.size() + 1];
        double top = 0;
        double oneLine = Math.max(ROW_HEIGHT, GridMetrics.rowHeight(1));
        for (int r = 0; r < rows.size(); r++) {
            TableRow row = rows.get(r);
            row.cellLayouts.clear();
            double rowHeight = ROW_HEIGHT;
            if (fitsOneLine(row)) {
                rowHeight = oneLine; // cells laid out on first use (getCellLayout)
            } else {
                for (TableColumn col : columns) {
                    CellLayout cell = layoutCell(row, col, m, col.getWidth());
                    row.cellLayouts.put(col.getName(), cell);
                    rowHeight = Math.max(rowHeight, cell.height());
                }
            }
            row.layoutHeight = rowHeight;
            rowTops[r] = top;
            top += rowHeight;
        }
        rowTops[rows.size()] = top;

        drawnColX = new double[columns.size() + 1];
        drawnColW = new double[columns.size() + 1];
        drawnColW[0] = rowNumberWidth;
        for (int c = 0; c < columns.size(); c++) {
            drawnColX[c + 1] = drawnColX[c] + drawnColW[c];
            drawnColW[c + 1] = columns.get(c).getWidth();
        }
        int lead = headerRows();
        drawnRowTop = new double[rows.size() + lead];
        drawnRowH = new double[rows.size() + lead];
        for (int h = 0; h < lead; h++) {
            drawnRowTop[h] = h * ROW_HEIGHT;
            drawnRowH[h] = ROW_HEIGHT;
        }
        for (int r = 0; r < rows.size(); r++) {
            drawnRowTop[r + lead] = headerHeight() + rowTops[r];
            drawnRowH[r + lead] = rows.get(r).layoutHeight;
        }
        this.width = drawnColX[columns.size()] + drawnColW[columns.size()];
        this.height = headerHeight() + top;
    }

    /**
     * Flipped orientation ("Flip Rows/Columns"): drawn column 0 holds the column
     * headers, drawn columns 1..n the records (one per logical row, numbered in drawn row 0);
     * drawn rows 1..m are the logical columns. Each record gets its own width (its widest
     * cell, capped at the wrap width); each logical column's drawn row is as tall as its
     * tallest cell.
     */
    private void layoutFlipped(GridMetrics m, double pad2, double maxValueColumn) {
        int n = rows.size();
        int cols = columns.size();

        // Drawn column 0: the header column
        double headerCol = MIN_ROW_NUMBER_WIDTH;
        for (TableColumn col : columns) {
            headerCol = Math.max(headerCol,
                    HEADER_ICON_WIDTH + m.width(col.getName(), GridFont.ROW_BOLD) + SORT_ZONE + pad2
                            + filterMarkWidth(col.getName()));
        }
        int lead = headerRows();
        drawnColX = new double[n + lead];
        drawnColW = new double[n + lead];
        drawnColW[0] = headerCol;
        if (lead > 1) {
            // the filter column: wide enough for the longest filter text
            double filterCol = FILTER_COLUMN_WIDTH;
            for (ColumnFilter filter : columnFilters.values()) {
                filterCol = Math.max(filterCol, Math.min(m.width(filter.text(), GridFont.ROW) + pad2, maxValueColumn));
            }
            drawnColX[1] = headerCol;
            drawnColW[1] = filterCol;
        }
        for (int r = 0; r < n; r++) {
            TableRow row = rows.get(r);
            double w = Math.max(MIN_COLUMN_WIDTH, m.width(String.valueOf(r + 1), GridFont.SMALL) + pad2);
            for (TableColumn col : columns) {
                w = Math.max(w, Math.min(cellContentWidth(row, col.getName(), m) + pad2, maxValueColumn));
                GridBlock grid = row.isColumnExpanded(col.getName()) ? row.getCellGrid(col.getName()) : null;
                if (grid != null) {
                    w = Math.max(w, pad2 + grid.geometry(cellMeasure).width());
                }
            }
            drawnColX[r + lead] = drawnColX[r + lead - 1] + drawnColW[r + lead - 1];
            drawnColW[r + lead] = w;
        }

        // Cells laid out at their record's width; drawn row per logical column
        drawnRowTop = new double[cols + 1];
        drawnRowH = new double[cols + 1];
        drawnRowH[0] = ROW_HEIGHT;
        for (TableRow row : rows) {
            row.cellLayouts.clear();
            row.layoutHeight = ROW_HEIGHT;
        }
        double top = ROW_HEIGHT;
        for (int c = 0; c < cols; c++) {
            TableColumn col = columns.get(c);
            double rowHeight = ROW_HEIGHT;
            for (int r = 0; r < n; r++) {
                TableRow row = rows.get(r);
                CellLayout cell = layoutCell(row, col, m, drawnColW[r + lead]);
                row.cellLayouts.put(col.getName(), cell);
                rowHeight = Math.max(rowHeight, cell.height());
                row.layoutHeight = Math.max(row.layoutHeight, cell.height());
            }
            drawnRowTop[c + 1] = top;
            drawnRowH[c + 1] = rowHeight;
            top += rowHeight;
        }
        // Logical row tops are meaningless when flipped; keep them consistent for callers
        rowTops = new double[n + 1];
        for (int r = 0; r < n; r++) {
            rowTops[r + 1] = rowTops[r] + rows.get(r).layoutHeight;
        }
        this.width = drawnColX[n + lead - 1] + drawnColW[n + lead - 1];
        this.height = top;
    }

    private CellLayout layoutCell(TableRow row, TableColumn col, GridMetrics m, double cellWidth) {
        String name = col.getName();
        boolean complex = row.hasComplexChild(name);
        double textAvail = Math.max(GridMetrics.MIN_TEXT_WIDTH,
                cellWidth - CELL_PADDING * 2 - (complex ? GridMetrics.COMPLEX_ARROW_OFFSET : 0));
        TextBlock summary = TextBlock.of(m, row.getValue(name), GridFont.ROW, textAvail);

        boolean suffixOnNewLine = false;
        double suffixX = 0;
        TextBlock suffixBlock = null;
        double summaryHeight = summary.height();
        String suffix = row.getAttributeSuffix(name);
        if (suffix != null && !suffix.isEmpty()) {
            double lastLineWidth = m.width(summary.lastLine(), GridFont.ROW);
            double suffixWidth = m.width(suffix, GridFont.ROW);
            if (lastLineWidth + GridMetrics.SUFFIX_GAP + suffixWidth <= textAvail) {
                suffixX = lastLineWidth + GridMetrics.SUFFIX_GAP;
                suffixBlock = new TextBlock(List.of(suffix), suffixWidth, GridMetrics.ROW_HEIGHT);
            } else {
                // Own line(s) below the value, wrapped like the value itself.
                suffixOnNewLine = true;
                suffixBlock = TextBlock.of(m, suffix, GridFont.ROW, textAvail);
                summaryHeight += suffixBlock.lineCount() * GridMetrics.LINE_HEIGHT;
            }
        }

        GridBlock grid = row.isColumnExpanded(name) ? row.getCellGrid(name) : null;
        double gridHeight = grid != null ? grid.geometry(cellMeasure).totalHeight() : 0;
        return new CellLayout(summary, suffixOnNewLine, suffixX, suffixBlock, summaryHeight, grid,
                summaryHeight + gridHeight);
    }

    /**
     * @param row        a row of this table
     * @param columnName a column name
     * @return the measured layout of that cell (lays out first if stale)
     */
    public CellLayout getCellLayout(TableRow row, String columnName) {
        ensureLayout();
        CellLayout layout = row.getCellLayout(columnName);
        if (layout == null && !flipped && row.owner == this) {
            TableColumn col = getColumn(columnName);
            if (col != null) {
                layout = layoutCell(row, col, metrics, col.getWidth());
                row.cellLayouts.put(columnName, layout);
            }
        }
        return layout;
    }

    /**
     * @return whether every cell of {@code row} shows on one line at its column's width, by the very
     *         comparisons {@link #layoutCell} and {@link TextWrap} make (value width against the text
     *         width, then value + gap + suffix). Such a row is one line high, so its cells need not be
     *         wrapped in the layout pass.
     */
    private boolean fitsOneLine(TableRow row) {
        if (row.valueWidths == null || row.valueWidths.length != columns.size() || row.multiLine) {
            return false;
        }
        boolean anyExpanded = !row.expandedColumns.isEmpty();
        for (int c = 0; c < columns.size(); c++) {
            TableColumn col = columns.get(c);
            String name = col.getName();
            if (anyExpanded && row.isColumnExpanded(name)) {
                return false;
            }
            double textAvail = Math.max(GridMetrics.MIN_TEXT_WIDTH, col.getWidth() - CELL_PADDING * 2
                    - (hasComplex(row, c, name) ? GridMetrics.COMPLEX_ARROW_OFFSET : 0));
            if (row.valueWidths[c] > textAvail) {
                return false;
            }
            double suffixWidth = row.suffixWidths[c];
            if (suffixWidth >= 0 && row.valueWidths[c] + GridMetrics.SUFFIX_GAP + suffixWidth > textAvail) {
                return false; // the suffix goes to a line of its own
            }
        }
        return true;
    }

    /**
     * Sets or clears a user-dragged column width. The value is floored at
     * {@link #MIN_COLUMN_WIDTH}, remembered per element name across rebuilds and
     * triggers a re-layout (text re-wraps to the new width).
     *
     * @param columnName the column
     * @param width      the new width, or {@code null} to return to automatic sizing
     */
    public void setColumnUserWidth(String columnName, Double width) {
        TableColumn col = getColumn(columnName);
        if (col == null) {
            return;
        }
        col.userWidth = width == null ? null : Math.max(width, MIN_COLUMN_WIDTH);
        Map<String, Double> overrides = columnWidthOverrideCache.computeIfAbsent(elementName, k -> new HashMap<>());
        if (col.userWidth == null) {
            overrides.remove(columnName);
            if (overrides.isEmpty()) {
                columnWidthOverrideCache.remove(elementName);
            }
        } else {
            overrides.put(columnName, col.userWidth);
        }
        invalidateLayout();
        ensureLayout();
    }

    /** Returns every column to automatic (content) width ("Optimal widths"). */
    public void clearUserWidths() {
        for (TableColumn col : columns) {
            col.userWidth = null;
        }
        columnWidthOverrideCache.remove(elementName);
        invalidateLayout();
        ensureLayout();
    }

    private void restoreColumnWidthsFromCache() {
        Map<String, Double> overrides = columnWidthOverrideCache.get(elementName);
        if (overrides == null) {
            return;
        }
        for (TableColumn col : columns) {
            Double w = overrides.get(col.getName());
            if (w != null) {
                col.userWidth = w;
            }
        }
    }

    /**
     * Re-runs the layout pass (column widths, row heights, cell text).
     */
    public void recalculateColumnWidths() {
        invalidateLayout();
        ensureLayout();
    }

    /**
     * @return the height of this table (lays out first if stale): the column-header row
     * plus all data rows
     */
    public double calculateHeight() {
        ensureLayout();
        return height;
    }

    /**
     * @param row a row of this table
     * @return the row's height (summary line plus wrapped lines and expanded sub-rows)
     */
    public double calculateRowHeight(TableRow row) {
        ensureLayout();
        return row.layoutHeight;
    }

    /**
     * @param rowIndex a row index
     * @return the row's top offset relative to the first data row
     */
    public double getRowTop(int rowIndex) {
        ensureLayout();
        return rowTops[Math.max(0, Math.min(rowIndex, rows.size()))];
    }

    /**
     * Gets the absolute Y position of a row's top edge (below the column header row).
     *
     * @param rowIndex the zero-based index of the row
     * @return the Y coordinate of the row's top edge in pixels
     */
    public double getRowY(int rowIndex) {
        return y + headerHeight() + getRowTop(rowIndex);
    }

    /**
     * Gets the row index at an absolute Y position.
     *
     * @param py the Y coordinate to test
     * @return the zero-based row index, or -1 if in the column header row or outside
     */
    public int getRowIndexAtY(double py) {
        return getRowIndexAtDataOffset(py - (y + headerHeight()));
    }

    /**
     * @param rel y relative to the top of the first data row
     * @return the zero-based row index at that offset, or -1 if outside the rows
     */
    public int getRowIndexAtDataOffset(double rel) {
        ensureLayout();
        if (rel < 0 || rel >= rowTops[rows.size()]) {
            return -1;
        }
        int lo = 0;
        int hi = rows.size() - 1;
        while (lo <= hi) {
            int mid = (lo + hi) >>> 1;
            if (rel < rowTops[mid]) {
                hi = mid - 1;
            } else if (rel >= rowTops[mid + 1]) {
                lo = mid + 1;
            } else {
                return mid;
            }
        }
        return -1;
    }

    /**
     * @param availableWidth unused (tables are never shrunk to fit; they scroll)
     * @return the table width (lays out first if stale)
     */
    public double calculateWidth(double availableWidth) {
        ensureLayout();
        return width;
    }

    /**
     * Finds the column whose right edge is within {@code tolerance} of {@code px}
     * (the drag handle for resizing).
     *
     * @param px        absolute x coordinate
     * @param tolerance hit tolerance in pixels
     * @return the column index whose right edge was hit, or -1
     */
    public int getColumnSeparatorAt(double px, double tolerance) {
        ensureLayout();
        if (flipped) {
            return -1; // record columns are sized to their content; no handles when flipped
        }
        double edge = x + rowNumberWidth;
        for (int i = 0; i < columns.size(); i++) {
            edge += columns.get(i).getWidth();
            if (Math.abs(px - edge) <= tolerance) {
                return i;
            }
        }
        return -1;
    }

    /**
     * Gets the total width of all columns combined.
     *
     * @return the sum of all column widths in pixels
     */
    public double getTotalColumnsWidth() {
        ensureLayout();
        double total = 0;
        for (TableColumn col : columns) {
            total += col.getWidth();
        }
        return total;
    }

    // ==================== Hit Testing ====================

    /**
     * Gets the column index at a given X coordinate.
     *
     * @param px the X coordinate to test
     * @return the zero-based column index, or -1 if outside column bounds
     */
    public int getColumnIndexAt(double px) {
        ensureLayout();
        double colX = x + rowNumberWidth;
        for (int i = 0; i < columns.size(); i++) {
            double nextX = colX + columns.get(i).getWidth();
            if (px >= colX && px < nextX) {
                return i;
            }
            colX = nextX;
        }
        return -1;
    }

    /**
     * Gets the X position of a column by its name.
     *
     * @param columnName the name of the column to find
     * @return the X coordinate of the column's left edge, or the default position if not found
     */
    public double getColumnX(String columnName) {
        ensureLayout();
        double colX = x + rowNumberWidth;
        for (TableColumn col : columns) {
            if (col.getName().equals(columnName)) {
                return colX;
            }
            colX += col.getWidth();
        }
        return x + rowNumberWidth;
    }

    /** @return the width of the row-number column (drawn column 0), after layout */
    public double getRowNumberColumnWidth() {
        ensureLayout();
        return rowNumberWidth;
    }

    // ==================== Drawn grid ====================
    //
    // The canvas renders and hit-tests the table only through the "drawn grid". Standard
    // orientation: drawn row 0 is the column-header row, drawn rows 1..n the data rows; drawn
    // column 0 numbers the rows (corner cell in the header row), drawn columns 1..m are the
    // logical columns. Flipped ("Flip Rows/Columns"): drawn column 0 holds the column
    // headers, drawn columns 1..n the numbered records, drawn rows 1..m the logical columns.
    // Only this mapping and the geometry arrays differ between the orientations.

    /** What a drawn cell shows. */
    public enum CellKind {
        /** The top-left corner cell (the flip toggle). */
        CORNER,
        /** The filter row's first cell (below the corner; flipped: beside it): clears the filters. */
        FILTER_CORNER,
        /** The filter cell of a logical column (row index -1). */
        FILTER,
        /** A column header cell. */
        COLUMN_HEADER,
        /** A row-number cell. */
        ROW_NUMBER,
        /** A data cell of a logical (row, column). */
        DATA
    }

    /**
     * A drawn cell: its kind and, for header/number/data cells, the logical row and column
     * it stands for ({@code -1} when not applicable).
     *
     * @param kind        the kind of cell
     * @param rowIndex    the logical data row (-1 for header cells)
     * @param columnIndex the logical column (-1 for row-number cells)
     */
    public record DrawnCell(CellKind kind, int rowIndex, int columnIndex) {
    }

    /**
     * The rectangle of a drawn cell.
     *
     * @param x      absolute x of the left edge
     * @param y      top edge relative to the table top
     * @param width  the width
     * @param height the height
     */
    public record CellRect(double x, double y, double width, double height) {
    }

    /** @return whether rows and columns are shown flipped */
    public boolean isFlipped() {
        return flipped;
    }

    /**
     * Shows the table with rows and columns flipped (or back): the logical columns become
     * the drawn rows and the records the drawn columns.
     *
     * @param flipped the orientation
     */
    public void setFlipped(boolean flipped) {
        if (this.flipped != flipped) {
            this.flipped = flipped;
            invalidateLayout();
        }
    }

    /** @return the number of drawn columns */
    public int drawnColumnCount() {
        ensureLayout();
        return drawnColW.length;
    }

    /** @return the number of drawn rows */
    public int drawnRowCount() {
        ensureLayout();
        return drawnRowH.length;
    }

    /**
     * @param dc a drawn column index
     * @return the absolute x of the drawn column's left edge
     */
    public double drawnColumnX(int dc) {
        ensureLayout();
        return x + drawnColX[Math.max(0, Math.min(dc, drawnColX.length - 1))];
    }

    /**
     * @param dc a drawn column index
     * @return the drawn column's width
     */
    public double drawnColumnWidth(int dc) {
        ensureLayout();
        return dc >= 0 && dc < drawnColW.length ? drawnColW[dc] : 0;
    }

    /**
     * @param dr a drawn row index
     * @return the drawn row's top edge relative to the table top
     */
    public double drawnRowTop(int dr) {
        ensureLayout();
        return drawnRowTop[Math.max(0, Math.min(dr, drawnRowTop.length - 1))];
    }

    /**
     * @param dr a drawn row index
     * @return the drawn row's height
     */
    public double drawnRowHeight(int dr) {
        ensureLayout();
        return dr >= 0 && dr < drawnRowH.length ? drawnRowH[dr] : 0;
    }

    /**
     * @param dr a drawn row index
     * @param dc a drawn column index
     * @return the cell drawn there
     */
    public DrawnCell cellAt(int dr, int dc) {
        int lead = headerRows();
        if (!flipped) {
            if (dr <= 0) {
                return dc <= 0 ? new DrawnCell(CellKind.CORNER, -1, -1)
                        : new DrawnCell(CellKind.COLUMN_HEADER, -1, dc - 1);
            }
            if (dr < lead) {
                return dc <= 0 ? new DrawnCell(CellKind.FILTER_CORNER, -1, -1)
                        : new DrawnCell(CellKind.FILTER, -1, dc - 1);
            }
            return dc <= 0 ? new DrawnCell(CellKind.ROW_NUMBER, dr - lead, -1)
                    : new DrawnCell(CellKind.DATA, dr - lead, dc - 1);
        }
        if (dc > 0 && dc < lead) {
            return dr <= 0 ? new DrawnCell(CellKind.FILTER_CORNER, -1, -1)
                    : new DrawnCell(CellKind.FILTER, -1, dr - 1);
        }
        if (dr <= 0) {
            return dc <= 0 ? new DrawnCell(CellKind.CORNER, -1, -1)
                    : new DrawnCell(CellKind.ROW_NUMBER, dc - lead, -1);
        }
        return dc <= 0 ? new DrawnCell(CellKind.COLUMN_HEADER, -1, dr - 1)
                : new DrawnCell(CellKind.DATA, dc - lead, dr - 1);
    }

    /**
     * @param columnIndex a logical column
     * @return the rectangle of that column's filter cell (only meaningful while the filter row is shown)
     */
    public CellRect filterCellRect(int columnIndex) {
        ensureLayout();
        int dr = flipped ? columnIndex + 1 : 1;
        int dc = flipped ? 1 : columnIndex + 1;
        return new CellRect(drawnColumnX(dc), drawnRowTop(dr), drawnColumnWidth(dc), drawnRowHeight(dr));
    }

    /**
     * @param rowIndex    a logical row
     * @param columnIndex a logical column
     * @return the rectangle of that data cell
     */
    public CellRect cellRect(int rowIndex, int columnIndex) {
        ensureLayout();
        int dr = flipped ? columnIndex + 1 : rowIndex + headerRows();
        int dc = flipped ? rowIndex + headerRows() : columnIndex + 1;
        return new CellRect(drawnColumnX(dc), drawnRowTop(dr), drawnColumnWidth(dc), drawnRowHeight(dr));
    }

    /**
     * @param px an absolute x
     * @return the drawn column at that x, or -1 outside the table
     */
    public int drawnColumnAt(double px) {
        ensureLayout();
        double rel = px - x;
        if (rel < 0) {
            return -1;
        }
        for (int dc = 0; dc < drawnColW.length; dc++) {
            if (rel < drawnColX[dc] + drawnColW[dc]) {
                return dc;
            }
        }
        return -1;
    }

    /**
     * @param relY a y relative to the table top
     * @return the drawn row at that y, or -1 outside the table
     */
    public int drawnRowAt(double relY) {
        ensureLayout();
        if (relY < 0) {
            return -1;
        }
        for (int dr = 0; dr < drawnRowH.length; dr++) {
            if (relY < drawnRowTop[dr] + drawnRowH[dr]) {
                return dr;
            }
        }
        return -1;
    }

    /**
     * @param dr a drawn row index
     * @param dc a drawn column index
     * @return the logical data row shown in that drawn cell, or {@code null} for header cells
     */
    public TableRow rowOfDrawn(int dr, int dc) {
        DrawnCell cell = cellAt(dr, dc);
        return cell.rowIndex() >= 0 && cell.rowIndex() < rows.size() ? rows.get(cell.rowIndex()) : null;
    }

    /**
     * Gets the width of a column by its name.
     *
     * @param columnName the name of the column to find
     * @return the width of the column in pixels, or {@link #MIN_COLUMN_WIDTH} if not found
     */
    public double getColumnWidth(String columnName) {
        ensureLayout();
        for (TableColumn col : columns) {
            if (col.getName().equals(columnName)) {
                return col.getWidth();
            }
        }
        return MIN_COLUMN_WIDTH;
    }

    // ==================== Visibility ====================

    /**
     * Tests if this table is visible within the given viewport bounds.
     *
     * <p>A table is considered visible if any part of it overlaps with the viewport.</p>
     *
     * @param viewportTop    the Y coordinate of the viewport's top edge
     * @param viewportBottom the Y coordinate of the viewport's bottom edge
     * @return true if the table is at least partially visible
     */
    public boolean isVisible(double viewportTop, double viewportBottom) {
        ensureLayout();
        double nodeTop = y;
        double nodeBottom = y + height;
        return nodeBottom >= viewportTop && nodeTop <= viewportBottom;
    }

    // ==================== Getters and Setters ====================

    /**
     * Returns the common name of all elements in this table.
     *
     * @return the element name
     */
    public String getElementName() {
        return elementName;
    }

    /**
     * Returns the list of XML elements displayed in this table.
     *
     * @return the list of elements
     */
    public List<XmlElement> getElements() {
        List<XmlElement> elements = new ArrayList<>(records.size());
        for (GridRecord record : records) {
            if (record.node() instanceof XmlElement el) {
                elements.add(el);
            }
        }
        return elements;
    }

    /**
     * Returns the records displayed in this table (one per repeating node).
     *
     * @return the records, in row order
     */
    public List<GridRecord> getRecords() {
        return records;
    }

    /**
     * Returns the model nodes displayed in this table (XmlElement / JsonObject).
     *
     * @return the nodes, in row order
     */
    public List<Object> getNodes() {
        List<Object> nodes = new ArrayList<>(records.size());
        for (GridRecord record : records) {
            nodes.add(record.node());
        }
        return nodes;
    }

    /**
     * Returns the number of elements in this table.
     *
     * @return the element count
     */
    public int getElementCount() {
        return records.size();
    }

    /**
     * Returns the list of columns in this table.
     *
     * @return the list of table columns
     */
    public List<TableColumn> getColumns() {
        ensureLayout(); // callers read the laid-out widths
        return columns;
    }

    /**
     * Returns the list of rows in this table.
     *
     * @return the list of table rows
     */
    public List<TableRow> getRows() {
        return rows;
    }

    /** @return every row of the table, also those the column filters hide, in row order */
    public List<TableRow> getAllRows() {
        return java.util.Collections.unmodifiableList(allRows);
    }

    // ==================== Filter row ====================

    /** @return whether the filter row is shown */
    public boolean isFilterRowShown() {
        return filterRowShown;
    }

    /**
     * Shows or hides the filter row. Hiding it keeps the filters (they still apply).
     *
     * @param shown whether to show it
     */
    public void setFilterRowShown(boolean shown) {
        if (filterRowShown != shown) {
            filterRowShown = shown;
            invalidateLayout();
        }
    }

    /** @return the number of drawn header rows (flipped: header columns) before the data: 1 or 2 */
    public int headerRows() {
        return filterRowShown ? 2 : 1;
    }

    /** Room for the funnel a header cell shows while its column filters rows. */
    public static final double FILTER_MARK_WIDTH = 16;

    /** @return the room the header of the column needs for its filter mark (0 without an active filter) */
    private double filterMarkWidth(String column) {
        ColumnFilter filter = columnFilters.get(column);
        return filter != null && filter.isActive() ? FILTER_MARK_WIDTH : 0;
    }

    /** @return the drawn rows that stick at the top while the table scrolls: header (+ filter row) */
    public int pinnedHeaderRows() {
        return flipped ? 1 : headerRows();
    }

    /** @return the height of the rows that stick at the top while the table scrolls */
    public double pinnedHeaderHeight() {
        return pinnedHeaderRows() * ROW_HEIGHT;
    }

    /** @return the height of the header area above the first data row (standard orientation) */
    public double headerHeight() {
        return flipped ? ROW_HEIGHT : headerRows() * ROW_HEIGHT;
    }

    /**
     * Replaces the column filters and shows only the rows that pass all of them.
     *
     * @param texts column name → filter text as typed (blank texts are ignored)
     */
    public void setColumnFilters(Map<String, String> texts) {
        Map<String, ColumnFilter> parsed = new LinkedHashMap<>();
        if (texts != null) {
            texts.forEach((column, text) -> {
                if (text != null && !text.isBlank()) {
                    parsed.put(column, ColumnFilter.parse(text));
                }
            });
        }
        Map<String, String> before = new LinkedHashMap<>();
        columnFilters.forEach((k, v) -> before.put(k, v.text()));
        Map<String, String> after = new LinkedHashMap<>();
        parsed.forEach((k, v) -> after.put(k, v.text()));
        if (before.equals(after)) {
            return;
        }
        columnFilters = Map.copyOf(parsed);
        List<TableRow> kept = filtered();
        if (!kept.equals(rows)) {
            rows.clear();
            rows.addAll(kept);
            hoveredRowIndex = -1;
            if (selectedRowIndex >= 0) {
                setSelectedRowIndex(-1);
            }
        }
        invalidateLayout();
    }

    /**
     * @param column a column name
     * @return the column's filter, or {@code null} when it has none
     */
    public ColumnFilter getColumnFilter(String column) {
        return columnFilters.get(column);
    }

    /** @return whether a column filter hides anything (a valid, non-blank filter exists) */
    public boolean hasActiveColumnFilters() {
        for (ColumnFilter filter : columnFilters.values()) {
            if (filter.isActive()) {
                return true;
            }
        }
        return false;
    }

    /** @return the rows that pass every column filter, in row order */
    private List<TableRow> filtered() {
        List<ColumnFilter> active = new ArrayList<>();
        List<String> names = new ArrayList<>();
        columnFilters.forEach((column, filter) -> {
            if (filter.isActive()) {
                names.add(column);
                active.add(filter);
            }
        });
        if (active.isEmpty()) {
            return allRows;
        }
        java.util.function.Predicate<TableRow> passes = row -> {
            for (int i = 0; i < active.size(); i++) {
                if (!active.get(i).test(row.getValue(names.get(i)))) {
                    return false;
                }
            }
            return true;
        };
        if (allRows.size() >= PARALLEL_RECORDS) {
            return allRows.parallelStream().filter(passes).toList(); // ordered: keeps the row order
        }
        List<TableRow> kept = new ArrayList<>();
        for (TableRow row : allRows) {
            if (passes.test(row)) {
                kept.add(row);
            }
        }
        return kept;
    }

    /**
     * Puts the rows into a new order after their elements were sorted in the model, without
     * rebuilding the table: records, measurements and cell layouts move with their rows, so only
     * the row positions are recomputed (a rebuild re-analysed and re-laid out every record).
     *
     * @param order the same rows (by identity) in their new order
     * @return {@code false} when {@code order} is not a permutation of the rows (nothing changed)
     */
    public boolean reorderRows(List<TableRow> order) {
        if (order.size() != allRows.size()) {
            return false;
        }
        java.util.Set<TableRow> present = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>(allRows.size()));
        present.addAll(allRows);
        for (TableRow row : order) {
            if (!present.remove(row)) {
                return false;
            }
        }
        allRows.clear();
        allRows.addAll(order);
        records.clear();
        for (TableRow row : allRows) {
            records.add(row.record);
        }
        rows.clear();
        rows.addAll(filtered());
        hoveredRowIndex = -1;
        if (selectedRowIndex >= 0) {
            setSelectedRowIndex(-1);
        }
        if (layoutValid && !flipped) {
            positionRows();
        } else {
            invalidateLayout();
        }
        return true;
    }

    /** Recomputes the row positions from the rows' laid-out heights (standard orientation, layout valid). */
    private void positionRows() {
        double top = 0;
        for (int r = 0; r < rows.size(); r++) {
            rowTops[r] = top;
            drawnRowTop[r + headerRows()] = headerHeight() + top;
            drawnRowH[r + headerRows()] = rows.get(r).layoutHeight;
            top += rows.get(r).layoutHeight;
        }
        rowTops[rows.size()] = top;
    }

    /**
     * Returns the nesting depth of this table.
     *
     * @return the depth level
     */
    public int getDepth() {
        return depth;
    }

    /**
     * Returns the X coordinate of this table.
     *
     * @return the X position in pixels
     */
    public double getX() {
        return x;
    }

    /**
     * Sets the X coordinate of this table.
     *
     * @param x the new X position in pixels
     */
    public void setX(double x) {
        this.x = x;
    }

    /**
     * Returns the Y coordinate of this table.
     *
     * @return the Y position in pixels
     */
    public double getY() {
        return y;
    }

    /**
     * Sets the Y coordinate of this table.
     *
     * @param y the new Y position in pixels
     */
    public void setY(double y) {
        this.y = y;
    }

    /**
     * Returns the width of this table.
     *
     * @return the width in pixels
     */
    public double getWidth() {
        ensureLayout();
        return width;
    }

    /**
     * Sets the width of this table.
     *
     * @param width the new width in pixels
     */
    public void setWidth(double width) {
        this.width = width;
    }

    /**
     * Returns the height of this table.
     *
     * @return the height in pixels
     */
    public double getHeight() {
        ensureLayout();
        return height;
    }

    /**
     * Sets the height of this table.
     *
     * @param height the new height in pixels
     */
    public void setHeight(double height) {
        this.height = height;
    }

    /**
     * Checks if this table is currently selected.
     *
     * @return true if selected
     */
    public boolean isSelected() {
        return selected;
    }

    /**
     * Sets the selection state of this table.
     * Fires a property change event for "selected".
     *
     * @param selected true to select, false to deselect
     */
    public void setSelected(boolean selected) {
        boolean old = this.selected;
        this.selected = selected;
        pcs.firePropertyChange("selected", old, selected);
    }

    /**
     * Checks if this table is currently hovered by the mouse.
     *
     * @return true if hovered
     */
    public boolean isHovered() {
        return hovered;
    }

    /**
     * Sets the hover state of this table.
     * Fires a property change event for "hovered".
     *
     * @param hovered true if mouse is over the table
     */
    public void setHovered(boolean hovered) {
        boolean old = this.hovered;
        this.hovered = hovered;
        pcs.firePropertyChange("hovered", old, hovered);
    }

    /**
     * Returns the index of the currently hovered row.
     *
     * @return the hovered row index, or -1 if no row is hovered
     */
    public int getHoveredRowIndex() {
        return hoveredRowIndex;
    }

    /**
     * Sets the index of the hovered row.
     *
     * @param index the row index, or -1 if no row is hovered
     */
    public void setHoveredRowIndex(int index) {
        this.hoveredRowIndex = index;
    }

    /**
     * Returns the index of the currently hovered column.
     *
     * @return the hovered column index, or -1 if no column is hovered
     */
    public int getHoveredColumnIndex() {
        return hoveredColumnIndex;
    }

    /**
     * Sets the index of the hovered column.
     *
     * @param index the column index, or -1 if no column is hovered
     */
    public void setHoveredColumnIndex(int index) {
        this.hoveredColumnIndex = index;
    }

    /**
     * Returns the index of the currently selected row.
     *
     * @return the selected row index, or -1 if no row is selected
     */
    public int getSelectedRowIndex() {
        return selectedRowIndex;
    }

    /**
     * Sets the index of the selected row.
     * Fires a property change event for "selectedRowIndex".
     *
     * @param index the row index to select, or -1 to deselect
     */
    public void setSelectedRowIndex(int index) {
        int old = this.selectedRowIndex;
        this.selectedRowIndex = index;
        pcs.firePropertyChange("selectedRowIndex", old, index);
    }

    // ==================== Sort State Accessors ====================

    /**
     * Returns the name of the column currently sorted by, or null if not sorted.
     *
     * @return the sorted column name, or null if the table is not sorted
     */
    public String getSortedColumnName() {
        return sortedColumnName;
    }

    /**
     * Returns true if sorting is ascending, false if descending.
     *
     * @return true for ascending sort order, false for descending
     */
    public boolean isSortAscending() {
        return sortAscending;
    }

    /**
     * Sets the sort state for this table.
     *
     * @param columnName the column to sort by (null to clear sorting)
     * @param ascending  true for ascending, false for descending
     */
    public void setSortState(String columnName, boolean ascending) {
        String oldColumn = this.sortedColumnName;
        boolean oldAscending = this.sortAscending;
        this.sortedColumnName = columnName;
        this.sortAscending = ascending;
        invalidateLayout(); // the sort marker widens the header

        // Persist to cache for survival across rebuilds
        if (columnName != null) {
            sortStateCache.put(elementName, new SortState(columnName, ascending));
        } else {
            sortStateCache.remove(elementName);
        }

        pcs.firePropertyChange("sortState",
            oldColumn + ":" + oldAscending,
            columnName + ":" + ascending);
    }

    /**
     * Clears the sort state.
     */
    public void clearSortState() {
        setSortState(null, true);
    }

    /**
     * Restores the sort state from the cache if available.
     * Called during table construction.
     */
    private void restoreSortStateFromCache() {
        SortState cached = sortStateCache.get(elementName);
        if (cached != null) {
            this.sortedColumnName = cached.columnName;
            this.sortAscending = cached.ascending;
        }
    }

    /**
     * Checks if the given column is the currently sorted column.
     *
     * @param columnName the column name to check
     * @return true if this column is sorted
     */
    public boolean isSortedBy(String columnName) {
        return columnName != null && columnName.equals(sortedColumnName);
    }

    /**
     * Returns the XML element of the currently selected row.
     *
     * @return the selected XML element, or null if no row is selected
     */
    public XmlElement getSelectedElement() {
        TableRow row = getSelectedRow();
        return row != null ? row.getElement() : null;
    }

    /**
     * Returns the currently selected table row.
     *
     * @return the selected row, or null if no row is selected
     */
    public TableRow getSelectedRow() {
        if (selectedRowIndex >= 0 && selectedRowIndex < rows.size()) {
            return rows.get(selectedRowIndex);
        }
        return null;
    }

    /**
     * Returns the model node of the currently selected row.
     *
     * @return the selected node, or null if no row is selected
     */
    public Object getSelectedNode() {
        TableRow row = getSelectedRow();
        return row != null ? row.getNode() : null;
    }

    /**
     * Toggles expansion of a complex cell.
     *
     * <p>When a complex cell is expanded, its child elements are displayed as
     * sub-rows within the cell, increasing the row height accordingly.</p>
     *
     * @param rowIndex   the zero-based index of the row
     * @param columnName the name of the column containing the complex cell
     * @return true if the cell was successfully toggled, false if the cell
     *         does not contain complex content or the row index is invalid
     */
    public boolean toggleCellExpansion(int rowIndex, String columnName) {
        if (rowIndex < 0 || rowIndex >= rows.size()) {
            return false;
        }

        TableRow row = rows.get(rowIndex);
        if (!row.hasComplexChild(columnName)) {
            return false;
        }

        row.toggleColumnExpanded(columnName);
        pcs.firePropertyChange("cellExpansion", null, columnName);

        // Notify layout change so the view can recalculate
        if (onLayoutChangedCallback != null) {
            onLayoutChangedCallback.run();
        }

        return true;
    }

    /**
     * Gets a column by its name.
     *
     * @param name the name of the column to find
     * @return the TableColumn with the specified name, or null if not found
     */
    public TableColumn getColumn(String name) {
        ensureLayout();
        for (TableColumn col : columns) {
            if (col.getName().equals(name)) {
                return col;
            }
        }
        return null;
    }

    /**
     * Gets a column by its index.
     *
     * @param index the zero-based index of the column
     * @return the TableColumn at the specified index, or null if index is out of bounds
     */
    public TableColumn getColumn(int index) {
        ensureLayout();
        if (index >= 0 && index < columns.size()) {
            return columns.get(index);
        }
        return null;
    }

    /**
     * Adds a property change listener to this table.
     *
     * <p>Listeners will be notified of changes to properties such as "expanded",
     * "selected", "hovered", "selectedRowIndex", "sortState", and "cellExpansion".</p>
     *
     * @param listener the listener to add
     */
    public void addPropertyChangeListener(PropertyChangeListener listener) {
        pcs.addPropertyChangeListener(listener);
    }

    /**
     * Removes a property change listener from this table.
     *
     * @param listener the listener to remove
     */
    public void removePropertyChangeListener(PropertyChangeListener listener) {
        pcs.removePropertyChangeListener(listener);
    }

    // ==================== Sorting Support ====================

    /**
     * Data types used for smart column sorting.
     *
     * <p>The data type determines how values are compared during sorting:</p>
     * <ul>
     *   <li>{@link #STRING} - Alphabetical comparison, case-insensitive</li>
     *   <li>{@link #NUMERIC} - Numeric comparison after parsing</li>
     *   <li>{@link #DATE} - Chronological comparison</li>
     * </ul>
     */
    public enum ColumnDataType {
        /**
         * String data type for alphabetical sorting (case-insensitive).
         */
        STRING,

        /**
         * Numeric data type for numerical sorting.
         */
        NUMERIC,

        /**
         * Date data type for chronological sorting.
         */
        DATE
    }

    /**
     * Checks if a column is sortable.
     * A column is sortable if none of its rows contain complex children for that column.
     *
     * @param columnName the column name to check
     * @return true if the column can be sorted
     */
    public boolean isColumnSortable(String columnName) {
        TableColumn col = getColumn(columnName);
        if (col == null) {
            return false;
        }

        // Attribute columns are always sortable (they are always simple values)
        if (col.getType() == ColumnType.ATTRIBUTE) {
            return true;
        }

        // TEXT_CONTENT is always sortable
        if (col.getType() == ColumnType.TEXT_CONTENT) {
            return true;
        }

        // For child element columns, check if any row has complex data
        for (TableRow row : allRows) {
            if (row.hasComplexChild(columnName)) {
                return false;
            }
        }
        return true;
    }

    /**
     * Detects the data type of values in a column for smart sorting.
     * Analyzes all non-empty values to determine if they are numeric, date, or string.
     *
     * @param columnName the column to analyze
     * @return the detected data type
     */
    public ColumnDataType detectColumnDataType(String columnName) {
        List<String> values = new ArrayList<>(allRows.size());
        for (TableRow row : allRows) {
            values.add(row.getValue(columnName));
        }
        return detectDataType(values);
    }

    /**
     * Detects the data type of a column from its values (NUMERIC when every non-empty value is a
     * number, DATE when every one looks like a date, STRING otherwise). Static and side-effect free,
     * so a sort can run it off the FX thread on values read beforehand.
     *
     * @param values the column's values (blank ones are skipped)
     * @return the detected data type
     */
    public static ColumnDataType detectDataType(List<String> values) {
        // One pass with early exits (a stream pipeline per type over 680,000 rows cost ~0.3 s)
        boolean any = false;
        boolean allNumeric = true;
        boolean allDates = true;
        for (String v : values) {
            if (v == null || v.trim().isEmpty()) {
                continue;
            }
            any = true;
            if (allNumeric && !isNumber(v)) {
                allNumeric = false;
            }
            if (!allNumeric && allDates && !looksLikeDate(v)) {
                allDates = false;
            }
            if (!allNumeric && !allDates) {
                return ColumnDataType.STRING;
            }
        }
        if (!any) {
            return ColumnDataType.STRING;
        }
        if (allNumeric) {
            return ColumnDataType.NUMERIC;
        }
        // allDates was checked only from the first non-number on: check the values before it
        for (String v : values) {
            if (v != null && !v.trim().isEmpty() && !looksLikeDate(v)) {
                return ColumnDataType.STRING;
            }
        }
        return ColumnDataType.DATE;
    }

    /** @return whether the text parses as a number (common thousands separators and spaces stripped) */
    private static boolean isNumber(String v) {
        try {
            Double.parseDouble(v.replace(",", "").replace(" ", "").trim());
            return true;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    /**
     * Checks if a string looks like a date.
     * Supports common formats: ISO 8601, yyyy-MM-dd, dd.MM.yyyy, MM/dd/yyyy
     */
    private static boolean looksLikeDate(String value) {
        if (value == null || value.trim().isEmpty()) {
            return false;
        }

        String v = value.trim();

        // Accept common date formats: ISO 8601 (2024-01-15[T...]), European (15.01.2024),
        // US (01/15/2024), and short forms (2024-01, 01/2024).
        return v.matches("\\d{4}-\\d{2}-\\d{2}(T.*)?")
                || v.matches("\\d{2}\\.\\d{2}\\.\\d{4}")
                || v.matches("\\d{2}/\\d{2}/\\d{4}")
                || v.matches("\\d{4}-\\d{2}")
                || v.matches("\\d{2}/\\d{4}");
    }

    // ==================== Static Factory ====================

    /**
     * Groups child elements by name and creates tables for repeating elements.
     *
     * <p>This factory method analyzes a list of child nodes, groups XML elements
     * by their tag name, and creates a RepeatingElementsTable for each group
     * that contains 2 or more elements with the same name.</p>
     *
     * <p>Elements that appear only once are not included in the returned map
     * and should be displayed as individual nested grids instead.</p>
     *
     * @param children                the list of child nodes to analyze
     * @param depth                   the current nesting depth
     * @param onLayoutChangedCallback callback to invoke when layout changes
     * @return a map of element names to tables, containing only elements that appear 2 or more times
     */
    public static Map<String, RepeatingElementsTable> groupRepeatingElements(
            List<XmlNode> children, int depth, Runnable onLayoutChangedCallback) {

        // Count elements by name
        Map<String, List<XmlElement>> elementsByName = new LinkedHashMap<>();

        for (XmlNode child : children) {
            if (child instanceof XmlElement) {
                XmlElement element = (XmlElement) child;
                String name = element.getName();
                elementsByName.computeIfAbsent(name, k -> new ArrayList<>()).add(element);
            }
        }

        // Create tables for elements appearing 2+ times
        Map<String, RepeatingElementsTable> tables = new LinkedHashMap<>();

        for (Map.Entry<String, List<XmlElement>> entry : elementsByName.entrySet()) {
            if (entry.getValue().size() >= 2) {
                tables.put(entry.getKey(),
                    new RepeatingElementsTable(entry.getKey(), entry.getValue(), depth, onLayoutChangedCallback));
            }
        }

        return tables;
    }
}
