package org.fxt.freexmltoolkit.controls.shell.editor;

import java.io.File;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Supplier;

import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.control.TreeCell;
import javafx.scene.control.TreeItem;
import javafx.scene.control.TreeView;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;

import org.fxt.freexmltoolkit.controls.icons.IconifyIcon;
import org.fxt.freexmltoolkit.controls.shell.FxmlViews;
import org.fxt.freexmltoolkit.i18n.I18n;
import org.fxt.freexmltoolkit.service.ErrorExplanations;
import org.fxt.freexmltoolkit.service.largefile.LargeRecordExport;
import org.fxt.freexmltoolkit.service.largefile.LargeRecordFilter;
import org.fxt.freexmltoolkit.service.largefile.LargeXmlCheckpoints;
import org.fxt.freexmltoolkit.service.largefile.LargeXmlStructure;
import org.fxt.freexmltoolkit.service.largefile.LargeXmlStructure.Cursor;
import org.fxt.freexmltoolkit.service.largefile.LargeXmlStructure.Node;
import org.fxt.freexmltoolkit.service.largefile.LargeXmlStructure.Step;
import org.fxt.freexmltoolkit.service.largefile.LargeXmlWindow;

/**
 * The Structure tab of the {@link LargeFileView}: the element tree (children listed a page at a time,
 * with "Previous page" / "Load more" entries), the records table of the selected element, Go to XPath
 * / child number, Show in Graphic and the export of all children.
 */
final class LargeFileStructurePane extends VBox {

    /** Children per page in the tree and the records table. */
    static final int PAGE = 1000;

    /** What the pane needs from the viewer. */
    interface Host {
        /** @return the structure of the file, or {@code null} while it is (re)indexed */
        LargeXmlStructure structure();

        /** Runs a job off the FX thread with the progress bar; {@code failed} runs on the FX thread after an error. */
        <T> void background(String action, String label, LargeFileView.Job<T> job, Consumer<T> done, Runnable failed);

        default <T> void background(String action, String label, LargeFileView.Job<T> job, Consumer<T> done) {
            background(action, label, job, done, () -> { });
        }

        void status(String text);

        void showInText(Node node);

        void showInGraphic(LargeFileView.WindowSpec spec);

        void openDocument(String name, String text);

        javafx.stage.Window window();

        /** Limits the Text tab's search to an element. */
        default void findIn(Node node) {
        }

        /** Before Go to XPath / child #: the current element goes onto the way back (Alt+←). */
        default void beforeJump() {
        }
    }

    /** Test hook: the export target instead of a file chooser. */
    static java.util.function.Function<LargeRecordExport.Format, File> exportTarget;

    @FXML private TextField pathField;
    @FXML private TreeView<Object> tree;
    @FXML private Label recordsLabel;
    @FXML private TextField childField;
    @FXML private Button loadMoreButton;
    @FXML private Button graphicButton;
    @FXML private MenuButton exportButton;
    @FXML private TableView<Node> records;
    @FXML private javafx.scene.control.ToggleButton filterToggle;
    @FXML private javafx.scene.layout.VBox filterHost;

    /** The most matches a filter lists. */
    static int maxListedMatches = 10_000;
    /** Test hook: the target of Extract Matches as XML instead of a file chooser. */
    static java.util.function.Supplier<File> extractTarget;

    private LargeRecordFilterBar filterBar;
    /** The filter shown in the table, or {@code null}. */
    private FilterState filterState;
    /** Counts filter runs; batches of an older run are dropped. */
    private int filterGeneration;
    /** The field columns of the records table (offered in the filter). */
    private List<String> recordKeys = List.of();

    /** A filter applied to the children of {@link #recordsParent}. */
    private static final class FilterState {
        final Node parent;
        final java.util.function.Predicate<Node> predicate;
        final Map<Node, Cursor> cursors = new IdentityHashMap<>();
        boolean running = true;

        FilterState(Node parent, java.util.function.Predicate<Node> predicate) {
            this.parent = parent;
            this.predicate = predicate;
        }
    }

    private final Host host;
    /** Loaded children per element (identity: a re-read node is another node). */
    private final Map<Node, Loaded> loaded = new IdentityHashMap<>();
    private final Map<Node, TreeItem<Object>> items = new IdentityHashMap<>();
    private Node recordsParent;
    private boolean rootRequested;
    /** callers of {@link #ensureRoot} waiting for the root to be read */
    private final List<Runnable> rootWaiting = new ArrayList<>();

    /** The loaded children of an element: a contiguous run of whole pages. */
    static final class Loaded {
        final List<Node> nodes = new ArrayList<>();
        /** the cursor of every loaded page, in order (the first lists {@code nodes.get(0)}) */
        final List<Cursor> pages = new ArrayList<>();
        long firstIndex;
        /** where the next page starts, or {@code null} when the last child is loaded */
        Cursor next;
        boolean loading;
        /** raised when a page replaces the loaded run: a read started before it must not touch the run */
        int generation;
        LargeXmlStructure.PageIndex pageIndex;

        boolean covers(long index) {
            return index >= firstIndex && index < firstIndex + nodes.size();
        }

        Node at(long index) {
            return covers(index) ? nodes.get((int) (index - firstIndex)) : null;
        }

        /** @return the cursor of the child at {@code index} (it must be loaded) */
        Cursor cursorOf(long index) {
            int page = (int) ((index - firstIndex) / PAGE);
            Cursor start = pages.get(page);
            Map<String, Long> counters = new HashMap<>(start.positions());
            int from = (int) (start.index() - firstIndex);
            for (int i = from; i < index - firstIndex; i++) {
                counters.merge(nodes.get(i).name(), 1L, Long::sum);
            }
            return new Cursor(nodes.get((int) (index - firstIndex)).start(), counters);
        }
    }

    /** "Load more" entry of the tree. */
    record More(Node parent) {
    }

    /** "Previous page" entry of the tree. */
    record Previous(Node parent) {
    }

    LargeFileStructurePane(Host host) {
        this.host = host;
        FxmlViews.load(this, "/pages/views/LargeFileStructurePane.fxml");
        tree.setShowRoot(true);
        tree.setCellFactory(t -> new TreeCell<>() {
            @Override
            protected void updateItem(Object item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                } else if (item instanceof More) {
                    setText(I18n.t("LargeFileView.load-more"));
                } else if (item instanceof Previous) {
                    setText(I18n.t("LargeFileView.previous-page"));
                } else if (item instanceof Node node) {
                    setText(label(node));
                } else {
                    setText(String.valueOf(item));
                }
            }
        });
        tree.getSelectionModel().selectedItemProperty().addListener((obs, o, item) -> {
            if (item == null) {
                return;
            }
            if (item.getValue() instanceof More more) {
                loadNext(more.parent());
            } else if (item.getValue() instanceof Previous previous) {
                loadPrevious(previous.parent());
            } else if (item.getValue() instanceof Node node) {
                showRecords(node);
            }
        });
        tree.setContextMenu(nodeMenu(this::selectedTreeNode, true));
        records.setContextMenu(nodeMenu(() -> records.getSelectionModel().getSelectedItem(), false));
        records.setRowFactory(t -> {
            TableRow<Node> row = new TableRow<>();
            row.setOnMouseClicked(e -> {
                if (e.getClickCount() == 2 && !row.isEmpty()) {
                    if (e.isAltDown()) {
                        showRecordInGraphic(row.getItem());
                    } else {
                        host.showInText(row.getItem());
                    }
                }
            });
            return row;
        });
        exportButton.setDisable(true);
        childField.setDisable(true);
    }

    // ---- loading ------------------------------------------------------------------------------

    /** Forgets everything read (after the file changed); the root is read again when needed. */
    /** The structure index is ready: totals the checkpoints know are shown without counting. */
    void checkpointsReady() {
        LargeXmlStructure structure = host.structure();
        if (structure == null || structure.checkpoints() == null) {
            return;
        }
        loaded.forEach(this::takeKnownPageIndex);
        if (recordsParent != null) {
            fillRecords(recordsParent);
        }
    }

    /** Takes the page index of {@code parent} from the structure index when that knows it. */
    private void takeKnownPageIndex(Node parent, Loaded state) {
        LargeXmlStructure structure = host.structure();
        LargeXmlCheckpoints checkpoints = structure == null ? null : structure.checkpoints();
        if (state.pageIndex != null || checkpoints == null || checkpoints.pageSize() != PAGE) {
            return;
        }
        long total = checkpoints.total(parent.start());
        if (total >= 0) {
            state.pageIndex = new LargeXmlStructure.PageIndex(checkpoints.anchors(parent.start(), parent.contentStart()),
                    total, PAGE, false);
        }
    }

    void reset() {
        loaded.clear();
        items.clear();
        recordsParent = null;
        rootRequested = false;
        rootWaiting.clear();
        tree.setRoot(null);
        records.getItems().clear();
        records.getColumns().clear();
        recordsLabel.setText(I18n.t("LargeFileView.recordsLabel.text"));
        loadMoreButton.setDisable(true);
        exportButton.setDisable(true);
        childField.setDisable(true);
    }

    /** Reads the root if it is not shown yet; then runs {@code after}. */
    void ensureRoot(Runnable after) {
        if (tree.getRoot() != null) {
            after.run();
            return;
        }
        if (host.structure() == null) {
            return;
        }
        // every caller waits for the same read (opening the tab, then Show in Structure, must not lose the second)
        rootWaiting.add(after);
        if (rootRequested) {
            return;
        }
        rootRequested = true;
        LargeXmlStructure structure = host.structure();
        recordsLabel.setText(I18n.t("LargeFileView.reading-the-structure"));
        host.background("structure_root", I18n.t("LargeFileView.reading-the-structure"), (cancelled, progress) -> structure.root(), root -> {
            TreeItem<Object> item = treeItem(root);
            tree.setRoot(item);
            item.setExpanded(true);
            tree.getSelectionModel().select(item);
            List<Runnable> waiting = List.copyOf(rootWaiting);
            rootWaiting.clear();
            waiting.forEach(Runnable::run);
        }, () -> {
            rootRequested = false;
            rootWaiting.clear();
        });
    }

    private TreeItem<Object> treeItem(Node node) {
        TreeItem<Object> item = new TreeItem<>(node) {
            @Override
            public boolean isLeaf() {
                return !node.hasChildren();
            }
        };
        items.put(node, item);
        if (node.hasChildren()) {
            item.getChildren().add(new TreeItem<>(I18n.t("LargeFileView.loading")));
            item.expandedProperty().addListener((obs, was, expanded) -> {
                if (expanded && !loaded.containsKey(node)) {
                    loadNext(node);
                }
            });
        }
        return item;
    }

    private Loaded state(Node parent) {
        return loaded.computeIfAbsent(parent, p -> {
            Loaded l = new Loaded();
            l.next = new Cursor(p.start(), Map.of());
            return l;
        });
    }

    /** Appends the next page of {@code parent}'s children. */
    private void loadNext(Node parent) {
        Loaded state = state(parent);
        LargeXmlStructure structure = host.structure();
        if (state.loading || state.next == null || structure == null) {
            return;
        }
        state.loading = true;
        int generation = state.generation;
        Cursor from = state.next;
        boolean firstPage = from.offset() == parent.start();
        host.background("children", I18n.t("LargeFileView.reading-children", parent.name()),
                (cancelled, progress) -> structure.children(parent, firstPage ? null : from, PAGE, cancelled, progress),
                page -> {
                    if (generation != state.generation) {
                        return; // a jump replaced the run meanwhile (Show in Structure while the first page was read)
                    }
                    state.loading = false;
                    Cursor start = firstPage ? new Cursor(page.children().isEmpty() ? parent.start()
                            : page.children().getFirst().start(), Map.of()) : from;
                    if (state.nodes.isEmpty()) {
                        state.firstIndex = start.index();
                    }
                    state.pages.add(start);
                    state.nodes.addAll(page.children());
                    state.next = page.nextCursor();
                    rebuildItems(parent);
                }, () -> {
                    if (generation == state.generation) {
                        state.loading = false;
                    }
                });
    }

    /** Prepends the page before the first loaded one. */
    private void loadPrevious(Node parent) {
        Loaded state = loaded.get(parent);
        if (state == null || state.loading || state.firstIndex == 0) {
            return;
        }
        withPageIndex(parent, state, index -> {
            LargeXmlStructure structure = host.structure();
            state.loading = true;
            int generation = state.generation;
            host.background("children", I18n.t("LargeFileView.reading-children", parent.name()),
                    (cancelled, progress) -> {
                        Cursor cursor = structure.seekPage(parent, index, state.firstIndex - 1, cancelled, progress);
                        return Map.entry(cursor, structure.children(parent, cursor.index() == 0 ? null : cursor, PAGE,
                                cancelled, progress));
                    }, found -> {
                        if (generation != state.generation) {
                            return;
                        }
                        Cursor cursor = found.getKey();
                        LargeXmlStructure.Page page = found.getValue();
                        state.loading = false;
                        state.nodes.addAll(0, page.children());
                        state.pages.addFirst(cursor);
                        state.firstIndex = cursor.index();
                        rebuildItems(parent);
                    }, () -> {
                        if (generation == state.generation) {
                            state.loading = false;
                        }
                    });
        });
    }

    /** Replaces the loaded children with the page at {@code cursor}; then runs {@code done}. */
    private void loadPageAt(Node parent, Cursor cursor, Runnable done) {
        Loaded state = state(parent);
        LargeXmlStructure structure = host.structure();
        if (structure == null) {
            return;
        }
        state.loading = true;
        int generation = ++state.generation;
        host.background("children", I18n.t("LargeFileView.reading-children", parent.name()),
                (cancelled, progress) -> structure.children(parent, cursor, PAGE, cancelled, progress), page -> {
                    if (generation != state.generation) {
                        return; // a later jump wins
                    }
                    state.loading = false;
                    state.nodes.clear();
                    state.pages.clear();
                    state.nodes.addAll(page.children());
                    state.pages.add(cursor == null ? new Cursor(parent.start(), Map.of()) : cursor);
                    state.firstIndex = cursor == null ? 0 : cursor.index();
                    state.next = page.nextCursor();
                    rebuildItems(parent);
                    done.run();
                }, () -> {
                    if (generation == state.generation) {
                        state.loading = false;
                    }
                });
    }

    /** Runs {@code then} with the page index of {@code parent} (counted once in the background). */
    private void withPageIndex(Node parent, Loaded state, Consumer<LargeXmlStructure.PageIndex> then) {
        takeKnownPageIndex(parent, state);
        if (state.pageIndex != null) {
            then.accept(state.pageIndex);
            return;
        }
        LargeXmlStructure structure = host.structure();
        host.background("count_children", I18n.t("LargeFileView.counting-children", parent.name()),
                (cancelled, progress) -> structure.pageIndex(parent, PAGE, cancelled, progress), index -> {
                    state.pageIndex = index;
                    if (parent == recordsParent) {
                        fillRecords(parent);
                    }
                    then.accept(index);
                });
    }

    /** Shows the loaded run of {@code parent}'s children in its tree item and, if shown, the table. */
    private void rebuildItems(Node parent) {
        Loaded state = loaded.get(parent);
        TreeItem<Object> parentItem = items.get(parent);
        if (parentItem != null) {
            java.util.Set<Node> kept = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
            kept.addAll(state.nodes);
            for (TreeItem<Object> child : parentItem.getChildren()) {
                if (child.getValue() instanceof Node node && !kept.contains(node)) {
                    forget(node);
                }
            }
            List<TreeItem<Object>> children = new ArrayList<>(state.nodes.size() + 2);
            if (state.firstIndex > 0) {
                children.add(new TreeItem<>(new Previous(parent)));
            }
            for (Node child : state.nodes) {
                TreeItem<Object> existing = items.get(child);
                children.add(existing != null ? existing : treeItem(child));
            }
            if (state.next != null) {
                children.add(new TreeItem<>(new More(parent)));
            }
            parentItem.getChildren().setAll(children);
        }
        if (parent == recordsParent) {
            fillRecords(parent);
        }
    }

    /** Drops what was loaded below a node that leaves the tree. */
    private void forget(Node node) {
        items.remove(node);
        Loaded state = loaded.remove(node);
        if (state != null) {
            state.nodes.forEach(this::forget);
        }
    }

    // ---- records ------------------------------------------------------------------------------

    private void showRecords(Node parent) {
        if (filterState != null && filterState.parent != parent) {
            dropFilter();
        }
        recordsParent = parent;
        childField.setDisable(!parent.hasChildren());
        exportButton.setDisable(!parent.hasChildren());
        if (!parent.hasChildren()) {
            records.getItems().clear();
            records.getColumns().clear();
            recordsLabel.setText(I18n.t("LargeFileView.has-no-child-elements", parent.xpath()));
            loadMoreButton.setDisable(true);
            return;
        }
        if (loaded.containsKey(parent)) {
            fillRecords(parent);
        } else {
            loadNext(parent);
        }
    }

    @FXML
    public void onLoadMore() {
        if (recordsParent != null) {
            loadNext(recordsParent);
        }
    }

    /** The table: one row per child, a column per field (attributes and leaf texts) of the loaded children. */
    private void fillRecords(Node parent) {
        Loaded state = loaded.get(parent);
        if (state == null || filterState != null && filterState.parent == parent) {
            return;
        }
        takeKnownPageIndex(parent, state);
        LinkedHashSet<String> keys = new LinkedHashSet<>();
        boolean anyText = false;
        for (Node child : state.nodes) {
            if (keys.size() < 40) {
                keys.addAll(child.fields().keySet());
            }
            anyText |= !child.text().isEmpty();
        }
        records.getColumns().clear();
        records.getColumns().add(column("#", 70, n -> String.format(Locale.ROOT, "%,d", n.index() + 1)));
        records.getColumns().add(column(I18n.t("LargeFileView.column-element"), 120, Node::name));
        for (String key : keys) {
            records.getColumns().add(column(key, 120, n -> n.fields().getOrDefault(key, "")));
        }
        if (anyText) {
            records.getColumns().add(column(I18n.t("LargeFileView.column-text"), 160, Node::text));
        }
        recordKeys = List.copyOf(keys);
        if (filterBar != null) {
            filterBar.setFields(recordKeys);
        }
        records.getItems().setAll(state.nodes);
        String range = state.nodes.isEmpty() ? "0" : String.format(Locale.ROOT, "%,d–%,d", state.firstIndex + 1,
                state.firstIndex + state.nodes.size());
        String total = state.pageIndex != null ? I18n.t("LargeFileView.of-total", String.format(Locale.ROOT, "%,d",
                state.pageIndex.total())) : state.next != null ? I18n.t("LargeFileView.more-available") : "";
        recordsLabel.setText(I18n.t("LargeFileView.children-range", parent.xpath(), range, total));
        loadMoreButton.setDisable(state.next == null);
    }

    private static TableColumn<Node, String> column(String title, double width, java.util.function.Function<Node, String> value) {
        TableColumn<Node, String> column = new TableColumn<>(title);
        column.setPrefWidth(width);
        column.setCellValueFactory(c -> new ReadOnlyStringWrapper(value.apply(c.getValue())));
        return column;
    }

    // ---- navigation ---------------------------------------------------------------------------

    /** Focuses the path field (Ctrl+L). */
    void focusPath() {
        pathField.requestFocus();
        pathField.selectAll();
    }

    @FXML
    public void onGoToPath() {
        LargeXmlStructure structure = host.structure();
        String path = pathField.getText();
        if (structure == null || path == null || path.isBlank()) {
            return;
        }
        host.background("go_to_xpath", I18n.t("LargeFileView.finding", path.strip()),
                (cancelled, progress) -> structure.resolve(path, PAGE, cancelled, progress), steps -> {
                    host.beforeJump();
                    reveal(steps, null);
                });
    }

    @FXML
    public void onGoToChild() {
        Node parent = recordsParent;
        Loaded state = parent == null ? null : loaded.get(parent);
        if (state == null) {
            return;
        }
        long number;
        try {
            number = Long.parseLong(childField.getText().strip().replace(",", "").replace(".", ""));
        } catch (NumberFormatException e) {
            host.status(I18n.t("LargeFileView.enter-a-child-number"));
            return;
        }
        long index = number - 1;
        Runnable select = () -> {
            host.beforeJump();
            selectChild(parent, index);
        };
        if (state.covers(index)) {
            select.run();
            return;
        }
        withPageIndex(parent, state, pages -> {
            Cursor cursor = pages.pageOf(index);
            if (cursor == null) {
                host.status(I18n.t("LargeFileView.child-number-out-of-range", parent.xpath(),
                        String.format(Locale.ROOT, "%,d", pages.total())));
                return;
            }
            if (pages.exact()) {
                loadPageAt(parent, cursor.index() == 0 ? null : cursor, select);
                return;
            }
            LargeXmlStructure structure = host.structure();
            host.background("children", I18n.t("LargeFileView.reading-children", parent.name()),
                    (cancelled, progress) -> structure.seekPage(parent, pages, index, cancelled, progress),
                    exact -> loadPageAt(parent, exact == null || exact.index() == 0 ? null : exact, select));
        });
    }

    private void selectChild(Node parent, long index) {
        Loaded state = loaded.get(parent);
        Node child = state == null ? null : state.at(index);
        if (child == null) {
            return;
        }
        records.getSelectionModel().clearSelection();
        records.getSelectionModel().select(child);
        records.scrollTo(Math.max(0, records.getSelectionModel().getSelectedIndex() - 3));
        records.requestFocus();
    }

    /** Shows the element that contains the byte {@code offset} (Text tab → Show in Structure). */
    void revealOffset(long offset) {
        LargeXmlStructure structure = host.structure();
        if (structure == null) {
            return;
        }
        host.background("locate", I18n.t("LargeFileView.finding-the-element"),
                (cancelled, progress) -> structure.pathAt(offset, PAGE, cancelled, progress), steps -> {
                    if (steps.isEmpty()) {
                        host.status(I18n.t("LargeFileView.outside-the-root"));
                    } else {
                        reveal(steps, null);
                    }
                });
    }

    /**
     * Expands the tree along the steps (loading the page that lists each one) and selects the last.
     *
     * @param done receives the last node (may be {@code null})
     */
    void reveal(List<Step> steps, Consumer<Node> done) {
        ensureRoot(() -> {
            TreeItem<Object> root = tree.getRoot();
            if (root == null || !(root.getValue() instanceof Node rootNode) || steps.isEmpty()
                    || !rootNode.name().equals(steps.getFirst().name())) {
                return;
            }
            Deque<Step> rest = new ArrayDeque<>(steps.subList(1, steps.size()));
            revealNext(rootNode, rest, done);
        });
    }

    private void revealNext(Node current, Deque<Step> rest, Consumer<Node> done) {
        TreeItem<Object> item = items.get(current);
        if (rest.isEmpty() || item == null) {
            if (item != null) {
                expandParents(item);
                tree.getSelectionModel().select(item);
                int row = tree.getRow(item);
                tree.scrollTo(Math.max(0, row - 3));
            }
            if (done != null) {
                done.accept(current);
            }
            return;
        }
        Step step = rest.poll();
        Loaded state = loaded.get(current);
        Runnable next = () -> {
            Loaded now = loaded.get(current);
            Node child = now == null ? null : now.at(step.index());
            if (child == null) {
                host.status(I18n.t("LargeFileView.cannot-show", current.xpath() + "/" + step.name() + "[" + step.position() + "]"));
                return;
            }
            item.setExpanded(true);
            revealNext(child, rest, done);
        };
        if (state != null && state.covers(step.index())) {
            next.run();
        } else {
            Cursor page = step.page() != null && step.page().index() > 0 ? step.page() : null;
            loadPageAt(current, page, next);
        }
    }

    private static void expandParents(TreeItem<Object> item) {
        for (TreeItem<Object> parent = item.getParent(); parent != null; parent = parent.getParent()) {
            parent.setExpanded(true);
        }
    }

    // ---- menus and actions --------------------------------------------------------------------

    /** @return the element the user is on: the selected record of the selected element, else the tree's selection */
    Node currentNode() {
        Node inTree = selectedTreeNode();
        Node record = records.getSelectionModel().getSelectedItem();
        return record != null && (inTree == null || inTree.equals(recordsParent)) ? record : inTree;
    }

    private Node selectedTreeNode() {
        var item = tree.getSelectionModel().getSelectedItem();
        return item != null && item.getValue() instanceof Node node ? node : null;
    }

    private ContextMenu nodeMenu(Supplier<Node> target, boolean inTree) {
        MenuItem show = menuItem(I18n.t("LargeFileView.show-in-text"), "bi-text-left", () -> host.showInText(target.get()));
        MenuItem graphic = menuItem(I18n.t("LargeFileView.show-in-graphic"), "bi-grid-3x3",
                () -> {
                    if (inTree) {
                        showNodeInGraphic(target.get());
                    } else {
                        showRecordInGraphic(target.get());
                    }
                });
        MenuItem open = menuItem(I18n.t("LargeFileView.open-as-new-document"), "bi-box-arrow-up-right",
                () -> extract(target.get()));
        MenuItem copy = menuItem(I18n.t("LargeFileView.copy-xpath"), "bi-clipboard", () -> {
            Node node = target.get();
            if (node != null) {
                ClipboardContent content = new ClipboardContent();
                content.putString(node.xpath());
                Clipboard.getSystemClipboard().setContent(content);
            }
        });
        MenuItem find = menuItem(I18n.t("LargeFileView.find-in-element"), "bi-search", () -> {
            Node node = target.get();
            if (node != null) {
                host.findIn(node);
            }
        });
        ContextMenu menu = new ContextMenu(show, graphic, open, copy, find);
        menu.setOnShowing(e -> {
            boolean none = target.get() == null;
            find.setDisable(none);
            show.setDisable(none);
            graphic.setDisable(none);
            open.setDisable(none);
            copy.setDisable(none);
        });
        return menu;
    }

    private static MenuItem menuItem(String text, String icon, Runnable action) {
        MenuItem item = new MenuItem(text, new IconifyIcon(icon));
        item.setOnAction(e -> action.run());
        return item;
    }

    @FXML
    public void onShowInGraphic() {
        Node row = records.getSelectionModel().getSelectedItem();
        if (row != null && records.isFocused()) {
            showRecordInGraphic(row);
        } else if (selectedTreeNode() != null) {
            showNodeInGraphic(selectedTreeNode());
        } else if (row != null) {
            showRecordInGraphic(row);
        }
    }

    /** The current selection as a window, for the Graphic tab when it is opened without one. */
    LargeFileView.WindowSpec selectionSpec() {
        Node node = selectedTreeNode();
        return node == null ? null : specFor(node);
    }

    /** A tree node: the element itself when it fits, else a page of its children. */
    void showNodeInGraphic(Node node) {
        LargeFileView.WindowSpec spec = node == null ? null : specFor(node);
        if (spec != null) {
            host.showInGraphic(spec);
        }
    }

    private LargeFileView.WindowSpec specFor(Node node) {
        TreeItem<Object> item = items.get(node);
        boolean fits = node.end() - node.start() <= LargeXmlWindow.MAX_WINDOW_BYTES;
        Node parent = item != null && item.getParent() != null && item.getParent().getValue() instanceof Node p ? p : null;
        if (fits && parent == null) {
            return new LargeFileView.WindowSpec(null, List.of(), node, null, 1);
        }
        if (fits) {
            Loaded state = loaded.get(parent);
            Cursor cursor = state != null && state.covers(node.index()) ? state.cursorOf(node.index()) : null;
            if (cursor != null) {
                return new LargeFileView.WindowSpec(parent, ancestorsOf(parent), parent, cursor, 1);
            }
        }
        if (!node.hasChildren()) {
            return null;
        }
        Loaded state = loaded.get(node);
        Cursor start = state != null && !state.pages.isEmpty() && state.firstIndex > 0 ? state.pages.getFirst() : null;
        return new LargeFileView.WindowSpec(node, ancestorsOf(node), node, start, PAGE);
    }

    /** A records row: a page of the shown element's children starting at that row. */
    void showRecordInGraphic(Node row) {
        Node parent = recordsParent;
        FilterState filtered = filterState;
        if (row != null && parent != null && filtered != null && filtered.parent == parent) {
            Cursor cursor = filtered.cursors.get(row);
            if (cursor != null) {
                host.showInGraphic(new LargeFileView.WindowSpec(parent, ancestorsOf(parent), parent,
                        cursor.index() == 0 ? null : cursor, PAGE));
            }
            return;
        }
        Loaded state = parent == null ? null : loaded.get(parent);
        if (row == null || state == null || !state.covers(row.index())) {
            return;
        }
        Cursor cursor = row.index() == 0 ? null : state.cursorOf(row.index());
        host.showInGraphic(new LargeFileView.WindowSpec(parent, ancestorsOf(parent), parent, cursor, PAGE));
    }

    /** @return the elements from the root down to the parent of {@code node} */
    List<Node> ancestorsOf(Node node) {
        List<Node> ancestors = new ArrayList<>();
        TreeItem<Object> item = items.get(node);
        for (TreeItem<Object> parent = item == null ? null : item.getParent(); parent != null; parent = parent.getParent()) {
            if (parent.getValue() instanceof Node n) {
                ancestors.addFirst(n);
            }
        }
        return ancestors;
    }

    /** Opens the element as a new, unsaved document (up to 50 MB). */
    void extract(Node node) {
        LargeXmlStructure structure = host.structure();
        if (node == null || structure == null) {
            return;
        }
        host.background("extract", I18n.t("LargeFileView.reading", node.name()),
                (cancelled, progress) -> structure.text(node, LargeFileView.MAX_EXTRACT_BYTES),
                text -> host.openDocument(node.name() + "-" + node.position() + ".xml", text));
    }

    @FXML
    public void onExportCsv() {
        export(LargeRecordExport.Format.CSV);
    }

    @FXML
    public void onExportExcel() {
        export(LargeRecordExport.Format.XLSX);
    }

    private void export(LargeRecordExport.Format format) {
        export(format, null);
    }

    private void export(LargeRecordExport.Format format, java.util.function.Predicate<Node> filter) {
        Node parent = recordsParent;
        LargeXmlStructure structure = host.structure();
        if (parent == null || structure == null || !parent.hasChildren()) {
            return;
        }
        File target;
        if (exportTarget != null) {
            target = exportTarget.apply(format);
        } else {
            FileChooser chooser = new FileChooser();
            chooser.setTitle(I18n.t("LargeFileView.export-records"));
            String extension = format == LargeRecordExport.Format.CSV ? "csv" : "xlsx";
            chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter(
                    format == LargeRecordExport.Format.CSV ? "CSV" : "Excel", "*." + extension));
            chooser.setInitialFileName(parent.name() + (filter == null ? "" : "-matches") + "." + extension);
            target = org.fxt.freexmltoolkit.util.FileChooserHelper.showSaveDialog(chooser, host.window());
        }
        if (target == null) {
            return;
        }
        host.background("export", I18n.t("LargeFileView.exporting", parent.xpath()),
                (cancelled, progress) -> LargeRecordExport.export(structure, parent, format, target.toPath(), filter,
                        cancelled, progress),
                result -> {
                    host.status(I18n.t("LargeFileView.exported", String.format(Locale.ROOT, "%,d", result.rows()),
                            target.getName()));
                    ExportResult.saved(host.window(), I18n.t("LargeFileView.export-what", parent.name()), target);
                });
    }

    // ---- filter -------------------------------------------------------------------------------

    @FXML
    public void onToggleFilter() {
        if (filterToggle.isSelected()) {
            if (filterBar == null) {
                filterBar = new LargeRecordFilterBar(new LargeRecordFilterBar.Actions() {
                    @Override
                    public void apply() {
                        applyFilter();
                    }

                    @Override
                    public void clear() {
                        clearFilter();
                    }

                    @Override
                    public void exportMatches(LargeRecordExport.Format format) {
                        FilterState filtered = filterState;
                        if (filtered != null && !filtered.running) {
                            export(format, filtered.predicate);
                        }
                    }

                    @Override
                    public void extractMatches() {
                        extractFilterMatches();
                    }
                });
                filterBar.setFields(recordKeys);
            }
            filterHost.getChildren().setAll(filterBar);
        } else {
            filterHost.getChildren().clear();
            clearFilter();
        }
    }

    /** Runs the bar's filter over all children of the selected element; matches fill the table as found. */
    void applyFilter() {
        Node parent = recordsParent;
        LargeXmlStructure structure = host.structure();
        if (parent == null || structure == null || filterBar == null || !parent.hasChildren()) {
            return;
        }
        java.util.function.Predicate<Node> predicate;
        try {
            predicate = filterBar.build(structure, parent, ancestorsOf(parent));
        } catch (IllegalArgumentException e) {
            host.status(I18n.t("LargeRecordFilterBar.invalid", e.getMessage()));
            return;
        } catch (java.io.IOException e) {
            host.status(I18n.t("LargeFileView.cannot-read-the-file", ErrorExplanations.explain(e).what()));
            return;
        }
        int generation = ++filterGeneration;
        FilterState state = new FilterState(parent, predicate);
        filterState = state;
        records.getItems().clear();
        loadMoreButton.setDisable(true);
        childField.setDisable(true);
        filterBar.setState(true, false);
        recordsLabel.setText(I18n.t("LargeRecordFilterBar.filtering", parent.xpath()));
        host.background("filter", I18n.t("LargeRecordFilterBar.filtering", parent.xpath()),
                (cancelled, progress) -> LargeRecordFilter.run(structure, parent, predicate, maxListedMatches,
                        batch -> javafx.application.Platform.runLater(() -> {
                            if (generation == filterGeneration) {
                                records.getItems().addAll(batch);
                                recordsLabel.setText(I18n.t("LargeRecordFilterBar.matches-so-far",
                                        String.format(Locale.ROOT, "%,d", records.getItems().size()), parent.xpath()));
                            }
                        }), cancelled, progress, LargeFileView.searchThreads()),
                result -> {
                    if (generation != filterGeneration) {
                        return;
                    }
                    state.running = false;
                    for (int i = 0; i < result.listed().size(); i++) {
                        state.cursors.put(result.listed().get(i), result.cursors().get(i));
                    }
                    if (records.getItems().size() != result.listed().size()) {
                        records.getItems().setAll(result.listed());
                    }
                    String text = I18n.t("LargeRecordFilterBar.result", String.format(Locale.ROOT, "%,d", result.matched()),
                            String.format(Locale.ROOT, "%,d", result.scanned()), parent.xpath());
                    if (result.matched() > result.listed().size()) {
                        text += " " + I18n.t("LargeRecordFilterBar.first-listed",
                                String.format(Locale.ROOT, "%,d", result.listed().size()));
                    }
                    if (result.skipped() > 0) {
                        text += " " + I18n.t("LargeRecordFilterBar.skipped", String.format(Locale.ROOT, "%,d", result.skipped()));
                    }
                    recordsLabel.setText(text);
                    host.status(text);
                    filterBar.setState(false, true);
                },
                () -> {
                    if (generation == filterGeneration) {
                        dropFilter();
                        fillRecords(parent);
                    }
                });
    }

    /** Back to the plain listing of the children. */
    void clearFilter() {
        Node parent = filterState == null ? null : filterState.parent;
        dropFilter();
        if (parent != null && parent == recordsParent) {
            childField.setDisable(false);
            fillRecords(parent);
        }
    }

    private void dropFilter() {
        filterGeneration++;
        filterState = null;
        if (filterBar != null) {
            filterBar.setState(false, false);
        }
    }

    private void extractFilterMatches() {
        FilterState filtered = filterState;
        LargeXmlStructure structure = host.structure();
        if (filtered == null || filtered.running || structure == null) {
            return;
        }
        Node parent = filtered.parent;
        File target;
        if (extractTarget != null) {
            target = extractTarget.get();
        } else {
            FileChooser chooser = new FileChooser();
            chooser.setTitle(I18n.t("LargeRecordFilterBar.extract-title"));
            chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("XML", "*.xml"));
            chooser.setInitialFileName(parent.name() + "-matches.xml");
            target = org.fxt.freexmltoolkit.util.FileChooserHelper.showSaveDialog(chooser, host.window());
        }
        if (target == null) {
            return;
        }
        List<Node> ancestors = ancestorsOf(parent);
        host.background("extract_matches", I18n.t("LargeRecordFilterBar.extracting", parent.xpath()),
                (cancelled, progress) -> LargeRecordFilter.extract(structure, parent, ancestors, filtered.predicate,
                        target.toPath(), cancelled, progress),
                written -> {
                    host.status(I18n.t("LargeFileView.exported", String.format(Locale.ROOT, "%,d", written),
                            target.getName()));
                    ExportResult.saved(host.window(), I18n.t("LargeRecordFilterBar.extract-what", parent.name()), target);
                });
    }

    /**
     * Shows the element containing {@code offset} and filters its children: those whose {@code field} equals
     * {@code value} (Statistics → Filter Records by This Value).
     */
    void filterChildrenAt(long offset, String field, String value) {
        LargeXmlStructure structure = host.structure();
        if (structure == null) {
            return;
        }
        host.background("locate", I18n.t("LargeFileView.finding-the-element"),
                (cancelled, progress) -> structure.pathAt(offset, PAGE, cancelled, progress), steps -> {
                    if (steps.isEmpty()) {
                        host.status(I18n.t("LargeFileView.outside-the-root"));
                        return;
                    }
                    reveal(steps, node -> {
                        if (recordsParent != node) {
                            showRecords(node);
                        }
                        if (!filterToggle.isSelected()) {
                            filterToggle.setSelected(true);
                            onToggleFilter();
                        }
                        filterBar.setSingleCondition(field, LargeRecordFilter.Op.EQUALS, value);
                        applyFilter();
                    });
                });
    }

    LargeRecordFilterBar filterBarForTesting() {
        if (!filterToggle.isSelected()) {
            filterToggle.setSelected(true);
            onToggleFilter();
        }
        return filterBar;
    }

    static String label(Node node) {
        StringBuilder label = new StringBuilder(node.name());
        String id = node.fields().entrySet().stream().filter(e -> e.getKey().startsWith("@")).findFirst()
                .map(e -> " " + e.getKey().substring(1) + "=\"" + e.getValue() + "\"").orElse("");
        label.append(id);
        if (!node.hasChildren() && !node.text().isEmpty()) {
            label.append(" = ").append(node.text().length() > 60 ? node.text().substring(0, 60) + "…" : node.text());
        }
        return label.toString();
    }

    // ---- test access --------------------------------------------------------------------------

    TreeView<Object> treeForTesting() {
        return tree;
    }

    TableView<Node> recordsTable() {
        return records;
    }

    String recordsLabelText() {
        return recordsLabel.getText();
    }

    void setPathForTesting(String path) {
        pathField.setText(path);
    }

    void setChildForTesting(String number) {
        childField.setText(number);
    }

    Node recordsParent() {
        return recordsParent;
    }

    /** @return the cursor/state for a node (tests) */
    Loaded loadedFor(Node node) {
        return loaded.get(node);
    }

}
