package org.fxt.freexmltoolkit.controls.jsoneditor.grid;

import java.math.BigInteger;
import java.util.List;
import java.util.Optional;

import javafx.collections.FXCollections;
import javafx.geometry.Insets;
import javafx.scene.Node;
import javafx.scene.control.Alert;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckMenuItem;
import javafx.scene.control.ComboBox;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.TextField;
import javafx.scene.control.TextInputDialog;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCodeCombination;
import javafx.scene.input.KeyCombination;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.GridPane;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.fxt.freexmltoolkit.controls.icons.IconifyIcon;
import org.fxt.freexmltoolkit.controls.jsoneditor.commands.AddArrayItemCommand;
import org.fxt.freexmltoolkit.controls.jsoneditor.commands.AddPropertyCommand;
import org.fxt.freexmltoolkit.controls.jsoneditor.commands.ChangeValueTypeCommand;
import org.fxt.freexmltoolkit.controls.jsoneditor.commands.CompositeJsonCommand;
import org.fxt.freexmltoolkit.controls.jsoneditor.commands.DeleteNodeCommand;
import org.fxt.freexmltoolkit.controls.jsoneditor.commands.DuplicateNodeCommand;
import org.fxt.freexmltoolkit.controls.jsoneditor.commands.JsonCommand;
import org.fxt.freexmltoolkit.controls.jsoneditor.commands.MoveNodeCommand;
import org.fxt.freexmltoolkit.controls.jsoneditor.commands.RenameKeyCommand;
import org.fxt.freexmltoolkit.controls.jsoneditor.commands.ReplaceNodeCommand;
import org.fxt.freexmltoolkit.controls.jsoneditor.commands.SortArrayCommand;
import org.fxt.freexmltoolkit.controls.jsoneditor.commands.SortObjectKeysCommand;
import org.fxt.freexmltoolkit.controls.jsoneditor.editor.JsonEditorContext;
import org.fxt.freexmltoolkit.controls.jsoneditor.model.JsonArray;
import org.fxt.freexmltoolkit.controls.jsoneditor.model.JsonDocument;
import org.fxt.freexmltoolkit.controls.jsoneditor.model.JsonNode;
import org.fxt.freexmltoolkit.controls.jsoneditor.model.JsonNodeType;
import org.fxt.freexmltoolkit.controls.jsoneditor.model.JsonObject;
import org.fxt.freexmltoolkit.controls.jsoneditor.model.JsonPrimitive;
import org.fxt.freexmltoolkit.controls.theme.ActionColor;
import org.fxt.freexmltoolkit.controls.theme.SemanticIcon;
import org.fxt.freexmltoolkit.controls.v2.xmleditor.view.GridContextMenu;
import org.fxt.freexmltoolkit.controls.v2.xmleditor.view.RepeatingElementsTable;
import org.fxt.freexmltoolkit.controls.v2.xmleditor.view.TableEditOps.Placement;
import org.fxt.freexmltoolkit.i18n.I18n;
import org.fxt.freexmltoolkit.util.DialogHelper;

/**
 * Context menu of the JSON grid: the JSON counterpart of {@code XmlGridContextMenu} with
 * the same structure, icons and accelerators — Add (Property / Array Item / Sibling
 * Before / After), Rename Key, Duplicate, Copy / Cut / Paste, Copy Cell Content, Copy
 * JSONPath, Copy Node (JSON), Change Type, Move Up / Down, Expand / Collapse All, Sort
 * Column and Delete. All edits go through the context's command stack.
 */
public class JsonGridContextMenu implements GridContextMenu<JsonNode> {

    private static final Logger logger = LogManager.getLogger(JsonGridContextMenu.class);

    /** The value types offered when adding a node or changing its type. */
    static final List<JsonNodeType> VALUE_TYPES = List.of(JsonNodeType.STRING, JsonNodeType.NUMBER,
            JsonNodeType.BOOLEAN, JsonNodeType.NULL, JsonNodeType.OBJECT, JsonNodeType.ARRAY);

    private final JsonEditorContext context;
    private final ContextMenu contextMenu;
    private final Runnable refreshCallback;

    // Clipboard
    private JsonNode clipboardNode;
    private boolean isCut;

    // Table cell context (for grid operations)
    private RepeatingElementsTable clickedTable;
    private int clickedRowIndex = -1;
    private String clickedColumnName;

    // Menu Items
    private MenuItem addPropertyItem;
    private MenuItem addArrayItemItem;
    private MenuItem addSiblingBeforeItem;
    private MenuItem addSiblingAfterItem;
    private MenuItem renameItem;
    private MenuItem duplicateItem;
    private MenuItem copyItem;
    private MenuItem cutItem;
    private MenuItem pasteItem;
    private MenuItem pasteAsChildItem;
    private MenuItem copyCellContentItem;
    private MenuItem copyPathItem;
    private MenuItem copyNodeItem;
    private Menu changeTypeMenu;
    private MenuItem moveUpItem;
    private MenuItem sortKeysItem;
    private MenuItem filterItem;
    private MenuItem filterToFocusItem;
    private MenuItem removeFilterItem;
    private MenuItem removeAllFiltersItem;
    private CheckMenuItem filterActiveItem;
    private MenuItem sortKeysRecursiveItem;
    private MenuItem moveDownItem;
    private MenuItem deleteItem;
    private MenuItem expandAllItem;
    private MenuItem collapseAllItem;
    private MenuItem expandFullyItem;
    private MenuItem collapseUnselectedItem;
    private CheckMenuItem displayAsTableItem;
    private CheckMenuItem flipTableItem;
    private CheckMenuItem filterRowItem;
    private MenuItem clearColumnFiltersItem;
    private MenuItem copyTableTsvItem;

    // Table operations (visible with a table context)
    private Menu tableMenu;
    private MenuItem insertRowBeforeItem;
    private MenuItem deleteRowItem;
    private MenuItem insertRowAfterItem;
    private MenuItem appendRowItem;
    private MenuItem insertColumnBeforeItem;
    private MenuItem insertColumnAfterItem;
    private MenuItem renameColumnItem;
    private MenuItem expandCellsItem;
    private MenuItem collapseCellsItem;

    /** The canvas-level expand/collapse actions. */
    private final GridContextMenu.ViewActions viewActions;

    // Sort menu items
    private Menu sortMenu;
    private MenuItem sortAscendingItem;
    private MenuItem sortDescendingItem;

    public JsonGridContextMenu(JsonEditorContext context, Runnable refreshCallback) {
        this(context, refreshCallback, GridContextMenu.ViewActions.none());
    }

    public JsonGridContextMenu(JsonEditorContext context, Runnable refreshCallback,
                               GridContextMenu.ViewActions viewActions) {
        this.context = context;
        this.refreshCallback = refreshCallback;
        this.viewActions = viewActions != null ? viewActions : GridContextMenu.ViewActions.none();
        this.contextMenu = buildContextMenu();
    }

    private ContextMenu buildContextMenu() {
        ContextMenu menu = new ContextMenu();

        // === Add Submenu ===
        Menu addMenu = new Menu(I18n.t("JsonGridContextMenu.add"));
        addMenu.setGraphic(createColoredIcon("bi-plus-circle", ActionColor.CREATE));

        addPropertyItem = new MenuItem(I18n.t("JsonGridContextMenu.property"));
        addPropertyItem.setGraphic(createColoredIcon("bi-braces", ActionColor.CREATE));
        addPropertyItem.setOnAction(e -> addProperty());

        addArrayItemItem = new MenuItem(I18n.t("JsonGridContextMenu.array-item"));
        addArrayItemItem.setGraphic(createColoredIcon("bi-list-ol", ActionColor.CREATE));
        addArrayItemItem.setOnAction(e -> addArrayItem());

        addSiblingBeforeItem = new MenuItem(I18n.t("JsonGridContextMenu.sibling-before"));
        addSiblingBeforeItem.setGraphic(createColoredIcon("bi-arrow-up", ActionColor.CREATE));
        addSiblingBeforeItem.setOnAction(e -> addSibling(true));

        addSiblingAfterItem = new MenuItem(I18n.t("JsonGridContextMenu.sibling-after"));
        addSiblingAfterItem.setGraphic(createColoredIcon("bi-arrow-down", ActionColor.CREATE));
        addSiblingAfterItem.setOnAction(e -> addSibling(false));

        addMenu.getItems().addAll(
                addPropertyItem, addArrayItemItem,
                new SeparatorMenuItem(),
                addSiblingBeforeItem, addSiblingAfterItem
        );

        // === Edit Items ===
        renameItem = new MenuItem(I18n.t("JsonGridContextMenu.rename-key"));
        renameItem.setGraphic(createColoredIcon("bi-pencil", ActionColor.MODIFY));
        renameItem.setOnAction(e -> renameKey());
        renameItem.setAccelerator(new KeyCodeCombination(KeyCode.F2));

        duplicateItem = new MenuItem(I18n.t("JsonGridContextMenu.duplicate"));
        duplicateItem.setGraphic(createColoredIcon("bi-files", ActionColor.CREATE));
        duplicateItem.setOnAction(e -> duplicateNode());
        duplicateItem.setAccelerator(new KeyCodeCombination(KeyCode.D, KeyCombination.CONTROL_DOWN));

        // === Clipboard ===
        copyItem = new MenuItem(I18n.t("JsonGridContextMenu.copy"));
        copyItem.setGraphic(createColoredIcon("bi-clipboard", ActionColor.NEUTRAL));
        copyItem.setOnAction(e -> copyNodeToInternalClipboard());
        copyItem.setAccelerator(new KeyCodeCombination(KeyCode.C, KeyCombination.CONTROL_DOWN));

        cutItem = new MenuItem(I18n.t("JsonGridContextMenu.cut"));
        cutItem.setGraphic(createColoredIcon("bi-scissors", ActionColor.DELETE));
        cutItem.setOnAction(e -> cutNode());
        cutItem.setAccelerator(new KeyCodeCombination(KeyCode.X, KeyCombination.CONTROL_DOWN));

        pasteItem = new MenuItem(I18n.t("JsonGridContextMenu.paste-as-sibling"));
        pasteItem.setGraphic(createColoredIcon("bi-clipboard-check", ActionColor.CREATE));
        pasteItem.setOnAction(e -> pasteAsSibling());
        pasteItem.setAccelerator(new KeyCodeCombination(KeyCode.V, KeyCombination.CONTROL_DOWN));

        pasteAsChildItem = new MenuItem(I18n.t("JsonGridContextMenu.paste-as-child"));
        pasteAsChildItem.setGraphic(createColoredIcon("bi-clipboard-plus", ActionColor.CREATE));
        pasteAsChildItem.setOnAction(e -> pasteAsChild());
        pasteAsChildItem.setAccelerator(new KeyCodeCombination(KeyCode.V, KeyCombination.CONTROL_DOWN, KeyCombination.SHIFT_DOWN));

        copyCellContentItem = new MenuItem(I18n.t("JsonGridContextMenu.copy-cell-content"));
        copyCellContentItem.setGraphic(createColoredIcon("bi-clipboard-data", ActionColor.NEUTRAL));
        copyCellContentItem.setOnAction(e -> copyCellContent());
        copyCellContentItem.setAccelerator(new KeyCodeCombination(KeyCode.C, KeyCombination.CONTROL_DOWN, KeyCombination.SHIFT_DOWN));

        copyPathItem = new MenuItem(I18n.t("JsonGridContextMenu.copy-jsonpath"));
        copyPathItem.setGraphic(createColoredIcon("bi-diagram-3", ActionColor.NEUTRAL));
        copyPathItem.setOnAction(e -> copyPath());
        // Ctrl+Alt+X: Ctrl+Shift+X belongs to the global Query Console toggle.
        copyPathItem.setAccelerator(new KeyCodeCombination(KeyCode.X, KeyCombination.CONTROL_DOWN, KeyCombination.ALT_DOWN));

        copyNodeItem = new MenuItem(I18n.t("JsonGridContextMenu.copy-node-json"));
        copyNodeItem.setGraphic(createColoredIcon("bi-clipboard-data", ActionColor.NEUTRAL));
        copyNodeItem.setOnAction(e -> copyNodeJson());
        copyNodeItem.setAccelerator(new KeyCodeCombination(KeyCode.C, KeyCombination.CONTROL_DOWN, KeyCombination.ALT_DOWN));

        // === Change Type ===
        changeTypeMenu = new Menu(I18n.t("JsonGridContextMenu.change-type"));
        changeTypeMenu.setGraphic(createColoredIcon("bi-arrow-repeat", ActionColor.STRUCTURE));
        for (JsonNodeType type : VALUE_TYPES) {
            MenuItem item = new MenuItem(typeLabel(type));
            item.setGraphic(createColoredIcon(typeIcon(type), ActionColor.STRUCTURE));
            item.setOnAction(e -> changeType(type));
            changeTypeMenu.getItems().add(item);
        }

        // === Move ===
        moveUpItem = new MenuItem(I18n.t("JsonGridContextMenu.move-up"));
        moveUpItem.setGraphic(createColoredIcon("bi-arrow-up-circle", ActionColor.STRUCTURE));
        moveUpItem.setOnAction(e -> moveNode(-1));
        moveUpItem.setAccelerator(new KeyCodeCombination(KeyCode.UP, KeyCombination.ALT_DOWN));

        moveDownItem = new MenuItem(I18n.t("JsonGridContextMenu.move-down"));
        moveDownItem.setGraphic(createColoredIcon("bi-arrow-down-circle", ActionColor.STRUCTURE));
        moveDownItem.setOnAction(e -> moveNode(1));
        moveDownItem.setAccelerator(new KeyCodeCombination(KeyCode.DOWN, KeyCombination.ALT_DOWN));

        // === Sort object keys ===
        sortKeysItem = new MenuItem(I18n.t("JsonContextMenuManager.sort-keys"));
        sortKeysItem.setGraphic(createColoredIcon("bi-sort-alpha-down", ActionColor.MODIFY));
        sortKeysItem.setOnAction(e -> sortKeys(false));
        sortKeysRecursiveItem = new MenuItem(I18n.t("JsonContextMenuManager.sort-keys-recursive"));
        sortKeysRecursiveItem.setGraphic(createColoredIcon("bi-sort-alpha-down-alt", ActionColor.MODIFY));
        sortKeysRecursiveItem.setOnAction(e -> sortKeys(true));

        // === Filters (JSONPath, canvas state) ===
        filterItem = new MenuItem(I18n.t("XmlGridContextMenu.filter"));
        filterItem.setGraphic(createColoredIcon("bi-funnel", ActionColor.TOOL));
        filterItem.setOnAction(e -> viewActions.editFilter().run());
        filterToFocusItem = new MenuItem(I18n.t("XmlGridContextMenu.filter-to-focus"));
        filterToFocusItem.setGraphic(createColoredIcon("bi-bullseye", ActionColor.TOOL));
        filterToFocusItem.setOnAction(e -> viewActions.filterToFocus().run());
        removeFilterItem = new MenuItem(I18n.t("XmlGridContextMenu.remove-filter"));
        removeFilterItem.setGraphic(createColoredIcon("bi-x-circle", ActionColor.DELETE));
        removeFilterItem.setOnAction(e -> viewActions.removeFilter().run());
        removeAllFiltersItem = new MenuItem(I18n.t("XmlGridContextMenu.remove-all-filters"));
        removeAllFiltersItem.setGraphic(createColoredIcon("bi-x-circle", ActionColor.DELETE));
        removeAllFiltersItem.setOnAction(e -> viewActions.removeAllFilters().run());
        filterActiveItem = new CheckMenuItem(I18n.t("XmlGridContextMenu.filter-active"));
        filterActiveItem.setGraphic(createColoredIcon("bi-funnel-fill", ActionColor.TOOL));
        filterActiveItem.setOnAction(e -> viewActions.toggleFilterActive().run());

        // === Expand/Collapse (canvas actions) ===
        expandFullyItem = new MenuItem(I18n.t("JsonGridContextMenu.expand-fully"));
        expandFullyItem.setGraphic(createColoredIcon("bi-chevron-double-down", ActionColor.NEUTRAL));
        expandFullyItem.setOnAction(e -> viewActions.expandFully().run());
        expandFullyItem.setAccelerator(new KeyCodeCombination(KeyCode.PLUS,
                KeyCombination.SHORTCUT_DOWN, KeyCombination.SHIFT_DOWN));

        collapseUnselectedItem = new MenuItem(I18n.t("JsonGridContextMenu.collapse-unselected"));
        collapseUnselectedItem.setGraphic(createColoredIcon("bi-chevron-double-up", ActionColor.NEUTRAL));
        collapseUnselectedItem.setOnAction(e -> viewActions.collapseUnselected().run());
        collapseUnselectedItem.setAccelerator(new KeyCodeCombination(KeyCode.MINUS,
                KeyCombination.SHORTCUT_DOWN, KeyCombination.SHIFT_DOWN));

        displayAsTableItem = new CheckMenuItem(I18n.t("JsonGridContextMenu.display-as-table"));
        displayAsTableItem.setGraphic(createColoredIcon("bi-table", ActionColor.NEUTRAL));
        displayAsTableItem.setOnAction(e -> viewActions.toggleTableDisplay().run());

        flipTableItem = new CheckMenuItem(I18n.t("JsonGridContextMenu.flip-rows-columns"));
        flipTableItem.setGraphic(createColoredIcon("bi-arrow-left-right", ActionColor.NEUTRAL));
        flipTableItem.setOnAction(e -> viewActions.flipTable().run());
        filterRowItem = new CheckMenuItem(I18n.t("GridFilterRow.menu.filter-row"));
        filterRowItem.setGraphic(createColoredIcon("bi-funnel", ActionColor.NEUTRAL));
        filterRowItem.setAccelerator(new javafx.scene.input.KeyCodeCombination(javafx.scene.input.KeyCode.L,
                javafx.scene.input.KeyCombination.SHORTCUT_DOWN, javafx.scene.input.KeyCombination.SHIFT_DOWN));
        filterRowItem.setOnAction(e -> viewActions.toggleFilterRow().run());
        clearColumnFiltersItem = new MenuItem(I18n.t("GridFilterRow.menu.clear"));
        clearColumnFiltersItem.setGraphic(createColoredIcon("bi-funnel", ActionColor.DELETE));
        clearColumnFiltersItem.setOnAction(e -> viewActions.clearColumnFilters().run());

        copyTableTsvItem = new MenuItem(I18n.t("JsonGridContextMenu.copy-table-as-tab-separated"));
        copyTableTsvItem.setGraphic(createColoredIcon("bi-file-earmark-spreadsheet", ActionColor.NEUTRAL));
        copyTableTsvItem.setOnAction(e -> copyTableAsTsv());

        // === Table operations ===
        tableMenu = new Menu(I18n.t("JsonGridContextMenu.table"));
        tableMenu.setGraphic(createColoredIcon("bi-grid-3x3", ActionColor.STRUCTURE));
        insertRowBeforeItem = new MenuItem(I18n.t("JsonGridContextMenu.insert-row-before"));
        insertRowBeforeItem.setGraphic(createColoredIcon("bi-arrow-bar-up", ActionColor.CREATE));
        insertRowBeforeItem.setOnAction(e -> insertRow(Placement.BEFORE));
        insertRowAfterItem = new MenuItem(I18n.t("JsonGridContextMenu.insert-row-after"));
        insertRowAfterItem.setGraphic(createColoredIcon("bi-arrow-bar-down", ActionColor.CREATE));
        insertRowAfterItem.setOnAction(e -> insertRow(Placement.AFTER));
        appendRowItem = new MenuItem(I18n.t("JsonGridContextMenu.append-row"));
        appendRowItem.setGraphic(createColoredIcon("bi-plus-square", ActionColor.CREATE));
        appendRowItem.setOnAction(e -> insertRow(Placement.APPEND));
        deleteRowItem = new MenuItem(I18n.t("JsonGridContextMenu.delete-row"));
        deleteRowItem.setGraphic(createColoredIcon("bi-trash", ActionColor.DELETE));
        deleteRowItem.setOnAction(e -> deleteRow());
        insertColumnBeforeItem = new MenuItem(I18n.t("JsonGridContextMenu.insert-column-before"));
        insertColumnBeforeItem.setGraphic(createColoredIcon("bi-arrow-bar-left", ActionColor.CREATE));
        insertColumnBeforeItem.setOnAction(e -> insertColumn(Placement.BEFORE));
        insertColumnAfterItem = new MenuItem(I18n.t("JsonGridContextMenu.insert-column-after"));
        insertColumnAfterItem.setGraphic(createColoredIcon("bi-arrow-bar-right", ActionColor.CREATE));
        insertColumnAfterItem.setOnAction(e -> insertColumn(Placement.AFTER));
        renameColumnItem = new MenuItem(I18n.t("JsonGridContextMenu.rename-column"));
        renameColumnItem.setGraphic(createColoredIcon("bi-pencil", ActionColor.MODIFY));
        renameColumnItem.setOnAction(e -> renameColumn(clickedTable, clickedColumnName));
        expandCellsItem = new MenuItem(I18n.t("JsonGridContextMenu.expand-selected-cells"));
        expandCellsItem.setGraphic(createColoredIcon("bi-plus-square-dotted", ActionColor.NEUTRAL));
        expandCellsItem.setAccelerator(new javafx.scene.input.KeyCharacterCombination("+"));
        expandCellsItem.setOnAction(e -> viewActions.expandOneLevel().run());
        collapseCellsItem = new MenuItem(I18n.t("JsonGridContextMenu.collapse-selected-cells"));
        collapseCellsItem.setGraphic(createColoredIcon("bi-dash-square-dotted", ActionColor.NEUTRAL));
        collapseCellsItem.setAccelerator(new javafx.scene.input.KeyCharacterCombination("-"));
        collapseCellsItem.setOnAction(e -> viewActions.collapseOneLevel().run());
        tableMenu.getItems().addAll(insertRowBeforeItem, insertRowAfterItem, appendRowItem, deleteRowItem,
                new SeparatorMenuItem(), insertColumnBeforeItem, insertColumnAfterItem, renameColumnItem,
                new SeparatorMenuItem(), expandCellsItem, collapseCellsItem);

        expandAllItem = new MenuItem(I18n.t("JsonGridContextMenu.expand-all"));
        expandAllItem.setGraphic(createColoredIcon("bi-arrows-expand", ActionColor.NEUTRAL));
        expandAllItem.setOnAction(e -> viewActions.expandAll().run());

        collapseAllItem = new MenuItem(I18n.t("JsonGridContextMenu.collapse-all"));
        collapseAllItem.setGraphic(createColoredIcon("bi-arrows-collapse", ActionColor.NEUTRAL));
        collapseAllItem.setOnAction(e -> viewActions.collapseAll().run());

        // === Sort (for table columns) ===
        sortMenu = new Menu(I18n.t("JsonGridContextMenu.sort-column"));
        sortMenu.setGraphic(createColoredIcon("bi-sort-down", ActionColor.TOOL));

        sortAscendingItem = new MenuItem(I18n.t("JsonGridContextMenu.sort-ascending"));
        sortAscendingItem.setGraphic(createColoredIcon("bi-sort-up", ActionColor.TOOL));
        sortAscendingItem.setOnAction(e -> sortColumn(true));

        sortDescendingItem = new MenuItem(I18n.t("JsonGridContextMenu.sort-descending"));
        sortDescendingItem.setGraphic(createColoredIcon("bi-sort-down-alt", ActionColor.TOOL));
        sortDescendingItem.setOnAction(e -> sortColumn(false));

        sortMenu.getItems().addAll(sortAscendingItem, sortDescendingItem);

        // === Delete ===
        deleteItem = new MenuItem(I18n.t("JsonGridContextMenu.delete"));
        deleteItem.setGraphic(createColoredIcon("bi-trash", ActionColor.DELETE));
        deleteItem.setOnAction(e -> deleteFromMenu());
        deleteItem.setAccelerator(new KeyCodeCombination(KeyCode.DELETE));

        menu.getItems().addAll(
                addMenu,
                new SeparatorMenuItem(),
                renameItem, duplicateItem,
                new SeparatorMenuItem(),
                copyItem, cutItem, pasteItem, pasteAsChildItem,
                new SeparatorMenuItem(),
                copyCellContentItem, copyPathItem, copyNodeItem,
                new SeparatorMenuItem(),
                changeTypeMenu,
                new SeparatorMenuItem(),
                moveUpItem, moveDownItem, sortKeysItem, sortKeysRecursiveItem,
                new SeparatorMenuItem(),
                expandFullyItem, collapseUnselectedItem, expandAllItem, collapseAllItem,
                new SeparatorMenuItem(),
                displayAsTableItem, flipTableItem, filterRowItem, clearColumnFiltersItem, copyTableTsvItem, tableMenu,
                new SeparatorMenuItem(),
                sortMenu,
                new SeparatorMenuItem(),
                filterItem, filterToFocusItem, filterActiveItem, removeFilterItem, removeAllFiltersItem,
                new SeparatorMenuItem(),
                deleteItem
        );

        // Apply uniform font styling to match the XML grid and other menus
        menu.setStyle("-fx-font-family: 'Segoe UI', Arial, sans-serif;");
        return menu;
    }

    private IconifyIcon createColoredIcon(String icon, ActionColor color) {
        IconifyIcon fontIcon = new IconifyIcon(icon);
        fontIcon.setIconSize(12);
        return SemanticIcon.paint(fontIcon, color);
    }

    static String typeLabel(JsonNodeType type) {
        return switch (type) {
            case STRING -> I18n.t("JsonGridContextMenu.type-string");
            case NUMBER -> I18n.t("JsonGridContextMenu.type-number");
            case BOOLEAN -> I18n.t("JsonGridContextMenu.type-boolean");
            case NULL -> I18n.t("JsonGridContextMenu.type-null");
            case OBJECT -> I18n.t("JsonGridContextMenu.type-object");
            case ARRAY -> I18n.t("JsonGridContextMenu.type-array");
            default -> type.name();
        };
    }

    private static String typeIcon(JsonNodeType type) {
        return switch (type) {
            case STRING -> "bi-quote";
            case NUMBER -> "bi-123";
            case BOOLEAN -> "bi-toggle-on";
            case NULL -> "bi-slash-circle";
            case OBJECT -> "bi-braces";
            case ARRAY -> "bi-list-ol";
            default -> "bi-question-circle";
        };
    }

    /** Creates an empty node of the given type ({@code ""}, {@code 0}, {@code false}, {@code null}, {@code {}}, {@code []}). */
    static JsonNode newNode(JsonNodeType type) {
        return switch (type) {
            case NUMBER -> new JsonPrimitive(BigInteger.ZERO);
            case BOOLEAN -> new JsonPrimitive(Boolean.FALSE);
            case NULL -> JsonPrimitive.nullValue();
            case OBJECT -> new JsonObject();
            case ARRAY -> new JsonArray();
            default -> new JsonPrimitive("");
        };
    }

    // ==================== Showing ====================

    @Override
    public void show(Node anchor, double screenX, double screenY, JsonNode selectedNode) {
        clickedTable = null;
        clickedRowIndex = -1;
        clickedColumnName = null;
        updateMenuState(selectedNode);
        contextMenu.show(anchor, screenX, screenY);
    }

    @Override
    public void show(Node anchor, double screenX, double screenY, JsonNode selectedNode,
                     RepeatingElementsTable table, int rowIndex, String columnName) {
        clickedTable = table;
        clickedRowIndex = rowIndex;
        clickedColumnName = columnName;
        updateMenuState(selectedNode);
        contextMenu.show(anchor, screenX, screenY);
    }

    @Override
    public void hide() {
        contextMenu.hide();
    }

    @Override
    public void appendItems(java.util.List<javafx.scene.control.MenuItem> items) {
        contextMenu.getItems().addAll(items);
    }

    /** @return the Table submenu (test hook) */
    Menu tableMenuForTest() {
        return tableMenu;
    }

    /** Enables/disables the items for the node; package-private test seam. */
    void updateMenuState(JsonNode node) {
        boolean hasSelection = node != null;
        boolean isRoot = isRoot(node);
        boolean isObject = node instanceof JsonObject;
        boolean isArray = node instanceof JsonArray;
        boolean parentIsObject = node != null && node.getParent() instanceof JsonObject;
        boolean parentIsArray = node != null && node.getParent() instanceof JsonArray;
        boolean hasParent = parentIsObject || parentIsArray;
        boolean hasClipboard = clipboardNode != null;
        boolean isInTableCell = clickedTable != null && clickedRowIndex >= 0 && clickedColumnName != null;

        addPropertyItem.setDisable(!(isObject || parentIsObject));
        addArrayItemItem.setDisable(!(isArray || parentIsArray));
        addSiblingBeforeItem.setDisable(!hasParent);
        addSiblingAfterItem.setDisable(!hasParent);
        renameItem.setDisable(!parentIsObject);
        duplicateItem.setDisable(!hasParent);
        copyItem.setDisable(!hasSelection);
        cutItem.setDisable(!hasParent);
        pasteItem.setDisable(!hasClipboard || !hasParent);
        pasteAsChildItem.setDisable(!hasClipboard || !(isObject || isArray));
        copyCellContentItem.setDisable(!isInTableCell && !(node instanceof JsonPrimitive));
        copyPathItem.setDisable(!hasSelection);
        copyNodeItem.setDisable(!hasSelection);
        changeTypeMenu.setDisable(!hasSelection || isRoot);
        moveUpItem.setDisable(!hasParent || isFirstChild(node));
        moveDownItem.setDisable(!hasParent || isLastChild(node));
        // the object itself, or the object a member belongs to
        JsonObject sortTarget = sortTarget(node);
        sortKeysItem.setVisible(sortTarget != null);
        sortKeysRecursiveItem.setVisible(sortTarget != null);
        deleteItem.setDisable(!hasSelection || isRoot);

        filterItem.setDisable(!viewActions.filterSupported().getAsBoolean());
        filterToFocusItem.setDisable(!hasSelection || isRoot);
        removeFilterItem.setDisable(!viewActions.hasFilter().getAsBoolean());
        removeAllFiltersItem.setDisable(!viewActions.hasAnyFilter().getAsBoolean());
        java.util.Optional<Boolean> filterActive = viewActions.filterActiveState().get();
        filterActiveItem.setDisable(filterActive.isEmpty());
        filterActiveItem.setSelected(filterActive.orElse(false));

        boolean isInTableColumn = clickedTable != null && clickedColumnName != null;
        boolean canSort = isInTableColumn && clickedTable.isColumnSortable(clickedColumnName);
        sortMenu.setVisible(canSort);

        // Table display toggles (canvas state): only while the selection belongs to an array of objects
        java.util.Optional<Boolean> tableState = viewActions.tableDisplayState().get();
        displayAsTableItem.setVisible(tableState.isPresent());
        displayAsTableItem.setSelected(tableState.orElse(false));
        java.util.Optional<Boolean> flipState = viewActions.flipState().get();
        flipTableItem.setVisible(flipState.isPresent());
        flipTableItem.setSelected(flipState.orElse(false));
        java.util.Optional<Boolean> filterRowState = viewActions.filterRowState().get();
        filterRowItem.setVisible(filterRowState.isPresent());
        filterRowItem.setSelected(filterRowState.orElse(false));
        clearColumnFiltersItem.setVisible(viewActions.hasColumnFilters().getAsBoolean());
        copyTableTsvItem.setVisible(clickedTable != null);

        // Whole-row / whole-column operations: only with a table context
        boolean inTable = clickedTable != null;
        tableMenu.setVisible(inTable);
        boolean hasRow = inTable && clickedRowIndex >= 0;
        insertRowBeforeItem.setDisable(!hasRow);
        insertRowAfterItem.setDisable(!hasRow);
        deleteRowItem.setDisable(!hasRow);
        renameColumnItem.setDisable(!(isInTableColumn && clickedTable.getColumn(clickedColumnName) != null));
    }

    private static boolean isRoot(JsonNode node) {
        return node != null && (node.getParent() == null || node.getParent() instanceof JsonDocument);
    }

    private static boolean isFirstChild(JsonNode node) {
        JsonNode parent = node != null ? node.getParent() : null;
        return parent == null || parent.indexOf(node) == 0;
    }

    private static boolean isLastChild(JsonNode node) {
        JsonNode parent = node != null ? node.getParent() : null;
        return parent == null || parent.indexOf(node) == parent.getChildCount() - 1;
    }

    // ==================== Actions ====================

    private JsonNode selected() {
        return context.getSelectionModel().getSelectedNode();
    }

    /** Adds a property to the selected object, or next to the selected property. */
    private void addProperty() {
        JsonNode selected = selected();
        JsonObject target;
        int index;
        if (selected instanceof JsonObject object) {
            target = object;
            index = -1;
        } else if (selected != null && selected.getParent() instanceof JsonObject parent) {
            target = parent;
            index = parent.indexOf(selected) + 1;
        } else {
            return;
        }
        NewValue value = showNewValueDialog(I18n.t("JsonGridContextMenu.add-property-title"), true, "newProperty");
        if (value == null) {
            return;
        }
        if (target.hasProperty(value.key())) {
            showWarningAlert(I18n.t("JsonGridContextMenu.cannot-add-property"), I18n.t("JsonGridContextMenu.object-has-property", value.key()));
            return;
        }
        execute(new AddPropertyCommand(target, value.key(), newNode(value.type()), index));
    }

    /** Appends an item to the selected array, or inserts one after the selected item. */
    private void addArrayItem() {
        JsonNode selected = selected();
        JsonArray target;
        int index;
        if (selected instanceof JsonArray array) {
            target = array;
            index = -1;
        } else if (selected != null && selected.getParent() instanceof JsonArray parent) {
            target = parent;
            index = parent.indexOf(selected) + 1;
        } else {
            return;
        }
        NewValue value = showNewValueDialog(I18n.t("JsonGridContextMenu.add-array-item-title"), false, null);
        if (value == null) {
            return;
        }
        execute(new AddArrayItemCommand(target, index, newNode(value.type())));
    }

    private void addSibling(boolean before) {
        JsonNode selected = selected();
        if (selected == null) {
            return;
        }
        JsonNode parent = selected.getParent();
        int index = parent != null ? parent.indexOf(selected) + (before ? 0 : 1) : -1;
        if (parent instanceof JsonObject object) {
            NewValue value = showNewValueDialog(I18n.t("JsonGridContextMenu.add-sibling-property-title"), true, "newProperty");
            if (value == null) {
                return;
            }
            if (object.hasProperty(value.key())) {
                showWarningAlert(I18n.t("JsonGridContextMenu.cannot-add-property"), I18n.t("JsonGridContextMenu.object-has-property", value.key()));
                return;
            }
            execute(new AddPropertyCommand(object, value.key(), newNode(value.type()), index));
        } else if (parent instanceof JsonArray array) {
            NewValue value = showNewValueDialog(I18n.t("JsonGridContextMenu.add-sibling-item-title"), false, null);
            if (value == null) {
                return;
            }
            execute(new AddArrayItemCommand(array, index, newNode(value.type())));
        }
    }

    private void renameKey() {
        JsonNode selected = selected();
        if (selected == null || !(selected.getParent() instanceof JsonObject parent)) {
            return;
        }
        String newKey = showInputDialog(I18n.t("JsonGridContextMenu.rename-key-title"), I18n.t("JsonGridContextMenu.new-key"), selected.getKey());
        if (newKey == null || newKey.trim().isEmpty() || newKey.trim().equals(selected.getKey())) {
            return;
        }
        if (parent.hasProperty(newKey.trim())) {
            showWarningAlert(I18n.t("JsonGridContextMenu.cannot-rename-key"), I18n.t("JsonGridContextMenu.object-has-property", newKey.trim()));
            return;
        }
        execute(new RenameKeyCommand(selected, newKey.trim()));
    }

    private void duplicateNode() {
        JsonNode selected = selected();
        if (selected == null || isRoot(selected)) {
            return;
        }
        execute(new DuplicateNodeCommand(selected));
    }

    private void copyNodeToInternalClipboard() {
        JsonNode selected = selected();
        if (selected == null) {
            return;
        }
        clipboardNode = selected.deepCopy();
        clipboardNode.setKey(selected.getKey());
        isCut = false;
    }

    private void cutNode() {
        JsonNode selected = selected();
        if (selected == null || isRoot(selected)) {
            return;
        }
        clipboardNode = selected;
        isCut = true;
    }

    private void pasteAsSibling() {
        JsonNode selected = selected();
        if (clipboardNode == null || selected == null || isRoot(selected)) {
            return;
        }
        JsonNode parent = selected.getParent();
        int index = parent.indexOf(selected) + 1;
        pasteInto(parent, index, selected);
    }

    private void pasteAsChild() {
        JsonNode selected = selected();
        if (clipboardNode == null || !(selected instanceof JsonObject || selected instanceof JsonArray)) {
            return;
        }
        pasteInto(selected, -1, null);
    }

    /**
     * Pastes the internal clipboard into a container; a cut node is moved (delete + add as
     * two commands, like the XML grid), a copied node is deep-copied. Object targets ask for
     * the key, defaulting to a unique variant of the clipboard node's key.
     */
    private void pasteInto(JsonNode target, int index, JsonNode anchor) {
        JsonNode toPaste = isCut ? clipboardNode : clipboardNode.deepCopy();
        if (target instanceof JsonObject object) {
            String defaultKey = uniqueKey(object, clipboardNode.getKey() != null ? clipboardNode.getKey() : "pasted");
            String key = showInputDialog(I18n.t("JsonGridContextMenu.paste-property-title"), I18n.t("JsonGridContextMenu.key"), defaultKey);
            if (key == null || key.trim().isEmpty()) {
                return;
            }
            key = key.trim();
            if (object.hasProperty(key) && object.getProperty(key) != clipboardNode) {
                showWarningAlert(I18n.t("JsonGridContextMenu.cannot-paste"), I18n.t("JsonGridContextMenu.object-has-property", key));
                return;
            }
            if (isCut) {
                context.executeCommand(new DeleteNodeCommand(clipboardNode));
                if (anchor != null && anchor.getParent() == object) {
                    index = object.indexOf(anchor) + 1;
                }
                clipboardNode = null;
                isCut = false;
            }
            execute(new AddPropertyCommand(object, key, toPaste, Math.min(index, object.getChildCount())));
        } else if (target instanceof JsonArray array) {
            if (isCut) {
                context.executeCommand(new DeleteNodeCommand(clipboardNode));
                if (anchor != null && anchor.getParent() == array) {
                    index = array.indexOf(anchor) + 1;
                }
                clipboardNode = null;
                isCut = false;
            }
            toPaste.setKey(null);
            execute(new AddArrayItemCommand(array, index < 0 ? -1 : Math.min(index, array.size()), toPaste));
        }
    }

    /** @return {@code base}, or {@code base_copy}, {@code base_copy2}, … if taken */
    static String uniqueKey(JsonObject object, String base) {
        if (!object.hasProperty(base)) {
            return base;
        }
        String candidate = base + "_copy";
        int n = 2;
        while (object.hasProperty(candidate)) {
            candidate = base + "_copy" + n++;
        }
        return candidate;
    }

    private void copyCellContent() {
        if (clickedTable != null && clickedRowIndex >= 0 && clickedColumnName != null) {
            String content = clickedTable.getRows().get(clickedRowIndex).getValue(clickedColumnName);
            if (content != null && !content.isEmpty()) {
                copyToClipboard(content);
            }
            return;
        }
        if (selected() instanceof JsonPrimitive primitive) {
            copyToClipboard(JsonGridRecord.cellText(primitive));
        }
    }

    private void copyPath() {
        if (clickedTable != null && clickedRowIndex >= 0 && clickedColumnName != null) {
            Object rowNode = clickedTable.getRows().get(clickedRowIndex).getNode();
            if (rowNode instanceof JsonObject object) {
                JsonNode property = object.getProperty(clickedColumnName);
                copyToClipboard(property != null ? property.getPath()
                        : object.getPath() + pathSegment(clickedColumnName));
                return;
            }
        }
        JsonNode selected = selected();
        if (selected != null) {
            copyToClipboard(selected.getPath());
        }
    }

    /** @return {@code .key} or {@code ['key']} for keys that are not plain identifiers */
    static String pathSegment(String key) {
        return key.matches("[a-zA-Z_][a-zA-Z0-9_]*") ? "." + key : "['" + key.replace("'", "\\'") + "']";
    }

    private void copyNodeJson() {
        JsonNode selected = selected();
        if (selected == null) {
            return;
        }
        copyToClipboard(selected.serialize(2, 0));
    }

    private void copyToClipboard(String text) {
        ClipboardContent content = new ClipboardContent();
        content.putString(text);
        Clipboard.getSystemClipboard().setContent(content);
    }

    private void changeType(JsonNodeType type) {
        JsonCommand command = typeChangeCommand(selected(), type);
        if (command != null) {
            execute(command);
        }
    }

    /**
     * The command converting a value to another type: primitive → primitive via
     * {@link ChangeValueTypeCommand} (the value is converted), otherwise a fresh empty node.
     *
     * @return the command, or {@code null} for the root, a missing node or an unchanged type
     */
    static JsonCommand typeChangeCommand(JsonNode node, JsonNodeType type) {
        if (node == null || isRoot(node) || node.getNodeType() == type) {
            return null;
        }
        boolean primitiveTarget = type != JsonNodeType.OBJECT && type != JsonNodeType.ARRAY;
        if (node instanceof JsonPrimitive primitive && primitiveTarget) {
            return new ChangeValueTypeCommand(primitive, type);
        }
        return new ReplaceNodeCommand(node, newNode(type));
    }

    // ==================== Table operations ====================

    private void insertRow(Placement placement) {
        if (clickedTable == null) {
            return;
        }
        JsonCommand cmd = JsonTableEditOps.insertRow(clickedTable, clickedRowIndex, placement);
        if (cmd != null) {
            execute(cmd);
        }
    }

    /** Deletes the clicked table row's value (one undo step). */
    private void deleteRow() {
        if (clickedTable == null || clickedRowIndex < 0 || clickedRowIndex >= clickedTable.getRows().size()) {
            return;
        }
        if (clickedTable.getRows().get(clickedRowIndex).getNode() instanceof JsonNode node
                && context.executeCommand(new DeleteNodeCommand(node))) {
            context.getSelectionModel().clearSelection();
            refresh();
        }
    }

    private void insertColumn(Placement placement) {
        if (clickedTable == null) {
            return;
        }
        String key = showInputDialog(I18n.t("JsonGridContextMenu.insert-column-title"), I18n.t("JsonGridContextMenu.key-of-new-property"), "newColumn");
        if (key == null || key.isBlank()) {
            return;
        }
        CompositeJsonCommand cmd = JsonTableEditOps.insertColumn(clickedTable, key.trim(), clickedColumnName, placement);
        if (!cmd.isEmpty()) {
            execute(cmd);
        }
    }

    /**
     * Renames a column (the property of that key in every object) after asking for the new
     * key; also the canvas' double-click-on-header entry point. A key already used by one of
     * the objects is rejected as a whole.
     */
    @Override
    public void renameColumn(RepeatingElementsTable table, String columnName) {
        if (table == null || columnName == null || table.getColumn(columnName) == null) {
            return;
        }
        String newKey = showInputDialog(I18n.t("JsonGridContextMenu.rename-column-title"), I18n.t("JsonGridContextMenu.new-key-for", columnName), columnName);
        if (newKey == null || newKey.isBlank() || newKey.trim().equals(columnName)) {
            return;
        }
        CompositeJsonCommand cmd = JsonTableEditOps.renameColumn(table, columnName, newKey.trim());
        if (cmd.isEmpty()) {
            return;
        }
        if (context.executeCommand(cmd)) {
            refresh();
        } else {
            showWarningAlert(I18n.t("JsonGridContextMenu.cannot-rename-column"), I18n.t("JsonGridContextMenu.row-has-property", newKey.trim()));
        }
    }

    private void moveNode(int direction) {
        JsonNode selected = selected();
        if (selected == null || isRoot(selected)) {
            return;
        }
        JsonNode parent = selected.getParent();
        int newIndex = parent.indexOf(selected) + direction;
        if (newIndex < 0 || newIndex >= parent.getChildCount()) {
            return;
        }
        execute(new MoveNodeCommand(selected, newIndex));
    }

    /**
     * "Delete" from the menu: on a table cell only that cell's property goes (like the Delete key
     * on a cell selection), elsewhere the selected node.
     */
    private void deleteFromMenu() {
        if (clickedTable != null && clickedColumnName != null && clickedRowIndex >= 0) {
            List<RepeatingElementsTable.TableColumn> columns = clickedTable.getColumns();
            for (int c = 0; c < columns.size(); c++) {
                if (columns.get(c).getName().equals(clickedColumnName)) {
                    CompositeJsonCommand cmd = JsonTableEditOps.deleteCells(
                            clickedTable, clickedRowIndex, c, clickedRowIndex, c, false);
                    if (!cmd.isEmpty() && context.executeCommand(cmd)) {
                        context.getSelectionModel().clearSelection();
                        refresh();
                    }
                    return;
                }
            }
        }
        deleteNode();
    }

    private void deleteNode() {
        JsonNode selected = selected();
        if (selected == null || isRoot(selected)) {
            return;
        }
        Alert alert = org.fxt.freexmltoolkit.util.DialogHelper.createStyledAlert(
                Alert.AlertType.CONFIRMATION, I18n.t("JsonGridContextMenu.delete-node-title"), I18n.t("JsonGridContextMenu.delete-node-question", nodeName(selected)),
                I18n.t("JsonGridContextMenu.cannot-undo-from-dialog"));
        Optional<ButtonType> result = alert.showAndWait();
        if (result.isPresent() && result.get() == ButtonType.OK
                && context.executeCommand(new DeleteNodeCommand(selected))) {
            context.getSelectionModel().clearSelection();
            refresh();
        }
    }

    private void sortColumn(boolean ascending) {
        if (clickedTable == null || clickedColumnName == null) {
            logger.warn("Sort column called without table context");
            return;
        }
        if (!clickedTable.isColumnSortable(clickedColumnName)) {
            showWarningAlert(I18n.t("JsonGridContextMenu.cannot-sort-column"), I18n.t("JsonGridContextMenu.column-nested-values"));
            return;
        }
        List<Object> nodes = clickedTable.getNodes();
        if (nodes.isEmpty() || !(nodes.get(0) instanceof JsonNode first) || !(first.getParent() instanceof JsonArray array)) {
            return;
        }
        logger.info("Sorting column '{}' {}", clickedColumnName, ascending ? "ascending" : "descending");
        SortArrayCommand sort = new SortArrayCommand(array, clickedColumnName, ascending,
                clickedTable.detectColumnDataType(clickedColumnName));
        if (sort.changesOrder()) { // already in that order: nothing to do, no undo step
            context.executeCommand(sort);
        }
        clickedTable.setSortState(clickedColumnName, ascending);
        refresh();
    }

    private static String nodeName(JsonNode node) {
        String label = JsonGridAdapter.labelOf(node);
        if (node instanceof JsonPrimitive primitive) {
            String text = JsonGridRecord.cellText(primitive);
            return label + " = " + (text.length() > 20 ? text.substring(0, 20) + "..." : text);
        }
        return label;
    }

    /** @return the object whose keys Sort Keys sorts: the selected object, else the selected member's object */
    private static JsonObject sortTarget(JsonNode node) {
        if (node instanceof JsonObject object) {
            return object;
        }
        return node != null && node.getParent() instanceof JsonObject parent ? parent : null;
    }

    private void sortKeys(boolean recursive) {
        JsonObject target = sortTarget(selected());
        if (target != null) {
            execute(new SortObjectKeysCommand(target, recursive));
        }
    }

    private void execute(JsonCommand command) {
        if (context.executeCommand(command)) {
            refresh();
        }
    }

    private void refresh() {
        if (refreshCallback != null) {
            refreshCallback.run();
        }
    }

    // ==================== Dialogs ====================

    /** Result of the add dialogs: the key (object targets only) and the value type. */
    record NewValue(String key, JsonNodeType type) {
    }

    private NewValue showNewValueDialog(String title, boolean askKey, String defaultKey) {
        Dialog<NewValue> dialog = DialogHelper.createDialog(null, null, null);
        dialog.setTitle(title);
        dialog.setHeaderText(askKey ? I18n.t("JsonGridContextMenu.enter-key-and-type") : I18n.t("JsonGridContextMenu.choose-value-type"));
        ButtonType addButtonType = new ButtonType(I18n.t("JsonGridContextMenu.add"), ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().addAll(addButtonType, ButtonType.CANCEL);

        GridPane grid = new GridPane();
        grid.setHgap(10);
        grid.setVgap(10);
        grid.setPadding(new Insets(20, 150, 10, 10));

        TextField keyField = new TextField(defaultKey != null ? defaultKey : "");
        keyField.setPrefWidth(250);
        ComboBox<JsonNodeType> typeBox = new ComboBox<>(FXCollections.observableArrayList(VALUE_TYPES));
        typeBox.setConverter(new javafx.util.StringConverter<>() {
            @Override
            public String toString(JsonNodeType type) {
                return type == null ? "" : typeLabel(type);
            }

            @Override
            public JsonNodeType fromString(String s) {
                return VALUE_TYPES.stream().filter(t -> typeLabel(t).equals(s)).findFirst().orElse(JsonNodeType.STRING);
            }
        });
        typeBox.getSelectionModel().select(JsonNodeType.STRING);
        typeBox.setPrefWidth(250);

        int row = 0;
        if (askKey) {
            grid.add(new Label(I18n.t("JsonGridContextMenu.key")), 0, row);
            grid.add(keyField, 1, row++);
        }
        grid.add(new Label(I18n.t("JsonGridContextMenu.type")), 0, row);
        grid.add(typeBox, 1, row);
        dialog.getDialogPane().setContent(grid);

        Node addButton = dialog.getDialogPane().lookupButton(addButtonType);
        if (askKey) {
            addButton.setDisable(keyField.getText().trim().isEmpty());
            keyField.textProperty().addListener((obs, o, n) -> addButton.setDisable(n == null || n.trim().isEmpty()));
        }
        dialog.setOnShown(e -> (askKey ? keyField : typeBox).requestFocus());
        dialog.setResultConverter(button -> button == addButtonType
                ? new NewValue(askKey ? keyField.getText().trim() : null, typeBox.getValue())
                : null);
        return dialog.showAndWait().orElse(null);
    }

    private String showInputDialog(String title, String header, String defaultValue) {
        TextInputDialog dialog = DialogHelper.createTextInputDialog(defaultValue);
        dialog.setTitle(title);
        dialog.setHeaderText(header);
        dialog.setContentText(null);
        return dialog.showAndWait().orElse(null);
    }

    private void showWarningAlert(String title, String message) {
        Alert alert = org.fxt.freexmltoolkit.util.DialogHelper.createStyledAlert(
                Alert.AlertType.WARNING, title, null, message);
        alert.showAndWait();
    }

    // ==================== Keyboard ====================

    /** @return whether only Ctrl (no Shift/Alt) is held - the plain clipboard shortcuts */
    private static boolean plainShortcut(KeyEvent event) {
        return event.isControlDown() && !event.isShiftDown() && !event.isAltDown();
    }

    @Override
    public void handleKeyPress(KeyEvent event, JsonNode selectedNode) {
        if (selectedNode == null) {
            return;
        }
        if (event.getCode() == KeyCode.DELETE) {
            context.getSelectionModel().setSelectedNode(selectedNode);
            deleteNode();
            event.consume();
        } else if (event.getCode() == KeyCode.F2) {
            context.getSelectionModel().setSelectedNode(selectedNode);
            renameKey();
            event.consume();
        } else if (event.isControlDown() && event.isAltDown() && event.getCode() == KeyCode.X) {
            context.getSelectionModel().setSelectedNode(selectedNode);
            copyPath();
            event.consume();
        } else if (event.isControlDown() && event.isAltDown() && event.getCode() == KeyCode.C) {
            context.getSelectionModel().setSelectedNode(selectedNode);
            copyNodeJson();
            event.consume();
        } else if (event.isControlDown() && event.isShiftDown() && event.getCode() == KeyCode.C) {
            context.getSelectionModel().setSelectedNode(selectedNode);
            copyCellContent();
            event.consume();
        } else if (plainShortcut(event) && event.getCode() == KeyCode.C) {
            context.getSelectionModel().setSelectedNode(selectedNode);
            copyNodeToInternalClipboard();
            event.consume();
        } else if (plainShortcut(event) && event.getCode() == KeyCode.X) {
            // Only plain Ctrl+X cuts: Ctrl+Shift+X must reach the shell (Query Console).
            context.getSelectionModel().setSelectedNode(selectedNode);
            cutNode();
            event.consume();
        } else if (event.isControlDown() && event.isShiftDown() && event.getCode() == KeyCode.V) {
            context.getSelectionModel().setSelectedNode(selectedNode);
            pasteAsChild();
            event.consume();
        } else if (event.isControlDown() && event.getCode() == KeyCode.V) {
            context.getSelectionModel().setSelectedNode(selectedNode);
            pasteAsSibling();
            event.consume();
        } else if (event.isControlDown() && event.getCode() == KeyCode.D) {
            context.getSelectionModel().setSelectedNode(selectedNode);
            duplicateNode();
            event.consume();
        } else if (event.isAltDown() && event.getCode() == KeyCode.UP) {
            context.getSelectionModel().setSelectedNode(selectedNode);
            moveNode(-1);
            event.consume();
        } else if (event.isAltDown() && event.getCode() == KeyCode.DOWN) {
            context.getSelectionModel().setSelectedNode(selectedNode);
            moveNode(1);
            event.consume();
        }
    }

    @Override
    public boolean hasClipboard() {
        return clipboardNode != null;
    }

    /** Copies the clicked table (header line + every row) as tab-separated text and HTML, for spreadsheets. */
    private void copyTableAsTsv() {
        if (clickedTable == null) {
            return;
        }
        javafx.scene.input.Clipboard.getSystemClipboard().setContent(
                org.fxt.freexmltoolkit.controls.v2.xmleditor.view.TsvClipboard.tableContent(clickedTable));
    }

}
