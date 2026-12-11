/*
 * FreeXMLToolkit - Universal Toolkit for XML
 * Copyright (c) Karl Kauc 2024.
 *
 *  Licensed under the Apache License, Version 2.0 (the "License");
 *  you may not use this file except in compliance with the License.
 *  You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 *  Unless required by applicable law or agreed to in writing, software
 *  distributed under the License is distributed on an "AS IS" BASIS,
 *  WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 *  See the License for the specific language governing permissions and
 *  limitations under the License.
 *
 */

package org.fxt.freexmltoolkit.controls.jsoneditor.view;

import java.beans.PropertyChangeEvent;
import java.beans.PropertyChangeListener;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.control.TreeCell;
import javafx.scene.control.TreeItem;
import javafx.scene.control.TreeView;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.fxt.freexmltoolkit.controls.icons.IconifyIcon;
import org.fxt.freexmltoolkit.controls.jsoneditor.editor.JsonEditorContext;
import org.fxt.freexmltoolkit.controls.jsoneditor.model.JsonArray;
import org.fxt.freexmltoolkit.controls.jsoneditor.model.JsonDocument;
import org.fxt.freexmltoolkit.controls.jsoneditor.model.JsonNode;
import org.fxt.freexmltoolkit.controls.jsoneditor.model.JsonObject;
import org.fxt.freexmltoolkit.controls.jsoneditor.model.JsonPrimitive;
import org.fxt.freexmltoolkit.i18n.I18n;

/**
 * A TreeView-based component for displaying and navigating JSON documents.
 * Provides a hierarchical view of the JSON structure.
 */
public class JsonTreeView extends VBox implements PropertyChangeListener,
        org.fxt.freexmltoolkit.controls.shared.utilities.XmlSearchTarget {

    private static final Logger logger = LogManager.getLogger(JsonTreeView.class);

    private final TreeView<JsonNode> treeView;
    private final TextField searchField;
    private final Label statusLabel;

    private JsonDocument document;

    /** The shell's shared editor context (model + undo history), or {@code null} when standalone. */
    private JsonEditorContext context;
    private final PropertyChangeListener contextListener = evt -> {
        if ("document".equals(evt.getPropertyName())) {
            Platform.runLater(() -> setDocument(context != null ? context.getDocument() : null));
        } else if ("modelChanged".equals(evt.getPropertyName())) {
            Platform.runLater(this::rebuildPreservingState);
        }
    };

    // Shell search-bar state (XmlSearchTarget)
    private String lastSearchText = "";
    private List<TreeItem<JsonNode>> searchMatches = new ArrayList<>();
    private int currentMatchIndex = -1;
    private final Map<String, TreeItem<JsonNode>> nodeIdToTreeItem = new HashMap<>();

    // Selection callback
    private java.util.function.Consumer<JsonNode> onSelectionChanged;

    /**
     * Creates a new JsonTreeView with search capability and node navigation.
     */
    public JsonTreeView() {
        super(8);
        setPadding(new Insets(8));

        // Create search toolbar
        searchField = new TextField();
        searchField.setPromptText(I18n.t("JsonTreeView.search-json"));
        searchField.setOnAction(e -> search(searchField.getText()));

        Button searchButton = new Button();
        IconifyIcon searchIcon = new IconifyIcon("bi-search");
        searchIcon.setIconSize(16);
        searchButton.setGraphic(searchIcon);
        searchButton.setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
        searchButton.setTooltip(new Tooltip(I18n.t("JsonTreeView.search")));
        searchButton.setOnAction(e -> search(searchField.getText()));

        HBox searchBar = new HBox(8, searchField, searchButton);
        HBox.setHgrow(searchField, Priority.ALWAYS);
        searchBar.setAlignment(Pos.CENTER_LEFT);

        // Create tree view
        treeView = new TreeView<>();
        treeView.setShowRoot(true);
        treeView.setCellFactory(tv -> new JsonTreeCell());
        org.fxt.freexmltoolkit.controls.shared.TreeScrollHeader.install(treeView, JsonTreeView::pathLabel, node -> {
            IconifyIcon icon = new IconifyIcon(node.getNodeType().getIcon());
            icon.setIconSize(14);
            return icon;
        });
        VBox.setVgrow(treeView, Priority.ALWAYS);

        // Selection listener
        treeView.getSelectionModel().selectedItemProperty().addListener((obs, oldItem, newItem) -> {
            if (newItem != null && onSelectionChanged != null) {
                onSelectionChanged.accept(newItem.getValue());
            }
        });

        // Delete removes the selected property / item completely (the shell runs it as one undo step)
        treeView.addEventHandler(javafx.scene.input.KeyEvent.KEY_PRESSED, event -> {
            if (event.getCode() == javafx.scene.input.KeyCode.DELETE && !event.isShortcutDown()
                    && !event.isAltDown() && !event.isShiftDown() && onDeleteRequested != null) {
                JsonNode selected = getSelectedNode();
                if (selected != null) {
                    onDeleteRequested.accept(selected);
                    event.consume();
                }
            }
        });

        // Status label
        statusLabel = new Label(I18n.t("JsonTreeView.ready"));
        statusLabel.setStyle("-fx-text-fill: #6c757d;");
        statusLabel.getStyleClass().add("fxt-text-sm");

        getChildren().addAll(searchBar, treeView, statusLabel);

        logger.info("JsonTreeView created");
    }

    /**
     * Sets the JSON document to display in the tree view.
     *
     * @param document the JSON document to display, or null to clear the view
     */
    /**
     * Binds the tree to the shell's shared {@link JsonEditorContext}: the tree shows the
     * context's document and rebuilds (keeping expansion and selection) whenever a command
     * is executed, undone or redone on it — no re-parse of the text needed.
     *
     * @param ctx the shared context, or {@code null} to show nothing
     */
    public void setContext(JsonEditorContext ctx) {
        if (this.context != null) {
            this.context.removePropertyChangeListener(contextListener);
        }
        this.context = ctx;
        if (ctx != null) {
            ctx.addPropertyChangeListener(contextListener);
            setDocument(ctx.getDocument());
        } else {
            setDocument(null);
        }
    }

    /** @return the bound shared context, or {@code null} */
    public JsonEditorContext getContext() {
        return context;
    }

    /** Rebuilds the tree items from the (mutated) model, restoring expansion and selection by node id. */
    public void rebuildPreservingState() {
        Set<String> expandedIds = new HashSet<>();
        Set<String> knownIds = new HashSet<>(nodeIdToTreeItem.keySet());
        for (Map.Entry<String, TreeItem<JsonNode>> e : nodeIdToTreeItem.entrySet()) {
            if (e.getValue().isExpanded()) {
                expandedIds.add(e.getKey());
            }
        }
        JsonNode selected = getSelectedNode();
        boolean hadTree = treeView.getRoot() != null;
        // Items are created lazily: the former expansion is applied as each item is created again
        restoreExpanded = hadTree ? expandedIds : null;
        restoreKnown = hadTree ? knownIds : null;
        rebuildTree();
        if (selected != null) {
            selectNode(selected);
        }
    }

    /** Expansion to restore on items created after {@link #rebuildPreservingState()} (null = default rule). */
    private Set<String> restoreExpanded;
    /** Ids that had an item before the rebuild: only their expansion is restored, new nodes use the default. */
    private Set<String> restoreKnown;

    public void setDocument(JsonDocument document) {
        // Remove old listener
        if (this.document != null) {
            this.document.removePropertyChangeListener(this);
        }

        this.document = document;
        nodeIdToTreeItem.clear();
        restoreExpanded = null; // a new document starts with the default expansion
        restoreKnown = null;

        if (document != null) {
            document.addPropertyChangeListener(this);
            rebuildTree();
        } else {
            treeView.setRoot(null);
        }
    }

    /**
     * Gets the current JSON document being displayed.
     *
     * @return the current document, or null if no document is set
     */
    public JsonDocument getDocument() {
        return document;
    }

    /**
     * Rebuilds the tree from the current document.
     */
    public void rebuildTree() {
        if (document == null) {
            treeView.setRoot(null);
            updateStatus(I18n.t("JsonTreeView.no-document"));
            return;
        }

        nodeIdToTreeItem.clear();

        JsonNode rootValue = document.getRootValue();
        if (rootValue == null) {
            treeView.setRoot(null);
            updateStatus(I18n.t("JsonTreeView.empty-document"));
            return;
        }

        TreeItem<JsonNode> rootItem = createTreeItem(rootValue, 1);
        rootItem.setExpanded(true);
        treeView.setRoot(rootItem);

        updateStatus(I18n.t("JsonTreeView.node-count", String.valueOf(countNodes(rootValue))));
    }

    /** Containers among more siblings than this start collapsed, however few children they have. */
    static final int AUTO_EXPAND_MAX_SIBLINGS = 20;

    /**
     * Creates a TreeItem for a JsonNode ({@code siblings}: how many children its parent has).
     */
    private TreeItem<JsonNode> createTreeItem(JsonNode node, int siblings) {
        TreeItem<JsonNode> item = new LazyJsonItem(node);
        nodeIdToTreeItem.put(node.getId(), item);

        boolean container = node instanceof JsonObject || node instanceof JsonArray;
        if (restoreKnown != null && restoreKnown.contains(node.getId())) {
            if (!node.getChildren().isEmpty()) {
                item.setExpanded(restoreExpanded.contains(node.getId()));
            }
        } else if (container && node.getChildCount() <= 10 && siblings <= AUTO_EXPAND_MAX_SIBLINGS) {
            // Expand objects and arrays by default if they have few children - but not each of
            // thousands of records in a list: opening the list then built every record's children,
            // and the tree recounted its rows once per record (a 1 MB YAML hung for minutes)
            item.setExpanded(true);
        }

        return item;
    }

    /**
     * A tree item whose children are created on first access (when it is expanded or shown), not when
     * the tree is built: creating every item up front (and again after each edit) took seconds for
     * multi-MB JSON.
     */
    private final class LazyJsonItem extends TreeItem<JsonNode> {
        private boolean childrenCreated;

        LazyJsonItem(JsonNode node) {
            super(node);
        }

        @Override
        public boolean isLeaf() {
            return getValue().getChildren().isEmpty();
        }

        @Override
        public javafx.collections.ObservableList<TreeItem<JsonNode>> getChildren() {
            if (!childrenCreated) {
                childrenCreated = true;
                List<JsonNode> nodes = getValue().getChildren();
                List<TreeItem<JsonNode>> children = new ArrayList<>(nodes.size());
                for (JsonNode child : nodes) {
                    children.add(createTreeItem(child, nodes.size()));
                }
                super.getChildren().setAll(children);
            }
            return super.getChildren();
        }
    }

    /**
     * Counts total nodes in a subtree.
     */
    private int countNodes(JsonNode node) {
        int count = 1;
        for (JsonNode child : node.getChildren()) {
            count += countNodes(child);
        }
        return count;
    }

    /**
     * Searches for nodes matching the query.
     */
    private void search(String query) {
        if (query == null || query.isBlank()) {
            return;
        }

        String lowerQuery = query.toLowerCase();
        TreeItem<JsonNode> match = findNode(treeView.getRoot(), lowerQuery);

        if (match != null) {
            // Expand parents
            TreeItem<JsonNode> parent = match.getParent();
            while (parent != null) {
                parent.setExpanded(true);
                parent = parent.getParent();
            }

            // Select and scroll to match
            treeView.getSelectionModel().select(match);
            treeView.scrollTo(treeView.getRow(match));
            updateStatus(I18n.t("JsonTreeView.found", match.getValue().getPath()));
        } else {
            updateStatus(I18n.t("JsonTreeView.not-found", query));
        }
    }

    /**
     * Finds a node matching the query.
     */
    private TreeItem<JsonNode> findNode(TreeItem<JsonNode> item, String query) {
        if (item == null) {
            return null;
        }

        JsonNode node = item.getValue();
        if (node != null) {
            // Check key
            if (node.getKey() != null && node.getKey().toLowerCase().contains(query)) {
                return item;
            }
            // Check value for primitives
            if (node instanceof JsonPrimitive primitive) {
                String valueStr = primitive.getValueAsString().toLowerCase();
                if (valueStr.contains(query)) {
                    return item;
                }
            }
        }

        // Search children
        for (TreeItem<JsonNode> child : item.getChildren()) {
            TreeItem<JsonNode> found = findNode(child, query);
            if (found != null) {
                return found;
            }
        }

        return null;
    }

    /** @return the item of {@code node}, creating the lazy items on the path to it; null if not in the tree */
    private TreeItem<JsonNode> itemFor(JsonNode node) {
        TreeItem<JsonNode> item = nodeIdToTreeItem.get(node.getId());
        if (item != null || treeView.getRoot() == null) {
            return item;
        }
        java.util.ArrayDeque<JsonNode> path = new java.util.ArrayDeque<>();
        for (JsonNode current = node; current != null; current = current.getParent()) {
            path.push(current);
        }
        for (JsonNode step : path) {
            TreeItem<JsonNode> stepItem = nodeIdToTreeItem.get(step.getId());
            if (stepItem != null) {
                stepItem.getChildren(); // creates the next level's items
            }
        }
        return nodeIdToTreeItem.get(node.getId());
    }

    /**
     * Selects a node in the tree view, expanding parent nodes as needed.
     *
     * @param node the node to select, or null to clear selection
     */
    public void selectNode(JsonNode node) {
        if (node == null) {
            return;
        }

        TreeItem<JsonNode> item = itemFor(node);
        if (item != null) {
            // Expand parents
            TreeItem<JsonNode> parent = item.getParent();
            while (parent != null) {
                parent.setExpanded(true);
                parent = parent.getParent();
            }

            treeView.getSelectionModel().select(item);
            treeView.scrollTo(treeView.getRow(item));
        }
    }

    /**
     * Gets the currently selected node in the tree view.
     *
     * @return the selected node, or null if no node is selected
     */
    public JsonNode getSelectedNode() {
        TreeItem<JsonNode> selected = treeView.getSelectionModel().getSelectedItem();
        return selected != null ? selected.getValue() : null;
    }

    /**
     * Expands all nodes.
     */
    public void expandAll() {
        expandAll(treeView.getRoot());
    }

    private void expandAll(TreeItem<JsonNode> item) {
        if (item != null) {
            item.setExpanded(true);
            for (TreeItem<JsonNode> child : item.getChildren()) {
                expandAll(child);
            }
        }
    }

    /**
     * Collapses all nodes.
     */
    public void collapseAll() {
        collapseAll(treeView.getRoot());
    }

    private void collapseAll(TreeItem<JsonNode> item) {
        if (item != null) {
            for (TreeItem<JsonNode> child : item.getChildren()) {
                collapseAll(child);
            }
            if (item != treeView.getRoot()) {
                item.setExpanded(false);
            }
        }
    }

    private java.util.function.Consumer<JsonNode> onDeleteRequested;

    /** Sets the callback the Delete key hands the selected node to; {@code null} = Delete does nothing. */
    public void setOnDeleteRequested(java.util.function.Consumer<JsonNode> callback) {
        this.onDeleteRequested = callback;
    }

    /**
     * The node to select after {@code node} is deleted: the next sibling, else the previous one,
     * else the parent ({@code null} for the root value).
     */
    public static JsonNode neighbourAfterDelete(JsonNode node) {
        JsonNode parent = node.getParent();
        if (parent == null || parent instanceof JsonDocument) {
            return null;
        }
        List<JsonNode> siblings = parent.getChildren();
        int index = siblings.indexOf(node);
        if (index >= 0 && index + 1 < siblings.size()) {
            return siblings.get(index + 1);
        }
        if (index > 0) {
            return siblings.get(index - 1);
        }
        return parent;
    }

    /**
     * Sets the callback to invoke when the tree selection changes.
     *
     * @param callback the callback consumer that receives the newly selected node
     */
    public void setOnSelectionChanged(java.util.function.Consumer<JsonNode> callback) {
        this.onSelectionChanged = callback;
    }

    private void updateStatus(String text) {
        Platform.runLater(() -> statusLabel.setText(text));
    }

    @Override
    public void propertyChange(PropertyChangeEvent evt) {
        // Rebuild tree when document changes
        Platform.runLater(this::rebuildTree);
    }

    // ==================== Search (XmlSearchTarget, shell search bar) ====================

    @Override
    public boolean find(String searchText, boolean forward) {
        if (searchText == null || searchText.isEmpty()) {
            return false;
        }
        if (!searchText.equals(lastSearchText)) {
            rebuildMatches(searchText);
        }
        if (searchMatches.isEmpty()) {
            return false;
        }
        if (forward) {
            currentMatchIndex = (currentMatchIndex + 1) % searchMatches.size();
        } else {
            currentMatchIndex = (currentMatchIndex - 1 + searchMatches.size()) % searchMatches.size();
        }
        reveal(searchMatches.get(currentMatchIndex));
        return true;
    }

    @Override
    public int findAll(String searchText) {
        rebuildMatches(searchText);
        if (!searchMatches.isEmpty()) {
            currentMatchIndex = 0;
            reveal(searchMatches.get(0));
        }
        return searchMatches.size();
    }

    @Override
    public void clearSearch() {
        lastSearchText = "";
        searchMatches = new ArrayList<>();
        currentMatchIndex = -1;
    }

    private void rebuildMatches(String searchText) {
        lastSearchText = searchText == null ? "" : searchText;
        searchMatches = new ArrayList<>();
        currentMatchIndex = -1;
        if (lastSearchText.isEmpty()) {
            return;
        }
        collectMatches(treeView.getRoot(), lastSearchText.toLowerCase(), searchMatches);
    }

    private static void collectMatches(TreeItem<JsonNode> item, String query, List<TreeItem<JsonNode>> out) {
        if (item == null) {
            return;
        }
        JsonNode node = item.getValue();
        if (node != null && matches(node, query)) {
            out.add(item);
        }
        for (TreeItem<JsonNode> child : item.getChildren()) {
            collectMatches(child, query, out);
        }
    }

    private static boolean matches(JsonNode node, String query) {
        return node.getKey() != null && node.getKey().toLowerCase().contains(query)
                || node instanceof JsonPrimitive primitive
                        && primitive.getValueAsString().toLowerCase().contains(query);
    }

    private void reveal(TreeItem<JsonNode> match) {
        TreeItem<JsonNode> parent = match.getParent();
        while (parent != null) {
            parent.setExpanded(true);
            parent = parent.getParent();
        }
        treeView.getSelectionModel().select(match);
        treeView.scrollTo(treeView.getRow(match));
    }

    /** @return a node's name in the scroll header's path: its key, its array index, or {@code $} for the root */
    static String pathLabel(JsonNode node) {
        JsonNode parent = node.getParent();
        if (parent == null || parent instanceof org.fxt.freexmltoolkit.controls.jsoneditor.model.JsonDocument) {
            return "$";
        }
        if (parent.getNodeType() == org.fxt.freexmltoolkit.controls.jsoneditor.model.JsonNodeType.ARRAY) {
            return "[" + parent.indexOf(node) + "]";
        }
        return node.getKey() != null ? node.getKey() : node.getDisplayLabel();
    }

    // ==================== Tree Cell ====================

    /**
     * Custom tree cell for rendering JSON nodes.
     */
    private static class JsonTreeCell extends TreeCell<JsonNode> {

        @Override
        protected void updateItem(JsonNode node, boolean empty) {
            super.updateItem(node, empty);

            if (empty || node == null) {
                setText(null);
                setGraphic(null);
                setTooltip(null);
                return;
            }

            // Create icon
            IconifyIcon icon = new IconifyIcon(node.getNodeType().getIcon());
            icon.setIconSize(14);
            icon.setIconColor(Color.web(node.getNodeType().getColor()));
            setGraphic(icon);

            // Set text
            setText(node.getDisplayLabel());

            // Set tooltip with path
            Tooltip tooltip = new Tooltip(node.getPath());
            setTooltip(tooltip);

            // Style based on node type
            switch (node.getNodeType()) {
                case OBJECT -> setStyle("-fx-font-weight: bold;");
                case ARRAY -> setStyle("-fx-font-weight: bold;");
                case STRING -> setStyle("-fx-text-fill: #28a745;");
                case NUMBER -> setStyle("-fx-text-fill: #fd7e14;");
                case BOOLEAN -> setStyle("-fx-text-fill: #17a2b8;");
                case NULL -> setStyle("-fx-text-fill: #6c757d; -fx-font-style: italic;");
                case COMMENT -> setStyle("-fx-text-fill: #198754; -fx-font-style: italic;");
                default -> setStyle(null);
            }
        }
    }
}
