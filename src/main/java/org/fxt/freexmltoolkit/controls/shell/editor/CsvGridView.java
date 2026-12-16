package org.fxt.freexmltoolkit.controls.shell.editor;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Consumer;

import javafx.application.Platform;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SelectionMode;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TablePosition;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.Tooltip;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.VBox;

import org.fxt.freexmltoolkit.controls.icons.IconifyIcon;
import org.fxt.freexmltoolkit.controls.shell.FxmlViews;
import org.fxt.freexmltoolkit.controls.theme.ActionColor;
import org.fxt.freexmltoolkit.controls.theme.SemanticIcon;
import org.fxt.freexmltoolkit.i18n.I18n;
import org.fxt.freexmltoolkit.service.csv.CsvIndex;
import org.fxt.freexmltoolkit.service.csv.CsvValueType;

/**
 * The Graphic view of a CSV document: the file as a spreadsheet-like table. The column header is the file's header
 * row - found after title rows too, or chosen by the user - and stays in place while the rows scroll; the first
 * column shows each row's line in the text (for an Excel sheet opened as CSV: its row in the workbook). The cells of
 * validation findings take the colour of their worst finding and list the findings as tooltip, as the Source sheet
 * of the FinDatEx Excel report does; a finding without a column marks the row number.
 *
 * <p>The view never holds data of its own: it shows a {@link CsvIndex} of the editor text, and every edit (a typed
 * value, Delete, paste) goes back into the text as one replacement ({@link #setTextEditor}), so the editor's undo
 * covers it and the host rebuilds the view from the new text.</p>
 */
public final class CsvGridView extends VBox {

    /** A replacement of the text: {@code [start, end)} by {@code text}. */
    public record Edit(int start, int end, String text) {
    }

    /** Where a value sits: a row of the index ({@link CsvIndex#rows()}) and a 0-based column, -1 = the row itself. */
    record Place(int row, int column) {
    }

    /** Rows searched for the header row when the first row is none (title rows of templates). */
    static final int HEADER_SEARCH_ROWS = 50;
    /** Rows measured for the column widths. */
    private static final int WIDTH_SAMPLE_ROWS = 200;
    private static final double MIN_COLUMN_WIDTH = 56;
    private static final double MAX_COLUMN_WIDTH = 280;
    /** Characters of a heading that count for its column's width. */
    private static final int MAX_HEADING_CHARS = 22;
    private static final List<String> MARK_CLASSES = List.of("fxt-csv-mark-error", "fxt-csv-mark-warning",
            "fxt-csv-mark-info");

    @FXML private Label subtitle;
    @FXML private TextField searchField;
    @FXML private Button previousMarkButton;
    @FXML private Button nextMarkButton;
    @FXML private ToggleButton markedOnlyToggle;
    @FXML private TableView<CsvIndex.Row> table;

    private CsvIndex index = CsvIndex.of("");
    /** Index into the rows of the header row, -1 = none. */
    private int headerRow = -1;
    /** The user's header choice: {@code null} = automatic, -1 = no header, else the row's line. */
    private Integer headerChoice;
    /** Index into {@link CsvIndex#rows()} by row number. */
    private final Map<Integer, Integer> rowIndexByNumber = new HashMap<>();
    /** The marks: row number → column (-1 = the row) → the problems there. */
    private final Map<Integer, Map<Integer, List<ValidationProblem>>> marks = new HashMap<>();
    private List<ValidationProblem> problems = List.of();
    /** Header and column count the columns were built for (kept while they stay, so dragged widths stay too). */
    private List<String> builtHeadings;
    private Consumer<Edit> textEditor;
    private Consumer<Integer> onCellFocused = offset -> { };
    /** A value typed on a cell that was not being edited: the editor starts with it. */
    private String pendingInput;
    private boolean rebuilding;

    public CsvGridView() {
        FxmlViews.load(this, "/pages/views/CsvGridView.fxml");
        setMaxSize(Double.MAX_VALUE, Double.MAX_VALUE);
        table.setEditable(true);
        table.getSelectionModel().setCellSelectionEnabled(true);
        table.getSelectionModel().setSelectionMode(SelectionMode.MULTIPLE);
        table.setPlaceholder(new Label(I18n.t("CsvGridView.empty")));
        table.setFixedCellSize(26);
        table.addEventFilter(KeyEvent.KEY_PRESSED, this::onKeyPressed);
        table.addEventHandler(KeyEvent.KEY_TYPED, this::onKeyTyped);
        table.getFocusModel().focusedCellProperty().addListener(obs -> {
            TablePosition<?, ?> now = focused();
            if (!rebuilding && now != null && now.getRow() >= 0) {
                Integer offset = offsetOf(now.getRow(), dataColumn(now));
                if (offset != null) {
                    onCellFocused.accept(offset);
                }
            }
        });
        table.setContextMenu(contextMenu());
        updateMarkButtons();
    }

    // ----- input ---------------------------------------------------------------------------------

    private TablePosition<?, ?> focused() {
        return table.getFocusModel().getFocusedCell();
    }

    /** Shows a new index of the document's text; the focused cell and the scroll position stay. */
    public void setIndex(CsvIndex newIndex) {
        TablePosition<?, ?> focused = focused();
        int focusRow = focused == null ? -1 : focused.getRow();
        int focusColumn = focused == null ? -1 : table.getColumns().indexOf(focused.getTableColumn());
        int firstVisible = firstVisibleRow();
        rebuilding = true;
        try {
            index = newIndex == null ? CsvIndex.of("") : newIndex;
            rowIndexByNumber.clear();
            List<CsvIndex.Row> rows = index.rows();
            for (int i = 0; i < rows.size(); i++) {
                rowIndexByNumber.put(rows.get(i).number(), i);
            }
            headerRow = chooseHeaderRow();
            buildColumns();
            computeMarks();
            fillItems();
        } finally {
            rebuilding = false;
        }
        if (focusRow >= 0 && focusRow < table.getItems().size() && focusColumn >= 0
                && focusColumn < table.getColumns().size()) {
            table.getSelectionModel().clearAndSelect(focusRow, table.getColumns().get(focusColumn));
            table.getFocusModel().focus(focusRow, table.getColumns().get(focusColumn));
        }
        if (firstVisible > 0) {
            table.scrollTo(Math.min(firstVisible, Math.max(0, table.getItems().size() - 1)));
        }
    }

    /** @return the index shown */
    public CsvIndex index() {
        return index;
    }

    /** Marks the cells of these problems (those of other documents' lines simply find no cell). */
    public void setProblems(List<ValidationProblem> newProblems) {
        problems = newProblems == null ? List.of() : List.copyOf(newProblems);
        computeMarks();
        if (markedOnlyToggle.isSelected()) {
            fillItems();
        } else {
            table.refresh();
        }
        refreshHeaderMarks();
    }

    /** Where edits go: the host replaces the range in the editor text (one undo step). */
    public void setTextEditor(Consumer<Edit> editor) {
        this.textEditor = editor;
        table.setEditable(editor != null);
    }

    /** Told the text offset of the cell that gets the focus (the host moves the caret there for the Inspector). */
    public void setOnCellFocused(Consumer<Integer> handler) {
        this.onCellFocused = handler == null ? offset -> { } : handler;
    }

    /** @return the table (tests, focus) */
    TableView<CsvIndex.Row> table() {
        return table;
    }

    // ----- header row ----------------------------------------------------------------------------

    private int chooseHeaderRow() {
        List<CsvIndex.Row> rows = index.rows();
        if (headerChoice != null) {
            if (headerChoice < 0) {
                return -1;
            }
            for (int i = 0; i < rows.size(); i++) {
                if (rows.get(i).line() == headerChoice) {
                    return i;
                }
            }
        }
        return detectHeaderRow(index);
    }

    /**
     * @return the row that names the columns: the first row when the index takes it as header (and it is no title
     *         row above a wider table), else the first of
     *         the first {@value #HEADER_SEARCH_ROWS} rows whose values are at least three distinct texts and fill at
     *         least half of the widest row (title rows above a template's header are passed over), else -1
     */
    static int detectHeaderRow(CsvIndex index) {
        List<CsvIndex.Row> rows = index.rows();
        if (rows.isEmpty()) {
            return -1;
        }
        int widest = 0;
        for (int i = 0; i < Math.min(rows.size(), WIDTH_SAMPLE_ROWS); i++) {
            widest = Math.max(widest, filled(rows.get(i)));
        }
        // a first row of names - unless it is a title above a much wider table
        boolean firstIsHeader = index.hasHeader();
        if (firstIsHeader && filled(rows.getFirst()) * 2 >= widest) {
            return 0;
        }
        for (int i = 0; i < Math.min(rows.size(), HEADER_SEARCH_ROWS); i++) {
            CsvIndex.Row row = rows.get(i);
            int filled = filled(row);
            if (filled < 3 || filled * 2 < widest || i == rows.size() - 1) {
                continue;
            }
            Set<String> seen = new HashSet<>();
            boolean names = true;
            for (CsvIndex.Field f : row.fields()) {
                String v = f.value().strip();
                if (v.isEmpty()) {
                    continue;
                }
                CsvValueType type = CsvValueType.of(v);
                if (!seen.add(v) || type != CsvValueType.TEXT && type != CsvValueType.BOOLEAN) {
                    names = false;
                    break;
                }
            }
            if (names) {
                return i;
            }
        }
        return firstIsHeader ? 0 : -1;
    }

    private static int filled(CsvIndex.Row row) {
        int n = 0;
        for (CsvIndex.Field f : row.fields()) {
            n += f.value().isBlank() ? 0 : 1;
        }
        return n;
    }

    /** Takes the row with this line as header ({@code -1}: none, {@code null}: find it again). */
    void setHeaderChoice(Integer line) {
        headerChoice = line;
        setIndex(index);
    }

    // ----- columns and rows ----------------------------------------------------------------------

    private void buildColumns() {
        List<CsvIndex.Row> rows = index.rows();
        int width = 0;
        for (CsvIndex.Row row : rows) {
            width = Math.max(width, row.fields().size());
        }
        List<String> headings = new ArrayList<>();
        for (int c = 0; c < width; c++) {
            headings.add(headerRow >= 0 && c < rows.get(headerRow).fields().size()
                    ? rows.get(headerRow).fields().get(c).value().strip() : "");
        }
        if (headings.equals(builtHeadings) && !table.getColumns().isEmpty()) {
            return;
        }
        builtHeadings = headings;
        List<TableColumn<CsvIndex.Row, ?>> columns = new ArrayList<>();
        TableColumn<CsvIndex.Row, String> number = new TableColumn<>("#");
        number.setId("csv-grid-row-number");
        number.setEditable(false);
        number.setSortable(false);
        number.setReorderable(false);
        number.setCellValueFactory(cd -> new ReadOnlyStringWrapper(String.valueOf(cd.getValue().line())));
        number.setCellFactory(col -> new RowNumberCell());
        number.setPrefWidth(Math.max(44, 12 + 8 * String.valueOf(index.lineOf(index.text().length())).length()));
        number.getStyleClass().add("fxt-csv-row-number-column");
        columns.add(number);
        double[] widths = measure(headings);
        for (int c = 0; c < width; c++) {
            final int field = c;
            TableColumn<CsvIndex.Row, String> column = new TableColumn<>();
            String heading = headings.get(c);
            Label label = new Label(heading.isEmpty() ? CsvIndex.columnLetter(c) : heading);
            label.setTooltip(new Tooltip(CsvIndex.columnLetter(c) + (heading.isEmpty() ? "" : " · " + heading)));
            label.getStyleClass().add("fxt-csv-heading");
            column.setGraphic(label);
            column.setUserData(field);
            column.setSortable(false);
            column.setReorderable(false);
            column.setPrefWidth(widths[c]);
            column.setCellValueFactory(cd -> new ReadOnlyStringWrapper(valueAt(cd.getValue(), field)));
            column.setCellFactory(col -> new ValueCell(field));
            columns.add(column);
        }
        table.getColumns().setAll(columns);
    }

    /** Column widths from the header and the first {@value #WIDTH_SAMPLE_ROWS} rows. */
    private double[] measure(List<String> headings) {
        double[] widths = new double[headings.size()];
        List<CsvIndex.Row> rows = index.rows();
        for (int c = 0; c < widths.length; c++) {
            // a long heading is cut (its tooltip shows it): it would make every column of a template wide
            int chars = Math.max(Math.min(headings.get(c).length(), MAX_HEADING_CHARS), 3);
            for (int r = 0; r < Math.min(rows.size(), WIDTH_SAMPLE_ROWS); r++) {
                if (r != headerRow && c < rows.get(r).fields().size()) {
                    chars = Math.max(chars, display(rows.get(r).fields().get(c).value()).length());
                }
            }
            widths[c] = Math.max(MIN_COLUMN_WIDTH, Math.min(MAX_COLUMN_WIDTH, 18 + chars * 7.2));
        }
        return widths;
    }

    private void fillItems() {
        List<CsvIndex.Row> rows = index.rows();
        List<CsvIndex.Row> shown = new ArrayList<>(rows.size());
        boolean markedOnly = markedOnlyToggle.isSelected();
        for (int i = 0; i < rows.size(); i++) {
            CsvIndex.Row row = rows.get(i);
            if (i != headerRow && (!markedOnly || marks.containsKey(row.number()))) {
                shown.add(row);
            }
        }
        table.getSelectionModel().clearSelection();
        table.getItems().setAll(shown);
        updateSubtitle(rows.size() - (headerRow >= 0 ? 1 : 0));
    }

    private void updateSubtitle(int dataRows) {
        int markedCells = marks.values().stream().mapToInt(Map::size).sum();
        String text = I18n.t("CsvGridView.subtitle", dataRows, Math.max(0, table.getColumns().size() - 1),
                CsvIndex.delimiterName(index.delimiter()));
        subtitle.setText(markedCells == 0 ? text : text + " · " + I18n.t("CsvGridView.subtitle.marked", markedCells));
    }

    private int firstVisibleRow() {
        if (table.lookup(".virtual-flow") instanceof javafx.scene.control.skin.VirtualFlow<?> flow
                && flow.getFirstVisibleCell() != null) {
            return flow.getFirstVisibleCell().getIndex();
        }
        return -1;
    }

    /** @return whether the row is shown whole in the viewport (no scrolling needed to reach it) */
    private boolean rowVisible(int item) {
        if (table.lookup(".virtual-flow") instanceof javafx.scene.control.skin.VirtualFlow<?> flow
                && flow.getFirstVisibleCell() != null && flow.getLastVisibleCell() != null) {
            return item > flow.getFirstVisibleCell().getIndex() && item < flow.getLastVisibleCell().getIndex();
        }
        return false;
    }

    private static String valueAt(CsvIndex.Row row, int field) {
        return row == null || field >= row.fields().size() ? "" : row.fields().get(field).value();
    }

    /** A value on one line: line breaks shown as ⏎. */
    static String display(String value) {
        return value.indexOf('\n') < 0 && value.indexOf('\r') < 0 ? value
                : value.replace("\r\n", "⏎").replace('\n', '⏎').replace('\r', '⏎');
    }

    private static int dataColumn(TablePosition<?, ?> position) {
        return position.getTableColumn() != null && position.getTableColumn().getUserData() instanceof Integer i ? i : -1;
    }

    // ----- markers -------------------------------------------------------------------------------

    private void computeMarks() {
        marks.clear();
        for (ValidationProblem p : problems) {
            Place place = placeOf(p.line(), p.column());
            if (place != null) {
                CsvIndex.Row row = index.rows().get(place.row());
                marks.computeIfAbsent(row.number(), k -> new TreeMap<>())
                        .computeIfAbsent(place.column(), k -> new ArrayList<>()).add(p);
            }
        }
        updateMarkButtons();
        updateSubtitle(index.rows().size() - (headerRow >= 0 ? 1 : 0));
    }

    /**
     * @param line   1-based line in the text
     * @param column 1-based character column, below 1 = unknown
     * @return the cell at that place (column -1 when the column is unknown or past the row), or {@code null}
     *         outside every row
     */
    Place placeOf(int line, int column) {
        if (line < 1) {
            return null;
        }
        List<CsvIndex.Row> rows = index.rows();
        int lo = 0;
        int hi = rows.size() - 1;
        int found = -1;
        while (lo <= hi) {
            int mid = (lo + hi) >>> 1;
            if (rows.get(mid).line() <= line) {
                found = mid;
                lo = mid + 1;
            } else {
                hi = mid - 1;
            }
        }
        if (found < 0) {
            return null;
        }
        CsvIndex.Row row = rows.get(found);
        if (line > index.lineOf(Math.max(row.start(), row.end()))) {
            return null;
        }
        if (column < 1) {
            return new Place(found, -1);
        }
        int field = -1;
        for (int f = 0; f < row.fields().size(); f++) {
            CsvIndex.Field cell = row.fields().get(f);
            if (cell.line() < line || cell.line() == line && cell.column() <= column) {
                field = f;
            }
        }
        return new Place(found, field);
    }

    private List<ValidationProblem> marksAt(CsvIndex.Row row, int column) {
        if (row == null) {
            return null;
        }
        Map<Integer, List<ValidationProblem>> byColumn = marks.get(row.number());
        return byColumn == null ? null : byColumn.get(column);
    }

    private static void applyMark(javafx.scene.control.Control cell, List<ValidationProblem> here) {
        cell.getStyleClass().removeAll(MARK_CLASSES);
        if (here == null || here.isEmpty()) {
            cell.setTooltip(null);
            return;
        }
        cell.getStyleClass().add(switch (worst(here)) {
            case 0 -> "fxt-csv-mark-error";
            case 1 -> "fxt-csv-mark-warning";
            default -> "fxt-csv-mark-info";
        });
        Tooltip tip = new Tooltip(tooltipText(here));
        tip.setWrapText(true);
        tip.setMaxWidth(520);
        tip.setShowDelay(javafx.util.Duration.millis(250));
        tip.setShowDuration(javafx.util.Duration.minutes(1));
        cell.setTooltip(tip);
    }

    /** @return 0 for an error, 1 for a warning, 2 else */
    private static int worst(List<ValidationProblem> here) {
        return here.stream().mapToInt(CsvGridView::rank).min().orElse(2);
    }

    private static int rank(ValidationProblem p) {
        String severity = p.severity() == null ? "" : p.severity().toLowerCase(Locale.ROOT);
        return severity.startsWith("err") || severity.equals("fatal") ? 0 : severity.startsWith("warn") ? 1 : 2;
    }

    /** One line per finding: {@code Error FORMAT/12: message}, at most 12 and then "… n more". */
    static String tooltipText(List<ValidationProblem> here) {
        StringBuilder text = new StringBuilder();
        List<ValidationProblem> sorted = here.stream().sorted(Comparator.comparingInt(CsvGridView::rank)).toList();
        for (int i = 0; i < sorted.size(); i++) {
            if (i == 12) {
                text.append('\n').append(I18n.t("CsvGridView.more", sorted.size() - 12));
                break;
            }
            ValidationProblem p = sorted.get(i);
            if (!text.isEmpty()) {
                text.append('\n');
            }
            text.append(switch (rank(p)) {
                case 0 -> I18n.t("CsvGridView.severity.error");
                case 1 -> I18n.t("CsvGridView.severity.warning");
                default -> I18n.t("CsvGridView.severity.info");
            });
            if (p.ruleId() != null && !p.ruleId().isBlank()) {
                text.append(' ').append(p.ruleId());
            }
            text.append(": ").append(p.message());
        }
        return text.toString();
    }

    private void refreshHeaderMarks() {
        CsvIndex.Row header = headerRow >= 0 ? index.rows().get(headerRow) : null;
        for (TableColumn<CsvIndex.Row, ?> column : table.getColumns()) {
            if (column.getGraphic() instanceof Label label && column.getUserData() instanceof Integer field) {
                List<ValidationProblem> here = marksAt(header, field);
                label.getStyleClass().removeAll(MARK_CLASSES);
                if (here != null) {
                    label.getStyleClass().add(worst(here) == 0 ? "fxt-csv-mark-error"
                            : worst(here) == 1 ? "fxt-csv-mark-warning" : "fxt-csv-mark-info");
                    label.setTooltip(new Tooltip(tooltipText(here)));
                }
            }
        }
    }

    // ----- navigation ----------------------------------------------------------------------------

    /** The marked cells in display order: (item index, table column index; 0 = the row number). */
    private List<int[]> markedCells() {
        List<int[]> cells = new ArrayList<>();
        List<CsvIndex.Row> items = table.getItems();
        for (int i = 0; i < items.size(); i++) {
            Map<Integer, List<ValidationProblem>> byColumn = marks.get(items.get(i).number());
            if (byColumn != null) {
                for (Integer column : byColumn.keySet()) {
                    cells.add(new int[] {i, Math.min(column + 1, table.getColumns().size() - 1)});
                }
            }
        }
        return cells;
    }

    @FXML
    public void onNextMark() {
        moveToMark(true);
    }

    @FXML
    public void onPreviousMark() {
        moveToMark(false);
    }

    private void moveToMark(boolean forward) {
        List<int[]> cells = markedCells();
        if (cells.isEmpty()) {
            return;
        }
        TablePosition<?, ?> focused = focused();
        int row = focused == null ? -1 : focused.getRow();
        int column = focused == null ? -1 : table.getColumns().indexOf(focused.getTableColumn());
        int[] target = null;
        if (forward) {
            for (int[] cell : cells) {
                if (cell[0] > row || cell[0] == row && cell[1] > column) {
                    target = cell;
                    break;
                }
            }
            target = target == null ? cells.getFirst() : target;
        } else {
            for (int i = cells.size() - 1; i >= 0; i--) {
                int[] cell = cells.get(i);
                if (cell[0] < row || cell[0] == row && cell[1] < column) {
                    target = cell;
                    break;
                }
            }
            target = target == null ? cells.getLast() : target;
        }
        selectCell(target[0], target[1]);
    }

    private void updateMarkButtons() {
        boolean none = marks.isEmpty();
        previousMarkButton.setDisable(none);
        nextMarkButton.setDisable(none);
    }

    @FXML
    public void onMarkedOnly() {
        fillItems();
    }

    @FXML
    public void onFindNext() {
        String query = searchField.getText() == null ? "" : searchField.getText().strip().toLowerCase(Locale.ROOT);
        List<CsvIndex.Row> items = table.getItems();
        if (query.isEmpty() || items.isEmpty()) {
            return;
        }
        TablePosition<?, ?> focused = focused();
        int startRow = focused == null || focused.getRow() < 0 ? 0 : focused.getRow();
        int startField = focused == null ? -1 : dataColumn(focused);
        int columns = table.getColumns().size() - 1;
        for (int step = 0; step <= items.size(); step++) {
            int r = (startRow + step) % items.size();
            List<CsvIndex.Field> fields = items.get(r).fields();
            for (int f = step == 0 ? startField + 1 : 0; f < Math.min(fields.size(), columns); f++) {
                if (fields.get(f).value().toLowerCase(Locale.ROOT).contains(query)) {
                    selectCell(r, f + 1);
                    return;
                }
            }
        }
    }

    /** Selects the cell at a text place (a problem's line and column): the view's counterpart of a caret jump. */
    public boolean revealPlace(int line, int column) {
        Place place = placeOf(line, column);
        if (place == null) {
            return false;
        }
        CsvIndex.Row row = index.rows().get(place.row());
        int item = table.getItems().indexOf(row);
        if (item < 0) {
            return false;
        }
        selectCell(item, Math.min(place.column() + 1, table.getColumns().size() - 1));
        return true;
    }

    /** Selects the cell at an offset of the text (where the caret was in the Text view). */
    public void revealOffset(int offset) {
        CsvIndex.Position position = index.at(offset);
        if (position == null) {
            return;
        }
        int item = table.getItems().indexOf(index.rows().get(position.row()));
        if (item >= 0) {
            selectCell(item, Math.min(position.field() + 1, table.getColumns().size() - 1));
        }
    }

    /** @return the text offset of the focused cell, or -1 */
    public int focusedOffset() {
        TablePosition<?, ?> focused = focused();
        Integer offset = focused == null || focused.getRow() < 0 ? null : offsetOf(focused.getRow(), dataColumn(focused));
        return offset == null ? -1 : offset;
    }

    private void selectCell(int item, int tableColumn) {
        if (item < 0 || item >= table.getItems().size() || tableColumn < 0 || tableColumn >= table.getColumns().size()) {
            return;
        }
        TableColumn<CsvIndex.Row, ?> column = table.getColumns().get(tableColumn);
        table.getSelectionModel().clearAndSelect(item, column);
        table.getFocusModel().focus(item, column);
        if (!rowVisible(item)) {
            table.scrollTo(Math.max(0, item - 3));
        }
        table.scrollToColumn(column);
        table.requestFocus();
    }

    private Integer offsetOf(int item, int field) {
        if (item < 0 || item >= table.getItems().size()) {
            return null;
        }
        CsvIndex.Row row = table.getItems().get(item);
        if (field >= 0 && field < row.fields().size()) {
            return row.fields().get(field).start();
        }
        return field < 0 ? row.start() : row.end();
    }

    // ----- editing -------------------------------------------------------------------------------

    /**
     * @param values new values by column (0-based)
     * @return the replacement of the whole row: unchanged fields keep their text as written, changed and added
     *         ones are encoded ({@link CsvIndex#encode}); {@code null} when nothing changes
     */
    Edit rowEdit(CsvIndex.Row row, Map<Integer, String> values) {
        List<CsvIndex.Field> fields = row.fields();
        int width = fields.size();
        boolean changed = false;
        for (Map.Entry<Integer, String> e : values.entrySet()) {
            String old = e.getKey() < fields.size() ? fields.get(e.getKey()).value() : "";
            if (!old.equals(e.getValue())) {
                changed = true;
                width = Math.max(width, e.getKey() + 1);
            }
        }
        if (!changed) {
            return null;
        }
        String text = index.text();
        char delimiter = index.delimiter();
        StringBuilder out = new StringBuilder();
        for (int c = 0; c < width; c++) {
            if (c > 0) {
                out.append(delimiter);
            }
            String value = values.get(c);
            if (value != null && (c >= fields.size() || !fields.get(c).value().equals(value))) {
                out.append(CsvIndex.encode(value, delimiter));
            } else if (c < fields.size()) {
                out.append(text, fields.get(c).start(), fields.get(c).end());
            }
        }
        return new Edit(row.start(), row.end(), out.toString());
    }

    /** @return the edits as one replacement of the text between the first and the last (they must not overlap) */
    static Edit merge(String text, List<Edit> edits) {
        if (edits.isEmpty()) {
            return null;
        }
        List<Edit> sorted = edits.stream().sorted(Comparator.comparingInt(Edit::start)).toList();
        int start = sorted.getFirst().start();
        int end = sorted.stream().mapToInt(Edit::end).max().orElse(start);
        StringBuilder out = new StringBuilder();
        int at = start;
        for (Edit e : sorted) {
            out.append(text, at, e.start()).append(e.text());
            at = e.end();
        }
        out.append(text, at, end);
        return new Edit(start, end, out.toString());
    }

    /** Writes new values: row → column → value, as one edit of the text. */
    void write(Map<CsvIndex.Row, Map<Integer, String>> changes) {
        if (textEditor == null) {
            return;
        }
        List<Edit> edits = new ArrayList<>();
        changes.forEach((row, values) -> {
            Edit edit = rowEdit(row, values);
            if (edit != null) {
                edits.add(edit);
            }
        });
        Edit merged = merge(index.text(), edits);
        if (merged != null) {
            textEditor.accept(merged);
        }
    }

    private void writeCell(CsvIndex.Row row, int field, String value) {
        Map<CsvIndex.Row, Map<Integer, String>> change = new java.util.IdentityHashMap<>();
        change.put(row, Map.of(field, value == null ? "" : value));
        write(change);
    }

    private void onKeyPressed(KeyEvent e) {
        if (table.getEditingCell() != null) {
            return;
        }
        if (e.isShortcutDown() && e.getCode() == KeyCode.C) {
            copySelection();
            e.consume();
        } else if (e.isShortcutDown() && e.getCode() == KeyCode.V) {
            pasteAtFocus();
            e.consume();
        } else if (!e.isShortcutDown() && (e.getCode() == KeyCode.DELETE || e.getCode() == KeyCode.BACK_SPACE)) {
            clearSelection();
            e.consume();
        } else if (e.getCode() == KeyCode.F2 || e.getCode() == KeyCode.ENTER && !e.isShortcutDown()) {
            editFocused(null);
            e.consume();
        }
    }

    private void onKeyTyped(KeyEvent e) {
        String ch = e.getCharacter();
        if (table.getEditingCell() != null || e.isShortcutDown() || e.isAltDown() || ch == null || ch.isEmpty()
                || Character.isISOControl(ch.charAt(0))) {
            return;
        }
        editFocused(ch);
        e.consume();
    }

    private void editFocused(String initial) {
        TablePosition<?, ?> focused = focused();
        if (textEditor == null || focused == null || focused.getRow() < 0 || dataColumn(focused) < 0) {
            return;
        }
        pendingInput = initial;
        @SuppressWarnings("unchecked")
        TableColumn<CsvIndex.Row, Object> column = (TableColumn<CsvIndex.Row, Object>) focused.getTableColumn();
        table.edit(focused.getRow(), column);
    }

    /** The selected cells as tab-separated text, rows by line. */
    String selectionAsTsv() {
        Map<Integer, Map<Integer, String>> grid = new TreeMap<>();
        for (TablePosition<?, ?> position : table.getSelectionModel().getSelectedCells()) {
            int field = dataColumn(position);
            if (position.getRow() < 0 || position.getRow() >= table.getItems().size()) {
                continue;
            }
            CsvIndex.Row row = table.getItems().get(position.getRow());
            String value = field < 0 ? String.valueOf(row.line()) : valueAt(row, field);
            grid.computeIfAbsent(position.getRow(), k -> new TreeMap<>()).put(table.getColumns()
                    .indexOf(position.getTableColumn()), value);
        }
        if (grid.isEmpty()) {
            return "";
        }
        int first = grid.values().stream().mapToInt(m -> ((TreeMap<Integer, String>) m).firstKey()).min().orElse(0);
        int last = grid.values().stream().mapToInt(m -> ((TreeMap<Integer, String>) m).lastKey()).max().orElse(0);
        StringBuilder out = new StringBuilder();
        for (Map<Integer, String> row : grid.values()) {
            for (int c = first; c <= last; c++) {
                if (c > first) {
                    out.append('\t');
                }
                String v = row.getOrDefault(c, "");
                out.append(v.indexOf('\t') >= 0 || v.indexOf('\n') >= 0 || v.indexOf('"') >= 0
                        ? "\"" + v.replace("\"", "\"\"") + "\"" : v);
            }
            out.append('\n');
        }
        return out.toString();
    }

    private void copySelection() {
        String tsv = selectionAsTsv();
        if (!tsv.isEmpty()) {
            ClipboardContent content = new ClipboardContent();
            content.putString(tsv);
            Clipboard.getSystemClipboard().setContent(content);
        }
    }

    private void pasteAtFocus() {
        String text = Clipboard.getSystemClipboard().getString();
        if (text != null) {
            paste(text);
        }
    }

    /** Writes tab-separated text from the focused cell on (rows past the last row are left out). */
    void paste(String tsv) {
        TablePosition<?, ?> focused = focused();
        if (focused == null || focused.getRow() < 0 || dataColumn(focused) < 0 || tsv.isEmpty()) {
            return;
        }
        List<List<String>> values = new ArrayList<>();
        for (CsvIndex.Row row : CsvIndex.of(tsv, '\t', false).rows()) {
            values.add(row.fields().stream().map(CsvIndex.Field::value).toList());
        }
        Map<CsvIndex.Row, Map<Integer, String>> changes = new java.util.IdentityHashMap<>();
        for (int r = 0; r < values.size() && focused.getRow() + r < table.getItems().size(); r++) {
            Map<Integer, String> row = new HashMap<>();
            for (int c = 0; c < values.get(r).size(); c++) {
                row.put(dataColumn(focused) + c, values.get(r).get(c));
            }
            changes.put(table.getItems().get(focused.getRow() + r), row);
        }
        write(changes);
    }

    private void clearSelection() {
        Map<CsvIndex.Row, Map<Integer, String>> changes = new java.util.IdentityHashMap<>();
        for (TablePosition<?, ?> position : table.getSelectionModel().getSelectedCells()) {
            int field = dataColumn(position);
            if (field >= 0 && position.getRow() >= 0 && position.getRow() < table.getItems().size()) {
                CsvIndex.Row row = table.getItems().get(position.getRow());
                if (field < row.fields().size()) {
                    changes.computeIfAbsent(row, k -> new HashMap<>()).put(field, "");
                }
            }
        }
        write(changes);
    }

    private ContextMenu contextMenu() {
        MenuItem edit = item("csv-grid-ctx-edit", I18n.t("CsvGridView.menu.edit"), "bi-pencil", ActionColor.MODIFY,
                () -> editFocused(null));
        MenuItem copy = item("csv-grid-ctx-copy", I18n.t("CsvGridView.menu.copy"), "bi-clipboard", ActionColor.NEUTRAL,
                this::copySelection);
        MenuItem paste = item("csv-grid-ctx-paste", I18n.t("CsvGridView.menu.paste"), "bi-clipboard-plus",
                ActionColor.MODIFY, this::pasteAtFocus);
        MenuItem clear = item("csv-grid-ctx-clear", I18n.t("CsvGridView.menu.clear"), "bi-eraser", ActionColor.DELETE,
                this::clearSelection);
        MenuItem header = item("csv-grid-ctx-header", I18n.t("CsvGridView.menu.header-row"), "bi-type-h1",
                ActionColor.STRUCTURE, () -> {
                    TablePosition<?, ?> focused = focused();
                    if (focused != null && focused.getRow() >= 0 && focused.getRow() < table.getItems().size()) {
                        setHeaderChoice(table.getItems().get(focused.getRow()).line());
                    }
                });
        MenuItem noHeader = item("csv-grid-ctx-no-header", I18n.t("CsvGridView.menu.no-header"),
                "bi-layout-three-columns", ActionColor.STRUCTURE, () -> setHeaderChoice(-1));
        MenuItem autoHeader = item("csv-grid-ctx-auto-header", I18n.t("CsvGridView.menu.auto-header"),
                "bi-arrow-counterclockwise", ActionColor.NEUTRAL, () -> setHeaderChoice(null));
        ContextMenu menu = new ContextMenu(edit, copy, paste, clear, new SeparatorMenuItem(), header, noHeader, autoHeader);
        menu.setOnShowing(e -> {
            boolean editable = textEditor != null;
            edit.setDisable(!editable);
            paste.setDisable(!editable);
            clear.setDisable(!editable);
            autoHeader.setDisable(headerChoice == null);
            noHeader.setDisable(headerRow < 0);
        });
        return menu;
    }

    private static MenuItem item(String id, String text, String iconLiteral, ActionColor color, Runnable action) {
        IconifyIcon icon = new IconifyIcon(iconLiteral);
        icon.setIconSize(16);
        MenuItem item = new MenuItem(text, SemanticIcon.bind(icon, color));
        item.setId(id);
        item.setOnAction(e -> action.run());
        return item;
    }

    // ----- cells ---------------------------------------------------------------------------------

    /** The row number: the row's line, marked for findings on the row without a column. */
    private final class RowNumberCell extends TableCell<CsvIndex.Row, String> {
        RowNumberCell() {
            getStyleClass().add("fxt-csv-row-number");
        }

        @Override
        protected void updateItem(String item, boolean empty) {
            super.updateItem(item, empty);
            setText(empty ? null : item);
            applyMark(this, empty ? null : marksAt(getTableRow() == null ? null : getTableRow().getItem(), -1));
        }
    }

    /** A value: shown on one line, coloured by its findings, edited in place. */
    private final class ValueCell extends TableCell<CsvIndex.Row, String> {
        private final int field;
        private TextField editor;

        ValueCell(int field) {
            this.field = field;
            getStyleClass().add("fxt-csv-cell");
        }

        @Override
        protected void updateItem(String item, boolean empty) {
            super.updateItem(item, empty);
            if (empty) {
                setText(null);
                setGraphic(null);
                applyMark(this, null);
                return;
            }
            if (isEditing() && editor != null) {
                setText(null);
                setGraphic(editor);
            } else {
                setText(item == null ? "" : display(item));
                setGraphic(null);
            }
            applyMark(this, marksAt(getTableRow() == null ? null : getTableRow().getItem(), field));
        }

        @Override
        public void startEdit() {
            if (textEditor == null || getTableRow() == null || getTableRow().getItem() == null) {
                return;
            }
            super.startEdit();
            if (!isEditing()) {
                return;
            }
            String initial = pendingInput;
            pendingInput = null;
            editor = new TextField(initial != null ? initial : getItem() == null ? "" : getItem());
            editor.getStyleClass().add("fxt-csv-cell-editor");
            editor.setOnAction(e -> {
                commitAndMove(1, 0); // Enter: the cell below, as in a spreadsheet
                e.consume();
            });
            editor.addEventFilter(KeyEvent.KEY_PRESSED, e -> {
                if (e.getCode() == KeyCode.ESCAPE) {
                    cancelEdit();
                    e.consume();
                } else if (e.getCode() == KeyCode.TAB) {
                    commitAndMove(0, e.isShiftDown() ? -1 : 1);
                    e.consume();
                }
            });
            editor.focusedProperty().addListener((obs, was, now) -> {
                if (!now && isEditing()) {
                    commitEdit(editor.getText());
                }
            });
            setText(null);
            setGraphic(editor);
            Platform.runLater(() -> {
                editor.requestFocus();
                if (initial != null) {
                    editor.end();
                } else {
                    editor.selectAll();
                }
            });
        }

        /** Writes the value and moves the focus by rows / columns. */
        private void commitAndMove(int rows, int columns) {
            int row = getIndex();
            int column = table.getColumns().indexOf(getTableColumn());
            commitEdit(editor.getText());
            int targetRow = Math.max(0, Math.min(row + rows, table.getItems().size() - 1));
            int targetColumn = Math.max(1, Math.min(column + columns, table.getColumns().size() - 1));
            selectCell(targetRow, targetColumn);
        }

        @Override
        public void cancelEdit() {
            super.cancelEdit();
            editor = null;
            setText(getItem() == null ? "" : display(getItem()));
            setGraphic(null);
            table.requestFocus();
        }

        @Override
        public void commitEdit(String value) {
            CsvIndex.Row row = getTableRow() == null ? null : getTableRow().getItem();
            if (!isEditing() || row == null) {
                return;
            }
            // leave the edit first: the text change rebuilds the table
            super.cancelEdit();
            editor = null;
            setText(display(value));
            setGraphic(null);
            table.requestFocus();
            writeCell(row, field, value);
        }
    }
}
