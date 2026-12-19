package org.fxt.freexmltoolkit.controls.shell.editor;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.collections.FXCollections;
import javafx.collections.ListChangeListener;
import javafx.collections.ObservableList;
import javafx.geometry.Orientation;
import javafx.geometry.Point2D;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.Label;
import javafx.scene.control.SplitPane;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;

import org.fxt.freexmltoolkit.di.ServiceRegistry;
import org.fxt.freexmltoolkit.i18n.I18n;
import org.fxt.freexmltoolkit.service.PropertiesService;

/**
 * The editor area split into up to three editor groups (each its own {@link TabPane}) plus panel
 * zones ({@link EditorPanelZone}) after them, all in one {@link SplitPane}. A tab lives in exactly
 * one group. The rest of the application sees one flat tab list ({@link #allTabs()}, groups in
 * order) and one active tab ({@link #activeTabProperty()}): the selected tab of the group that
 * last had the focus. Moving a tab between groups shows up in {@link #allTabs()} as a permutation
 * only, so listeners do not take it for a close.
 * <p>
 * Never change a group's {@code TabPane} directly — go through {@link #add}, {@link #remove},
 * {@link #select} and {@link #moveTab}.
 */
final class EditorGroups {

    /** Properties key prefix of the divider positions, per orientation and zone count. */
    static final String DIVIDERS_KEY = "editor.split.dividers.";
    static final int MAX_GROUPS = 3;

    /** One editor group: a tab pane with a hint shown while it is empty. */
    static final class Group {
        final TabPane tabPane = new TabPane();
        final StackPane root = new StackPane();
        final Label placeholder = new Label(I18n.t("EditorGroups.empty"));

        Group() {
            placeholder.getStyleClass().addAll("fxt-editor-group-empty", "fxt-text-sm");
            placeholder.setMouseTransparent(true);
            root.getStyleClass().add("fxt-editor-group");
            root.getChildren().setAll(tabPane, placeholder);
            placeholder.visibleProperty().bind(javafx.beans.binding.Bindings.isEmpty(tabPane.getTabs()));
        }
    }

    private final SplitPane split = new SplitPane();
    /** Holds the only group directly, or the split once there are several zones. */
    private final StackPane container = new StackPane();
    private final List<Group> groups = new ArrayList<>();
    private final Map<String, EditorPanelZone> zones = new LinkedHashMap<>();
    private final ObservableList<Tab> all = FXCollections.observableArrayList();
    private final ObservableList<Tab> allView = FXCollections.unmodifiableObservableList(all);
    private final ReadOnlyObjectWrapper<Tab> activeTab = new ReadOnlyObjectWrapper<>(this, "activeTab");
    private final ReadOnlyObjectWrapper<EditorLayout> layout =
            new ReadOnlyObjectWrapper<>(this, "layout", EditorLayout.SINGLE);
    private final Consumer<TabPane> tabPaneSetup;
    private Group active;
    /** While > 0, group changes are not passed on (a move is half done). */
    private int updating;
    /** Keeps empty groups instead of closing them (the XSLT Workbench holds its zones). */
    private boolean keepEmptyGroups;
    private Orientation orientation = Orientation.HORIZONTAL;
    /** Drag of a tab header towards another group. */
    private Tab draggedTab;
    private Group dropTarget;

    /**
     * @param tabPaneSetup styles and configures every new group's tab pane (the host's look,
     *                     tab width, drag policy)
     */
    EditorGroups(Consumer<TabPane> tabPaneSetup) {
        this.tabPaneSetup = tabPaneSetup;
        split.getStyleClass().add("fxt-editor-groups");
        split.setOrientation(orientation);
        active = newGroup();
        rebuildSplit();
    }

    // ----- queries -----------------------------------------------------------

    /** @return the editor area: the only group, or the split holding every group and panel zone */
    Node node() {
        return container;
    }

    /** @return every open tab, groups in order (read-only, live) */
    ObservableList<Tab> allTabs() {
        return allView;
    }

    ReadOnlyObjectProperty<Tab> activeTabProperty() {
        return activeTab.getReadOnlyProperty();
    }

    /** @return the selected tab of the active group, or {@code null} */
    Tab selectedTab() {
        return activeTab.get();
    }

    ReadOnlyObjectProperty<EditorLayout> layoutProperty() {
        return layout.getReadOnlyProperty();
    }

    EditorLayout getLayout() {
        return layout.get();
    }

    /** @return the number of editor groups (panel zones not counted) */
    int groupCount() {
        return groups.size();
    }

    /** @return the index of the active group */
    int activeGroupIndex() {
        return groups.indexOf(active);
    }

    /** @return the index of the group holding {@code tab}, or -1 */
    int groupIndexOf(Tab tab) {
        for (int i = 0; i < groups.size(); i++) {
            if (groups.get(i).tabPane.getTabs().contains(tab)) {
                return i;
            }
        }
        return -1;
    }

    /** @return the tabs of group {@code index} (read-only) */
    List<Tab> tabsOf(int index) {
        return index >= 0 && index < groups.size()
                ? java.util.Collections.unmodifiableList(groups.get(index).tabPane.getTabs()) : List.of();
    }

    /** @return the tab pane of group {@code index} (tests, lookups) */
    TabPane tabPaneOf(int index) {
        return groups.get(index).tabPane;
    }

    /** @return the tabs of the active group (read-only), for Ctrl+Tab cycling */
    List<Tab> activeGroupTabs() {
        return java.util.Collections.unmodifiableList(active.tabPane.getTabs());
    }

    boolean contains(Tab tab) {
        return groupIndexOf(tab) >= 0;
    }

    // ----- tabs --------------------------------------------------------------

    /** Opens {@code tab} in the active group. */
    void add(Tab tab, boolean select) {
        add(tab, groups.indexOf(active), select);
    }

    /** Opens {@code tab} in group {@code index}. */
    void add(Tab tab, int index, boolean select) {
        Group group = groups.get(Math.max(0, Math.min(index, groups.size() - 1)));
        group.tabPane.getTabs().add(tab);
        if (select) {
            group.tabPane.getSelectionModel().select(tab);
            activate(group);
        }
    }

    /** Removes {@code tab} from its group; an emptied group closes (unless groups are kept). */
    boolean remove(Tab tab) {
        int index = groupIndexOf(tab);
        if (index < 0) {
            return false;
        }
        groups.get(index).tabPane.getTabs().remove(tab);
        collapseIfEmpty(groups.get(index));
        return true;
    }

    /** Selects {@code tab} in its group and makes that group the active one. */
    void select(Tab tab) {
        int index = groupIndexOf(tab);
        if (index < 0) {
            return;
        }
        Group group = groups.get(index);
        group.tabPane.getSelectionModel().select(tab);
        activate(group);
    }

    /** Makes group {@code index} the active one and focuses its selected tab's content. */
    void focusGroup(int index) {
        if (index >= 0 && index < groups.size()) {
            Group group = groups.get(index);
            activate(group);
            focusContent(group);
            focusActiveLater();
        }
    }

    /** Sets how a tab gets the keyboard focus (the host focuses the text editor of a document). */
    void setFocuser(Consumer<Tab> focuser) {
        this.focuser = focuser;
    }

    private Consumer<Tab> focuser = tab -> {
        if (tab.getContent() != null) {
            tab.getContent().requestFocus();
        }
    };
    /** A deferred focus into the active group is queued; focus changes until then do not switch groups. */
    private boolean focusPending;

    private void focusContent(Group group) {
        Tab tab = group.tabPane.getSelectionModel().getSelectedItem();
        if (tab != null) {
            focuser.accept(tab);
        } else {
            // an empty group: the focus must leave the other group, or it takes the lead back
            group.tabPane.requestFocus();
        }
    }

    /**
     * Puts the focus into the active group once the area is laid out again (a new or re-parented
     * group has no skin content before that).
     */
    private void focusActiveLater() {
        if (focusPending || split.getScene() == null && container.getScene() == null) {
            return;
        }
        focusPending = true;
        javafx.application.Platform.runLater(() -> {
            try {
                container.applyCss();
                container.layout();
                if (groups.contains(active)) {
                    focusContent(active);
                }
            } finally {
                focusPending = false;
            }
        });
    }

    /**
     * Moves {@code tab} into group {@code target}; {@code target == groupCount()} opens a new group
     * (up to {@value #MAX_GROUPS}). The tab is selected there and its group becomes active.
     *
     * @return {@code true} if the tab moved
     */
    boolean moveTab(Tab tab, int target) {
        int from = groupIndexOf(tab);
        if (from < 0 || target < 0 || target == from || target > groups.size()
                || (target == groups.size() && groups.size() >= MAX_GROUPS)) {
            return false;
        }
        updating++;
        try {
            Group source = groups.get(from);
            Group destination = target == groups.size() ? addGroup() : groups.get(target);
            source.tabPane.getTabs().remove(tab);
            destination.tabPane.getTabs().add(tab);
            destination.tabPane.getSelectionModel().select(tab);
            active = destination;
            collapseIfEmpty(source);
        } finally {
            updating--;
        }
        syncAll();
        syncActive();
        focusActiveLater();
        return true;
    }

    /**
     * Opens a new group in {@code orientation} (the whole area turns that way) and moves
     * {@code tab} into it; with the maximum of groups the tab moves to the last group.
     */
    boolean split(Tab tab, Orientation orientation) {
        if (!contains(tab)) {
            return false;
        }
        boolean turned = this.orientation != orientation;
        if (turned) {
            this.orientation = orientation;
            split.setOrientation(orientation);
        }
        int from = groupIndexOf(tab);
        // Splitting with a group's only tab leaves that group open (empty), as asked for
        boolean keep = keepEmptyGroups;
        keepEmptyGroups = true;
        boolean moved;
        try {
            moved = groups.size() < MAX_GROUPS
                    ? moveTab(tab, groups.size())
                    : moveTab(tab, from == groups.size() - 1 ? from - 1 : groups.size() - 1);
        } finally {
            keepEmptyGroups = keep;
        }
        updateLayout();
        if (turned) {
            saveOrLoadDividers();
        }
        return moved;
    }

    /**
     * Switches to {@code target}: groups are added (empty) or merged — the tabs of a removed group
     * go to the last remaining one.
     */
    void setLayout(EditorLayout target) {
        updating++;
        try {
            orientation = target.orientation();
            split.setOrientation(orientation);
            while (groups.size() < target.groups()) {
                addGroup();
            }
            while (groups.size() > target.groups()) {
                Group last = groups.removeLast();
                Group keep = groups.getLast();
                List<Tab> tabs = new ArrayList<>(last.tabPane.getTabs());
                Tab selected = last.tabPane.getSelectionModel().getSelectedItem();
                last.tabPane.getTabs().clear();
                keep.tabPane.getTabs().addAll(tabs);
                if (active == last) {
                    active = keep;
                    if (selected != null) {
                        keep.tabPane.getSelectionModel().select(selected);
                    }
                }
            }
        } finally {
            updating--;
        }
        rebuildSplit();
        syncAll();
        syncActive();
        focusActiveLater();
    }

    /** Keeps empty groups open (the workbench) or closes them again when they empty. */
    void setKeepEmptyGroups(boolean keep) {
        this.keepEmptyGroups = keep;
    }

    // ----- panel zones ---------------------------------------------------------

    /**
     * Shows {@code panel} as a zone after the editor groups.
     *
     * @param onRestore run by the zone's "back" button ({@code null} hides it)
     */
    EditorPanelZone hostPanel(String key, Region panel, String title, Runnable onRestore) {
        releasePanel(key);
        EditorPanelZone zone = new EditorPanelZone(key, panel, title, onRestore);
        zones.put(key, zone);
        rebuildSplit();
        return zone;
    }

    /** Takes the zone {@code key} out of the area; the panel is detached and returned. */
    Region releasePanel(String key) {
        EditorPanelZone zone = zones.remove(key);
        if (zone == null) {
            return null;
        }
        zone.detach();
        rebuildSplit();
        return zone.panel();
    }

    boolean hasPanel(String key) {
        return zones.containsKey(key);
    }

    EditorPanelZone panelZone(String key) {
        return zones.get(key);
    }

    // ----- internals -----------------------------------------------------------

    private Group newGroup() {
        Group group = new Group();
        tabPaneSetup.accept(group.tabPane);
        group.tabPane.getTabs().addListener((ListChangeListener<Tab>) c -> {
            if (updating == 0) {
                syncAll();
            }
        });
        group.tabPane.getSelectionModel().selectedItemProperty().addListener((obs, o, n) -> {
            if (updating == 0 && group == active) {
                syncActive();
            }
        });
        // The group the user works in is the active one: focus inside it, or a click on its tabs
        group.root.focusWithinProperty().addListener((obs, was, now) -> {
            // after a structural change JavaFX hands the focus back on the next pulse: not a choice
            if (now && !focusPending) {
                activate(group);
            }
        });
        group.root.addEventFilter(MouseEvent.MOUSE_PRESSED, e -> activate(group));
        installTabDrag(group);
        groups.add(group);
        return group;
    }

    private Group addGroup() {
        Group group = newGroup();
        rebuildSplit();
        return group;
    }

    private void activate(Group group) {
        if (active != group && groups.contains(group)) {
            active = group;
            for (Group g : groups) {
                g.root.pseudoClassStateChanged(ACTIVE, g == active && groups.size() > 1);
            }
        }
        syncActive();
    }

    private static final javafx.css.PseudoClass ACTIVE = javafx.css.PseudoClass.getPseudoClass("active");

    private void collapseIfEmpty(Group group) {
        if (keepEmptyGroups || groups.size() < 2 || !group.tabPane.getTabs().isEmpty()) {
            return;
        }
        int index = groups.indexOf(group);
        groups.remove(group);
        if (active == group) {
            active = groups.get(Math.max(0, index - 1));
        }
        rebuildSplit();
        if (updating == 0) {
            syncActive();
        }
    }

    private void rebuildSplit() {
        List<Node> items = new ArrayList<>();
        for (Group g : groups) {
            items.add(g.root);
            g.root.pseudoClassStateChanged(ACTIVE, g == active && groups.size() > 1);
        }
        items.addAll(zones.values());
        updateLayout();
        if (items.size() == 1) {
            // One zone needs no split: shown directly, its content is in the scene at once
            split.getItems().clear();
            if (container.getChildren().size() != 1 || container.getChildren().getFirst() != items.getFirst()) {
                container.getChildren().setAll(items.getFirst());
            }
            return;
        }
        boolean changed = !split.getItems().equals(items);
        if (changed) {
            container.getChildren().clear();
            split.getItems().setAll(items);
        }
        if (container.getChildren().size() != 1 || container.getChildren().getFirst() != split) {
            container.getChildren().setAll(split);
        }
        if (changed) {
            saveOrLoadDividers();
        }
    }

    private void updateLayout() {
        layout.set(EditorLayout.of(groups.size(), orientation));
    }

    /** Brings {@link #all} in line with the groups: removals, additions, then the order. */
    private void syncAll() {
        List<Tab> wanted = new ArrayList<>();
        for (Group g : groups) {
            wanted.addAll(g.tabPane.getTabs());
        }
        if (wanted.equals(all)) {
            return;
        }
        List<Tab> gone = all.stream().filter(t -> !wanted.contains(t)).toList();
        if (!gone.isEmpty()) {
            all.removeAll(gone);
        }
        for (int i = 0; i < wanted.size(); i++) {
            Tab tab = wanted.get(i);
            if (!all.contains(tab)) {
                all.add(Math.min(i, all.size()), tab);
            }
        }
        if (!wanted.equals(all)) {
            FXCollections.sort(all, java.util.Comparator.comparingInt(wanted::indexOf));
        }
    }

    private void syncActive() {
        if (!groups.contains(active)) {
            active = groups.getFirst();
        }
        Tab selected = active.tabPane.getSelectionModel().getSelectedItem();
        if (activeTab.get() != selected) {
            activeTab.set(selected);
        }
    }

    // ----- divider positions -----------------------------------------------------

    private String dividerKey() {
        return DIVIDERS_KEY + (orientation == Orientation.VERTICAL ? "v" : "h") + split.getItems().size();
    }

    private boolean listeningDividers;
    private final java.util.Set<SplitPane.Divider> listenedDividers =
            java.util.Collections.newSetFromMap(new java.util.WeakHashMap<>());

    /** Restores the saved divider positions of the current arrangement (or spreads evenly). */
    private void saveOrLoadDividers() {
        int count = split.getItems().size();
        if (count < 2) {
            return;
        }
        double[] positions = new double[count - 1];
        for (int i = 0; i < positions.length; i++) {
            positions[i] = (i + 1) / (double) count;
        }
        String saved = readPreference(dividerKey());
        if (saved != null) {
            String[] parts = saved.split(",");
            if (parts.length == positions.length) {
                try {
                    for (int i = 0; i < parts.length; i++) {
                        positions[i] = Math.max(0.05, Math.min(0.95, Double.parseDouble(parts[i])));
                    }
                } catch (NumberFormatException ignored) {
                    // keep the even spread
                }
            }
        }
        listeningDividers = false;
        split.setDividerPositions(positions);
        for (SplitPane.Divider divider : split.getDividers()) {
            if (!listenedDividers.add(divider)) {
                continue;
            }
            divider.positionProperty().addListener((obs, o, n) -> {
                if (listeningDividers) {
                    saveDebounce.playFromStart();
                }
            });
        }
        listeningDividers = true;
    }

    private final javafx.animation.PauseTransition saveDebounce = createSaveDebounce();

    private javafx.animation.PauseTransition createSaveDebounce() {
        javafx.animation.PauseTransition pause = new javafx.animation.PauseTransition(javafx.util.Duration.millis(400));
        pause.setOnFinished(e -> {
            StringBuilder value = new StringBuilder();
            for (double p : split.getDividerPositions()) {
                if (!value.isEmpty()) {
                    value.append(',');
                }
                value.append(String.format(java.util.Locale.ROOT, "%.3f", p));
            }
            writePreference(dividerKey(), value.toString());
        });
        return pause;
    }

    private static String readPreference(String key) {
        try {
            return ServiceRegistry.get(PropertiesService.class).get(key);
        } catch (Throwable e) {
            return null; // no properties service (tests of the host alone)
        }
    }

    private static void writePreference(String key, String value) {
        try {
            ServiceRegistry.get(PropertiesService.class).set(key, value);
        } catch (Throwable e) {
            // no properties service (tests of the host alone)
        }
    }

    // ----- dragging a tab into another group ---------------------------------------

    /**
     * A tab header dragged out of its group and released over another group moves there. Within
     * the group the tab pane's own reordering stays in charge.
     */
    private void installTabDrag(Group group) {
        group.tabPane.addEventFilter(MouseEvent.MOUSE_PRESSED, e -> {
            draggedTab = e.isPrimaryButtonDown() ? tabAt(e.getPickResult().getIntersectedNode()) : null;
        });
        group.tabPane.addEventFilter(MouseEvent.MOUSE_DRAGGED, e -> {
            if (draggedTab != null) {
                markDropTarget(groupAt(e.getScreenX(), e.getScreenY(), group));
            }
        });
        group.tabPane.addEventFilter(MouseEvent.MOUSE_RELEASED, e -> {
            Tab tab = draggedTab;
            Group target = groupAt(e.getScreenX(), e.getScreenY(), group);
            draggedTab = null;
            markDropTarget(null);
            if (tab != null && target != null) {
                // after the tab pane finished its own reorder handling of this release
                javafx.application.Platform.runLater(() -> moveTab(tab, groups.indexOf(target)));
            }
        });
    }

    /** @return the tab whose header holds {@code node}, or {@code null} */
    static Tab tabAt(Node node) {
        for (Node n = node; n != null; n = n.getParent()) {
            if (n.getStyleClass().contains("tab-header-area")) {
                return null; // header area but no tab (the empty strip)
            }
            Object tab = n.getProperties().get(Tab.class);
            if (tab instanceof Tab t && n.getStyleClass().contains("tab")) {
                return t;
            }
        }
        return null;
    }

    /** @return the group (other than {@code source}) under the screen point, or {@code null} */
    private Group groupAt(double screenX, double screenY, Group source) {
        for (Group g : groups) {
            if (g == source || g.root.getScene() == null) {
                continue;
            }
            Point2D local = g.root.screenToLocal(screenX, screenY);
            if (local != null && g.root.contains(local)) {
                return g;
            }
        }
        return null;
    }

    private void markDropTarget(Group target) {
        if (dropTarget == target) {
            return;
        }
        if (dropTarget != null) {
            dropTarget.root.getStyleClass().remove("fxt-editor-group-drop");
        }
        dropTarget = target;
        if (target != null) {
            target.root.getStyleClass().add("fxt-editor-group-drop");
        }
    }

    /** Test seam: the root node of group {@code index}. */
    Parent groupNode(int index) {
        return groups.get(index).root;
    }
}
