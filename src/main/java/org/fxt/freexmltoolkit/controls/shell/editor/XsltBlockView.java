package org.fxt.freexmltoolkit.controls.shell.editor;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.IntConsumer;
import java.util.function.Supplier;

import javafx.application.Platform;
import javafx.beans.binding.Bindings;
import javafx.fxml.FXML;
import javafx.geometry.BoundingBox;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.SelectionMode;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.Tooltip;
import javafx.scene.control.skin.VirtualFlow;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.ScrollEvent;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.util.StringConverter;

import org.fxt.freexmltoolkit.controls.shared.utilities.XmlSearchTarget;
import org.fxt.freexmltoolkit.controls.shell.FxmlViews;
import org.fxt.freexmltoolkit.controls.theme.DensityScaler;
import org.fxt.freexmltoolkit.i18n.I18n;
import org.fxt.freexmltoolkit.service.xmledit.EditPlan;
import org.fxt.freexmltoolkit.service.xslt.blocks.BlockKind;
import org.fxt.freexmltoolkit.service.xslt.blocks.BlockRow;
import org.fxt.freexmltoolkit.service.xslt.blocks.InlinePart;
import org.fxt.freexmltoolkit.service.xslt.blocks.XsltBlock;
import org.fxt.freexmltoolkit.service.xslt.blocks.XsltBlockEdits;
import org.fxt.freexmltoolkit.service.xslt.blocks.XsltBlockField;
import org.fxt.freexmltoolkit.service.xslt.blocks.XsltBlockRows;
import org.fxt.freexmltoolkit.service.xslt.blocks.XsltBlockTree;
import org.fxt.freexmltoolkit.service.xslt.blocks.XsltBlockViewState;
import org.fxt.freexmltoolkit.service.xslt.blocks.input.InputNode;
import org.fxt.freexmltoolkit.service.xslt.blocks.input.InputStructure;
import org.fxt.freexmltoolkit.service.xslt.blocks.values.ExampleValues;

/**
 * The Graphic view of a stylesheet as blocks: one template as a flat list of indented rows. It holds no data of its own;
 * {@link #show} gives it the blocks of the current text, and what the user selects is reported with its place in the text.
 * What is shown and folded is kept by {@link XsltBlockViewState}.
 */
final class XsltBlockView extends VBox implements XmlSearchTarget {

    private static final double ROW_HEIGHT = 30;
    /** Below this height an icon tile and a chip do not fit. */
    private static final double MIN_ROW_HEIGHT = 24;
    /** The outline gives way to the rows in a narrower view. */
    private static final double OUTLINE_FROM_WIDTH = 560;
    private static final int MAX_SCOPE_TITLE = 60;

    @FXML private HBox header;
    @FXML private ComboBox<Scope> scopeBox;
    @FXML private Label subtitle;
    @FXML private ToggleButton outlineToggle;
    @FXML private HBox errorBar;
    @FXML private Label errorText;
    @FXML private Hyperlink errorLink;
    @FXML private VBox outlinePane;
    @FXML private VBox outlineSection;
    private final XsltInputTree inputTree = new XsltInputTree();
    @FXML private ListView<XsltBlockRows.OutlineEntry> outlineList;
    @FXML private HBox scopeLine;
    @FXML private ListView<BlockRow> list;
    @FXML private VBox placeholder;
    @FXML private Label placeholderText;
    @FXML private Button addTemplate;
    @FXML private FlowPane palette;
    @FXML private Pane overlay;
    @FXML private Label status;
    @FXML private HBox valuesBox;
    @FXML private Label valuesText;
    @FXML private Hyperlink valuesLink;
    @FXML private ProgressIndicator valuesProgress;
    @FXML private HBox stepper;
    @FXML private Label passText;
    @FXML private Button previousPass;
    @FXML private Button nextPass;
    @FXML private ToggleButton valuesToggle;

    private XsltBlockViewState state = new XsltBlockViewState();
    private Consumer<XsltBlock> onBlockSelected = block -> { };
    private IntConsumer onShowLine = line -> { };
    /** The block the selection stands for: the row's own, or one inside the row that was revealed. */
    private XsltBlock selected;
    private boolean updating;
    /** The text is malformed: the rows are those of the last text that was not. */
    private boolean stale;
    private int errorLine;
    private List<ValidationProblem> problems = List.of();
    private Map<Integer, XsltBlockCell.Mark> marks = Map.of();
    private VirtualFlow<?> flow;
    private List<Integer> shownAncestors;
    private final XsltBlockEditing editing;
    private final XsltBlockMenu menu;
    private final XsltBlockDragging dragging;
    private Consumer<EditPlan> textEditor = plan -> { };
    private BooleanSupplier current = () -> true;
    /** Where the block to select after an edit starts in the changed text, or -1. */
    private int selectNext = -1;
    private int selectCount = 1;
    /** What the blocks gave in the last run, perhaps with an earlier text; {@code null} without one. */
    private ExampleValues values;
    /** From the blocks shown to those of the values. */
    private Function<XsltBlock, Optional<XsltBlock>> toValues = Optional::of;
    private ValueState valueState = ValueState.OFF;
    private int valuesErrorLine;
    private Runnable onValuesWanted = () -> { };
    private Runnable onChooseInput = () -> { };
    private Runnable onValuesShown = () -> { };
    /** Actions that wait for the blocks of the current text. */
    private final List<Runnable> waiting = new ArrayList<>();

    /** What the header says about the example values. */
    enum ValueState {
        OFF, NO_INPUT, RUNNING, DONE, LIMIT, FAILED, TOO_LARGE, UNREADABLE
    }

    /** A choice of the template selector. */
    private record Scope(int start, String title) {
    }

    /** @param onSwitch told {@code false} when the user chooses the grid */
    XsltBlockView(Consumer<Boolean> onSwitch) {
        FxmlViews.load(this, "/pages/views/XsltBlockView.fxml");
        header.getChildren().addFirst(new XsltGraphicSwitch(true, onSwitch));
        header.setMinWidth(0);
        list.setFixedCellSize(Math.max(MIN_ROW_HEIGHT, Math.rint(ROW_HEIGHT * DensityScaler.factor())));
        editing = new XsltBlockEditing(this, overlay, status);
        list.setCellFactory(view -> new XsltBlockCell(this::fold, row -> marks.get(start(row.block())), this::valueOf,
                new XsltBlockCell.Actions() {
                    @Override
                    public void edit(BlockRow row, InlinePart part) {
                        editing.edit(row, part);
                    }

                    @Override
                    public void select(BlockRow row, InlinePart part) {
                        partChosen(row, part);
                    }
                }));
        list.getSelectionModel().setSelectionMode(SelectionMode.MULTIPLE);
        menu = new XsltBlockMenu(this, editing);
        list.setContextMenu(menu);
        list.addEventFilter(ScrollEvent.SCROLL, e -> editing.closeEditor(true)); // the field stands over its row
        dragging = new XsltBlockDragging(this, editing, overlay);
        inputTree.setActions((cell, node) -> dragging.startInput(cell, node, inputTree.input()), dragging::end,
                node -> editing.insertInput(node, inputTree.input()));
        for (XsltNewBlock kind : XsltNewBlock.PALETTE) {
            Button button = editing.paletteButton(kind);
            dragging.install(button, kind);
            palette.getChildren().add(button);
        }
        list.getSelectionModel().selectedIndexProperty().addListener((obs, before, now) -> rowChosen(now.intValue()));
        list.addEventFilter(KeyEvent.KEY_PRESSED, this::onKey);
        list.skinProperty().addListener((obs, before, now) -> followScrolling());
        scopeBox.setConverter(new StringConverter<>() {
            @Override
            public String toString(Scope scope) {
                return scope == null ? "" : scope.title();
            }

            @Override
            public Scope fromString(String text) {
                return null;
            }
        });
        scopeBox.valueProperty().addListener((obs, before, now) -> scopeChosen(now));
        outlineList.prefHeightProperty().bind(Bindings.size(outlineList.getItems())
                .multiply(outlineList.fixedCellSizeProperty()).add(2));
        outlineList.setCellFactory(view -> new OutlineCell());
        outlineList.getSelectionModel().selectedItemProperty().addListener((obs, before, now) -> {
            if (now != null && !updating) {
                select(state.reveal(now.block()), now.block(), true);
            }
        });
        VBox.setVgrow(inputTree, Priority.ALWAYS);
        outlinePane.getChildren().add(inputTree);
        outlineToggle.setSelected(XsltGraphicPreferences.outlineShown());
        outlineToggle.selectedProperty().addListener((obs, before, now) -> {
            XsltGraphicPreferences.saveOutlineShown(now);
            showOutline();
        });
        widthProperty().addListener((obs, before, now) -> showOutline());
        valuesToggle.setSelected(XsltGraphicPreferences.exampleValuesShown());
        valuesToggle.selectedProperty().addListener((obs, before, now) -> {
            XsltGraphicPreferences.saveExampleValuesShown(now);
            onValuesWanted.run();
        });
    }

    /** @param onBlockSelected told the block the user selected; not called while the text is malformed */
    void setOnBlockSelected(Consumer<XsltBlock> onBlockSelected) {
        this.onBlockSelected = onBlockSelected;
    }

    /** @param onShowLine shows a line (from 1) in the Text view */
    void setOnShowLine(IntConsumer onShowLine) {
        this.onShowLine = onShowLine;
    }

    /**
     * @param textEditor writes an edit into the text as one undo step and shows the new blocks
     * @param current    whether the blocks shown are those of the current text
     */
    void setTextEditor(Consumer<EditPlan> textEditor, BooleanSupplier current) {
        this.textEditor = textEditor;
        this.current = current;
    }

    /** @param inputXml the document whose element names are offered in expressions */
    void setInputXml(Supplier<String> inputXml) {
        editing.setInputXml(inputXml);
    }

    /**
     * Shows the blocks of the current text. Scope, folded rows, selection and scroll position stay. Without blocks (the
     * text is malformed) the last ones stay, greyed.
     */
    void show(XsltBlockTree tree) {
        boolean blank = tree.text().isBlank();
        editing.closeEditor(false); // its place belongs to the text before
        stale = tree.root() == null;
        palette.setDisable(stale);
        showError(blank ? null : tree.error());
        if (stale) {
            list.pseudoClassStateChanged(STALE, true);
            if (blank) {
                clear();
            }
            if (state.tree() == null) {
                showPlaceholder(I18n.t(blank ? "XsltBlockView.empty-document" : "XsltBlockView.no-blocks"));
            }
            selectNext = -1;
            waiting.clear();
            return;
        }
        list.pseudoClassStateChanged(STALE, false);
        XsltBlockTree before = state.tree();
        XsltBlock selectedBefore = selected;
        int top = firstVisibleRow();
        XsltBlock topBlock = top > 0 && top < state.rows().size() ? state.rows().get(top).block() : null;
        state.show(tree);
        followText();
        selected = again(before, selectedBefore);
        fill();
        XsltBlock topNow = again(before, topBlock);
        OptionalInt topRow = topNow == null ? OptionalInt.empty() : state.rowOf(topNow);
        if (topRow.isPresent() && topRow.getAsInt() != top) {
            list.scrollTo(topRow.getAsInt());
        }
        selectEdited(tree);
        List<Runnable> actions = List.copyOf(waiting);
        waiting.clear();
        actions.forEach(this::whenCurrent);
    }

    // ----- editing ----------------------------------------------------------

    /** Writes an edit. @param blocks how many neighbouring blocks are selected afterwards */
    void apply(XsltBlockEdits.Edit edit, int blocks) {
        if (edit.plan().isEmpty()) {
            return;
        }
        selectNext = edit.selectOffset();
        selectCount = blocks;
        textEditor.accept(edit.plan());
    }

    private void selectEdited(XsltBlockTree tree) {
        int offset = selectNext;
        selectNext = -1;
        XsltBlock found = offset < 0 ? null : tree.blockAt(Math.min(offset, tree.text().length() - 1)).orElse(null);
        if (found == null) {
            return;
        }
        XsltBlock block = found.kind() == BlockKind.COMMENT ? state.outline().stream()
                .map(XsltBlockRows.OutlineEntry::block)
                .filter(b -> state.headingOf(b).filter(found::equals).isPresent()).findFirst().orElse(found) : found;
        OptionalInt shown = state.rowOf(block); // a declaration stays in the list of the stylesheet
        OptionalInt row = shown.isPresent() ? shown : state.reveal(block);
        select(row, block, true);
        if (row.isEmpty()) {
            chosen(block);
        }
        XsltBlock last = block;
        for (int i = 1; i < selectCount && last != null; i++) {
            last = state.neighbor(last, true).orElse(null);
            OptionalInt next = last == null ? OptionalInt.empty() : state.rowOf(last);
            if (next.isPresent()) {
                updating = true;
                list.getSelectionModel().select(next.getAsInt());
                updating = false;
            }
        }
    }

    // ----- the input --------------------------------------------------------

    /** Shows the structure of the example input. @param why why there is none, or {@code null} */
    void showInput(InputStructure input, Set<InputNode> used, String name, String why) {
        inputTree.show(input, used, name, why);
        showOutline();
    }

    /** The tree of the input beside the blocks. */
    XsltInputTree inputTree() {
        return inputTree;
    }

    // ----- example values ----------------------------------------------------

    /**
     * @param wanted      the user switched the values on or off
     * @param chooseInput lets the user choose the input
     * @param shown       other values, or those of another pass or block, are shown
     */
    void setOnValues(Runnable wanted, Runnable chooseInput, Runnable shown) {
        onValuesWanted = wanted;
        onChooseInput = chooseInput;
        onValuesShown = shown;
    }

    /**
     * @param input      where the expression builder takes its example values from
     * @param stylesheet where the stylesheet lies, or {@code null}
     */
    void setExampleInput(Supplier<Optional<XsltBlockValues.Input>> input, Supplier<Path> stylesheet) {
        editing.setExampleInput(input, stylesheet);
    }

    /** Lets the user choose the input of the example values. */
    void chooseInput() {
        onChooseInput.run();
    }

    /** @return whether the blocks are those of the current text */
    boolean showsCurrentText() {
        return current.getAsBoolean();
    }

    /** @return the values shown, or {@code null} */
    ExampleValues values() {
        return values;
    }

    /** Shows the values of a run; the pass looked at stays. @param now {@code null} to show none */
    void showValues(ExampleValues now) {
        if (now != null && values != null && values != now) {
            var found = XsltBlockViewState.finder(values.tree(), now.tree());
            now.chooseAs(values, found);
        }
        values = now;
        followText();
        list.refresh();
        showStepper();
    }

    private void followText() {
        toValues = values == null || state.tree() == null ? Optional::of
                : XsltBlockViewState.finder(state.tree(), values.tree());
        showValuesMuted();
    }

    /** Values of an earlier text, or before a change of the input, are grey. */
    private void showValuesMuted() {
        list.pseudoClassStateChanged(OLD_VALUES, values != null && (values.tree() != state.tree()
                || valueState == ValueState.RUNNING));
    }

    void showValueState(ValueState now, String name) {
        valueState = now;
        valuesBox.setVisible(now != ValueState.OFF);
        valuesBox.setManaged(now != ValueState.OFF);
        if (now != ValueState.RUNNING) {
            valuesText.setText(XsltBlockValues.describe(now, name));
            valuesText.setTooltip(now == ValueState.LIMIT ? new Tooltip(I18n.t("XsltBlockView.values.limit.tip"))
                    : valuesText.getText().isEmpty() ? null : new Tooltip(valuesText.getText()));
            showLink(now == ValueState.NO_INPUT ? I18n.t("XsltBlockView.values.choose-input") : null, null);
        }
        valuesProgress.setVisible(now == ValueState.RUNNING);
        valuesProgress.setManaged(now == ValueState.RUNNING);
        showValuesMuted();
        showStepper();
    }

    /** @param some whether the values up to the error are shown */
    void showFailure(ExampleValues failed, boolean some) {
        showValueState(ValueState.FAILED, "");
        valuesErrorLine = failed.line();
        String tip = some ? I18n.t("XsltBlockView.values.failed.tip", failed.message()) : failed.message();
        valuesText.setTooltip(new Tooltip(tip));
        showLink(failed.line() > 0 ? I18n.t("XsltBlockView.line", Integer.toString(failed.line())) : null, tip);
        list.pseudoClassStateChanged(OLD_VALUES, !some || values != null && values.tree() != state.tree());
    }

    private void showLink(String text, String tip) {
        valuesLink.setText(text);
        valuesLink.setTooltip(tip == null ? null : new Tooltip(tip));
        valuesLink.setVisible(text != null);
        valuesLink.setManaged(text != null);
    }

    @FXML
    public void onValuesLink() {
        if (valueState == ValueState.NO_INPUT) {
            onChooseInput.run();
        } else {
            onShowLine.accept(valuesErrorLine);
        }
    }

    private XsltBlockRowValues.RowValue valueOf(BlockRow row) {
        return values == null || valueState == ValueState.OFF ? XsltBlockRowValues.RowValue.NONE
                : XsltBlockRowValues.of(row, state.tree().text(), values, toValues);
    }

    /** @return what the row at {@code index} shows as its value (tests) */
    XsltBlockRowValues.RowValue valueForTest(int index) {
        return valueOf(list.getItems().get(index));
    }

    /** @return the block the values belong to: the selected one, else the template shown */
    private Optional<XsltBlock> valueBlock() {
        XsltBlock block = selected != null ? selected : state.tree() == null ? null : state.scope();
        return values == null || block == null ? Optional.empty() : toValues.apply(block);
    }

    /** @return the block whose values the Inspector lists: the selected one, or the value in its row */
    private Optional<XsltBlock> exampleBlock() {
        XsltBlock block = valueBlock().orElse(null);
        if (block == null || values.tally(block).isPresent() || selected == null) {
            return Optional.ofNullable(block);
        }
        return state.rows().stream().filter(row -> row.chain().contains(selected)).findFirst().stream()
                .flatMap(row -> XsltBlockRowValues.blocks(row).stream())
                .flatMap(part -> toValues.apply(part).stream()).filter(part -> values.tally(part).isPresent())
                .findFirst().or(() -> Optional.of(block));
    }

    /** @return the passes of the innermost loop around the selection */
    Optional<ExampleValues.Passes> passes() {
        return valueBlock().flatMap(block -> values.passes(block));
    }

    private void showStepper() {
        ExampleValues.Passes passes = passes().orElse(null);
        boolean shown = passes != null && valueState != ValueState.OFF;
        stepper.setVisible(shown);
        stepper.setManaged(shown);
        if (shown) {
            passText.setText(XsltBlockRowValues.pass(passes));
            previousPass.setDisable(passes.index() == 0);
            nextPass.setDisable(passes.index() + 1 >= passes.kept());
        }
        if (valueState == ValueState.DONE && !valuesText.getText().isEmpty()) {
            valuesText.setText(shown ? I18n.t("XsltBlockView.values.from-pass") : valuesText.getTooltip().getText());
        }
        onValuesShown.run();
    }

    @FXML
    public void onPreviousPass() {
        passes().ifPresent(p -> choosePass(p, p.index() - 1));
    }

    @FXML
    public void onNextPass() {
        passes().ifPresent(p -> choosePass(p, p.index() + 1));
    }

    private void choosePass(ExampleValues.Passes passes, int index) {
        if (index >= 0 && index < passes.kept()) {
            values.choose(passes.loop(), index);
            list.refresh();
            showStepper();
        }
    }

    /** @return the values of the selected block for the Inspector; empty when it has none */
    Optional<XsltExampleList> exampleList() {
        XsltBlock block = exampleBlock().orElse(null);
        if (block == null || valueState == ValueState.OFF) {
            return Optional.empty();
        }
        ExampleValues.Passes passes = passes().orElse(null);
        boolean ownPasses = passes != null && passes.loop().range().equals(block.range());
        List<Optional<ExampleValues.Value>> all = passes == null ? List.of() : values.values(block, passes.loop());
        if (all.stream().allMatch(Optional::isEmpty)) {
            String only = XsltBlockRowValues.text(block, values);
            return only.isEmpty() ? Optional.empty() : Optional.of(new XsltExampleList(List.of(only), 0, 1, index -> { }));
        }
        List<String> texts = all.stream().map(v -> v.map(value -> ownPasses ? value.text().strip()
                : XsltBlockRowValues.text(block, value)).orElse("–")).toList();
        return Optional.of(new XsltExampleList(texts, passes.index(), passes.size(), index -> choosePass(passes, index)));
    }

    /** Runs an action now, or once the blocks of the current text are shown. It is dropped when the text is malformed. */
    void whenCurrent(Runnable action) {
        if (current.getAsBoolean()) {
            action.run();
        } else {
            waiting.add(action);
        }
    }

    XsltBlockViewState state() {
        return state;
    }

    /** @return the row of the selection, the last one of several */
    Optional<BlockRow> selectedRow() {
        int index = list.getSelectionModel().getSelectedIndex();
        return stale || index < 0 || index >= state.rows().size() ? Optional.empty() : Optional.of(state.rows().get(index));
    }

    /** @return what an action works on, in the order of the document: the selected rows, or the selected part of one */
    List<XsltBlock> selectedBlocks() {
        List<Integer> rows = list.getSelectionModel().getSelectedIndices();
        if (stale || state.tree() == null) {
            return List.of();
        }
        if (rows.size() < 2) {
            return selected == null ? List.of() : List.of(selected);
        }
        List<XsltBlock> blocks = new ArrayList<>();
        rows.stream().sorted().map(i -> state.rows().get(i).block())
                .filter(b -> blocks.isEmpty() || start(b) >= blocks.getLast().range().end()).forEach(blocks::add);
        return blocks;
    }

    /** @return where the row, or the value {@code field} in it, stands over the rows; the row's indentation is left out */
    Bounds placeOf(int row, XsltBlockField field) {
        list.applyCss();
        list.layout();
        for (Node node : list.lookupAll(".fxt-block-cell")) {
            if (node instanceof XsltBlockCell cell && !cell.isEmpty() && cell.getIndex() == row) {
                Bounds bounds = overlay.sceneToLocal(cell.localToScene(cell.getLayoutBounds()));
                Node shown = field == null ? null : cell.node(partOf(cell.getItem(), field));
                double x = shown == null ? bounds.getMinX() + XsltBlockCell.contentX(cell.getItem())
                        : overlay.sceneToLocal(shown.localToScene(shown.getLayoutBounds())).getMinX() - 4;
                return new BoundingBox(x, bounds.getMinY(), bounds.getMaxX() - x, bounds.getHeight());
            }
        }
        return new BoundingBox(8, 0, Math.max(0, overlay.getWidth() - 8), list.getFixedCellSize());
    }

    private int partOf(BlockRow row, XsltBlockField field) {
        for (int i = 0; i < row.parts().size(); i++) {
            if (XsltBlockField.of(state.tree(), row.parts().get(i)).filter(field::equals).isPresent()) {
                return i;
            }
        }
        return -1;
    }

    /** A piece of a row was clicked: actions work on its block, not on the whole row. */
    private void partChosen(BlockRow row, InlinePart part) {
        if (list.getSelectionModel().getSelectedIndices().size() == 1 && list.getSelectionModel().getSelectedItem() == row) {
            chosen(part.block());
        }
    }

    private void showCurrent() {
        for (Node node : list.lookupAll(".fxt-block-cell")) {
            if (node instanceof XsltBlockCell cell) {
                cell.showCurrent(selected);
            }
        }
    }

    /** Shows the inside of the selected template. */
    void openSelectedTemplate() {
        if (selectedBlock() != null && state.scopes().contains(selectedBlock())) {
            XsltBlock template = selectedBlock();
            select(state.reveal(template), template, true);
        }
    }

    void showSelectedInText() {
        if (selectedBlock() != null) {
            onShowLine.accept(selectedBlock().line());
        }
    }

    void showWrapMenu() {
        int row = list.getSelectionModel().getSelectedIndex();
        if (row >= 0 && tree() != null) {
            Bounds place = overlay.localToScreen(placeOf(row, null));
            menu.wrapMenu().show(list, place.getMinX(), place.getMaxY());
        }
    }

    @FXML
    public void onAddTemplate() {
        if (tree() != null) {
            editing.addRootTemplate();
        }
    }

    /** Forgets the stylesheet: nothing of it belongs to what is typed into an empty document. */
    private void clear() {
        state = new XsltBlockViewState();
        selected = null;
        updating = true;
        try {
            scopeBox.setValue(null);
            scopeBox.getItems().clear();
            subtitle.setText("");
            list.getItems().clear();
            outlineList.getItems().clear();
        } finally {
            updating = false;
        }
        scopeLine.getChildren().clear();
        showOutline();
    }

    private static final javafx.css.PseudoClass OLD_VALUES = javafx.css.PseudoClass.getPseudoClass("old-values");
    private static final javafx.css.PseudoClass STALE = javafx.css.PseudoClass.getPseudoClass("stale");

    /** The block in the tree shown now that stood in {@code before}; the one around its place when it is gone. */
    private XsltBlock again(XsltBlockTree before, XsltBlock block) {
        if (before == null || block == null) {
            return null;
        }
        XsltBlockTree now = state.tree();
        return XsltBlockViewState.find(before, now, block)
                .or(() -> now.blockAt(Math.min(start(block), now.text().length() - 1)))
                .filter(b -> b != now.root()).orElse(null);
    }

    /** @return the selected block, or {@code null}; none while the text is malformed */
    XsltBlock selectedBlock() {
        return stale ? null : selected;
    }

    /** @return the tree shown, or {@code null} while there is none or the text is malformed */
    XsltBlockTree tree() {
        return stale ? null : state.tree();
    }

    /** Selects the block at an offset of the text and scrolls to it, without reporting it as the user's choice. */
    void revealOffset(int offset) {
        if (!stale && state.tree() != null) {
            state.tree().blockAt(offset).ifPresent(this::reveal);
        }
    }

    /** Selects the block at a line (from 1) and column (from 1, 0 = unknown) of the text. */
    void revealPlace(int line, int column) {
        if (!stale && state.tree() != null) {
            revealOffset(offsetOf(state.tree().text(), line, column));
        }
    }

    void reveal(XsltBlock block) {
        select(state.reveal(block), block, false);
    }

    /** Marks the rows with the problems of the document. */
    void setProblems(List<ValidationProblem> problems) {
        this.problems = List.copyOf(problems);
        updateMarks();
        list.refresh();
    }

    // ----- rows -------------------------------------------------------------

    private void fill() {
        updating = true;
        try {
            List<XsltBlock> scopes = state.scopes();
            List<Scope> choices = scopes.stream().map(this::choice).toList();
            if (!choices.equals(scopeBox.getItems())) {
                scopeBox.getItems().setAll(choices);
            }
            scopeBox.setValue(choice(state.scope()));
            subtitle.setText(source(state.scope()));
            updateMarks();
            list.getSelectionModel().clearSelection();
            list.getItems().setAll(state.rows());
            outlineList.getSelectionModel().clearSelection();
            outlineList.getItems().setAll(state.outline());
        } finally {
            updating = false;
        }
        if (state.rows().isEmpty()) {
            showPlaceholder(I18n.t(state.scope() == state.tree().root() ? "XsltBlockView.empty-stylesheet"
                    : "XsltBlockView.empty-template"));
        } else {
            showPlaceholder(null);
        }
        showOutline();
        markSelected();
        shownAncestors = null;
        updateScopeLine();
        Platform.runLater(this::updateScopeLine); // the list lays out the new rows first
    }

    private void fold(BlockRow row, boolean fold) {
        if (!row.foldable()) {
            return;
        }
        if (fold && selected != null && start(selected) != start(row.block())
                && row.block().range().contains(start(selected))) {
            chosen(row.block()); // the selection would disappear with the rows
        }
        state.setFolded(row, fold);
        fill();
    }

    private void rowChosen(int index) {
        if (updating || index < 0 || index >= state.rows().size()) {
            return;
        }
        chosen(state.rows().get(index).block());
        markOutline();
    }

    private void chosen(XsltBlock block) {
        selected = block;
        showCurrent();
        showStepper();
        if (!stale) {
            onBlockSelected.accept(block);
        }
    }

    private void select(OptionalInt row, XsltBlock block, boolean byUser) {
        if (byUser && row.isPresent()) {
            chosen(block);
        } else {
            selected = block;
            showStepper();
        }
        if (!list.getItems().equals(state.rows()) || scopeBox.getValue() == null
                || scopeBox.getValue().start() != start(state.scope())) {
            fill();
        } else {
            markSelected();
        }
        row.ifPresentOrElse(this::scrollTo, () -> scrollTo(0));
    }

    /** Selects the row of the selected block, without reporting it. */
    private void markSelected() {
        OptionalInt row = selected == null ? OptionalInt.empty() : state.rowOf(selected);
        updating = true;
        try {
            if (row.isPresent()) {
                list.getSelectionModel().clearAndSelect(row.getAsInt());
                list.getFocusModel().focus(row.getAsInt());
            } else {
                list.getSelectionModel().clearSelection();
            }
        } finally {
            updating = false;
        }
        markOutline();
        Platform.runLater(this::showCurrent); // the cells take over the new rows first
    }

    private void markOutline() {
        updating = true;
        try {
            XsltBlockRows.OutlineEntry current = selected == null ? null : state.outline().stream()
                    .filter(e -> start(e.block()) <= start(selected))
                    .max(Comparator.comparingInt(e -> start(e.block()))).orElse(null);
            if (current == null) {
                outlineList.getSelectionModel().clearSelection();
            } else {
                outlineList.getSelectionModel().select(state.outline().indexOf(current));
            }
        } finally {
            updating = false;
        }
    }

    private void onKey(KeyEvent event) {
        if (!stale && editing.onKey(event)) {
            event.consume();
            return;
        }
        int index = list.getSelectionModel().getSelectedIndex();
        if (index < 0 || event.isShortcutDown() || event.isAltDown() || event.isShiftDown()) {
            return;
        }
        BlockRow row = state.rows().get(index);
        switch (event.getCode()) {
            case LEFT -> {
                if (row.foldable() && !row.folded()) {
                    fold(row, true);
                } else {
                    state.parentRow(index).ifPresent(this::goTo);
                }
            }
            case RIGHT -> {
                if (row.folded()) {
                    fold(row, false);
                } else if (row.foldable()) {
                    goTo(index + 1);
                }
            }
            default -> {
                return;
            }
        }
        event.consume();
    }

    private void goTo(int index) {
        list.getSelectionModel().clearAndSelect(index);
        list.getFocusModel().focus(index);
        scrollTo(index);
    }

    /** Scrolls only as far as needed: a visible row stays where it is, another one gets some rows above it. */
    private void scrollTo(int index) {
        if (flow != null && flow.getFirstVisibleCell() != null && flow.getLastVisibleCell() != null
                && index >= flow.getFirstVisibleCell().getIndex() && index < flow.getLastVisibleCell().getIndex()) {
            return;
        }
        list.scrollTo(Math.max(0, index - 3));
    }

    // ----- header, outline, scope line ---------------------------------------

    private void scopeChosen(Scope choice) {
        if (updating || choice == null) {
            return;
        }
        state.scopes().stream().filter(s -> start(s) == choice.start()).findFirst().ifPresent(scope -> {
            state.setScope(scope);
            goToScope();
        });
    }

    /** Selects the template itself; it has no row of its own. */
    private void goToScope() {
        chosen(state.scope());
        fill();
        list.scrollTo(0);
    }

    private Scope choice(XsltBlock scope) {
        return new Scope(start(scope), title(scope));
    }

    private String title(XsltBlock scope) {
        if (scope == state.tree().root()) {
            return I18n.t("XsltBlockView.stylesheet");
        }
        String title = scope.attribute("name").or(() -> scope.attribute("match")).map(XsltBlock.Attr::value)
                .orElse(scope.name()).strip().replaceAll("\\s+", " ");
        String shown = title.length() > MAX_SCOPE_TITLE ? title.substring(0, MAX_SCOPE_TITLE - 1) + "…" : title;
        return scope.attribute("mode").map(m -> shown + " · " + m.value()).orElse(shown);
    }

    /** How the start tag names the template: {@code match="Fund" mode="summary"}. */
    private String source(XsltBlock scope) {
        if (scope == state.tree().root()) {
            return "";
        }
        List<String> parts = new ArrayList<>();
        for (String name : List.of("name", "match", "mode", "priority")) {
            scope.attribute(name).ifPresent(a -> parts.add(name + "=\"" + a.value().replaceAll("\\s+", " ") + '"'));
        }
        return String.join(" ", parts);
    }

    private void showOutline() {
        boolean titles = !state.outline().isEmpty();
        outlineSection.setVisible(titles);
        outlineSection.setManaged(titles);
        boolean any = titles || inputTree.input() != null;
        outlineToggle.setDisable(!any);
        boolean shown = any && outlineToggle.isSelected() && getWidth() >= OUTLINE_FROM_WIDTH;
        outlinePane.setVisible(shown);
        outlinePane.setManaged(shown);
    }

    private void followScrolling() {
        flow = list.lookup(".virtual-flow") instanceof VirtualFlow<?> found ? found : null;
        if (flow != null) {
            flow.positionProperty().addListener((obs, before, now) -> updateScopeLine());
        }
    }

    /** From the scroll position: the cells still stand for the rows shown before until the next layout. */
    int firstVisibleRow() {
        if (flow == null) {
            return 0;
        }
        double hidden = list.getItems().size() * list.getFixedCellSize() - flow.getHeight();
        return hidden <= 0 ? 0 : (int) (flow.getPosition() * hidden / list.getFixedCellSize() + 0.01);
    }

    /** Shows the scope and the rows around the first visible one, each as a link. */
    private void updateScopeLine() {
        if (state.tree() == null) {
            return;
        }
        List<Integer> ancestors = new ArrayList<>();
        int first = Math.min(firstVisibleRow(), state.rows().size() - 1);
        for (OptionalInt up = first < 0 ? OptionalInt.empty() : state.parentRow(first); up.isPresent();
                up = state.parentRow(up.getAsInt())) {
            ancestors.addFirst(up.getAsInt());
        }
        if (ancestors.equals(shownAncestors)) {
            return;
        }
        shownAncestors = ancestors;
        scopeLine.getChildren().setAll(link(title(state.scope()), this::goToScope));
        for (int index : ancestors) {
            Label separator = new Label("›");
            separator.setMinWidth(USE_PREF_SIZE);
            separator.getStyleClass().add("fxt-blocks-scope-separator");
            BlockRow row = state.rows().get(index);
            String title = row.parts().isEmpty() ? row.label() : row.label() + " " + row.parts().getFirst().label();
            scopeLine.getChildren().addAll(separator, link(title.strip(), () -> goTo(index)));
        }
        scopeLine.getChildren().getLast().getStyleClass().add("fxt-blocks-scope-current");
    }

    private Hyperlink link(String title, Runnable action) {
        Hyperlink link = new Hyperlink(title);
        link.setMinWidth(0);
        link.setOnAction(e -> {
            action.run();
            list.requestFocus();
        });
        return XsltBlockCell.withTooltip(link, title);
    }

    private void showPlaceholder(String text) {
        placeholder.setVisible(text != null);
        placeholder.setManaged(text != null);
        placeholderText.setText(text);
        addTemplate.setVisible(text != null && !stale && state.scope() == state.tree().root());
        list.setVisible(text == null);
    }

    private void showError(XsltBlockTree.ParseError error) {
        errorBar.setVisible(error != null);
        errorBar.setManaged(error != null);
        if (error != null) {
            errorLine = error.line();
            errorText.setText(error.message());
            errorLink.setText(I18n.t("XsltBlockView.line", Integer.toString(error.line())));
        }
    }

    @FXML
    public void onShowError() {
        onShowLine.accept(errorLine);
    }

    // ----- problems ---------------------------------------------------------

    /** One mark per row: the worst level and all messages. A folded row stands for the rows it hides. */
    private void updateMarks() {
        Map<Integer, XsltBlockCell.Mark> found = new HashMap<>();
        if (!stale && state.tree() != null) {
            for (ValidationProblem problem : problems) {
                if (problem.line() < 1) {
                    continue;
                }
                state.tree().blockAt(offsetOf(state.tree().text(), problem.line(), problem.column()))
                        .map(state::rowOf).filter(OptionalInt::isPresent)
                        .ifPresent(row -> found.merge(start(state.rows().get(row.getAsInt()).block()),
                                new XsltBlockCell.Mark(problem.level(), problem.message()), XsltBlockView::both));
            }
        }
        marks = found;
    }

    private static XsltBlockCell.Mark both(XsltBlockCell.Mark a, XsltBlockCell.Mark b) {
        return new XsltBlockCell.Mark(a.level().compareTo(b.level()) <= 0 ? a.level() : b.level(),
                a.message() + "\n" + b.message());
    }

    /** The offset of a place; without a column, or one behind the line, the first character that is no white space. */
    private static int offsetOf(String text, int line, int column) {
        int start = 0;
        for (int i = 1; i < line; i++) {
            int next = text.indexOf('\n', start);
            if (next < 0) {
                break;
            }
            start = next + 1;
        }
        int end = text.indexOf('\n', start);
        end = end < 0 ? text.length() : end;
        if (column > 0 && start + column - 1 < end) {
            return start + column - 1;
        }
        while (start < end - 1 && Character.isWhitespace(text.charAt(start))) {
            start++;
        }
        return start;
    }

    // ----- search -------------------------------------------------------------

    @Override
    public boolean find(String text, boolean forward) {
        List<XsltBlock> hits = hits(text);
        if (hits.isEmpty()) {
            return false;
        }
        int from = selected == null ? -1 : start(selected);
        XsltBlock next;
        if (forward) {
            next = hits.stream().filter(b -> start(b) > from).findFirst().orElse(hits.getFirst());
        } else {
            next = hits.reversed().stream().filter(b -> start(b) < from).findFirst().orElse(hits.getLast());
        }
        select(state.reveal(next), next, true);
        return true;
    }

    @Override
    public int findAll(String text) {
        List<XsltBlock> hits = hits(text);
        if (!hits.isEmpty()) {
            select(state.reveal(hits.getFirst()), hits.getFirst(), true);
        }
        return hits.size();
    }

    @Override
    public int countMatches(String text) {
        return hits(text).size();
    }

    @Override
    public void clearSearch() {
        // nothing is kept: every search reads the blocks of the current text
    }

    /** The blocks with {@code text} in their name, an attribute or their own text, in document order. */
    private List<XsltBlock> hits(String text) {
        List<XsltBlock> hits = new ArrayList<>();
        if (text != null && !text.isEmpty() && !stale && state.tree() != null) {
            collect(state.tree().root(), text.toLowerCase(Locale.ROOT), hits);
        }
        return hits;
    }

    private void collect(XsltBlock block, String text, List<XsltBlock> hits) {
        boolean own = !block.isElement() || block.kind() == BlockKind.CODE;
        if (own ? contains(block.range().of(state.tree().text()), text)
                : contains(block.name(), text) || block.attributes().stream().anyMatch(a -> contains(a.value(), text))) {
            hits.add(block);
        }
        block.children().forEach(child -> collect(child, text, hits));
    }

    private static boolean contains(String value, String text) {
        return value.toLowerCase(Locale.ROOT).contains(text);
    }

    private static int start(XsltBlock block) {
        return block.range().start();
    }

    /** Test seam: the actions. */
    XsltBlockEditing editing() {
        return editing;
    }

    /** Test seam: dragging, which needs a mouse otherwise. */
    XsltBlockDragging dragging() {
        return dragging;
    }

    /** The rows. */
    ListView<BlockRow> list() {
        return list;
    }

    private static final class OutlineCell extends ListCell<XsltBlockRows.OutlineEntry> {

        OutlineCell() {
            getStyleClass().add("fxt-blocks-outline-cell");
            setPrefWidth(0);
        }

        @Override
        protected void updateItem(XsltBlockRows.OutlineEntry item, boolean empty) {
            super.updateItem(item, empty);
            setText(empty || item == null ? null : item.title());
            setTooltip(null);
            XsltBlockCell.withTooltip(this, getText());
        }
    }
}
