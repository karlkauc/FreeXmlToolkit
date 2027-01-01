package org.fxt.freexmltoolkit.controls.shell.editor;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.stream.Collectors;

import javafx.animation.PauseTransition;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.Pane;
import javafx.util.Duration;

import org.fxt.freexmltoolkit.i18n.I18n;
import org.fxt.freexmltoolkit.service.xslt.blocks.BlockKind;
import org.fxt.freexmltoolkit.service.xslt.blocks.BlockRow;
import org.fxt.freexmltoolkit.service.xslt.blocks.InlinePart;
import org.fxt.freexmltoolkit.service.xslt.blocks.NewBlock;
import org.fxt.freexmltoolkit.service.xslt.blocks.XsltBlock;
import org.fxt.freexmltoolkit.service.xslt.blocks.XsltBlockEdits;
import org.fxt.freexmltoolkit.service.xslt.blocks.XsltBlockEdits.Edit;
import org.fxt.freexmltoolkit.service.xslt.blocks.XsltBlockEdits.Place;
import org.fxt.freexmltoolkit.service.xslt.blocks.XsltBlockField;
import org.fxt.freexmltoolkit.service.xslt.blocks.XsltBlockRules;
import org.fxt.freexmltoolkit.service.xslt.blocks.XsltBlockTree;
import org.fxt.freexmltoolkit.service.xslt.blocks.XsltBlockViewState;
import org.fxt.freexmltoolkit.service.xslt.blocks.input.InputDrop;
import org.fxt.freexmltoolkit.service.xslt.blocks.input.InputNode;
import org.fxt.freexmltoolkit.service.xslt.blocks.input.InputPaths;
import org.fxt.freexmltoolkit.service.xslt.blocks.input.InputStructure;

/**
 * What the user can do with the blocks: the actions behind the palette, the context menu, the shortcuts and dragging, and
 * the field for editing in place. Every action asks {@link XsltBlockRules} first and shows the reason when it is blocked;
 * otherwise it is one change of the text. An action on blocks that are behind the text waits until they are read again.
 */
final class XsltBlockEditing {

    private static final Duration STATUS_TIME = Duration.seconds(6);

    private final XsltBlockView view;
    private final Pane overlay;
    private final Label status;
    private final PauseTransition statusTime = new PauseTransition(STATUS_TIME);
    private InputDropMenu inputMenu;
    private Supplier<String> inputXml = () -> "";
    private XsltBlockFieldEditor editor;
    private Supplier<Optional<XsltBlockValues.Input>> exampleInput = Optional::empty;
    private Supplier<Path> stylesheet = () -> null;
    private ExpressionBuilderDialog builder;

    XsltBlockEditing(XsltBlockView view, Pane overlay, Label status) {
        this.view = view;
        this.overlay = overlay;
        this.status = status;
        statusTime.setOnFinished(e -> status(null));
    }

    /** @param inputXml the document whose element names are offered in expressions */
    void setInputXml(Supplier<String> inputXml) {
        this.inputXml = inputXml;
    }

    /**
     * @param input where the expression builder takes its example values from
     * @param path  where the stylesheet lies, or {@code null}
     */
    void setExampleInput(Supplier<Optional<XsltBlockValues.Input>> input, Supplier<Path> path) {
        exampleInput = input;
        stylesheet = path;
    }

    /** @return a palette button; a click inserts behind the selection */
    Button paletteButton(XsltNewBlock kind) {
        Button button = new Button(kind.title(), kind.icon(13));
        button.setId("xslt-blocks-add-" + kind.key());
        button.getStyleClass().addAll("fxt-block-palette-button", "fxt-block-" + kind.family());
        button.setTooltip(new javafx.scene.control.Tooltip(I18n.t("XsltBlockEditing.palette-tip", kind.title())));
        button.setOnAction(e -> insertAfterSelection(kind));
        return button;
    }

    // ----- what an action works on --------------------------------------------

    /** Runs an action on the blocks of the current text; nothing happens while the text is malformed. */
    private void act(Consumer<XsltBlockTree> action) {
        closeEditor(true);
        status(null);
        view.whenCurrent(() -> {
            XsltBlockTree tree = view.tree();
            if (tree != null) {
                action.accept(tree);
            }
        });
    }

    /** Runs an action on blocks of the tree shown now. It is dropped when the text changes first: their places are gone. */
    private void actOnShown(Consumer<XsltBlockTree> action) {
        XsltBlockTree shown = view.tree();
        act(tree -> {
            if (tree == shown) {
                action.accept(tree);
            }
        });
    }

    /** Writes an edit, or says why not. @return whether the text was changed, or needed no change */
    private boolean apply(Optional<String> reason, Supplier<Edit> edit, int blocks) {
        if (reason.isPresent()) {
            status(reason.get());
            return false;
        }
        view.apply(edit.get(), blocks);
        return true;
    }

    // ----- insert, wrap ---------------------------------------------------------

    void insertAfterSelection(XsltNewBlock kind) {
        act(tree -> {
            Spot spot = behindSelection(kind.isBranch());
            insert(tree, kind, spot.target(), spot.place());
        });
    }

    void insert(XsltNewBlock kind, Place place) {
        act(tree -> view.selectedBlocks().stream().findFirst().ifPresent(block -> insert(tree, kind, block, place)));
    }

    /** @param target a block of the tree shown now */
    void insertAt(XsltNewBlock kind, XsltBlock target, Place place) {
        actOnShown(tree -> insert(tree, kind, target, place));
    }

    private void insert(XsltBlockTree tree, XsltNewBlock kind, XsltBlock target, Place place) {
        if (kind == XsltNewBlock.CODE) {
            openCode(tree, target, place);
            return;
        }
        NewBlock block = kind.block();
        if (apply(XsltBlockRules.insert(tree, target, place, block),
                () -> XsltBlockEdits.insert(tree, target, place, block), 1)) {
            view.whenCurrent(this::editNew);
        }
    }

    /** Asks what a node of the input becomes behind the selected block. */
    void insertInput(InputNode node, InputStructure input) {
        closeEditor(true);
        XsltBlockTree tree = view.tree();
        if (tree == null || input == null) {
            return;
        }
        Spot spot = behindSelection(false);
        InputDrop drop = new InputDrop(tree, new InputPaths(tree, input), node, spot.target(), spot.place());
        Optional<String> reason = reason(drop);
        status(reason.orElse(null));
        if (reason.isEmpty()) {
            var row = view.placeOf(Math.max(0, view.list().getSelectionModel().getSelectedIndex()), null);
            var at = view.list().localToScreen(row.getMinX() + 24, row.getMaxY());
            choose(drop, at.getX(), at.getY());
        }
    }

    /** @return why a node of the input cannot be put there, or empty */
    static Optional<String> reason(InputDrop drop) {
        if (!drop.hasContext()) {
            return Optional.of(I18n.t("InputDropMenu.no-context"));
        }
        return drop.blocked().map(r -> r.isEmpty() ? I18n.t("InputDropMenu.no-place") : r);
    }

    /** Shows the choices for a node of the input. */
    void choose(InputDrop drop, double screenX, double screenY) {
        inputMenu = new InputDropMenu(drop, (choice, columns) -> insert(drop, choice, columns));
        inputMenu.show(view.list(), screenX, screenY);
    }

    void insert(InputDrop drop, InputDrop.Choice choice, List<InputNode> columns) {
        act(tree -> {
            if (tree == drop.tree()) { // else the place is gone
                apply(drop.blocked(choice, columns), () -> drop.edit(choice, columns), 1);
            }
        });
    }

    /** Test seam: the choices shown last, or {@code null}. */
    InputDropMenu inputMenu() {
        return inputMenu;
    }

    /** Gives an empty stylesheet the template every run starts with, and shows its inside. */
    void addRootTemplate() {
        act(tree -> {
            NewBlock template = NewBlock.template("/");
            if (apply(XsltBlockRules.insert(tree, tree.root(), Place.INTO, template),
                    () -> XsltBlockEdits.insert(tree, tree.root(), Place.INTO, template), 1)) {
                view.whenCurrent(view::openSelectedTemplate);
            }
        });
    }

    /** A place seen from a block. */
    private record Spot(XsltBlock target, Place place) {
    }

    /** Behind the last selected block; inside a branch or a template, which has nothing of this kind beside it. */
    private Spot behindSelection(boolean branch) {
        List<XsltBlock> selected = view.selectedBlocks();
        if (selected.isEmpty()) {
            return new Spot(view.state().scope(), Place.INTO);
        }
        XsltBlock last = selected.getLast();
        boolean inside = last.kind() == BlockKind.BRANCH && !branch || last == view.state().scope()
                || last.kind() == BlockKind.TEMPLATE || last.kind() == BlockKind.FUNCTION;
        return new Spot(last, inside ? Place.INTO : Place.AFTER);
    }

    void wrap(XsltNewBlock kind) {
        act(tree -> {
            List<XsltBlock> blocks = view.selectedBlocks();
            if (!blocks.isEmpty() && apply(XsltBlockRules.wrap(tree, blocks, kind.block()),
                    () -> XsltBlockEdits.wrap(tree, blocks, kind.block()), 1)) {
                view.whenCurrent(this::editNew);
            }
        });
    }

    void unwrap() {
        act(tree -> view.selectedBlocks().stream().findFirst().ifPresent(block ->
                apply(XsltBlockRules.unwrap(tree, block), () -> XsltBlockEdits.unwrap(tree, block), 1)));
    }

    // ----- move, copy, delete -----------------------------------------------------

    void delete() {
        act(tree -> {
            List<XsltBlock> blocks = view.selectedBlocks();
            if (!blocks.isEmpty()) {
                apply(XsltBlockRules.delete(tree, blocks), () -> XsltBlockEdits.delete(tree, blocks), 1);
            }
        });
    }

    void duplicate() {
        act(tree -> view.selectedBlocks().stream().findFirst().ifPresent(block ->
                apply(XsltBlockRules.duplicate(tree, block), () -> XsltBlockEdits.duplicate(tree, block), 1)));
    }

    void move(boolean down) {
        act(tree -> {
            List<XsltBlock> blocks = view.selectedBlocks();
            if (blocks.isEmpty()) {
                return;
            }
            XsltBlockViewState state = view.state();
            state.neighbor(down ? blocks.getLast() : blocks.getFirst(), down).ifPresent(neighbor ->
                    move(tree, blocks, down ? neighbor : state.headingOf(neighbor).orElse(neighbor),
                            down ? Place.AFTER : Place.BEFORE));
        });
    }

    /** @return whether the selected blocks can be moved in this direction */
    boolean canMove(boolean down) {
        List<XsltBlock> blocks = view.selectedBlocks();
        return !blocks.isEmpty()
                && view.state().neighbor(down ? blocks.getLast() : blocks.getFirst(), down).isPresent();
    }

    /** Moves blocks to a place, with the comments that are their headings. */
    void moveTo(List<XsltBlock> blocks, XsltBlock target, Place place) {
        actOnShown(tree -> move(tree, blocks, target, place));
    }

    private void move(XsltBlockTree tree, List<XsltBlock> blocks, XsltBlock target, Place place) {
        List<XsltBlock> moved = withHeadings(blocks);
        apply(XsltBlockRules.move(tree, moved, target, place), () -> XsltBlockEdits.move(tree, moved, target, place),
                blocks.size());
    }

    List<XsltBlock> withHeadings(List<XsltBlock> blocks) {
        return blocks.stream().flatMap(b -> java.util.stream.Stream.concat(view.state().headingOf(b).stream(),
                java.util.stream.Stream.of(b))).distinct().toList();
    }

    void copy() {
        act(tree -> toClipboard(tree, view.selectedBlocks()));
    }

    void cut() {
        act(tree -> {
            List<XsltBlock> blocks = view.selectedBlocks();
            Optional<String> reason = XsltBlockRules.delete(tree, blocks);
            if (!blocks.isEmpty() && (reason.isPresent() || toClipboard(tree, blocks))) {
                apply(reason, () -> XsltBlockEdits.delete(tree, blocks), 1);
            }
        });
    }

    private static boolean toClipboard(XsltBlockTree tree, List<XsltBlock> blocks) {
        if (blocks.isEmpty()) {
            return false;
        }
        ClipboardContent content = new ClipboardContent();
        content.putString(XsltBlockEdits.source(tree, blocks));
        return Clipboard.getSystemClipboard().setContent(content);
    }

    void paste() {
        act(tree -> {
            String source = Clipboard.getSystemClipboard().getString();
            if (source == null || source.isBlank()) {
                return;
            }
            Spot spot = behindSelection(false);
            NewBlock block = NewBlock.code(source.strip());
            apply(XsltBlockRules.insert(tree, spot.target(), spot.place(), block),
                    () -> XsltBlockEdits.insert(tree, spot.target(), spot.place(), block), 1);
        });
    }

    // ----- edit in place ------------------------------------------------------------

    /** Edits the main value of the selected row, or of the selected part of it. */
    void edit() {
        act(tree -> view.selectedRow().ifPresent(row -> {
            XsltBlock selected = view.selectedBlock();
            Optional<XsltBlockField> field = XsltBlockField.of(tree, row).stream()
                    .filter(f -> selected != null && selected != row.block() && f.block().equals(selected))
                    .findFirst().or(() -> XsltBlockField.main(tree, row));
            field.ifPresentOrElse(f -> open(tree, f), () -> status(I18n.t("XsltBlockEditing.not-here")));
        }));
    }

    /** Edits a part of a row, or with {@code null} what the words in front of it name. */
    void edit(BlockRow row, InlinePart part) {
        actOnShown(tree -> {
            Optional<XsltBlockField> field = part == null ? XsltBlockField.label(tree, row.inner())
                    : XsltBlockField.of(tree, part);
            field.or(() -> part == null ? XsltBlockField.main(tree, row) : Optional.empty())
                    .ifPresentOrElse(f -> open(tree, f), () -> status(I18n.t("XsltBlockEditing.not-here")));
        });
    }

    /** A new block opens with the value that is usually changed first: its name, else its expression. */
    private void editNew() {
        XsltBlockTree tree = view.tree();
        XsltBlock block = view.selectedBlock();
        if (tree == null || block == null) {
            return;
        }
        view.selectedRow().flatMap(row -> XsltBlockField.of(tree, row).stream()
                .filter(f -> f.block().equals(block)).findFirst()).ifPresent(f -> open(tree, f));
    }

    /** @return the value of the selected row, or of the selected part of it, that the expression builder can show */
    Optional<XsltBlockField> buildable() {
        XsltBlockTree tree = view.tree();
        XsltBlock selected = view.selectedBlock();
        return tree == null ? Optional.empty() : view.selectedRow().flatMap(row -> {
            List<XsltBlockField> fields = XsltBlockField.of(tree, row).stream().filter(XsltBlockField::isValue).toList();
            return fields.stream().filter(f -> f.block().equals(selected)).findFirst().or(() -> fields.stream().findFirst());
        });
    }

    /** Opens the expression builder for the selected row. */
    void build() {
        act(tree -> buildable().ifPresentOrElse(f -> build(tree, f, f.value()),
                () -> status(I18n.t("ExpressionBuilder.not-here"))));
    }

    private void build(XsltBlockTree tree, XsltBlockField field, String value) {
        builder = new ExpressionBuilderDialog(tree, field, value, new ExpressionBuilderDialog.Environment(exampleInput,
                stylesheet.get(), () -> view.inputTree().input(), view::chooseInput,
                () -> view.showsCurrentText() && view.tree() != null && view.tree().text().equals(tree.text())));
        ExpressionBuilderDialog dialog = builder;
        dialog.setOnHidden(e -> {
            builder = null;
            if (dialog.getResult() != null) {
                view.apply(dialog.getResult(), 1);
            }
            view.list().requestFocus();
        });
        dialog.show();
    }

    /** Test seam: the open expression builder, or {@code null}. */
    ExpressionBuilderDialog builder() {
        return builder;
    }

    private void open(XsltBlockTree tree, XsltBlockField field) {
        OptionalInt row = view.state().rowOf(field.block());
        if (row.isEmpty()) {
            return;
        }
        show(tree, row.getAsInt(), field, field.type(), field.value(), value -> value.equals(field.value())
                ? Optional.empty() : field.blocked(tree, value), field.block(), (value, end) -> {
                    boolean changed = end != XsltBlockFieldEditor.End.ESCAPE && !value.equals(field.value());
                    Optional<String> reason = changed ? field.blocked(tree, value) : Optional.empty();
                    if (reason.isPresent() && end != XsltBlockFieldEditor.End.FOCUS_LOST) {
                        return reason;
                    }
                    int index = XsltBlockField.of(tree, view.state().rows().get(row.getAsInt())).indexOf(field);
                    closeEditor(false);
                    reason.ifPresent(this::status);
                    if (changed && reason.isEmpty()) {
                        view.apply(field.edit(tree, value), 1);
                    }
                    if (end == XsltBlockFieldEditor.End.NEXT || end == XsltBlockFieldEditor.End.PREVIOUS) {
                        int step = end == XsltBlockFieldEditor.End.NEXT ? 1 : -1;
                        view.whenCurrent(() -> openInSelectedRow(index + step));
                    }
                    return Optional.empty();
                });
        if (field.isValue()) {
            editor.setBuilder(typed -> {
                closeEditor(false);
                build(tree, field, typed);
            });
        }
    }

    /** Opens a value of the selected row by its position, which an edit of another one does not change. */
    private void openInSelectedRow(int index) {
        XsltBlockTree tree = view.tree();
        if (tree != null) {
            view.selectedRow().map(row -> XsltBlockField.of(tree, row))
                    .filter(fields -> index >= 0 && index < fields.size())
                    .ifPresent(fields -> open(tree, fields.get(index)));
        }
    }

    /** Source is typed before it is inserted. */
    private void openCode(XsltBlockTree tree, XsltBlock target, Place place) {
        OptionalInt row = view.state().rowOf(target);
        XsltBlock around = place == Place.INTO ? target : null;
        show(tree, row.orElse(0), null, XsltBlockField.Type.CODE, "",
                value -> value.isBlank() ? Optional.empty()
                        : XsltBlockRules.insert(tree, target, place, NewBlock.code(value.strip())),
                around == null ? target : null, (value, end) -> {
                    boolean write = end != XsltBlockFieldEditor.End.ESCAPE && !value.isBlank();
                    NewBlock block = NewBlock.code(value.strip());
                    Optional<String> reason = write ? XsltBlockRules.insert(tree, target, place, block) : Optional.empty();
                    if (reason.isPresent() && end != XsltBlockFieldEditor.End.FOCUS_LOST) {
                        return reason;
                    }
                    closeEditor(false);
                    reason.ifPresent(this::status);
                    if (write && reason.isEmpty()) {
                        view.apply(XsltBlockEdits.insert(tree, target, place, block), 1);
                    }
                    return Optional.empty();
                });
    }

    /** @param field the value edited; {@code null} for source to insert, which opens below its row */
    private void show(XsltBlockTree tree, int row, XsltBlockField field, XsltBlockField.Type type, String value,
                      java.util.function.Function<String, Optional<String>> blocked, XsltBlock inside,
                      XsltBlockFieldEditor.Target target) {
        String around = inside == null ? "" : tree.path(inside).stream().filter(b -> b.isElement() && !b.equals(inside))
                .map(b -> b.startTag().of(tree.text())).collect(Collectors.joining());
        editor = new XsltBlockFieldEditor(type, value, blocked, inputXml, around,
                I18n.t("XsltBlockEditing.field." + type.name().toLowerCase(java.util.Locale.ROOT)), target);
        var place = view.placeOf(row, field);
        overlay.getChildren().add(editor);
        double y = field == null && !view.state().rows().isEmpty() ? place.getMaxY() : place.getMinY();
        double x = Math.max(0, Math.min(place.getMinX(), overlay.getWidth() - 280));
        editor.open(x, Math.max(0, y), Math.max(200, overlay.getWidth() - x - 16));
    }

    /** @param write whether what was typed is written, as when the user goes on elsewhere */
    void closeEditor(boolean write) {
        XsltBlockFieldEditor open = editor;
        if (open == null) {
            return;
        }
        if (write) {
            open.finishElsewhere();
        }
        if (editor == open) {
            editor = null;
            boolean focused = open.area().isFocused();
            open.close();
            overlay.getChildren().remove(open);
            if (focused) {
                view.list().requestFocus();
            }
        }
    }

    // ----- keys, status ---------------------------------------------------------------

    /** @return whether the key was one of the shortcuts of the view */
    boolean onKey(KeyEvent event) {
        KeyCode key = event.getCode();
        boolean plain = !event.isShortcutDown() && !event.isAltDown() && !event.isShiftDown();
        if (plain && (key == KeyCode.ENTER || key == KeyCode.F2)) {
            edit();
        } else if (plain && (key == KeyCode.DELETE || key == KeyCode.BACK_SPACE)) {
            delete();
        } else if (event.isAltDown() && !event.isShortcutDown() && !event.isShiftDown()
                && (key == KeyCode.UP || key == KeyCode.DOWN)) {
            move(key == KeyCode.DOWN);
        } else if (event.isShortcutDown() && !event.isAltDown() && event.isShiftDown() && key == KeyCode.E) {
            view.showWrapMenu();
        } else if (event.isShortcutDown() && !event.isAltDown() && !event.isShiftDown()) {
            switch (key) {
                case C -> copy();
                case X -> cut();
                case V -> paste();
                case D -> duplicate();
                default -> {
                    return false;
                }
            }
        } else {
            return false;
        }
        return true;
    }

    /** Says something about the last action below the rows, for a while; {@code null} takes it away. */
    void status(String text) {
        status.setText(text);
        status.setVisible(text != null);
        if (text == null) {
            statusTime.stop();
        } else {
            statusTime.playFromStart();
        }
    }

    /** Test seam: the open field, or {@code null}. */
    XsltBlockFieldEditor editor() {
        return editor;
    }
}
