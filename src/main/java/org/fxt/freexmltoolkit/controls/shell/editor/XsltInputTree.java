package org.fxt.freexmltoolkit.controls.shell.editor;

import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

import javafx.fxml.FXML;
import javafx.scene.Node;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.OverrunStyle;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.control.TreeCell;
import javafx.scene.control.TreeItem;
import javafx.scene.control.TreeView;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import org.fxt.freexmltoolkit.controls.icons.IconifyIcon;
import org.fxt.freexmltoolkit.controls.shell.FxmlViews;
import org.fxt.freexmltoolkit.i18n.I18n;
import org.fxt.freexmltoolkit.service.xslt.blocks.input.InputNode;
import org.fxt.freexmltoolkit.service.xslt.blocks.input.InputStructure;

/**
 * The structure of the example input beside the blocks: every place once, with a count or its first value, and a dot where
 * the stylesheet uses it. A node is dragged onto the blocks, or inserted behind the selected one with Enter.
 */
final class XsltInputTree extends VBox {

    /** Levels open at first. */
    private static final int OPEN_LEVELS = 2;

    /**
     * A row of the tree.
     *
     * @param node  the place; the last one of a shortened chain
     * @param label its name, or the names of the chain
     */
    record Place(InputNode node, String label) {
    }

    @FXML private Label file;
    @FXML private TextField search;
    @FXML private TreeView<Place> tree;
    @FXML private Label hint;
    @FXML private Node legend;

    private InputStructure input;
    private Set<InputNode> used = Set.of();
    private final Set<String> closed = new HashSet<>();
    private final Set<String> opened = new HashSet<>();
    private BiConsumer<Node, InputNode> drag = (cell, node) -> { };
    private Runnable dragDone = () -> { };
    private Consumer<InputNode> insert = node -> { };

    XsltInputTree() {
        FxmlViews.load(this, "/pages/views/XsltInputTree.fxml");
        tree.setCellFactory(view -> new PlaceCell());
        search.textProperty().addListener((obs, before, now) -> fill());
        search.addEventHandler(KeyEvent.KEY_PRESSED, e -> {
            if (e.getCode() == KeyCode.ESCAPE && !search.getText().isEmpty()) {
                search.clear();
                e.consume();
            } else if (e.getCode() == KeyCode.DOWN) {
                tree.requestFocus();
                e.consume();
            }
        });
        tree.addEventHandler(KeyEvent.KEY_PRESSED, e -> {
            if (e.getCode() == KeyCode.ENTER) {
                insertSelected();
                e.consume();
            }
        });
        MenuItem item = new MenuItem(I18n.t("XsltInputTree.insert"), new IconifyIcon("bi-plus-circle"));
        item.setId("xslt-input-insert");
        item.setOnAction(e -> insertSelected());
        tree.setContextMenu(new ContextMenu(item));
        show(null, Set.of(), null, null);
    }

    /**
     * @param start  a node is dragged from a cell
     * @param done   the drag is over
     * @param insert inserts a node behind the selected block
     */
    void setActions(BiConsumer<Node, InputNode> start, Runnable done, Consumer<InputNode> insertNode) {
        drag = start;
        dragDone = done;
        insert = insertNode;
    }

    /**
     * @param structure the input, or {@code null}
     * @param usedNodes the places the stylesheet uses
     * @param fileName  as the user knows it, or {@code null}
     * @param why       why there is no tree, or {@code null}
     */
    void show(InputStructure structure, Set<InputNode> usedNodes, String fileName, String why) {
        boolean same = structure == input;
        input = structure;
        used = usedNodes;
        file.setText(fileName);
        file.setTooltip(fileName == null ? null : new Tooltip(fileName));
        String text = why != null ? why : structure == null ? I18n.t("XsltInputTree.none")
                : structure.complete() ? null : I18n.t("XsltInputTree.incomplete");
        hint.setText(text);
        setShown(hint, text != null);
        for (Node part : new Node[] {file, search, tree, legend}) {
            setShown(part, structure != null);
        }
        if (same) {
            tree.refresh(); // only the dots changed
        } else {
            fill();
        }
    }

    InputStructure input() {
        return input;
    }

    TreeView<Place> tree() {
        return tree;
    }

    private static void setShown(Node node, boolean shown) {
        node.setVisible(shown);
        node.setManaged(shown);
    }

    private void insertSelected() {
        TreeItem<Place> item = tree.getSelectionModel().getSelectedItem();
        if (item != null && item.getValue().node() != null) {
            insert.accept(item.getValue().node());
        }
    }

    // ----- the rows -------------------------------------------------------------------

    private void fill() {
        String key = selectedKey();
        TreeItem<Place> root = new TreeItem<>(new Place(null, ""));
        if (input != null) {
            String text = search.getText().strip().toLowerCase(Locale.ROOT);
            for (InputNode child : input.document().children()) {
                TreeItem<Place> item = item(child, "", 0, text);
                if (item != null) {
                    root.getChildren().add(item);
                }
            }
        }
        tree.setRoot(root);
        if (key != null) {
            select(root, key);
        }
    }

    private String selectedKey() {
        TreeItem<Place> item = tree.getSelectionModel().getSelectedItem();
        return item == null || item.getValue().node() == null ? null : item.getValue().node().key();
    }

    private boolean select(TreeItem<Place> from, String key) {
        for (TreeItem<Place> item : from.getChildren()) {
            if (item.getValue().node().key().equals(key)) {
                tree.getSelectionModel().select(item);
                return true;
            }
            if (item.isExpanded() && select(item, key)) {
                return true;
            }
        }
        return false;
    }

    /** @param chain the names above that have no row of their own */
    private TreeItem<Place> item(InputNode node, String chain, int level, String text) {
        InputNode only = onlyChild(node);
        if (only != null) {
            return item(only, chain.isEmpty() ? node.name() : "… / " + node.name(), level, text);
        }
        TreeItem<Place> item = new TreeItem<>(new Place(node, label(node, chain)));
        for (InputNode child : node.children()) {
            TreeItem<Place> below = item(child, "", level + 1, text);
            if (below != null) {
                item.getChildren().add(below);
            }
        }
        boolean found = !text.isEmpty() && (node.name().toLowerCase(Locale.ROOT).contains(text)
                || chain.toLowerCase(Locale.ROOT).contains(text));
        if (!text.isEmpty() && !found && item.getChildren().isEmpty()) {
            return null;
        }
        String key = node.key();
        item.setExpanded(!text.isEmpty() || opened.contains(key) || level < OPEN_LEVELS && !closed.contains(key));
        item.expandedProperty().addListener((obs, before, now) -> {
            if (search.getText().isBlank()) {
                (now ? opened : closed).add(key);
                (now ? closed : opened).remove(key);
            }
        });
        return item;
    }

    /** @return the only thing in a node that has nothing else to say and is there once; else {@code null} */
    private static InputNode onlyChild(InputNode node) {
        InputNode child = node.children().size() == 1 && node.firstValue().isEmpty() ? node.children().getFirst() : null;
        return child == null || child.isAttribute() || child.isLeaf() || node.repeats() || node.hasOwnText() ? null : child;
    }

    private static String label(InputNode node, String chain) {
        String name = (node.isAttribute() ? "@" : "") + node.name();
        return chain.isEmpty() ? name : chain + " / " + name;
    }

    /** What stands at the right edge: the first value of a leaf, else the count of what repeats. */
    static String detail(InputNode node) {
        if (node.isLeaf() && !node.repeats()) {
            return node.firstValue().isEmpty() ? I18n.t("XsltBlockView.values.empty")
                    : node.firstValue().replaceAll("\\s+", " ");
        }
        return node.repeats() ? I18n.t("XsltBlockView.values.times", node.count()) : "";
    }

    private final class PlaceCell extends TreeCell<Place> {

        private final IconifyIcon icon = new IconifyIcon("bi-box");
        private final Label name = new Label();
        private final Region dot = new Region();
        private final Label detail = new Label();
        private final HBox row = new HBox(6, icon, name, dot, detail);

        PlaceCell() {
            getStyleClass().add("fxt-input-cell");
            icon.setIconSize(12);
            dot.getStyleClass().add("fxt-input-used");
            detail.getStyleClass().add("fxt-input-detail");
            detail.setMaxWidth(Double.MAX_VALUE);
            name.setMinWidth(0);
            HBox.setHgrow(detail, Priority.ALWAYS);
            row.getStyleClass().add("fxt-input-row");
            setPrefWidth(0);
            setOnDragDetected(e -> {
                if (getItem() != null && getItem().node() != null) {
                    drag.accept(this, getItem().node());
                    e.consume();
                }
            });
            setOnDragDone(e -> dragDone.run());
        }

        @Override
        protected void updateItem(Place item, boolean empty) {
            super.updateItem(item, empty);
            setText(null);
            if (empty || item == null || item.node() == null) {
                setGraphic(null);
                setTooltip(null);
                setAccessibleText(null);
                return;
            }
            InputNode node = item.node();
            boolean isUsed = used.contains(node);
            icon.setIconLiteral(node.isAttribute() ? "bi-at" : node.isLeaf() ? "bi-code-slash" : "bi-box");
            name.setText(item.label());
            name.setTextOverrun(item.label().contains(" / ") ? OverrunStyle.LEADING_ELLIPSIS : OverrunStyle.ELLIPSIS);
            dot.setVisible(isUsed);
            dot.setManaged(isUsed);
            detail.setText(detail(node));
            // a count is always there; a value takes what the name leaves
            detail.setMinWidth(node.repeats() ? Region.USE_PREF_SIZE : 0);
            detail.setPrefWidth(node.repeats() ? Region.USE_COMPUTED_SIZE : 0);
            pseudoClassStateChanged(USED, isUsed);
            setGraphic(row);
            setTooltip(new Tooltip("/" + String.join("/", node.path().stream()
                    .map(n -> (n.isAttribute() ? "@" : "") + n.name()).toList())));
            setAccessibleText(item.label() + (detail.getText().isEmpty() ? "" : ", " + detail.getText())
                    + (isUsed ? ", " + I18n.t("XsltInputTree.used") : ""));
        }
    }

    private static final javafx.css.PseudoClass USED = javafx.css.PseudoClass.getPseudoClass("used");
}
