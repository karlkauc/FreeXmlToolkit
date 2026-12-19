package org.fxt.freexmltoolkit.controls.v2.xmleditor.view;

import java.util.List;
import java.util.Optional;

import javafx.collections.FXCollections;
import javafx.geometry.Insets;
import javafx.scene.Node;
import javafx.scene.control.Alert;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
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
import javafx.scene.layout.GridPane;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.fxt.freexmltoolkit.controls.icons.IconifyIcon;
import org.fxt.freexmltoolkit.controls.theme.ActionColor;
import org.fxt.freexmltoolkit.controls.theme.SemanticIcon;
import org.fxt.freexmltoolkit.controls.v2.xmleditor.commands.AddElementCommand;
import org.fxt.freexmltoolkit.controls.v2.xmleditor.commands.AddElementInOrderCommand;
import org.fxt.freexmltoolkit.controls.v2.xmleditor.commands.ChildOrder;
import org.fxt.freexmltoolkit.controls.v2.xmleditor.commands.CompositeXmlCommand;
import org.fxt.freexmltoolkit.controls.v2.xmleditor.commands.DeleteNodeCommand;
import org.fxt.freexmltoolkit.controls.v2.xmleditor.commands.MoveNodeCommand;
import org.fxt.freexmltoolkit.controls.v2.xmleditor.commands.RenameNodeCommand;
import org.fxt.freexmltoolkit.controls.v2.xmleditor.commands.SetAttributeCommand;
import org.fxt.freexmltoolkit.controls.v2.xmleditor.commands.SetElementTextCommand;
import org.fxt.freexmltoolkit.controls.v2.xmleditor.commands.SortElementsCommand;
import org.fxt.freexmltoolkit.controls.v2.xmleditor.commands.WrapInElementCommand;
import org.fxt.freexmltoolkit.controls.v2.xmleditor.commands.XmlCommand;
import org.fxt.freexmltoolkit.controls.v2.xmleditor.editor.XmlEditorContext;
import org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlDocument;
import org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlElement;
import org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlNode;
import org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlNodeXPath;
import org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlText;
import org.fxt.freexmltoolkit.controls.v2.xmleditor.schema.XmlSchemaProvider;
import org.fxt.freexmltoolkit.i18n.I18n;
import org.fxt.freexmltoolkit.util.DialogHelper;

/**
 * Context menu for XML Grid View with all editing operations.
 */
public class XmlGridContextMenu implements GridContextMenu<XmlNode> {

    private static final Logger logger = LogManager.getLogger(XmlGridContextMenu.class);

    private final XmlEditorContext context;
    private final ContextMenu contextMenu;
    private final Runnable refreshCallback;

    // Clipboard
    private XmlElement clipboardElement;
    private boolean isCut;

    // Table cell context (for grid operations)
    private RepeatingElementsTable clickedTable;
    private int clickedRowIndex = -1;
    private String clickedColumnName;

    // Menu Items
    private MenuItem addElementItem;
    private MenuItem addAttributeItem;
    private MenuItem addTextItem;
    private MenuItem addSiblingBeforeItem;
    private MenuItem addSiblingAfterItem;
    private MenuItem renameItem;
    private MenuItem duplicateItem;
    private MenuItem copyItem;
    private MenuItem cutItem;
    private MenuItem pasteItem;
    private MenuItem pasteAsChildItem;
    private MenuItem copyCellContentItem;
    private MenuItem copyXPathItem;
    private MenuItem copyNodeItem;
    private MenuItem goToDefinitionItem;
    private MenuItem moveUpItem;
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
    private MenuItem wrapInElementItem;
    private MenuItem editRawTextItem;
    private MenuItem filterItem;
    private MenuItem addFormulaItem;
    private CheckMenuItem storeFormulaItem;
    private MenuItem recalculateFormulasItem;
    private MenuItem filterToFocusItem;
    private MenuItem removeFilterItem;
    private MenuItem removeAllFiltersItem;
    private CheckMenuItem filterActiveItem;
    private CheckMenuItem saveFilterItem;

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

    public XmlGridContextMenu(XmlEditorContext context, Runnable refreshCallback) {
        this(context, refreshCallback, GridContextMenu.ViewActions.none());
    }

    public XmlGridContextMenu(XmlEditorContext context, Runnable refreshCallback,
                              GridContextMenu.ViewActions viewActions) {
        this.context = context;
        this.refreshCallback = refreshCallback;
        this.viewActions = viewActions != null ? viewActions : GridContextMenu.ViewActions.none();
        this.contextMenu = buildContextMenu();
    }

    private ContextMenu buildContextMenu() {
        ContextMenu menu = new ContextMenu();

        // === Add Submenu ===
        Menu addMenu = new Menu(I18n.t("XmlGridContextMenu.add"));
        addMenu.setGraphic(createColoredIcon("bi-plus-circle", ActionColor.CREATE));

        addElementItem = new MenuItem(I18n.t("XmlGridContextMenu.child-element"));
        addElementItem.setGraphic(createColoredIcon("bi-code-slash", ActionColor.CREATE));
        addElementItem.setOnAction(e -> addChildElement());

        addAttributeItem = new MenuItem(I18n.t("XmlGridContextMenu.attribute"));
        addAttributeItem.setGraphic(createColoredIcon("bi-at", ActionColor.CREATE));
        addAttributeItem.setOnAction(e -> addAttribute());

        addTextItem = new MenuItem(I18n.t("XmlGridContextMenu.text-content"));
        addTextItem.setGraphic(createColoredIcon("bi-fonts", ActionColor.CREATE));
        addTextItem.setOnAction(e -> addTextContent());

        addSiblingBeforeItem = new MenuItem(I18n.t("XmlGridContextMenu.sibling-before"));
        addSiblingBeforeItem.setGraphic(createColoredIcon("bi-arrow-up", ActionColor.CREATE));
        addSiblingBeforeItem.setOnAction(e -> addSiblingElement(true));

        addSiblingAfterItem = new MenuItem(I18n.t("XmlGridContextMenu.sibling-after"));
        addSiblingAfterItem.setGraphic(createColoredIcon("bi-arrow-down", ActionColor.CREATE));
        addSiblingAfterItem.setOnAction(e -> addSiblingElement(false));

        addMenu.getItems().addAll(
                addElementItem, addAttributeItem, addTextItem,
                new SeparatorMenuItem(),
                addSiblingBeforeItem, addSiblingAfterItem
        );

        // === Edit Items ===
        renameItem = new MenuItem(I18n.t("XmlGridContextMenu.rename"));
        renameItem.setGraphic(createColoredIcon("bi-pencil", ActionColor.MODIFY));
        renameItem.setOnAction(e -> renameElement());
        renameItem.setAccelerator(new KeyCodeCombination(KeyCode.F2));

        duplicateItem = new MenuItem(I18n.t("XmlGridContextMenu.duplicate"));
        duplicateItem.setGraphic(createColoredIcon("bi-files", ActionColor.CREATE));
        duplicateItem.setOnAction(e -> duplicateElement());
        duplicateItem.setAccelerator(new KeyCodeCombination(KeyCode.D, KeyCombination.CONTROL_DOWN));

        // === Clipboard ===
        copyItem = new MenuItem(I18n.t("XmlGridContextMenu.copy"));
        copyItem.setGraphic(createColoredIcon("bi-clipboard", ActionColor.NEUTRAL));
        copyItem.setOnAction(e -> copyElement());
        copyItem.setAccelerator(new KeyCodeCombination(KeyCode.C, KeyCombination.CONTROL_DOWN));

        cutItem = new MenuItem(I18n.t("XmlGridContextMenu.cut"));
        cutItem.setGraphic(createColoredIcon("bi-scissors", ActionColor.DELETE));
        cutItem.setOnAction(e -> cutElement());
        cutItem.setAccelerator(new KeyCodeCombination(KeyCode.X, KeyCombination.CONTROL_DOWN));

        pasteItem = new MenuItem(I18n.t("XmlGridContextMenu.paste-as-sibling"));
        pasteItem.setGraphic(createColoredIcon("bi-clipboard-check", ActionColor.CREATE));
        pasteItem.setOnAction(e -> pasteAsSibling());
        pasteItem.setAccelerator(new KeyCodeCombination(KeyCode.V, KeyCombination.CONTROL_DOWN));

        pasteAsChildItem = new MenuItem(I18n.t("XmlGridContextMenu.paste-as-child"));
        pasteAsChildItem.setGraphic(createColoredIcon("bi-clipboard-plus", ActionColor.CREATE));
        pasteAsChildItem.setOnAction(e -> pasteAsChild());
        pasteAsChildItem.setAccelerator(new KeyCodeCombination(KeyCode.V, KeyCombination.CONTROL_DOWN, KeyCombination.SHIFT_DOWN));

        copyCellContentItem = new MenuItem(I18n.t("XmlGridContextMenu.copy-cell-content"));
        copyCellContentItem.setGraphic(createColoredIcon("bi-clipboard-data", ActionColor.NEUTRAL));
        copyCellContentItem.setOnAction(e -> copyCellContent());
        copyCellContentItem.setAccelerator(new KeyCodeCombination(KeyCode.C, KeyCombination.CONTROL_DOWN, KeyCombination.SHIFT_DOWN));

        copyXPathItem = new MenuItem(I18n.t("XmlGridContextMenu.copy-xpath"));
        copyXPathItem.setGraphic(createColoredIcon("bi-diagram-3", ActionColor.NEUTRAL));
        copyXPathItem.setOnAction(e -> copyXPath());
        // Ctrl+Alt+X: Ctrl+Shift+X belongs to the global Query Console toggle.
        copyXPathItem.setAccelerator(new KeyCodeCombination(KeyCode.X, KeyCombination.CONTROL_DOWN, KeyCombination.ALT_DOWN));

        copyNodeItem = new MenuItem(I18n.t("XmlGridContextMenu.copy-node-xml"));
        copyNodeItem.setGraphic(createColoredIcon("bi-clipboard-data", ActionColor.NEUTRAL));
        copyNodeItem.setOnAction(e -> copyNode(true));
        copyNodeItem.setAccelerator(new KeyCodeCombination(KeyCode.C, KeyCombination.CONTROL_DOWN, KeyCombination.ALT_DOWN));

        // === Go to Definition (navigate to XSD schema definition) ===
        goToDefinitionItem = new MenuItem(I18n.t("XmlGridContextMenu.go-to-definition"));
        goToDefinitionItem.setGraphic(createColoredIcon("bi-box-arrow-up-right", ActionColor.NAVIGATE));
        goToDefinitionItem.setOnAction(e -> goToDefinition());

        // === Move ===
        moveUpItem = new MenuItem(I18n.t("XmlGridContextMenu.move-up"));
        moveUpItem.setGraphic(createColoredIcon("bi-arrow-up-circle", ActionColor.STRUCTURE));
        moveUpItem.setOnAction(e -> moveElement(-1));
        moveUpItem.setAccelerator(new KeyCodeCombination(KeyCode.UP, KeyCombination.ALT_DOWN));

        moveDownItem = new MenuItem(I18n.t("XmlGridContextMenu.move-down"));
        moveDownItem.setGraphic(createColoredIcon("bi-arrow-down-circle", ActionColor.STRUCTURE));
        moveDownItem.setOnAction(e -> moveElement(1));
        moveDownItem.setAccelerator(new KeyCodeCombination(KeyCode.DOWN, KeyCombination.ALT_DOWN));

        wrapInElementItem = new MenuItem(I18n.t("XmlGridContextMenu.wrap-in-element"));
        wrapInElementItem.setGraphic(createColoredIcon("bi-box-arrow-in-down", ActionColor.STRUCTURE));
        wrapInElementItem.setOnAction(e -> wrapInElement());
        wrapInElementItem.setAccelerator(new KeyCodeCombination(KeyCode.W,
                KeyCombination.SHORTCUT_DOWN, KeyCombination.ALT_DOWN));

        editRawTextItem = new MenuItem(I18n.t("XmlGridContextMenu.edit-as-raw-text"));
        editRawTextItem.setGraphic(createColoredIcon("bi-code-slash", ActionColor.MODIFY));
        editRawTextItem.setOnAction(e -> editAsRawText());
        editRawTextItem.setAccelerator(new KeyCodeCombination(KeyCode.R,
                KeyCombination.SHORTCUT_DOWN, KeyCombination.ALT_DOWN));

        addFormulaItem = new MenuItem(I18n.t("XmlGridContextMenu.add-formula"));
        addFormulaItem.setGraphic(createColoredIcon("bi-calculator", ActionColor.CREATE));
        addFormulaItem.setOnAction(e -> addFormula());
        storeFormulaItem = new CheckMenuItem(I18n.t("XmlGridContextMenu.store-formula-result-in-document"));
        storeFormulaItem.setGraphic(createColoredIcon("bi-save", ActionColor.TOOL));
        storeFormulaItem.setOnAction(e -> toggleStoreFormula());
        recalculateFormulasItem = new MenuItem(I18n.t("XmlGridContextMenu.recalculate-stored-formula-results"));
        recalculateFormulasItem.setGraphic(createColoredIcon("bi-arrow-repeat", ActionColor.TOOL));
        recalculateFormulasItem.setOnAction(e -> recalculateFormulas());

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
        saveFilterItem = new CheckMenuItem(I18n.t("XmlGridContextMenu.save-filter-in-document"));
        saveFilterItem.setGraphic(createColoredIcon("bi-save", ActionColor.TOOL));
        saveFilterItem.setOnAction(e -> viewActions.toggleFilterSaved().run());

        // === Expand/Collapse (canvas actions) ===
        expandFullyItem = new MenuItem(I18n.t("XmlGridContextMenu.expand-fully"));
        expandFullyItem.setGraphic(createColoredIcon("bi-chevron-double-down", ActionColor.NEUTRAL));
        expandFullyItem.setOnAction(e -> viewActions.expandFully().run());
        expandFullyItem.setAccelerator(new KeyCodeCombination(KeyCode.PLUS,
                KeyCombination.SHORTCUT_DOWN, KeyCombination.SHIFT_DOWN));

        collapseUnselectedItem = new MenuItem(I18n.t("XmlGridContextMenu.collapse-unselected"));
        collapseUnselectedItem.setGraphic(createColoredIcon("bi-chevron-double-up", ActionColor.NEUTRAL));
        collapseUnselectedItem.setOnAction(e -> viewActions.collapseUnselected().run());
        collapseUnselectedItem.setAccelerator(new KeyCodeCombination(KeyCode.MINUS,
                KeyCombination.SHORTCUT_DOWN, KeyCombination.SHIFT_DOWN));

        displayAsTableItem = new CheckMenuItem(I18n.t("XmlGridContextMenu.display-as-table"));
        displayAsTableItem.setGraphic(createColoredIcon("bi-table", ActionColor.NEUTRAL));
        displayAsTableItem.setOnAction(e -> viewActions.toggleTableDisplay().run());

        flipTableItem = new CheckMenuItem(I18n.t("XmlGridContextMenu.flip-rows-columns"));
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

        copyTableTsvItem = new MenuItem(I18n.t("XmlGridContextMenu.copy-table-as-tab-separated"));
        copyTableTsvItem.setGraphic(createColoredIcon("bi-file-earmark-spreadsheet", ActionColor.NEUTRAL));
        copyTableTsvItem.setOnAction(e -> copyTableAsTsv());

        // === Table operations ===
        tableMenu = new Menu(I18n.t("XmlGridContextMenu.table"));
        tableMenu.setGraphic(createColoredIcon("bi-grid-3x3", ActionColor.STRUCTURE));
        insertRowBeforeItem = new MenuItem(I18n.t("XmlGridContextMenu.insert-row-before"));
        insertRowBeforeItem.setGraphic(createColoredIcon("bi-arrow-bar-up", ActionColor.CREATE));
        insertRowBeforeItem.setOnAction(e -> insertRow(TableEditOps.Placement.BEFORE));
        insertRowAfterItem = new MenuItem(I18n.t("XmlGridContextMenu.insert-row-after"));
        insertRowAfterItem.setGraphic(createColoredIcon("bi-arrow-bar-down", ActionColor.CREATE));
        insertRowAfterItem.setOnAction(e -> insertRow(TableEditOps.Placement.AFTER));
        appendRowItem = new MenuItem(I18n.t("XmlGridContextMenu.append-row"));
        appendRowItem.setGraphic(createColoredIcon("bi-plus-square", ActionColor.CREATE));
        appendRowItem.setOnAction(e -> insertRow(TableEditOps.Placement.APPEND));
        deleteRowItem = new MenuItem(I18n.t("XmlGridContextMenu.delete-row"));
        deleteRowItem.setGraphic(createColoredIcon("bi-trash", ActionColor.DELETE));
        deleteRowItem.setOnAction(e -> deleteRow());
        insertColumnBeforeItem = new MenuItem(I18n.t("XmlGridContextMenu.insert-column-before"));
        insertColumnBeforeItem.setGraphic(createColoredIcon("bi-arrow-bar-left", ActionColor.CREATE));
        insertColumnBeforeItem.setOnAction(e -> insertColumn(TableEditOps.Placement.BEFORE));
        insertColumnAfterItem = new MenuItem(I18n.t("XmlGridContextMenu.insert-column-after"));
        insertColumnAfterItem.setGraphic(createColoredIcon("bi-arrow-bar-right", ActionColor.CREATE));
        insertColumnAfterItem.setOnAction(e -> insertColumn(TableEditOps.Placement.AFTER));
        renameColumnItem = new MenuItem(I18n.t("XmlGridContextMenu.rename-column"));
        renameColumnItem.setGraphic(createColoredIcon("bi-pencil", ActionColor.MODIFY));
        renameColumnItem.setOnAction(e -> renameColumn(clickedTable, clickedColumnName));
        expandCellsItem = new MenuItem(I18n.t("XmlGridContextMenu.expand-selected-cells"));
        expandCellsItem.setGraphic(createColoredIcon("bi-plus-square-dotted", ActionColor.NEUTRAL));
        expandCellsItem.setAccelerator(new javafx.scene.input.KeyCharacterCombination("+"));
        expandCellsItem.setOnAction(e -> viewActions.expandOneLevel().run());
        collapseCellsItem = new MenuItem(I18n.t("XmlGridContextMenu.collapse-selected-cells"));
        collapseCellsItem.setGraphic(createColoredIcon("bi-dash-square-dotted", ActionColor.NEUTRAL));
        collapseCellsItem.setAccelerator(new javafx.scene.input.KeyCharacterCombination("-"));
        collapseCellsItem.setOnAction(e -> viewActions.collapseOneLevel().run());
        tableMenu.getItems().addAll(insertRowBeforeItem, insertRowAfterItem, appendRowItem, deleteRowItem,
                new SeparatorMenuItem(), insertColumnBeforeItem, insertColumnAfterItem, renameColumnItem,
                new SeparatorMenuItem(), expandCellsItem, collapseCellsItem);

        expandAllItem = new MenuItem(I18n.t("XmlGridContextMenu.expand-all"));
        expandAllItem.setGraphic(createColoredIcon("bi-arrows-expand", ActionColor.NEUTRAL));
        expandAllItem.setOnAction(e -> viewActions.expandAll().run());

        collapseAllItem = new MenuItem(I18n.t("XmlGridContextMenu.collapse-all"));
        collapseAllItem.setGraphic(createColoredIcon("bi-arrows-collapse", ActionColor.NEUTRAL));
        collapseAllItem.setOnAction(e -> viewActions.collapseAll().run());

        // === Sort (for table columns) ===
        sortMenu = new Menu(I18n.t("XmlGridContextMenu.sort-column"));
        sortMenu.setGraphic(createColoredIcon("bi-sort-down", ActionColor.TOOL));

        sortAscendingItem = new MenuItem(I18n.t("XmlGridContextMenu.sort-ascending"));
        sortAscendingItem.setGraphic(createColoredIcon("bi-sort-up", ActionColor.TOOL));
        sortAscendingItem.setOnAction(e -> sortColumn(true));

        sortDescendingItem = new MenuItem(I18n.t("XmlGridContextMenu.sort-descending"));
        sortDescendingItem.setGraphic(createColoredIcon("bi-sort-down-alt", ActionColor.TOOL));
        sortDescendingItem.setOnAction(e -> sortColumn(false));

        sortMenu.getItems().addAll(sortAscendingItem, sortDescendingItem);

        // === Delete ===
        deleteItem = new MenuItem(I18n.t("XmlGridContextMenu.delete"));
        deleteItem.setGraphic(createColoredIcon("bi-trash", ActionColor.DELETE));
        deleteItem.setOnAction(e -> deleteFromMenu());
        deleteItem.setAccelerator(new KeyCodeCombination(KeyCode.DELETE));

        // Build menu
        menu.getItems().addAll(
                addMenu,
                new SeparatorMenuItem(),
                renameItem, duplicateItem,
                new SeparatorMenuItem(),
                copyItem, cutItem, pasteItem, pasteAsChildItem,
                new SeparatorMenuItem(),
                copyCellContentItem, copyXPathItem, copyNodeItem,
                new SeparatorMenuItem(),
                goToDefinitionItem,
                new SeparatorMenuItem(),
                moveUpItem, moveDownItem, wrapInElementItem, editRawTextItem,
                new SeparatorMenuItem(),
                expandFullyItem, collapseUnselectedItem, expandAllItem, collapseAllItem,
                new SeparatorMenuItem(),
                displayAsTableItem, flipTableItem, filterRowItem, clearColumnFiltersItem, copyTableTsvItem, tableMenu, sortMenu,
                filterItem, filterToFocusItem, filterActiveItem, saveFilterItem, removeFilterItem, removeAllFiltersItem,
                new SeparatorMenuItem(),
                addFormulaItem, storeFormulaItem, recalculateFormulasItem,
                new SeparatorMenuItem(),
                deleteItem
        );

        // Apply uniform font styling to match XSD Editor and other menus
        menu.setStyle("-fx-font-family: 'Segoe UI', Arial, sans-serif;");

        return menu;
    }

    /**
     * Creates a colored IconifyIcon for menu items.
     * Matches the style from XsdContextMenuFactory for consistent look & feel.
     *
     * @param icon the Bootstrap icon
     * @param color the hex color code (e.g., ActionColor.CREATE)
     * @return the configured IconifyIcon
     */
    private IconifyIcon createColoredIcon(String icon, ActionColor color) {
        IconifyIcon fontIcon = new IconifyIcon(icon);
        fontIcon.setIconSize(12);
        return SemanticIcon.paint(fontIcon, color);
    }

    @Override
    public void show(Node anchor, double screenX, double screenY, XmlNode selectedNode) {
        // Clear table cell context for non-table nodes
        clickedTable = null;
        clickedRowIndex = -1;
        clickedColumnName = null;

        updateMenuState(selectedNode);
        contextMenu.show(anchor, screenX, screenY);
    }

    @Override
    public void show(Node anchor, double screenX, double screenY, XmlNode selectedNode,
                     RepeatingElementsTable table, int rowIndex, String columnName) {
        // Store table cell context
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

    /** @return whether the menu is showing (for tests) */
    boolean isShowing() {
        return contextMenu.isShowing();
    }

    private void updateMenuState(XmlNode node) {
        boolean hasSelection = node != null;
        boolean isElement = node instanceof XmlElement;
        boolean isRoot = node != null && node.getParent() instanceof XmlDocument;
        boolean canMove = isElement && !isRoot && node.getParent() != null;
        boolean hasClipboard = clipboardElement != null;
        boolean hasTextContent = false;
        boolean hasElementChildren = false;

        // Check if we're in a table cell context
        boolean isInTableCell = clickedTable != null && clickedRowIndex >= 0 && clickedColumnName != null;

        if (isElement) {
            XmlElement element = (XmlElement) node;
            hasTextContent = element.hasNonWhitespaceTextContent();
            hasElementChildren = element.hasElementChildren();
        }

        // Mutual exclusivity: cannot add child if has text, cannot add text if has children
        addElementItem.setDisable(!isElement || hasTextContent);
        addAttributeItem.setDisable(!isElement);
        addTextItem.setDisable(!isElement || hasElementChildren);
        addSiblingBeforeItem.setDisable(!isElement || isRoot);
        addSiblingAfterItem.setDisable(!isElement || isRoot);
        renameItem.setDisable(!isElement);
        duplicateItem.setDisable(!isElement || isRoot);
        copyItem.setDisable(!isElement);
        cutItem.setDisable(!isElement || isRoot);
        pasteItem.setDisable(!hasClipboard || !isElement || isRoot);
        pasteAsChildItem.setDisable(!hasClipboard || !isElement || hasTextContent);

        // Copy Cell Content: Enable in table cell context OR if element has text content
        copyCellContentItem.setDisable(!isInTableCell && !hasTextContent);

        copyXPathItem.setDisable(!isElement);
        // Copy Node (XML): any element, text, comment or CDATA node can be serialized.
        copyNodeItem.setDisable(!(node instanceof XmlElement || node instanceof XmlText
                || node instanceof org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlComment
                || node instanceof org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlCData));
        // Go to Definition: only for elements, and only when a schema is bound and a handler is wired.
        goToDefinitionItem.setDisable(!isElement || !context.hasSchema()
                || context.getGoToDefinitionHandler() == null);
        moveUpItem.setDisable(!canMove || isFirstChild(node));
        moveDownItem.setDisable(!canMove || isLastChild(node));
        deleteItem.setDisable(!hasSelection || isRoot);
        wrapInElementItem.setDisable(!hasSelection || node instanceof XmlDocument || node.getParent() == null);
        editRawTextItem.setDisable(!isElement);
        filterItem.setDisable(!viewActions.filterSupported().getAsBoolean());
        filterToFocusItem.setDisable(!isElement || isRoot);
        removeFilterItem.setDisable(!viewActions.hasFilter().getAsBoolean());
        removeAllFiltersItem.setDisable(!viewActions.hasAnyFilter().getAsBoolean());
        java.util.Optional<Boolean> active = viewActions.filterActiveState().get();
        filterActiveItem.setDisable(active.isEmpty());
        filterActiveItem.setSelected(active.orElse(false));
        java.util.Optional<Boolean> saved = viewActions.filterSavedState().get();
        saveFilterItem.setDisable(saved.isEmpty());
        saveFilterItem.setSelected(saved.orElse(false));
        addFormulaItem.setDisable(formulaTarget() == null);
        boolean isFormula = GridFormulas.isFormula(node);
        storeFormulaItem.setVisible(isFormula);
        storeFormulaItem.setSelected(isFormula
                && GridFormulas.parse(((org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlProcessingInstruction) node).getData()).store());

        // Sort menu: Visible when clicking on a sortable table column (either header or data cell)
        // Note: clickedRowIndex can be -1 for column header clicks
        boolean isInTableColumn = clickedTable != null && clickedColumnName != null;
        boolean canSort = isInTableColumn && clickedTable.isColumnSortable(clickedColumnName);
        sortMenu.setVisible(canSort);

        // Table display toggles (canvas state): only while the selection belongs to a repeating group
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
        boolean hasColumn = isInTableColumn && clickedTable.getColumn(clickedColumnName) != null
                && clickedTable.getColumn(clickedColumnName).getType() != RepeatingElementsTable.ColumnType.TEXT_CONTENT;
        renameColumnItem.setDisable(!hasColumn);
    }

    /**
     * Edits the selected element's content as raw markup in a dialog and replaces the children
     * with the parsed result (one undo step); not well-formed markup is reported and the
     * dialog reopens with the typed text.
     */
    private void editAsRawText() {
        if (!(context.getSelectionModel().getSelectedNode() instanceof XmlElement element)) {
            return;
        }
        String text = RawTextContent.of(element);
        while (true) {
            java.util.Optional<String> edited = showRawTextDialog(element.getName(), text);
            if (edited.isEmpty()) {
                return;
            }
            text = edited.get();
            try {
                java.util.List<XmlNode> nodes = RawTextContent.parse(text);
                if (context.executeCommand(
                        new org.fxt.freexmltoolkit.controls.v2.xmleditor.commands.ReplaceChildrenCommand(element, nodes))) {
                    refresh();
                }
                return;
            } catch (IllegalArgumentException e) {
                showWarningAlert(I18n.t("XmlGridContextMenu.not-well-formed-title"), I18n.t("XmlGridContextMenu.content-not-well-formed", e.getMessage()));
            }
        }
    }

    private java.util.Optional<String> showRawTextDialog(String elementName, String text) {
        javafx.scene.control.Dialog<String> dialog = DialogHelper.createDialog(null, null, null);
        dialog.setTitle(I18n.t("XmlGridContextMenu.edit-as-raw-text-title"));
        dialog.setHeaderText(I18n.t("XmlGridContextMenu.raw-text-header", elementName));
        javafx.scene.control.TextArea area = new javafx.scene.control.TextArea(text);
        area.setId("grid-raw-text-area");
        area.setWrapText(true);
        area.setPrefSize(640, 320);
        area.setStyle("-fx-font-family: 'JetBrains Mono', monospace;");
        dialog.getDialogPane().setContent(area);
        dialog.getDialogPane().getButtonTypes().addAll(
                javafx.scene.control.ButtonType.OK, javafx.scene.control.ButtonType.CANCEL);
        dialog.setResultConverter(button -> button == javafx.scene.control.ButtonType.OK ? area.getText() : null);
        javafx.application.Platform.runLater(area::requestFocus);
        return dialog.showAndWait();
    }

    // ==================== Formulas ====================

    /**
     * @return the element a new formula goes to: inside an embedded table the element that holds
     *         the table (a formula on a single member or cell could not be shown in the table),
     *         otherwise the selected element; {@code null} when there is none
     */
    XmlElement formulaTarget() {
        if (clickedTable != null && !clickedTable.getRows().isEmpty()
                && clickedTable.getRows().getFirst().getElement() != null
                && clickedTable.getRows().getFirst().getElement().getParent() instanceof XmlElement holder) {
            return holder;
        }
        return context.getSelectionModel().getSelectedNode() instanceof XmlElement element ? element : null;
    }

    /**
     * Adds a formula as the element's last child and reveals its row (expanding the element when
     * the formula is its first child to show).
     *
     * @return the new formula instruction, or {@code null} when the edit failed
     */
    org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlProcessingInstruction insertFormula(
            XmlElement target, GridFormulas.Formula formula) {
        var pi = GridFormulas.create(formula);
        if (!context.executeCommand(new org.fxt.freexmltoolkit.controls.v2.xmleditor.commands.InsertNodeCommand(
                target, pi, -1))) {
            return null;
        }
        refresh();
        viewActions.revealNode().accept(pi);
        return pi;
    }

    /** Asks for a formula name and expression and adds the formula to {@link #formulaTarget()}. */
    private void addFormula() {
        XmlElement element = formulaTarget();
        if (element == null) {
            return;
        }
        javafx.scene.control.Dialog<GridFormulas.Formula> dialog = DialogHelper.createDialog(null, null, null);
        dialog.setTitle(I18n.t("XmlGridContextMenu.add-formula-title"));
        dialog.setHeaderText(I18n.t("XmlGridContextMenu.formula-header", element.getName()));
        javafx.scene.control.TextField name = new javafx.scene.control.TextField("formula");
        name.setId("grid-formula-name");
        javafx.scene.control.TextField expression = new javafx.scene.control.TextField();
        expression.setId("grid-formula-expression");
        expression.setPrefColumnCount(40);
        javafx.scene.layout.GridPane grid = new javafx.scene.layout.GridPane();
        grid.setHgap(8);
        grid.setVgap(8);
        grid.addRow(0, new javafx.scene.control.Label(I18n.t("XmlGridContextMenu.name")), name);
        grid.addRow(1, new javafx.scene.control.Label(I18n.t("XmlGridContextMenu.expression")), expression);
        dialog.getDialogPane().setContent(grid);
        dialog.getDialogPane().getButtonTypes().addAll(
                javafx.scene.control.ButtonType.OK, javafx.scene.control.ButtonType.CANCEL);
        dialog.setResultConverter(button -> button == javafx.scene.control.ButtonType.OK
                && !name.getText().isBlank() && !expression.getText().isBlank()
                ? new GridFormulas.Formula(name.getText().strip(), expression.getText().strip(), false) : null);
        javafx.application.Platform.runLater(expression::requestFocus);
        dialog.showAndWait().ifPresent(formula -> insertFormula(element, formula));
    }

    /** Switches "store the result in the document" of the selected formula (stores it at once). */
    private void toggleStoreFormula() {
        if (!(context.getSelectionModel().getSelectedNode()
                instanceof org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlProcessingInstruction pi)
                || !GridFormulas.isFormula(pi)) {
            return;
        }
        GridFormulas.Formula formula = GridFormulas.parse(pi.getData());
        java.util.List<XmlCommand> parts = new java.util.ArrayList<>();
        parts.add(GridFormulas.update(pi, formula.withStore(!formula.store())));
        if (!formula.store()) {
            XmlCommand store = GridFormulas.storeResult(pi);
            if (store != null) {
                parts.add(store);
            }
        }
        if (context.executeCommand(new CompositeXmlCommand(
                formula.store() ? "Stop storing formula result" : "Store formula result", parts))) {
            refresh();
        }
    }

    /** Refreshes every stored formula result in one undo step. */
    private void recalculateFormulas() {
        CompositeXmlCommand cmd = GridFormulas.recalculateAll(context.getDocument());
        if (!cmd.isEmpty() && context.executeCommand(cmd)) {
            refresh();
        }
    }

    /** Wraps the selected node in a new element whose name the user enters. */
    private void wrapInElement() {
        XmlNode selected = context.getSelectionModel().getSelectedNode();
        if (selected == null || selected instanceof XmlDocument || selected.getParent() == null) {
            return;
        }
        String name = showInputDialog(I18n.t("XmlGridContextMenu.wrap-in-element-title"), I18n.t("XmlGridContextMenu.new-parent-element-name"), "wrapper");
        if (name == null || name.isBlank()) {
            return;
        }
        WrapInElementCommand cmd = new WrapInElementCommand(selected, name.trim());
        if (context.executeCommand(cmd)) {
            context.getSelectionModel().setSelectedNode(cmd.getWrapper());
            refresh();
        }
    }

    // ==================== Table operations ====================

    private void insertRow(TableEditOps.Placement placement) {
        if (clickedTable == null) {
            return;
        }
        XmlCommand cmd = TableEditOps.insertRow(clickedTable, clickedRowIndex, placement);
        if (cmd != null && context.executeCommand(cmd)) {
            refresh();
        }
    }

    /** Deletes the clicked table row's element (one undo step). */
    private void deleteRow() {
        if (clickedTable == null || clickedRowIndex < 0 || clickedRowIndex >= clickedTable.getRows().size()) {
            return;
        }
        XmlElement element = clickedTable.getRows().get(clickedRowIndex).getElement();
        if (element != null && context.executeCommand(new DeleteNodeCommand(element))) {
            context.getSelectionModel().clearSelection();
            refresh();
        }
    }

    private void insertColumn(TableEditOps.Placement placement) {
        if (clickedTable == null) {
            return;
        }
        String name = showInputDialog(I18n.t("XmlGridContextMenu.insert-column-title"), I18n.t("XmlGridContextMenu.new-column-name"), "newColumn");
        if (name == null || name.isBlank()) {
            return;
        }
        name = name.trim();
        RepeatingElementsTable.ColumnType type = RepeatingElementsTable.ColumnType.CHILD_ELEMENT;
        if (name.startsWith("@")) {
            type = RepeatingElementsTable.ColumnType.ATTRIBUTE;
            name = name.substring(1);
        }
        if (name.isEmpty()) {
            return;
        }
        CompositeXmlCommand cmd = TableEditOps.insertColumn(clickedTable, name, type, clickedColumnName, placement);
        if (!cmd.isEmpty() && context.executeCommand(cmd)) {
            refresh();
        }
    }

    /**
     * Renames a column (the attribute / child element of that name in every member) after
     * asking for the new name; also the canvas' double-click-on-header entry point.
     */
    @Override
    public void renameColumn(RepeatingElementsTable table, String columnName) {
        if (table == null || columnName == null) {
            return;
        }
        RepeatingElementsTable.TableColumn col = table.getColumn(columnName);
        if (col == null || col.getType() == RepeatingElementsTable.ColumnType.TEXT_CONTENT) {
            return;
        }
        String newName = showInputDialog(I18n.t("XmlGridContextMenu.rename-column-title"), I18n.t("XmlGridContextMenu.new-name-for", col.getDisplayName()), columnName);
        if (newName == null || newName.isBlank() || newName.trim().equals(columnName)) {
            return;
        }
        CompositeXmlCommand cmd = TableEditOps.renameColumn(table, columnName, newName.trim());
        if (!cmd.isEmpty() && context.executeCommand(cmd)) {
            refresh();
        }
    }

    private boolean isFirstChild(XmlNode node) {
        if (node == null || node.getParent() == null) {
            return true;
        }
        XmlNode parent = node.getParent();
        if (parent instanceof XmlElement) {
            List<XmlNode> children = ((XmlElement) parent).getChildren();
            return children.indexOf(node) == 0;
        } else if (parent instanceof XmlDocument) {
            List<XmlNode> children = ((XmlDocument) parent).getChildren();
            return children.indexOf(node) == 0;
        }
        return true;
    }

    private boolean isLastChild(XmlNode node) {
        if (node == null || node.getParent() == null) {
            return true;
        }
        XmlNode parent = node.getParent();
        if (parent instanceof XmlElement) {
            List<XmlNode> children = ((XmlElement) parent).getChildren();
            return children.indexOf(node) == children.size() - 1;
        } else if (parent instanceof XmlDocument) {
            List<XmlNode> children = ((XmlDocument) parent).getChildren();
            return children.indexOf(node) == children.size() - 1;
        }
        return true;
    }

    // ==================== Actions ====================

    /** The child order the schema declares for {@code parent} (empty without a schema). */
    private List<String> schemaChildOrder(XmlElement parent) {
        return context.hasSchema()
                ? ChildOrder.orderFor(context.getSchemaProvider(), XmlGridAdapter.pathFor(parent), null)
                : List.of();
    }

    private void addChildElement() {
        XmlNode selected = context.getSelectionModel().getSelectedNode();
        if (!(selected instanceof XmlElement parent)) {
            return;
        }

        // Prevent mixed content: check for existing non-whitespace text content
        if (parent.hasNonWhitespaceTextContent()) {
            showWarningAlert(I18n.t("XmlGridContextMenu.cannot-add-child-element"),
                    I18n.t("XmlGridContextMenu.has-text-content-remove-first"));
            return;
        }

        String name;

        // Check if schema is available for schema-based element selection
        logger.debug("Adding child element - hasSchema: {}", context.hasSchema());
        if (context.hasSchema()) {
            String parentXPath = buildXPath(parent);
            logger.debug("Parent XPath: {}", parentXPath);
            List<String> validElements = context.getValidChildElements(parentXPath);
            logger.debug("Valid child elements: {}", validElements);

            if (validElements != null && !validElements.isEmpty()) {
                // Show schema-based selection dialog
                name = showSchemaBasedElementDialog(validElements, parentXPath);
            } else {
                // Schema available but no specific constraints - use free-text
                logger.debug("Schema available but no constraints for parent: {}", parentXPath);
                name = showInputDialog(I18n.t("XmlGridContextMenu.add-child-element-title"), I18n.t("XmlGridContextMenu.element-name"), "newElement");
            }
        } else {
            // No schema - use free-text input
            logger.debug("No schema available, using free-text input");
            name = showInputDialog(I18n.t("XmlGridContextMenu.add-child-element-title"), I18n.t("XmlGridContextMenu.element-name"), "newElement");
        }

        if (name == null || name.trim().isEmpty()) {
            return;
        }

        XmlElement child = new XmlElement(name.trim());

        // At the place the schema declares it, not after everything else
        XmlCommand cmd = new AddElementInOrderCommand(parent, child, schemaChildOrder(parent));
        context.executeCommand(cmd);
        refresh();
    }

    /**
     * Shows a dialog for schema-based element selection.
     * Displays valid child elements with optional documentation and cardinality.
     */
    private String showSchemaBasedElementDialog(List<String> validElements, String parentXPath) {
        Dialog<String> dialog = DialogHelper.createDialog(null, null, null);
        dialog.setTitle(I18n.t("XmlGridContextMenu.add-child-element-title"));
        dialog.setHeaderText(I18n.t("XmlGridContextMenu.select-element-to-add"));

        // Set dialog buttons
        ButtonType addButtonType = new ButtonType(I18n.t("XmlGridContextMenu.add"), ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().addAll(addButtonType, ButtonType.CANCEL);

        // Create the content
        GridPane grid = new GridPane();
        grid.setHgap(10);
        grid.setVgap(10);
        grid.setPadding(new Insets(20, 150, 10, 10));

        // ComboBox with valid elements
        ComboBox<String> elementComboBox = new ComboBox<>(FXCollections.observableArrayList(validElements));
        elementComboBox.setPromptText(I18n.t("XmlGridContextMenu.select-element"));
        elementComboBox.setPrefWidth(250);

        // Pre-select first element
        if (!validElements.isEmpty()) {
            elementComboBox.getSelectionModel().selectFirst();
        }

        // Info label for documentation/cardinality
        Label infoLabel = new Label();
        infoLabel.setWrapText(true);
        infoLabel.setMaxWidth(300);
        infoLabel.getStyleClass().add("desc-label");

        // Update info when selection changes
        elementComboBox.getSelectionModel().selectedItemProperty().addListener((obs, oldVal, newVal) -> {
            if (newVal != null && context.hasSchema()) {
                String childXPath = parentXPath + "/" + newVal;
                Optional<XmlSchemaProvider.ElementTypeInfo> typeInfo =
                        context.getSchemaProvider().getElementTypeInfo(childXPath);

                if (typeInfo.isPresent()) {
                    XmlSchemaProvider.ElementTypeInfo info = typeInfo.get();
                    StringBuilder sb = new StringBuilder();

                    // Add type info
                    if (info.typeName() != null && !info.typeName().isEmpty()) {
                        sb.append(I18n.t("XmlGridContextMenu.info-type", info.typeName()));
                    }

                    // Add cardinality
                    String cardinality = formatCardinality(info.minOccurs(), info.maxOccurs());
                    if (cardinality != null && !cardinality.isEmpty()) {
                        if (sb.length() > 0) {
                            sb.append("\n");
                        }
                        sb.append(I18n.t("XmlGridContextMenu.info-cardinality", cardinality));
                    }

                    // Add documentation
                    if (info.documentation() != null && !info.documentation().isEmpty()) {
                        if (sb.length() > 0) {
                            sb.append("\n");
                        }
                        sb.append(info.documentation());
                    }

                    infoLabel.setText(sb.toString());
                } else {
                    infoLabel.setText("");
                }
            }
        });

        // Trigger initial info update
        if (!validElements.isEmpty()) {
            elementComboBox.getSelectionModel().selectFirst();
        }

        // Option for custom element name (if schema allows any)
        CheckBox customCheckBox = new CheckBox(I18n.t("XmlGridContextMenu.enter-custom-name"));
        TextField customField = new TextField();
        customField.setPromptText(I18n.t("XmlGridContextMenu.custom-element-name"));
        customField.setDisable(true);
        customField.setPrefWidth(250);

        customCheckBox.selectedProperty().addListener((obs, oldVal, isCustom) -> {
            elementComboBox.setDisable(isCustom);
            customField.setDisable(!isCustom);
            if (isCustom) {
                customField.requestFocus();
            }
        });

        grid.add(new Label(I18n.t("XmlGridContextMenu.element")), 0, 0);
        grid.add(elementComboBox, 1, 0);
        grid.add(infoLabel, 1, 1);
        grid.add(customCheckBox, 0, 2, 2, 1);
        grid.add(customField, 1, 3);

        dialog.getDialogPane().setContent(grid);

        // Enable/Disable add button based on selection
        Node addButton = dialog.getDialogPane().lookupButton(addButtonType);
        addButton.setDisable(validElements.isEmpty());

        elementComboBox.getSelectionModel().selectedItemProperty().addListener((obs, oldVal, newVal) -> {
            addButton.setDisable(newVal == null && !customCheckBox.isSelected());
        });

        customField.textProperty().addListener((obs, oldVal, newVal) -> {
            if (customCheckBox.isSelected()) {
                addButton.setDisable(newVal == null || newVal.trim().isEmpty());
            }
        });

        customCheckBox.selectedProperty().addListener((obs, oldVal, isCustom) -> {
            if (isCustom) {
                addButton.setDisable(customField.getText() == null || customField.getText().trim().isEmpty());
            } else {
                addButton.setDisable(elementComboBox.getSelectionModel().getSelectedItem() == null);
            }
        });

        // Request focus on the combo box
        dialog.setOnShown(e -> elementComboBox.requestFocus());

        // Convert the result
        dialog.setResultConverter(dialogButton -> {
            if (dialogButton == addButtonType) {
                if (customCheckBox.isSelected()) {
                    return customField.getText();
                }
                return elementComboBox.getSelectionModel().getSelectedItem();
            }
            return null;
        });

        Optional<String> result = dialog.showAndWait();
        return result.orElse(null);
    }

    /**
     * Formats cardinality information for display.
     *
     * @param minOccursStr minOccurs value as string (e.g., "0", "1")
     * @param maxOccursStr maxOccurs value as string (e.g., "1", "unbounded")
     * @return formatted cardinality string
     */
    private String formatCardinality(String minOccursStr, String maxOccursStr) {
        if (minOccursStr == null && maxOccursStr == null) {
            return "";
        }

        int minOccurs = 1; // Default
        int maxOccurs = 1; // Default

        try {
            if (minOccursStr != null && !minOccursStr.isEmpty()) {
                minOccurs = Integer.parseInt(minOccursStr);
            }
        } catch (NumberFormatException e) {
            minOccurs = 0;
        }

        try {
            if (maxOccursStr != null && !maxOccursStr.isEmpty()) {
                if ("unbounded".equalsIgnoreCase(maxOccursStr)) {
                    maxOccurs = -1;
                } else {
                    maxOccurs = Integer.parseInt(maxOccursStr);
                }
            }
        } catch (NumberFormatException e) {
            maxOccurs = 1;
        }

        if (minOccurs == 1 && maxOccurs == 1) {
            return I18n.t("XmlGridContextMenu.cardinality-required");
        } else if (minOccurs == 0 && maxOccurs == 1) {
            return I18n.t("XmlGridContextMenu.cardinality-optional");
        } else if (minOccurs == 0 && maxOccurs == -1) {
            return I18n.t("XmlGridContextMenu.cardinality-optional-unbounded");
        } else if (minOccurs == 1 && maxOccurs == -1) {
            return I18n.t("XmlGridContextMenu.cardinality-required-unbounded");
        } else if (maxOccurs == -1) {
            return "[" + minOccurs + "..*]";
        } else {
            return "[" + minOccurs + ".." + maxOccurs + "]";
        }
    }

    private void addAttribute() {
        XmlNode selected = context.getSelectionModel().getSelectedNode();
        if (!(selected instanceof XmlElement element)) {
            return;
        }

        String elementXPath = buildXPath(element);

        String name;
        String defaultValue = "";

        // Check if schema is available for schema-based attribute selection
        if (context.hasSchema()) {
            List<String> validAttributes = context.getValidAttributes(elementXPath);

            // Filter out already existing attributes
            List<String> availableAttributes = validAttributes.stream()
                    .filter(attr -> element.getAttribute(attr) == null)
                    .toList();

            if (!availableAttributes.isEmpty()) {
                // Show schema-based selection dialog
                AttributeDialogResult attrResult = showSchemaBasedAttributeDialog(availableAttributes, elementXPath);
                if (attrResult == null) {
                    return;
                }
                name = attrResult.name();
                defaultValue = attrResult.defaultValue() != null ? attrResult.defaultValue() : "";
            } else if (!validAttributes.isEmpty()) {
                // All valid attributes already exist
                showWarningAlert(I18n.t("XmlGridContextMenu.no-available-attributes"),
                        I18n.t("XmlGridContextMenu.all-attributes-present"));
                return;
            } else {
                // Schema available but no specific constraints - use free-text
                logger.debug("Schema available but no attribute constraints for element: {}", elementXPath);
                name = showInputDialog(I18n.t("XmlGridContextMenu.add-attribute-title"), I18n.t("XmlGridContextMenu.attribute-name"), "newAttribute");
            }
        } else {
            // No schema - use free-text input
            name = showInputDialog(I18n.t("XmlGridContextMenu.add-attribute-title"), I18n.t("XmlGridContextMenu.attribute-name"), "newAttribute");
        }

        if (name == null || name.trim().isEmpty()) {
            return;
        }

        // Get the value (may already have a default from schema)
        String value = showInputDialog(I18n.t("XmlGridContextMenu.add-attribute-title"), I18n.t("XmlGridContextMenu.attribute-value-for", name), defaultValue);
        if (value == null) {
            return;
        }

        XmlCommand cmd = new SetAttributeCommand(element, name.trim(), value);
        context.executeCommand(cmd);
        refresh();
    }

    /**
     * Result record for attribute dialog.
     */
    private record AttributeDialogResult(String name, String defaultValue) {
    }

    /**
     * Shows a dialog for schema-based attribute selection.
     * Displays valid attributes with type info, required/optional status, and documentation.
     */
    private AttributeDialogResult showSchemaBasedAttributeDialog(List<String> validAttributes, String elementXPath) {
        Dialog<AttributeDialogResult> dialog = DialogHelper.createDialog(null, null, null);
        dialog.setTitle(I18n.t("XmlGridContextMenu.add-attribute-title"));
        dialog.setHeaderText(I18n.t("XmlGridContextMenu.select-attribute-to-add"));

        // Set dialog buttons
        ButtonType addButtonType = new ButtonType(I18n.t("XmlGridContextMenu.add"), ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().addAll(addButtonType, ButtonType.CANCEL);

        // Create the content
        GridPane grid = new GridPane();
        grid.setHgap(10);
        grid.setVgap(10);
        grid.setPadding(new Insets(20, 150, 10, 10));

        // ComboBox with valid attributes
        ComboBox<String> attributeComboBox = new ComboBox<>(FXCollections.observableArrayList(validAttributes));
        attributeComboBox.setPromptText(I18n.t("XmlGridContextMenu.select-attribute"));
        attributeComboBox.setPrefWidth(250);

        // Pre-select first attribute
        if (!validAttributes.isEmpty()) {
            attributeComboBox.getSelectionModel().selectFirst();
        }

        // Info label for documentation/type/required
        Label infoLabel = new Label();
        infoLabel.setWrapText(true);
        infoLabel.setMaxWidth(300);
        infoLabel.getStyleClass().add("desc-label");

        // Store default values for later use
        final String[] currentDefaultValue = {""};

        // Update info when selection changes
        attributeComboBox.getSelectionModel().selectedItemProperty().addListener((obs, oldVal, newVal) -> {
            if (newVal != null && context.hasSchema()) {
                Optional<XmlSchemaProvider.AttributeTypeInfo> typeInfo =
                        context.getSchemaProvider().getAttributeTypeInfo(elementXPath, newVal);

                if (typeInfo.isPresent()) {
                    XmlSchemaProvider.AttributeTypeInfo info = typeInfo.get();
                    StringBuilder sb = new StringBuilder();

                    // Add required/optional status
                    sb.append(info.isRequired() ? I18n.t("XmlGridContextMenu.info-status-required") : I18n.t("XmlGridContextMenu.info-status-optional"));

                    // Add type info
                    if (info.typeName() != null && !info.typeName().isEmpty()) {
                        sb.append("\n").append(I18n.t("XmlGridContextMenu.info-type", info.typeName()));
                    }

                    // Add default value info
                    if (info.defaultValue() != null && !info.defaultValue().isEmpty()) {
                        sb.append("\n").append(I18n.t("XmlGridContextMenu.info-default", info.defaultValue()));
                        currentDefaultValue[0] = info.defaultValue();
                    } else {
                        currentDefaultValue[0] = "";
                    }

                    // Add fixed value info
                    if (info.fixedValue() != null && !info.fixedValue().isEmpty()) {
                        sb.append("\n").append(I18n.t("XmlGridContextMenu.info-fixed", info.fixedValue()));
                        currentDefaultValue[0] = info.fixedValue();
                    }

                    // Add enumeration values
                    if (info.enumerationValues() != null && !info.enumerationValues().isEmpty()) {
                        sb.append("\n").append(I18n.t("XmlGridContextMenu.info-allowed-values", String.join(", ", info.enumerationValues())));
                    }

                    // Add documentation
                    if (info.documentation() != null && !info.documentation().isEmpty()) {
                        sb.append("\n").append(info.documentation());
                    }

                    infoLabel.setText(sb.toString());
                } else {
                    infoLabel.setText("");
                    currentDefaultValue[0] = "";
                }
            }
        });

        // Trigger initial info update
        if (!validAttributes.isEmpty()) {
            attributeComboBox.getSelectionModel().selectFirst();
        }

        // Option for custom attribute name
        CheckBox customCheckBox = new CheckBox(I18n.t("XmlGridContextMenu.enter-custom-name"));
        TextField customField = new TextField();
        customField.setPromptText(I18n.t("XmlGridContextMenu.custom-attribute-name"));
        customField.setDisable(true);
        customField.setPrefWidth(250);

        customCheckBox.selectedProperty().addListener((obs, oldVal, isCustom) -> {
            attributeComboBox.setDisable(isCustom);
            customField.setDisable(!isCustom);
            if (isCustom) {
                customField.requestFocus();
                currentDefaultValue[0] = ""; // Clear default for custom attributes
            }
        });

        grid.add(new Label(I18n.t("XmlGridContextMenu.attribute-2")), 0, 0);
        grid.add(attributeComboBox, 1, 0);
        grid.add(infoLabel, 1, 1);
        grid.add(customCheckBox, 0, 2, 2, 1);
        grid.add(customField, 1, 3);

        dialog.getDialogPane().setContent(grid);

        // Enable/Disable add button based on selection
        Node addButton = dialog.getDialogPane().lookupButton(addButtonType);
        addButton.setDisable(validAttributes.isEmpty());

        attributeComboBox.getSelectionModel().selectedItemProperty().addListener((obs, oldVal, newVal) -> {
            addButton.setDisable(newVal == null && !customCheckBox.isSelected());
        });

        customField.textProperty().addListener((obs, oldVal, newVal) -> {
            if (customCheckBox.isSelected()) {
                addButton.setDisable(newVal == null || newVal.trim().isEmpty());
            }
        });

        customCheckBox.selectedProperty().addListener((obs, oldVal, isCustom) -> {
            if (isCustom) {
                addButton.setDisable(customField.getText() == null || customField.getText().trim().isEmpty());
            } else {
                addButton.setDisable(attributeComboBox.getSelectionModel().getSelectedItem() == null);
            }
        });

        // Request focus on the combo box
        dialog.setOnShown(e -> attributeComboBox.requestFocus());

        // Convert the result
        dialog.setResultConverter(dialogButton -> {
            if (dialogButton == addButtonType) {
                String selectedName = customCheckBox.isSelected()
                        ? customField.getText()
                        : attributeComboBox.getSelectionModel().getSelectedItem();
                return new AttributeDialogResult(selectedName, currentDefaultValue[0]);
            }
            return null;
        });

        Optional<AttributeDialogResult> result = dialog.showAndWait();
        return result.orElse(null);
    }

    private void addTextContent() {
        XmlNode selected = context.getSelectionModel().getSelectedNode();
        if (!(selected instanceof XmlElement element)) {
            return;
        }

        // Prevent mixed content: check for existing child elements
        if (element.hasElementChildren()) {
            showWarningAlert(I18n.t("XmlGridContextMenu.cannot-add-text-content"),
                    I18n.t("XmlGridContextMenu.has-children-remove-first"));
            return;
        }

        String text = showInputDialog(I18n.t("XmlGridContextMenu.add-text-content-title"), I18n.t("XmlGridContextMenu.text-label"), "");
        if (text == null) {
            return;
        }

        XmlCommand cmd = new SetElementTextCommand(element, text);
        context.executeCommand(cmd);
        refresh();
    }

    private void addSiblingElement(boolean before) {
        XmlNode selected = context.getSelectionModel().getSelectedNode();
        if (!(selected instanceof XmlElement)) {
            return;
        }

        XmlNode parent = selected.getParent();
        if (!(parent instanceof XmlElement parentElement)) {
            return;
        }

        String name = showInputDialog(I18n.t("XmlGridContextMenu.add-sibling-element-title"), I18n.t("XmlGridContextMenu.element-name"), "newElement");
        if (name == null || name.trim().isEmpty()) {
            return;
        }

        XmlElement sibling = new XmlElement(name.trim());

        int index = parentElement.getChildren().indexOf(selected);
        if (!before) {
            index++;
        }

        XmlCommand cmd = new AddElementCommand(parentElement, sibling, index);
        context.executeCommand(cmd);
        refresh();
    }

    private void renameElement() {
        XmlNode selected = context.getSelectionModel().getSelectedNode();
        if (!(selected instanceof XmlElement element)) {
            return;
        }

        String newName = showInputDialog(I18n.t("XmlGridContextMenu.rename-element-title"), I18n.t("XmlGridContextMenu.new-name"), element.getName());
        if (newName == null || newName.trim().isEmpty()) {
            return;
        }

        XmlCommand cmd = new RenameNodeCommand(element, newName.trim());
        context.executeCommand(cmd);
        refresh();
    }

    private void duplicateElement() {
        XmlNode selected = context.getSelectionModel().getSelectedNode();
        if (!(selected instanceof XmlElement element)) {
            return;
        }

        XmlNode parent = selected.getParent();
        if (!(parent instanceof XmlElement parentElement)) {
            return;
        }

        XmlElement copy = (XmlElement) element.deepCopy("");

        int index = parentElement.getChildren().indexOf(selected) + 1;
        XmlCommand cmd = new AddElementCommand(parentElement, copy, index);
        context.executeCommand(cmd);
        refresh();
    }

    private void copyElement() {
        XmlNode selected = context.getSelectionModel().getSelectedNode();
        if (!(selected instanceof XmlElement)) {
            return;
        }

        clipboardElement = (XmlElement) selected.deepCopy("");
        isCut = false;
    }

    private void cutElement() {
        XmlNode selected = context.getSelectionModel().getSelectedNode();
        if (!(selected instanceof XmlElement)) {
            return;
        }

        clipboardElement = (XmlElement) selected;
        isCut = true;
    }

    private void pasteAsSibling() {
        if (clipboardElement == null) {
            return;
        }

        XmlNode selected = context.getSelectionModel().getSelectedNode();
        if (!(selected instanceof XmlElement)) {
            return;
        }

        XmlNode parent = selected.getParent();
        if (!(parent instanceof XmlElement parentElement)) {
            return;
        }

        XmlElement toPaste = isCut ? clipboardElement : (XmlElement) clipboardElement.deepCopy("");

        int index = parentElement.getChildren().indexOf(selected) + 1;

        if (isCut) {
            // First delete, then add
            XmlCommand deleteCmd = new DeleteNodeCommand(clipboardElement);
            context.executeCommand(deleteCmd);
            clipboardElement = null;
            isCut = false;
        }

        XmlCommand addCmd = new AddElementCommand(parentElement, toPaste, index);
        context.executeCommand(addCmd);
        refresh();
    }

    private void pasteAsChild() {
        if (clipboardElement == null) {
            return;
        }

        XmlNode selected = context.getSelectionModel().getSelectedNode();
        if (!(selected instanceof XmlElement parentElement)) {
            return;
        }

        // Prevent mixed content: check for existing non-whitespace text content
        if (parentElement.hasNonWhitespaceTextContent()) {
            showWarningAlert(I18n.t("XmlGridContextMenu.cannot-paste-as-child"),
                    I18n.t("XmlGridContextMenu.has-text-content-paste"));
            return;
        }

        XmlElement toPaste = isCut ? clipboardElement : (XmlElement) clipboardElement.deepCopy("");

        if (isCut) {
            XmlCommand deleteCmd = new DeleteNodeCommand(clipboardElement);
            context.executeCommand(deleteCmd);
            clipboardElement = null;
            isCut = false;
        }

        XmlCommand addCmd = new AddElementInOrderCommand(parentElement, toPaste, schemaChildOrder(parentElement));
        context.executeCommand(addCmd);
        refresh();
    }

    private void copyCellContent() {
        // Check if we're in a table cell context
        if (clickedTable != null && clickedRowIndex >= 0 && clickedColumnName != null) {
            RepeatingElementsTable.TableRow row = clickedTable.getRows().get(clickedRowIndex);
            RepeatingElementsTable.TableColumn col = clickedTable.getColumn(clickedColumnName);

            String content = "";

            if (col != null) {
                if (col.getType() == RepeatingElementsTable.ColumnType.ATTRIBUTE) {
                    // For attributes, use the stored value directly
                    content = row.getValue(clickedColumnName);
                } else if (col.getType() == RepeatingElementsTable.ColumnType.CHILD_ELEMENT) {
                    // For child elements, extract actual text content from the element
                    XmlElement rowElement = row.getElement();
                    for (XmlNode child : rowElement.getChildren()) {
                        if (child instanceof XmlElement && ((XmlElement) child).getName().equals(clickedColumnName)) {
                            // Extract all text content from this child element
                            StringBuilder sb = new StringBuilder();
                            extractTextContent((XmlElement) child, sb);
                            content = sb.toString().trim();
                            break;
                        }
                    }
                } else if (col.getType() == RepeatingElementsTable.ColumnType.TEXT_CONTENT) {
                    // Direct text content
                    content = row.getValue(clickedColumnName);
                }
            }

            if (!content.isEmpty()) {
                copyToClipboard(content);
            }
            return;
        }

        // Otherwise, use regular node content
        XmlNode selected = context.getSelectionModel().getSelectedNode();
        if (selected == null) {
            return;
        }

        String content = "";
        if (selected instanceof XmlElement element) {
            // Get text content of the element
            StringBuilder sb = new StringBuilder();
            for (XmlNode child : element.getChildren()) {
                if (child instanceof XmlText) {
                    sb.append(((XmlText) child).getText());
                }
            }
            content = sb.toString();
        } else if (selected instanceof XmlText) {
            content = ((XmlText) selected).getText();
        }

        if (!content.isEmpty()) {
            copyToClipboard(content);
        }
    }

    private void copyXPath() {
        // Check if we're in a table cell context
        if (clickedTable != null && clickedRowIndex >= 0 && clickedColumnName != null) {
            // Build XPath for the specific cell
            RepeatingElementsTable.TableRow row = clickedTable.getRows().get(clickedRowIndex);
            XmlElement rowElement = row.getElement();

            // Start with the row element's XPath
            String baseXPath = buildXPath(rowElement);

            // Check if the column represents an attribute or child element
            RepeatingElementsTable.TableColumn col = clickedTable.getColumn(clickedColumnName);
            if (col != null) {
                if (col.getType() == RepeatingElementsTable.ColumnType.ATTRIBUTE) {
                    // Attribute column
                    baseXPath += "/@" + clickedColumnName;
                } else if (col.getType() == RepeatingElementsTable.ColumnType.CHILD_ELEMENT) {
                    // Child element column - find the actual child element
                    for (XmlNode child : rowElement.getChildren()) {
                        if (child instanceof XmlElement && ((XmlElement) child).getName().equals(clickedColumnName)) {
                            baseXPath = buildXPath(child);
                            break;
                        }
                    }
                } else if (col.getType() == RepeatingElementsTable.ColumnType.TEXT_CONTENT) {
                    // Text content
                    baseXPath += "/text()";
                }
            }

            copyToClipboard(baseXPath);
            return;
        }

        // Otherwise, use regular node XPath
        XmlNode selected = context.getSelectionModel().getSelectedNode();
        if (selected == null) {
            return;
        }

        String xpath = buildXPath(selected);
        copyToClipboard(xpath);
    }

    /**
     * Copies the selected node's XML (the element and its subtree) to the system clipboard. A
     * repeating group targeted as a whole - its name cell, or (from the menu) its table header -
     * copies every member, one per line.
     *
     * @param fromMenu whether the menu was opened on the target (the clicked table counts)
     */
    private void copyNode(boolean fromMenu) {
        List<XmlElement> group = targetedGroup(fromMenu);
        if (!group.isEmpty()) {
            copyToClipboard(XmlCanvasView.serialize(group));
            return;
        }
        XmlNode selected = context.getSelectionModel().getSelectedNode();
        if (selected == null || selected instanceof XmlDocument) {
            return;
        }
        String xml = selected.serialize(0);
        if (xml != null && !xml.isEmpty()) {
            copyToClipboard(xml);
        }
    }

    /**
     * @return the members of a repeating group targeted as a whole: the clicked table's header
     *         (menu only) or the group's selected owner row; empty for a single node
     */
    private List<XmlElement> targetedGroup(boolean fromMenu) {
        if (fromMenu && clickedTable != null && clickedRowIndex < 0) {
            return clickedTable.getElements();
        }
        if (fromMenu && clickedTable != null) {
            return List.of(); // a table row or cell: that node only
        }
        return XmlCanvasView.wholeGroup(viewActions.selectedGroupMembers().get(),
                context.getSelectionModel().getSelectedNode());
    }

    /** @return the positional XPath of {@code node} (see {@link XmlNodeXPath}). */
    private String buildXPath(XmlNode node) {
        return XmlNodeXPath.positional(node);
    }

    /**
     * Navigates the selected element to its XSD schema definition via the wired handler
     * (the shell resolves the schema element and opens/reveals it in the XSD editor).
     */
    private void goToDefinition() {
        XmlNode selected = context.getSelectionModel().getSelectedNode();
        var handler = context.getGoToDefinitionHandler();
        if (selected instanceof XmlElement && handler != null) {
            handler.accept(selected);
        }
    }

    /**
     * Recursively extracts all text content from an element and its descendants.
     */
    private void extractTextContent(XmlElement element, StringBuilder sb) {
        for (XmlNode child : element.getChildren()) {
            if (child instanceof XmlText) {
                String text = ((XmlText) child).getText();
                if (text != null && !text.trim().isEmpty()) {
                    if (sb.length() > 0) {
                        sb.append(" ");
                    }
                    sb.append(text.trim());
                }
            } else if (child instanceof XmlElement) {
                // Recursively extract from child elements
                extractTextContent((XmlElement) child, sb);
            }
        }
    }

    private void copyToClipboard(String text) {
        Clipboard clipboard = Clipboard.getSystemClipboard();
        ClipboardContent content = new ClipboardContent();
        content.putString(text);
        clipboard.setContent(content);
    }

    private void moveElement(int direction) {
        XmlNode selected = context.getSelectionModel().getSelectedNode();
        if (!(selected instanceof XmlElement)) {
            return;
        }

        XmlNode parent = selected.getParent();
        if (!(parent instanceof XmlElement parentElement)) {
            return;
        }

        List<XmlNode> children = parentElement.getChildren();
        int currentIndex = children.indexOf(selected);
        int newIndex = currentIndex + direction;

        if (newIndex < 0 || newIndex >= children.size()) {
            return;
        }

        XmlCommand cmd = new MoveNodeCommand(selected, parentElement, newIndex);
        context.executeCommand(cmd);
        refresh();
    }

    /**
     * "Delete" from the menu: on a table cell only that cell's node goes (like the Delete key on a
     * cell selection), elsewhere the selected node.
     */
    private void deleteFromMenu() {
        if (clickedTable != null && clickedColumnName != null && clickedRowIndex >= 0) {
            List<RepeatingElementsTable.TableColumn> columns = clickedTable.getColumns();
            for (int c = 0; c < columns.size(); c++) {
                if (columns.get(c).getName().equals(clickedColumnName)) {
                    CompositeXmlCommand cmd = TableEditOps.deleteCells(clickedTable, clickedRowIndex, c, clickedRowIndex, c, false);
                    if (!cmd.isEmpty() && context.executeCommand(cmd)) {
                        context.getSelectionModel().clearSelection();
                        refresh();
                    }
                    return;
                }
            }
        }
        // An attribute row: only the attribute goes, never its element
        if (viewActions.deleteSelectedAttributes() != null && viewActions.deleteSelectedAttributes().getAsBoolean()) {
            return;
        }
        deleteElement();
    }

    private void deleteElement() {
        XmlNode selected = context.getSelectionModel().getSelectedNode();
        if (selected == null) {
            return;
        }

        // Confirm deletion
        Alert alert = org.fxt.freexmltoolkit.util.DialogHelper.createStyledAlert(
                Alert.AlertType.CONFIRMATION, I18n.t("XmlGridContextMenu.delete-element-title"), I18n.t("XmlGridContextMenu.delete-element-question", getNodeName(selected)), I18n.t("XmlGridContextMenu.cannot-undo-from-dialog"));

        Optional<ButtonType> result = alert.showAndWait();
        if (result.isPresent() && result.get() == ButtonType.OK) {
            XmlCommand cmd = new DeleteNodeCommand(selected);
            context.executeCommand(cmd);
            context.getSelectionModel().clearSelection();
            refresh();
        }
    }

    private String getNodeName(XmlNode node) {
        if (node instanceof XmlElement) {
            return ((XmlElement) node).getName();
        } else if (node instanceof XmlText) {
            String text = ((XmlText) node).getText();
            return text.length() > 20 ? text.substring(0, 20) + "..." : text;
        }
        return I18n.t("XmlGridContextMenu.node-fallback");
    }

    private String showInputDialog(String title, String header, String defaultValue) {
        TextInputDialog dialog = DialogHelper.createTextInputDialog(defaultValue);
        dialog.setTitle(title);
        dialog.setHeaderText(header);
        dialog.setContentText(null);

        Optional<String> result = dialog.showAndWait();
        return result.orElse(null);
    }

    /**
     * Sorts the table column by the clicked column.
     *
     * @param ascending true for ascending order, false for descending
     */
    private void sortColumn(boolean ascending) {
        if (clickedTable == null || clickedColumnName == null) {
            logger.warn("Sort column called without table context");
            return;
        }

        if (!clickedTable.isColumnSortable(clickedColumnName)) {
            showWarningAlert(I18n.t("XmlGridContextMenu.cannot-sort-column"),
                    I18n.t("XmlGridContextMenu.column-complex-data"));
            return;
        }

        logger.info("Sorting column '{}' {}", clickedColumnName, ascending ? "ascending" : "descending");

        if (viewActions.sortTable() != null) {
            // through the canvas: a large table is sorted in the background
            viewActions.sortTable().sort(clickedTable, clickedColumnName, ascending);
            return;
        }
        SortElementsCommand cmd = new SortElementsCommand(clickedTable, clickedColumnName, ascending);
        context.executeCommand(cmd);

        // Update sort state indicator on the table
        clickedTable.setSortState(clickedColumnName, ascending);

        refresh();
    }

    private void refresh() {
        if (refreshCallback != null) {
            refreshCallback.run();
        }
    }

    // ==================== Public Keyboard Actions ====================

    /** @return whether only Ctrl (no Shift/Alt) is held - the plain clipboard shortcuts */
    private static boolean plainShortcut(javafx.scene.input.KeyEvent event) {
        return event.isControlDown() && !event.isShiftDown() && !event.isAltDown();
    }

    @Override
    public void handleKeyPress(javafx.scene.input.KeyEvent event, XmlNode selectedNode) {
        if (selectedNode == null) {
            return;
        }

        if (event.getCode() == KeyCode.DELETE) {
            context.getSelectionModel().setSelectedNode(selectedNode);
            deleteElement();
            event.consume();
        } else if (event.getCode() == KeyCode.F2) {
            context.getSelectionModel().setSelectedNode(selectedNode);
            renameElement();
            event.consume();
        } else if (event.isControlDown() && event.isAltDown() && event.getCode() == KeyCode.X) {
            context.getSelectionModel().setSelectedNode(selectedNode);
            copyXPath();
            event.consume();
        } else if (event.isControlDown() && event.isAltDown() && event.getCode() == KeyCode.C) {
            context.getSelectionModel().setSelectedNode(selectedNode);
            copyNode(false);
            event.consume();
        } else if (event.isControlDown() && event.isShiftDown() && event.getCode() == KeyCode.C) {
            context.getSelectionModel().setSelectedNode(selectedNode);
            copyCellContent();
            event.consume();
        } else if (plainShortcut(event) && event.getCode() == KeyCode.C) {
            context.getSelectionModel().setSelectedNode(selectedNode);
            copyElement();
            event.consume();
        } else if (plainShortcut(event) && event.getCode() == KeyCode.X) {
            // Only plain Ctrl+X cuts: Ctrl+Shift+X must reach the shell (Query Console).
            context.getSelectionModel().setSelectedNode(selectedNode);
            cutElement();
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
            duplicateElement();
            event.consume();
        } else if (event.isControlDown() && event.isAltDown() && event.getCode() == KeyCode.R) {
            context.getSelectionModel().setSelectedNode(selectedNode);
            editAsRawText();
            event.consume();
        } else if (event.isControlDown() && event.isAltDown() && event.getCode() == KeyCode.W) {
            context.getSelectionModel().setSelectedNode(selectedNode);
            wrapInElement();
            event.consume();
        } else if (event.isAltDown() && event.getCode() == KeyCode.UP) {
            context.getSelectionModel().setSelectedNode(selectedNode);
            moveElement(-1);
            event.consume();
        } else if (event.isAltDown() && event.getCode() == KeyCode.DOWN) {
            context.getSelectionModel().setSelectedNode(selectedNode);
            moveElement(1);
            event.consume();
        }
    }

    @Override
    public boolean hasClipboard() {
        return clipboardElement != null;
    }

    /**
     * Shows a warning alert dialog to inform the user about invalid operations.
     *
     * @param title   the alert title
     * @param message the warning message
     */
    private void showWarningAlert(String title, String message) {
        Alert alert = org.fxt.freexmltoolkit.util.DialogHelper.createStyledAlert(
                Alert.AlertType.WARNING, title, null, message);
        alert.showAndWait();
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
