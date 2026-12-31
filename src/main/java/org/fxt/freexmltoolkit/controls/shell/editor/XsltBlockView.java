package org.fxt.freexmltoolkit.controls.shell.editor;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.OptionalInt;
import java.util.function.Consumer;
import java.util.function.IntConsumer;

import javafx.application.Platform;
import javafx.beans.binding.Bindings;
import javafx.fxml.FXML;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.skin.VirtualFlow;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.util.StringConverter;

import org.fxt.freexmltoolkit.controls.shared.utilities.XmlSearchTarget;
import org.fxt.freexmltoolkit.controls.shell.FxmlViews;
import org.fxt.freexmltoolkit.controls.theme.DensityScaler;
import org.fxt.freexmltoolkit.i18n.I18n;
import org.fxt.freexmltoolkit.service.xslt.blocks.BlockKind;
import org.fxt.freexmltoolkit.service.xslt.blocks.BlockRow;
import org.fxt.freexmltoolkit.service.xslt.blocks.XsltBlock;
import org.fxt.freexmltoolkit.service.xslt.blocks.XsltBlockRows;
import org.fxt.freexmltoolkit.service.xslt.blocks.XsltBlockTree;
import org.fxt.freexmltoolkit.service.xslt.blocks.XsltBlockViewState;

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
    @FXML private ListView<XsltBlockRows.OutlineEntry> outlineList;
    @FXML private HBox scopeLine;
    @FXML private ListView<BlockRow> list;
    @FXML private VBox placeholder;
    @FXML private Label placeholderText;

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

    /** A choice of the template selector. */
    private record Scope(int start, String title) {
    }

    /** @param onSwitch told {@code false} when the user chooses the grid */
    XsltBlockView(Consumer<Boolean> onSwitch) {
        FxmlViews.load(this, "/pages/views/XsltBlockView.fxml");
        header.getChildren().addFirst(new XsltGraphicSwitch(true, onSwitch));
        header.setMinWidth(0);
        list.setFixedCellSize(Math.max(MIN_ROW_HEIGHT, Math.rint(ROW_HEIGHT * DensityScaler.factor())));
        list.setCellFactory(view -> new XsltBlockCell(this::fold, row -> marks.get(start(row.block()))));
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
        outlineToggle.setSelected(XsltGraphicPreferences.outlineShown());
        outlineToggle.selectedProperty().addListener((obs, before, now) -> {
            XsltGraphicPreferences.saveOutlineShown(now);
            showOutline();
        });
        widthProperty().addListener((obs, before, now) -> showOutline());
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
     * Shows the blocks of the current text. Scope, folded rows, selection and scroll position stay. Without blocks (the
     * text is malformed) the last ones stay, greyed.
     */
    void show(XsltBlockTree tree) {
        boolean blank = tree.text().isBlank();
        stale = tree.root() == null;
        showError(blank ? null : tree.error());
        if (stale) {
            list.pseudoClassStateChanged(STALE, true);
            if (blank) {
                clear();
            }
            if (state.tree() == null) {
                showPlaceholder(I18n.t(blank ? "XsltBlockView.empty-document" : "XsltBlockView.no-blocks"));
            }
            return;
        }
        list.pseudoClassStateChanged(STALE, false);
        XsltBlockTree before = state.tree();
        XsltBlock selectedBefore = selected;
        int top = firstVisibleRow();
        XsltBlock topBlock = top > 0 && top < state.rows().size() ? state.rows().get(top).block() : null;
        state.show(tree);
        selected = again(before, selectedBefore);
        fill();
        XsltBlock topNow = again(before, topBlock);
        OptionalInt topRow = topNow == null ? OptionalInt.empty() : state.rowOf(topNow);
        if (topRow.isPresent() && topRow.getAsInt() != top) {
            list.scrollTo(topRow.getAsInt());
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
        if (!stale) {
            onBlockSelected.accept(block);
        }
    }

    private void select(OptionalInt row, XsltBlock block, boolean byUser) {
        if (byUser && row.isPresent()) {
            chosen(block);
        } else {
            selected = block;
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
        boolean any = !state.outline().isEmpty();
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
    private int firstVisibleRow() {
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

    /** Test seam: the rows. */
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
