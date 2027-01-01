package org.fxt.freexmltoolkit.controls.shell.editor;

import java.util.List;
import java.util.function.Predicate;

import javafx.scene.control.ContextMenu;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.input.Clipboard;

import org.fxt.freexmltoolkit.controls.icons.IconifyIcon;
import org.fxt.freexmltoolkit.controls.theme.ActionColor;
import org.fxt.freexmltoolkit.controls.theme.SemanticIcon;
import org.fxt.freexmltoolkit.i18n.I18n;
import org.fxt.freexmltoolkit.service.xslt.blocks.NewBlock;
import org.fxt.freexmltoolkit.service.xslt.blocks.XsltBlock;
import org.fxt.freexmltoolkit.service.xslt.blocks.XsltBlockEdits.Place;
import org.fxt.freexmltoolkit.service.xslt.blocks.XsltBlockRules;
import org.fxt.freexmltoolkit.service.xslt.blocks.XsltBlockTree;

/** The context menu of the block view. What {@link XsltBlockRules} blocks for the selection is greyed. */
final class XsltBlockMenu extends ContextMenu {

    private final XsltBlockView view;
    private final XsltBlockEditing editing;

    XsltBlockMenu(XsltBlockView view, XsltBlockEditing editing) {
        this.view = view;
        this.editing = editing;
        MenuItem edit = item("edit", "bi-pencil", ActionColor.MODIFY, editing::edit);
        MenuItem build = item("edit-expression", "bi-puzzle", ActionColor.MODIFY, editing::build);
        Menu before = insertMenu("insert-before", "bi-arrow-bar-up", Place.BEFORE);
        Menu after = insertMenu("insert-after", "bi-arrow-bar-down", Place.AFTER);
        Menu into = insertMenu("insert-into", "bi-box-arrow-in-right", Place.INTO);
        Menu wrap = menu("wrap", "bi-bounding-box", ActionColor.STRUCTURE);
        wrap.getItems().setAll(wrapItems());
        wrap.setOnShowing(e -> allow(wrap.getItems(), this::canWrap));
        MenuItem unwrap = item("unwrap", "bi-box-arrow-up", ActionColor.STRUCTURE, editing::unwrap);
        MenuItem duplicate = item("duplicate", "bi-copy", ActionColor.CREATE, editing::duplicate);
        MenuItem up = item("move-up", "bi-arrow-up", ActionColor.STRUCTURE, () -> editing.move(false));
        MenuItem down = item("move-down", "bi-arrow-down", ActionColor.STRUCTURE, () -> editing.move(true));
        MenuItem cut = item("cut", "bi-scissors", ActionColor.DELETE, editing::cut);
        MenuItem copy = item("copy", "bi-clipboard", ActionColor.NEUTRAL, editing::copy);
        MenuItem paste = item("paste", "bi-clipboard-plus", ActionColor.CREATE, editing::paste);
        MenuItem text = item("show-text", "bi-file-text", ActionColor.NAVIGATE, view::showSelectedInText);
        MenuItem delete = item("delete", "bi-trash", ActionColor.DELETE, editing::delete);
        getItems().setAll(edit, build, new SeparatorMenuItem(), before, after, into, wrap, unwrap, duplicate,
                new SeparatorMenuItem(), up, down, new SeparatorMenuItem(), cut, copy, paste, new SeparatorMenuItem(),
                text, new SeparatorMenuItem(), delete);
        setOnShowing(e -> {
            XsltBlockTree tree = view.tree();
            List<XsltBlock> blocks = view.selectedBlocks();
            boolean none = tree == null || blocks.isEmpty();
            boolean one = !none && blocks.size() == 1;
            edit.setDisable(!one);
            build.setDisable(!one || editing.buildable().isEmpty());
            before.setDisable(!one);
            after.setDisable(!one);
            into.setDisable(!one);
            wrap.setDisable(none);
            unwrap.setDisable(!one || XsltBlockRules.unwrap(tree, blocks.getFirst()).isPresent());
            duplicate.setDisable(!one || XsltBlockRules.duplicate(tree, blocks.getFirst()).isPresent());
            up.setDisable(none || !editing.canMove(false));
            down.setDisable(none || !editing.canMove(true));
            boolean stays = none || XsltBlockRules.delete(tree, blocks).isPresent();
            cut.setDisable(stays);
            delete.setDisable(stays);
            copy.setDisable(none);
            paste.setDisable(tree == null || !Clipboard.getSystemClipboard().hasString());
            text.setDisable(none);
        });
    }

    /** The menu of Ctrl+Shift+E: only what can go around the selection. */
    ContextMenu wrapMenu() {
        ContextMenu menu = new ContextMenu();
        menu.getItems().setAll(wrapItems());
        allow(menu.getItems(), this::canWrap);
        return menu;
    }

    private List<MenuItem> wrapItems() {
        return XsltNewBlock.WRAPPERS.stream()
                .map(kind -> kindItem("wrap-", kind, ActionColor.STRUCTURE, () -> editing.wrap(kind))).toList();
    }

    private boolean canWrap(XsltNewBlock kind) {
        List<XsltBlock> blocks = view.selectedBlocks();
        return view.tree() != null && !blocks.isEmpty()
                && XsltBlockRules.wrap(view.tree(), blocks, kind.block()).isEmpty();
    }

    /** Filled when it opens: the places are checked for every kind, and rare kinds only show where they fit. */
    private Menu insertMenu(String key, String icon, Place place) {
        Menu menu = menu(key, icon, ActionColor.CREATE);
        for (XsltNewBlock kind : XsltNewBlock.values()) {
            menu.getItems().add(kindItem(key + "-", kind, ActionColor.CREATE, () -> editing.insert(kind, place)));
        }
        menu.setOnShowing(e -> {
            if (e.getTarget() != menu) {
                return;
            }
            allow(menu.getItems(), kind -> canInsert(kind, place));
            menu.getItems().forEach(i -> i.setVisible(!i.isDisable()
                    || XsltNewBlock.PALETTE.contains((XsltNewBlock) i.getUserData())));
        });
        return menu;
    }

    private boolean canInsert(XsltNewBlock kind, Place place) {
        XsltBlockTree tree = view.tree();
        List<XsltBlock> blocks = view.selectedBlocks();
        if (tree == null || blocks.isEmpty()) {
            return false;
        }
        // code can be a declaration or an instruction: what was typed is checked
        NewBlock block = kind.block();
        return block == null || XsltBlockRules.insert(tree, blocks.getFirst(), place, block).isEmpty();
    }

    private static void allow(List<MenuItem> items, Predicate<XsltNewBlock> allowed) {
        items.forEach(item -> item.setDisable(!allowed.test((XsltNewBlock) item.getUserData())));
    }

    private static MenuItem kindItem(String prefix, XsltNewBlock kind, ActionColor color, Runnable action) {
        MenuItem item = new MenuItem(kind.title(), SemanticIcon.bind(kind.icon(16), color));
        item.setId("xslt-blocks-ctx-" + prefix + kind.key());
        item.setUserData(kind);
        item.setOnAction(e -> action.run());
        return item;
    }

    private static MenuItem item(String key, String icon, ActionColor color, Runnable action) {
        MenuItem item = new MenuItem(I18n.t("XsltBlockMenu." + key), graphic(icon, color));
        item.setId("xslt-blocks-ctx-" + key);
        item.setOnAction(e -> action.run());
        return item;
    }

    private static Menu menu(String key, String icon, ActionColor color) {
        Menu menu = new Menu(I18n.t("XsltBlockMenu." + key), graphic(icon, color));
        menu.setId("xslt-blocks-ctx-" + key);
        return menu;
    }

    private static IconifyIcon graphic(String icon, ActionColor color) {
        IconifyIcon graphic = new IconifyIcon(icon);
        graphic.setIconSize(16);
        return SemanticIcon.bind(graphic, color);
    }
}
