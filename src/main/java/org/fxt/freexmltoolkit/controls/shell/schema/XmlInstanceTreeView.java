package org.fxt.freexmltoolkit.controls.shell.schema;

import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

import javafx.scene.control.ContextMenu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TreeCell;
import javafx.scene.control.TreeItem;
import javafx.scene.control.TreeView;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;

import org.fxt.freexmltoolkit.controls.icons.IconifyIcon;
import org.fxt.freexmltoolkit.controls.theme.DesignTokens;
import org.fxt.freexmltoolkit.controls.theme.SemanticIcon;
import org.fxt.freexmltoolkit.controls.v2.xmleditor.editor.XmlEditorContext;
import org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlAttribute;
import org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlCData;
import org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlComment;
import org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlDocument;
import org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlElement;
import org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlNode;
import org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlProcessingInstruction;
import org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlText;
import org.fxt.freexmltoolkit.i18n.I18n;

/**
 * A selectable tree view of an <em>XML instance</em> document (as opposed to {@link XsdTreeView}
 * which renders an XSD schema). It renders the shared {@link XmlNode} model — the same node
 * instances the Grid view and inspector edit — so selecting a node feeds the inspector and edits
 * round-trip. Element, text, comment, CDATA and processing-instruction nodes are shown (the node
 * types the inspector can edit); whitespace-only text is omitted. An element's attributes are rows of
 * their own before its children ({@code name = "value"}), backed by {@link XmlAttribute} stand-ins that
 * are not part of the model: selecting one reports its element, Delete hands the stand-in over (its
 * element via {@link #ownerOf}).
 */
public class XmlInstanceTreeView extends TreeView<XmlNode> {

    private Consumer<XmlNode> onSelectionChanged;
    private Consumer<XmlNode> onGoToDefinition;
    private Consumer<XmlNode> onDeleteRequested;
    /**
     * From this many shown nodes on, a document opens with only the first {@value #LARGE_OPEN_DEPTH} levels expanded.
     * The items of a node's children are created when it is expanded the first time in every document; a document
     * that opened fully expanded used to build all items at once (telemetry 3.8.0: 5.6 s and a 4.7 GB heap for a
     * 126 MB file with 1.79 million lines).
     */
    static final int LARGE_TREE_NODES = 20_000;
    /** Levels expanded when a large document opens (the root and its children). */
    static final int LARGE_OPEN_DEPTH = 2;

    /** Collapsed nodes to keep collapsed while the items are built again ({@link #rebuildPreservingState}). */
    private Set<XmlNode> keepCollapsed = Set.of();
    /** Expanded nodes to keep expanded while the items of a large document are built again. */
    private Set<XmlNode> keepExpanded = Set.of();
    /** Whether the shown document is large (see {@link #LARGE_TREE_NODES}). */
    private boolean large;
    /** By identity: a node's id is a new object on every call, and one per row adds up. */
    private final Map<XmlNode, TreeItem<XmlNode>> nodeToItem = new java.util.IdentityHashMap<>();
    /** The element of each attribute row's stand-in (the stand-ins are not in the model). */
    private final Map<XmlAttribute, XmlElement> attributeOwners = new java.util.IdentityHashMap<>();

    public XmlInstanceTreeView() {
        getStyleClass().add("fxt-xml-tree");
        setCellFactory(tv -> new XmlNodeCell());
        org.fxt.freexmltoolkit.controls.shared.TreeScrollHeader.install(this,
                node -> node instanceof XmlElement element ? element.getQualifiedName()
                        : node instanceof XmlAttribute attribute ? "@" + attribute.getName()
                        : node.getClass().getSimpleName(),
                node -> {
                    IconifyIcon icon = new IconifyIcon(XmlNodeIcons.icon(node));
                    icon.setIconSize(14);
                    return icon;
                });
        getSelectionModel().selectedItemProperty().addListener((obs, oldItem, newItem) -> {
            if (newItem != null && onSelectionChanged != null) {
                // an attribute row stands for its element (the inspector edits the attributes there)
                XmlNode node = newItem.getValue();
                onSelectionChanged.accept(node instanceof XmlAttribute a && ownerOf(a) != null ? ownerOf(a) : node);
            }
        });
        // * expands the whole tree: rows never shown need their items first (see ElementItem)
        addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            if (event.getCode() == KeyCode.MULTIPLY && getRoot() instanceof ElementItem root) {
                root.prepareAll();
            }
        });
        // Delete removes the selected node completely (the shell runs it as one undo step)
        addEventHandler(KeyEvent.KEY_PRESSED, event -> {
            if (event.getCode() == KeyCode.DELETE && !event.isShortcutDown() && !event.isAltDown()
                    && !event.isShiftDown() && onDeleteRequested != null) {
                TreeItem<XmlNode> selected = getSelectionModel().getSelectedItem();
                if (selected != null && selected.getValue() != null) {
                    onDeleteRequested.accept(selected.getValue());
                    event.consume();
                }
            }
        });
    }

    /** Sets the callback the Delete key hands the selected node to; {@code null} = Delete does nothing. */
    public void setOnDeleteRequested(Consumer<XmlNode> onDeleteRequested) {
        this.onDeleteRequested = onDeleteRequested;
    }

    /** @return the element of an attribute row's stand-in, or {@code null} */
    public XmlElement ownerOf(XmlNode node) {
        return node instanceof XmlAttribute attribute ? attributeOwners.get(attribute) : null;
    }

    /** Selects the row of the element's attribute {@code name} (no-op if absent). */
    public void selectAttribute(XmlElement element, String name) {
        TreeItem<XmlNode> elementItem = element == null ? null : itemFor(element);
        if (elementItem == null) {
            return;
        }
        for (TreeItem<XmlNode> child : elementItem.getChildren()) {
            if (child.getValue() instanceof XmlAttribute attribute && attribute.getName().equals(name)) {
                selectNode(element); // expands the ancestors
                getSelectionModel().select(child);
                scrollTo(getRow(child));
                return;
            }
        }
    }

    /**
     * Builds the items again from the (edited) model, keeping collapsed nodes collapsed and the
     * selection when its node still exists.
     */
    public void rebuildPreservingState(XmlEditorContext ctx) {
        Set<XmlNode> collapsed = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        Set<XmlNode> expanded = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        for (Map.Entry<XmlNode, TreeItem<XmlNode>> e : nodeToItem.entrySet()) {
            (e.getValue().isExpanded() ? expanded : collapsed).add(e.getKey());
        }
        TreeItem<XmlNode> selected = getSelectionModel().getSelectedItem();
        XmlElement selectedOwner = selected == null ? null : ownerOf(selected.getValue());
        keepCollapsed = collapsed;
        keepExpanded = expanded;
        try {
            setModel(ctx);
        } finally {
            keepCollapsed = Set.of();
            keepExpanded = Set.of();
        }
        if (selectedOwner != null) {
            selectAttribute(selectedOwner, ((XmlAttribute) selected.getValue()).getName());
        } else if (selected != null) {
            selectNode(selected.getValue());
        }
    }

    /**
     * The node to select after {@code node} is deleted: the next shown sibling, else the
     * previous one, else the parent.
     */
    public static XmlNode neighbourAfterDelete(XmlNode node) {
        if (!(node.getParent() instanceof XmlElement parent)) {
            return null;
        }
        java.util.List<XmlNode> siblings = parent.getChildren();
        int index = siblings.indexOf(node);
        for (int i = index + 1; i < siblings.size(); i++) {
            if (isRenderable(siblings.get(i))) {
                return siblings.get(i);
            }
        }
        for (int i = index - 1; i >= 0; i--) {
            if (isRenderable(siblings.get(i))) {
                return siblings.get(i);
            }
        }
        return parent;
    }

    /** Sets the callback invoked when the tree's selected node changes (for the inspector). */
    public void setOnSelectionChanged(Consumer<XmlNode> onSelectionChanged) {
        this.onSelectionChanged = onSelectionChanged;
    }

    /**
     * Sets the callback invoked by the "Go to Definition" context-menu item (element rows only).
     * When {@code null}, the item is not shown.
     */
    public void setOnGoToDefinition(Consumer<XmlNode> onGoToDefinition) {
        this.onGoToDefinition = onGoToDefinition;
    }

    /**
     * Renders the given shared editor context's document. A {@code null}/empty context clears the tree.
     */
    public void setModel(XmlEditorContext ctx) {
        nodeToItem.clear();
        attributeOwners.clear();
        if (ctx == null || ctx.getDocument() == null) {
            setRoot(null);
            return;
        }
        XmlElement rootElement = ctx.getDocument().getRootElement();
        if (rootElement == null) {
            setRoot(null);
            return;
        }
        large = !keepExpanded.isEmpty() || !keepCollapsed.isEmpty() ? large
                : countShown(rootElement, LARGE_TREE_NODES) >= LARGE_TREE_NODES;
        TreeItem<XmlNode> root = buildItem(rootElement, 0);
        if (root instanceof ElementItem elementRoot) {
            // One handler for all items (events bubble up to the root); it runs before the TreeView, which listens
            // from setRoot on, sees the expansion: the children are shown now, prepare theirs
            elementRoot.addEventHandler(TreeItem.<XmlNode>branchExpandedEvent(), event -> {
                if (event.getTreeItem() instanceof ElementItem expandedItem) {
                    expandedItem.prepareChildren();
                }
            });
            // the items to show are created before the tree sees them (see ElementItem)
            if (elementRoot.isExpanded()) {
                elementRoot.load();
            } else {
                elementRoot.prepare();
            }
        }
        setRoot(root);
    }

    /** Counts the shown nodes below {@code root}, stopping at {@code limit}. */
    static int countShown(XmlNode root, int limit) {
        int count = 0;
        java.util.ArrayDeque<XmlNode> pending = new java.util.ArrayDeque<>();
        pending.push(root);
        while (!pending.isEmpty() && count < limit) {
            XmlNode node = pending.pop();
            count++;
            if (node instanceof XmlElement element) {
                count += element.getAttributes().size();
                for (XmlNode child : element.getChildren()) {
                    if (isRenderable(child)) {
                        pending.push(child);
                    }
                }
            }
        }
        return count;
    }

    /** @return how many node items exist (tests: items are created on first use) */
    int createdItemCount() {
        return nodeToItem.size();
    }

    /** @return the item of {@code node}, creating the items on the way to it (null if not shown) */
    private TreeItem<XmlNode> itemFor(XmlNode node) {
        TreeItem<XmlNode> item = nodeToItem.get(node);
        if (item != null || !(node.getParent() instanceof XmlElement parent)) {
            return item;
        }
        TreeItem<XmlNode> parentItem = itemFor(parent);
        if (parentItem == null) {
            return null;
        }
        parentItem.getChildren(); // creates the children's items
        return nodeToItem.get(node);
    }

    /** Re-selects the given model node, expanding its ancestors (no-op if absent). */
    public void selectNode(XmlNode node) {
        if (node == null) {
            return;
        }
        TreeItem<XmlNode> item = itemFor(node);
        if (item != null) {
            TreeItem<XmlNode> parent = item.getParent();
            while (parent != null) {
                parent.setExpanded(true);
                parent = parent.getParent();
            }
            getSelectionModel().select(item);
            scrollTo(getRow(item));
        }
    }

    private TreeItem<XmlNode> buildItem(XmlNode node, int depth) {
        boolean expanded = large ? keepExpanded.contains(node)
                || keepExpanded.isEmpty() && keepCollapsed.isEmpty() && depth < LARGE_OPEN_DEPTH
                : !keepCollapsed.contains(node);
        TreeItem<XmlNode> item;
        if (node instanceof XmlElement element) {
            item = new ElementItem(element, depth);
            item.setExpanded(expanded);
        } else {
            item = new TreeItem<>(node);
        }
        nodeToItem.put(node, item);
        return item;
    }

    /**
     * An element's item; the items below it are created when needed. A row on the screen always has its children's
     * items already, and an expanded item has those of its whole expanded subtree: items created while a branch is
     * being expanded made the selection model shift the selection twice (it lost it). So the items of a collapsed row
     * are created when the row is shown or its parent is expanded; they are hidden then, so nothing shown changes
     * and the tree is not told (with a row selected far down a long list, JavaFX takes seconds per change). For all rows at once they took half the memory of a large document's tree.
     */
    private final class ElementItem extends TreeItem<XmlNode> {
        private final int depth;
        private boolean loaded;
        /** While hidden items are created: no events from here on up. */
        private boolean silent;

        ElementItem(XmlElement element, int depth) {
            super(element);
            this.depth = depth;
        }

        private XmlElement element() {
            return (XmlElement) getValue();
        }

        /** Prepares the items below the children, which are about to be shown. */
        private void prepareChildren() {
            for (TreeItem<XmlNode> child : super.getChildren()) {
                if (child instanceof ElementItem elementChild) {
                    elementChild.prepare();
                }
            }
        }

        /** Creates every item below this one. */
        private void prepareAll() {
            prepare();
            for (TreeItem<XmlNode> child : super.getChildren()) {
                if (child instanceof ElementItem elementChild) {
                    elementChild.prepareAll();
                }
            }
        }

        /** Whether items below this one existed before the tree was built again; their expansion is kept then. */
        private boolean hadItems() {
            if (keepExpanded.isEmpty() && keepCollapsed.isEmpty()) {
                return false;
            }
            for (XmlNode child : element().getChildren()) {
                if (keepExpanded.contains(child) || keepCollapsed.contains(child)) {
                    return true;
                }
            }
            return false;
        }

        /** Creates the children's items and loads every expanded child (its items are visible with it). */
        private void load() {
            for (TreeItem<XmlNode> child : createChildren()) {
                if (child instanceof ElementItem elementChild) {
                    if (elementChild.isExpanded()) {
                        elementChild.load();
                    } else if (elementChild.hadItems()) {
                        elementChild.prepare();
                    }
                }
            }
        }

        /** For a hidden or collapsed item: creates its children's items, loading the expanded ones. */
        private void prepare() {
            if (loaded) {
                return;
            }
            silent = !isExpanded();
            try {
                for (TreeItem<XmlNode> child : createChildren()) {
                    if (child instanceof ElementItem elementChild && elementChild.isExpanded()) {
                        elementChild.load();
                    }
                }
            } finally {
                silent = false;
            }
        }

        @Override
        public javafx.event.EventDispatchChain buildEventDispatchChain(javafx.event.EventDispatchChain tail) {
            return silent ? tail : super.buildEventDispatchChain(tail);
        }

        /** @return the children's new items, or nothing when they exist already */
        private java.util.List<TreeItem<XmlNode>> createChildren() {
            if (loaded) {
                return java.util.List.of();
            }
            loaded = true;
            XmlElement element = element();
            java.util.List<TreeItem<XmlNode>> items = new java.util.ArrayList<>();
            for (Map.Entry<String, String> attr : element.getAttributes().entrySet()) {
                XmlAttribute standIn = new XmlAttribute(attr.getKey(), attr.getValue());
                attributeOwners.put(standIn, element);
                items.add(new TreeItem<>(standIn));
            }
            for (XmlNode child : element.getChildren()) {
                if (isRenderable(child)) {
                    items.add(buildItem(child, depth + 1));
                }
            }
            if (!items.isEmpty()) {
                super.getChildren().setAll(items);
            }
            return items;
        }

        @Override
        public javafx.collections.ObservableList<TreeItem<XmlNode>> getChildren() {
            load();
            return super.getChildren();
        }

        @Override
        public boolean isLeaf() {
            if (loaded) {
                return super.isLeaf();
            }
            XmlElement element = element();
            if (!element.getAttributes().isEmpty()) {
                return false;
            }
            for (XmlNode child : element.getChildren()) {
                if (isRenderable(child)) {
                    return false;
                }
            }
            return true;
        }
    }

    /** Whitespace-only text nodes are noise; every other supported node type is shown. */
    private static boolean isRenderable(XmlNode node) {
        if (node instanceof XmlText text) {
            return text.getText() != null && !text.getText().isBlank();
        }
        return node instanceof XmlElement || node instanceof XmlComment
                || node instanceof XmlCData || node instanceof XmlProcessingInstruction;
    }

    /** Renders an XML model node (element + inline attributes, or the value/label of other types). */
    private final class XmlNodeCell extends TreeCell<XmlNode> {
        private ContextMenu cellMenu;

        @Override
        protected void updateItem(XmlNode item, boolean empty) {
            super.updateItem(item, empty);
            if (empty || item == null) {
                setText(null);
                setGraphic(null);
                setContextMenu(null);
                return;
            }
            if (getTreeItem() instanceof ElementItem shown) {
                shown.prepare(); // so it can be expanded
            }
            // "Go to Definition" applies to element rows only (and only when wired).
            setContextMenu(item instanceof XmlElement && onGoToDefinition != null ? cellMenu() : null);
            if (item instanceof XmlElement element) {
                setText(element.getQualifiedName()); // the attributes are rows of their own
            } else if (item instanceof XmlAttribute attribute) {
                setText(attribute.getName() + " = \"" + attribute.getValue() + "\"");
            } else if (item instanceof XmlText text) {
                setText("\"" + text.getText().strip() + "\"");
            } else if (item instanceof XmlComment comment) {
                setText("<!-- " + comment.getText().strip() + " -->");
            } else if (item instanceof XmlCData cdata) {
                setText("<![CDATA[ " + cdata.getText().strip() + " ]]>");
            } else if (item instanceof XmlProcessingInstruction pi) {
                setText("<?" + pi.getTarget() + " " + pi.getData() + "?>");
            } else if (item instanceof XmlDocument) {
                setText(I18n.t("XmlInstanceTreeView.document"));
            } else {
                setText(item.toString());
            }
            IconifyIcon icon = new IconifyIcon(XmlNodeIcons.icon(item));
            icon.setIconSize(14);
            setGraphic(icon);
        }

        /** Lazily builds this cell's context menu (a single "Go to Definition" item). */
        private ContextMenu cellMenu() {
            if (cellMenu == null) {
                MenuItem goToDefinitionItem = new MenuItem(I18n.t("XmlInstanceTreeView.go-to-definition"));
                IconifyIcon menuIcon = new IconifyIcon("bi-box-arrow-up-right");
                SemanticIcon.paint(menuIcon, DesignTokens.ColorToken.INFO);
                menuIcon.setIconSize(14);
                goToDefinitionItem.setGraphic(menuIcon);
                goToDefinitionItem.setOnAction(e -> {
                    XmlNode node = getItem();
                    if (node instanceof XmlElement && onGoToDefinition != null) {
                        onGoToDefinition.accept(node);
                    }
                });
                cellMenu = new ContextMenu(goToDefinitionItem);
            }
            return cellMenu;
        }
    }
}
