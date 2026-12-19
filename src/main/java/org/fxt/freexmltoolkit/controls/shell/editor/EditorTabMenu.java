package org.fxt.freexmltoolkit.controls.shell.editor;

import java.util.ArrayList;
import java.util.List;

import javafx.geometry.Orientation;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.Tab;

import org.fxt.freexmltoolkit.controls.icons.IconifyIcon;
import org.fxt.freexmltoolkit.controls.theme.ActionColor;
import org.fxt.freexmltoolkit.controls.theme.SemanticIcon;
import org.fxt.freexmltoolkit.i18n.I18n;

/**
 * The right-click menu of an editor tab: Reload, Close, Close Others, Save, Save As, Copy Path and
 * the two Reveal actions. Every action targets the right-clicked tab, not the active one. Tabs that
 * show no document (tool tabs, diff, PDF preview) only get Close / Close Others. The entries are
 * rebuilt each time the menu opens so their enabled state follows the document.
 */
final class EditorTabMenu {

    /** What the menu needs from the host; implemented by {@link EditorHost}. */
    interface Actions {
        /** @return the document the tab shows, or {@code null} for a tab without one */
        OpenDocument documentOf(Tab tab);

        /** @return whether another closable tab than {@code tab} is open */
        boolean hasOtherClosableTabs(Tab tab);

        void reload(Tab tab);

        void close(Tab tab);

        void closeOthers(Tab tab);

        void save(Tab tab);

        void saveAs(Tab tab);

        void copyPath(Tab tab);

        void revealInFileManager(Tab tab);

        void revealInExplorer(Tab tab);

        /** @return the number of editor groups */
        default int groupCount() {
            return 1;
        }

        /** @return the 0-based group of {@code tab}, or -1 */
        default int groupOf(Tab tab) {
            return 0;
        }

        /** Moves {@code tab} into a new group beside / below the others. */
        default void split(Tab tab, Orientation orientation) {
        }

        /** Moves {@code tab} into the group {@code delta} places away (a new one past the last). */
        default void moveToGroup(Tab tab, int delta) {
        }

        /** Joins every group into one. */
        default void joinGroups() {
        }

        /** @return whether {@code tab} can open the XSLT Workbench (an XSLT or XML document) */
        default boolean canOpenWorkbench(Tab tab) {
            return false;
        }

        /** Opens the XSLT Workbench with {@code tab}'s document as stylesheet or input. */
        default void openWorkbench(Tab tab) {
        }
    }

    private EditorTabMenu() {
    }

    /** Puts a context menu on {@code tab} whose entries are refreshed on every opening. */
    static void install(Tab tab, Actions actions) {
        ContextMenu menu = new ContextMenu();
        menu.getStyleClass().add("fxt-editor-tab-menu");
        // Filled up front: ContextMenu.show() returns without showing (and without onShowing)
        // while the menu has no items.
        menu.getItems().setAll(items(tab, actions));
        menu.setOnShowing(e -> menu.getItems().setAll(items(tab, actions)));
        tab.setContextMenu(menu);
    }

    /** @return the entries for {@code tab} in their current state (package-private for tests) */
    static List<MenuItem> items(Tab tab, Actions actions) {
        OpenDocument doc = actions.documentOf(tab);
        boolean titled = doc != null && !doc.isUntitled();

        MenuItem close = item("tab-ctx-close", I18n.t("EditorTabMenu.close"), "bi-x-lg", ActionColor.NEUTRAL,
                () -> actions.close(tab));
        close.setDisable(!tab.isClosable());
        MenuItem closeOthers = item("tab-ctx-close-others", I18n.t("EditorTabMenu.close-others"), "bi-x-square", ActionColor.NEUTRAL,
                () -> actions.closeOthers(tab));
        closeOthers.setDisable(!actions.hasOtherClosableTabs(tab));

        List<MenuItem> items = new ArrayList<>();
        if (doc == null) {
            items.add(close);
            items.add(closeOthers);
            items.add(new SeparatorMenuItem());
            items.add(groupsMenu(tab, actions));
            return items;
        }

        MenuItem reload = item("tab-ctx-reload", I18n.t("EditorTabMenu.reload-from-disk"), "bi-arrow-clockwise", ActionColor.NAVIGATE,
                () -> actions.reload(tab));
        // No disk check here (network drives): a missing file is reported by the reload itself.
        reload.setDisable(!titled);
        MenuItem save = item("tab-ctx-save", I18n.t("EditorTabMenu.save"), "bi-save", ActionColor.CREATE, () -> actions.save(tab));
        save.setDisable(titled && !doc.isDirty());
        MenuItem saveAs = item("tab-ctx-save-as", I18n.t("EditorTabMenu.save-as"), "bi-save2", ActionColor.CREATE,
                () -> actions.saveAs(tab));
        MenuItem copyPath = item("tab-ctx-copy-path", I18n.t("EditorTabMenu.copy-path"), "bi-clipboard", ActionColor.NEUTRAL,
                () -> actions.copyPath(tab));
        copyPath.setDisable(!titled);
        MenuItem revealOs = item("tab-ctx-reveal-os", I18n.t("EditorTabMenu.reveal-in-file-manager"), "bi-folder2-open",
                ActionColor.NAVIGATE, () -> actions.revealInFileManager(tab));
        revealOs.setDisable(!titled);
        MenuItem revealExplorer = item("tab-ctx-reveal-explorer", I18n.t("EditorTabMenu.reveal-in-explorer-panel"), "bi-layout-sidebar",
                ActionColor.NAVIGATE, () -> actions.revealInExplorer(tab));
        revealExplorer.setDisable(!titled);

        items.addAll(List.of(reload, new SeparatorMenuItem(), close, closeOthers, new SeparatorMenuItem(),
                save, saveAs, new SeparatorMenuItem(), copyPath, revealOs, revealExplorer, new SeparatorMenuItem(),
                groupsMenu(tab, actions)));
        if (actions.canOpenWorkbench(tab)) {
            items.add(item("tab-ctx-workbench", I18n.t("EditorTabMenu.open-in-workbench"), "bi-layout-three-columns",
                    ActionColor.TOOL, () -> actions.openWorkbench(tab)));
        }
        return items;
    }

    /** The "Editor Groups" submenu: split, move to a neighbouring group, join all groups. */
    private static Menu groupsMenu(Tab tab, Actions actions) {
        int groups = actions.groupCount();
        int group = actions.groupOf(tab);
        MenuItem splitRight = item("tab-ctx-split-right", I18n.t("EditorTabMenu.split-right"), "bi-layout-split",
                ActionColor.NEUTRAL, () -> actions.split(tab, Orientation.HORIZONTAL));
        MenuItem splitDown = item("tab-ctx-split-down", I18n.t("EditorTabMenu.split-down"), "bi-distribute-vertical",
                ActionColor.NEUTRAL, () -> actions.split(tab, Orientation.VERTICAL));
        MenuItem next = item("tab-ctx-move-next-group", I18n.t("EditorTabMenu.move-next-group"), "bi-arrow-bar-right",
                ActionColor.NAVIGATE, () -> actions.moveToGroup(tab, 1));
        next.setDisable(group < 0 || group >= EditorGroups.MAX_GROUPS - 1);
        MenuItem previous = item("tab-ctx-move-previous-group", I18n.t("EditorTabMenu.move-previous-group"), "bi-arrow-bar-left",
                ActionColor.NAVIGATE, () -> actions.moveToGroup(tab, -1));
        previous.setDisable(group <= 0);
        MenuItem join = item("tab-ctx-join-groups", I18n.t("EditorTabMenu.join-groups"), "bi-square",
                ActionColor.NEUTRAL, actions::joinGroups);
        join.setDisable(groups < 2);
        IconifyIcon icon = new IconifyIcon("bi-layout-split");
        icon.setIconSize(16);
        Menu menu = new Menu(I18n.t("EditorTabMenu.editor-groups"), SemanticIcon.bind(icon, ActionColor.NEUTRAL));
        menu.setId("tab-ctx-groups");
        menu.getItems().setAll(splitRight, splitDown, new SeparatorMenuItem(), next, previous,
                new SeparatorMenuItem(), join);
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
}
