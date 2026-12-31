package org.fxt.freexmltoolkit.controls.shell.editor;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.BiConsumer;
import java.util.function.Function;

import javafx.scene.Node;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Control;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.Tooltip;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;

import org.fxt.freexmltoolkit.controls.icons.IconifyIcon;
import org.fxt.freexmltoolkit.controls.shell.editor.XsltBlockRowValues.RowValue;
import org.fxt.freexmltoolkit.i18n.I18n;
import org.fxt.freexmltoolkit.service.xslt.blocks.BlockKind;
import org.fxt.freexmltoolkit.service.xslt.blocks.BlockRow;
import org.fxt.freexmltoolkit.service.xslt.blocks.InlinePart;
import org.fxt.freexmltoolkit.service.xslt.blocks.XsltBlock;

/**
 * One row of the block view: guide lines, fold arrow, icon, label, chips and summary. The levels are no nested containers:
 * the row draws the guide lines and the tint of the loops around it itself.
 */
final class XsltBlockCell extends ListCell<BlockRow> {

    /** Indentation per level. */
    static final double INDENT = 18;
    private static final double LEFT = 6;
    private static final double ARROW = 18;
    /** Characters of a part that is not shortened, as long as there are not too many of them in a row. */
    private static final int SHORT_PART = 14;
    private static final int SHORT_PARTS = 30;
    /** The part of a row its value gets when it does not fit beside the rest. */
    private static final double VALUE_SHARE = 0.4;

    /** What the validation says about a row. */
    record Mark(ValidationProblem.Level level, String message) {
    }

    /** What the mouse does with the pieces of a row. */
    interface Actions {
        /** @param part the piece clicked, or {@code null} for the words in front */
        void edit(BlockRow row, InlinePart part);

        void select(BlockRow row, InlinePart part);
    }

    private static final javafx.css.PseudoClass CURRENT = javafx.css.PseudoClass.getPseudoClass("current");

    private final Function<BlockRow, Mark> marks;
    private final Function<BlockRow, RowValue> values;
    private final Actions actions;
    /** The nodes of the parts of the row, in their order. */
    private final List<Label> partNodes = new ArrayList<>();
    private Label labelNode;
    private final Guides guides = new Guides();
    private final HBox line = new HBox();
    private final StackPane arrow = new StackPane();
    private final IconifyIcon arrowIcon = new IconifyIcon();
    private final StackPane tile = new StackPane();
    private final IconifyIcon tileIcon = new IconifyIcon();
    private final Tooltip tileTip = new Tooltip();
    /** What the nodes show: a list updates its cells far more often than their rows change. */
    private BlockRow shownRow;
    private Mark shownMark;
    private RowValue shownValue = RowValue.NONE;
    /** The example value, at the right edge. */
    private final Label value = new Label();
    private final Pane row = new Pane(guides, line, value) {
        @Override
        protected void layoutChildren() {
            guides.resizeRelocate(0, 0, getWidth(), getHeight());
            double x = LEFT + depth() * INDENT;
            double available = Math.max(0, getWidth() - x);
            double wide = value.isVisible() ? Math.min(Math.ceil(value.prefWidth(-1)),
                    Math.max(available * VALUE_SHARE, available - Math.ceil(line.prefWidth(-1)))) : 0;
            line.resizeRelocate(x, 0, available - wide, getHeight());
            value.resizeRelocate(getWidth() - wide, 0, wide, getHeight());
        }
    };

    /**
     * @param onFold told when the user clicks the arrow: the row and whether it is to be folded
     * @param marks  the problem to show in a row, or {@code null}
     * @param values the example value of a row
     */
    XsltBlockCell(BiConsumer<BlockRow, Boolean> onFold, Function<BlockRow, Mark> marks,
                  Function<BlockRow, RowValue> values, Actions actions) {
        this.marks = marks;
        this.values = values;
        value.getStyleClass().add("fxt-block-example");
        value.setMouseTransparent(true);
        this.actions = actions;
        getStyleClass().add("fxt-block-cell");
        setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
        setPrefWidth(0); // as wide as the list: long rows end in an ellipsis instead of a horizontal scroll bar
        line.getStyleClass().add("fxt-block-line");
        arrowIcon.setIconSize(11);
        arrow.getChildren().add(arrowIcon);
        arrow.getStyleClass().add("fxt-block-arrow");
        fixWidth(arrow, ARROW);
        tileIcon.setIconSize(13);
        tile.getChildren().add(tileIcon);
        fixWidth(tile, 20);
        tile.setMaxHeight(20);
        Tooltip.install(tile, tileTip);
        arrow.addEventFilter(MouseEvent.MOUSE_PRESSED, e -> {
            BlockRow item = getItem();
            if (e.getButton() == MouseButton.PRIMARY && item != null && item.foldable()) {
                onFold.accept(item, !item.folded());
                e.consume();
            }
        });
    }

    private static void fixWidth(Region region, double width) {
        region.setMinWidth(width);
        region.setPrefWidth(width);
        region.setMaxWidth(width);
    }

    /** @return where the icon of a row starts */
    static double contentX(BlockRow row) {
        return LEFT + row.depth() * INDENT + ARROW + 4;
    }

    private int depth() {
        return getItem() == null ? 0 : getItem().depth();
    }

    @Override
    protected void updateItem(BlockRow item, boolean empty) {
        super.updateItem(item, empty);
        if (empty || item == null) {
            setGraphic(null);
            setAccessibleText(null);
            shownRow = null;
            return;
        }
        Mark mark = marks.apply(item);
        RowValue example = values.apply(item);
        if (item == shownRow && Objects.equals(mark, shownMark) && example.equals(shownValue)) {
            return;
        }
        shownRow = item;
        shownMark = mark;
        shownValue = example;
        value.setText(example.text());
        value.setVisible(!example.text().isEmpty());
        arrowIcon.setIconLiteral(item.folded() ? "bi-chevron-right" : "bi-chevron-down");
        arrow.setVisible(item.foldable());
        XsltBlock shown = item.inner();
        tileIcon.setIconLiteral(icon(item));
        tile.getStyleClass().setAll("fxt-block-tile", "fxt-block-" + family(shown.kind()));
        tileTip.setText(instructionNames(item));

        partNodes.clear();
        labelNode = null;
        List<Node> nodes = new ArrayList<>();
        nodes.add(arrow);
        nodes.add(tile);
        if (!item.label().isEmpty()) {
            Label label = label(item.label(), shown.kind() == BlockKind.COMMENT ? "fxt-block-summary"
                    : isCode(shown.kind()) ? "fxt-block-name" : "fxt-block-word");
            label.setMinWidth(Region.USE_PREF_SIZE);
            onMouse(label, item, null);
            labelNode = label;
            nodes.add(label);
        }
        int shortText = 0;
        for (InlinePart part : item.parts()) {
            if (part.kind() == InlinePart.Kind.SORT) {
                nodes.add(label(I18n.t("XsltBlockView.sorted-by"), "fxt-block-summary"));
            }
            Label node = part(part);
            onMouse(node, item, part);
            if (part.label().length() <= SHORT_PART && shortText + part.label().length() <= SHORT_PARTS) {
                shortText += part.label().length();
                node.setMinWidth(Region.USE_PREF_SIZE); // the long ones give way first
            }
            partNodes.add(node);
            nodes.add(node);
        }
        if (!item.summary().isEmpty()) {
            nodes.add(withTooltip(label(item.summary(), "fxt-block-summary"), item.summary()));
        }
        if (!example.warning().isEmpty()) {
            nodes.add(warning(example.warning()));
        }
        if (mark != null) {
            nodes.add(markIcon(mark));
        }
        line.getChildren().setAll(nodes);
        guides.show(item);
        row.requestLayout();
        setGraphic(row);
        setAccessibleText(accessibleText(item, mark, example));
    }

    @Override
    protected void layoutChildren() {
        super.layoutChildren();
        if (getGraphic() == row) {
            row.resizeRelocate(0, 0, getWidth(), getHeight());
        }
    }

    /** A click selects the piece, a double-click edits it; the row itself is selected by the list before. */
    private void onMouse(Label node, BlockRow item, InlinePart part) {
        node.setOnMouseClicked(e -> {
            boolean plain = !e.isShortcutDown() && !e.isShiftDown();
            if (e.getButton() == MouseButton.PRIMARY && plain && e.getClickCount() == 2) {
                actions.edit(item, part);
            } else if (e.getButton() == MouseButton.PRIMARY && plain && part != null && e.isStillSincePress()) {
                actions.select(item, part);
            }
        });
        if (part != null) {
            node.setOnContextMenuRequested(e -> actions.select(item, part)); // before the list opens its menu
        }
    }

    /** Outlines the pieces that belong to the selected block when it only is a part of this row. */
    void showCurrent(XsltBlock selected) {
        BlockRow item = getItem();
        for (int i = 0; item != null && i < partNodes.size(); i++) {
            XsltBlock block = item.parts().get(i).block();
            partNodes.get(i).pseudoClassStateChanged(CURRENT, isSelected() && selected != null
                    && !block.equals(item.block()) && block.equals(selected));
        }
    }

    /** @return the node that shows a part of the row, or with -1 the words in front; {@code null} when there is none */
    Node node(int part) {
        return part < 0 ? labelNode : part < partNodes.size() ? partNodes.get(part) : null;
    }

    // ----- parts ------------------------------------------------------------

    private static Label label(String text, String styleClass) {
        Label label = new Label(oneLine(text));
        label.getStyleClass().add(styleClass);
        return label;
    }

    private static Label part(InlinePart part) {
        Label label = switch (part.kind()) {
            case TEXT -> label(part.label(), "fxt-block-text");
            case LABEL -> label(part.label(), "fxt-block-summary");
            case ELEMENT -> label(part.label(), "fxt-block-inline-element");
            case EXPRESSION -> chip(part, part.block().kind() == BlockKind.APPLY
                    || part.block().kind() == BlockKind.CALL ? "flow" : "value", null);
            case GROUP_KEY -> chip(part, "flow", "bi-collection");
            case CASE -> chip(part, "flow", null);
            case SORT -> chip(part, "neutral", "bi-sort-down");
            case FORMAT -> chip(part, "neutral", "bi-hash");
        };
        return withTooltip(label, part.text());
    }

    /** The full text on hover, whether it was shortened or is cut by a narrow view; made when the mouse gets there. */
    static <T extends Control> T withTooltip(T control, String text) {
        control.setOnMouseEntered(e -> {
            if (control.getTooltip() == null) {
                control.setTooltip(new Tooltip(text));
            }
        });
        return control;
    }

    private static Label chip(InlinePart part, String family, String icon) {
        Label chip = label(part.label(), "fxt-block-chip");
        chip.getStyleClass().add("fxt-block-" + family);
        if (icon != null) {
            IconifyIcon graphic = new IconifyIcon(icon);
            graphic.setIconSize(11);
            chip.setGraphic(graphic);
        }
        return chip;
    }

    private static Label warning(String text) {
        IconifyIcon icon = new IconifyIcon("bi-exclamation-triangle");
        icon.setIconSize(12);
        Label warning = label(text, "fxt-block-warning");
        warning.setGraphic(icon);
        warning.setMinWidth(Region.USE_PREF_SIZE);
        return warning;
    }

    private static Node markIcon(Mark mark) {
        String level = mark.level().name().toLowerCase(java.util.Locale.ROOT);
        IconifyIcon icon = new IconifyIcon(switch (mark.level()) {
            case ERROR -> "bi-x-circle";
            case WARNING -> "bi-exclamation-triangle";
            case INFO -> "bi-info-circle";
        });
        icon.setIconSize(13);
        StackPane holder = new StackPane(icon);
        holder.getStyleClass().addAll("fxt-block-mark", "fxt-block-mark-" + level);
        Tooltip.install(holder, new Tooltip(mark.message()));
        return holder;
    }

    private static String oneLine(String text) {
        return text.replaceAll("\\s*[\\r\\n]\\s*", " ");
    }

    // ----- what a block looks like -------------------------------------------

    private static boolean isCode(BlockKind kind) {
        return switch (kind) {
            case ELEMENT, VARIABLE, PARAM, ATTRIBUTE, KEY, CONTAINER, CODE, TEMPLATE, FUNCTION -> true;
            default -> false;
        };
    }

    /** @return the colour family of the design: output, value, flow, variable or neutral */
    static String family(BlockKind kind) {
        return switch (kind) {
            case ELEMENT, TEXT, ATTRIBUTE -> "output";
            case VALUE -> "value";
            case TEMPLATE, FUNCTION, LOOP, GROUP, CONDITION, CHOICE, BRANCH, APPLY, CALL -> "flow";
            case VARIABLE, PARAM, KEY -> "variable";
            case STYLESHEET, CONTAINER, COMMENT, PART, CODE -> "neutral";
        };
    }

    private static String icon(BlockRow row) {
        XsltBlock block = row.inner();
        return switch (block.kind()) {
            case ELEMENT -> block.localName().equals("table") ? "bi-table" : "bi-code-slash";
            case TEXT -> "bi-fonts";
            case ATTRIBUTE -> "bi-at";
            case VALUE -> "bi-braces";
            case LOOP -> "bi-repeat";
            case GROUP -> "bi-collection";
            case CONDITION, CHOICE, BRANCH -> "bi-signpost-split";
            case TEMPLATE, FUNCTION, APPLY, CALL -> "bi-puzzle";
            case VARIABLE -> "bi-box";
            case PARAM -> "bi-sliders";
            case KEY -> "bi-key";
            case CONTAINER, PART, STYLESHEET -> "bi-braces-asterisk";
            case COMMENT -> "bi-chat-left-text";
            case CODE -> "bi-terminal";
        };
    }

    /** The names as written, for people who know XSLT: {@code td › xsl:value-of}. */
    private static String instructionNames(BlockRow row) {
        List<String> names = new ArrayList<>();
        for (XsltBlock block : row.chain()) {
            names.add(switch (block.name()) {
                case XsltBlock.TEXT_NAME -> I18n.t("XsltBlockView.kind.text");
                case XsltBlock.COMMENT_NAME -> I18n.t("XsltBlockView.kind.comment");
                default -> block.name();
            });
        }
        return String.join(" › ", names);
    }

    private static String accessibleText(BlockRow row, Mark mark, RowValue example) {
        StringBuilder text = new StringBuilder(row.label().isEmpty() ? instructionNames(row) : row.label());
        row.parts().forEach(p -> text.append(' ')
                .append(p.kind() == InlinePart.Kind.SORT ? I18n.t("XsltBlockView.sorted-by") + " " : "")
                .append(oneLine(p.text())));
        if (!row.summary().isEmpty()) {
            text.append(", ").append(row.summary());
        }
        if (!example.text().isEmpty()) {
            text.append(", ").append(I18n.t("XsltBlockView.values.accessible", example.text()));
        }
        if (!example.warning().isEmpty()) {
            text.append(", ").append(example.warning());
        }
        if (row.foldable()) {
            text.append(", ").append(I18n.t(row.folded() ? "XsltBlockView.folded" : "XsltBlockView.unfolded"));
        }
        if (mark != null) {
            text.append(", ").append(mark.message());
        }
        return text.append(", ").append(I18n.t("XsltBlockView.level", row.depth() + 1)).toString();
    }

    /** The lines of the levels above the row and the tint inside loops. */
    private static final class Guides extends Pane {
        private final Region tint = new Region();
        private final List<Region> lines = new ArrayList<>();
        private int depth;
        private List<Integer> loops = List.of();

        Guides() {
            tint.getStyleClass().add("fxt-block-loop-tint");
            getChildren().add(tint);
            setMouseTransparent(true);
        }

        void show(BlockRow row) {
            depth = row.depth();
            loops = row.loopDepths();
            tint.setVisible(!loops.isEmpty());
            while (lines.size() < depth) {
                Region guide = new Region();
                lines.add(guide);
                getChildren().add(guide);
            }
            for (int i = 0; i < lines.size(); i++) {
                lines.get(i).setVisible(i < depth);
                lines.get(i).getStyleClass().setAll(loops.contains(i) ? "fxt-block-guide-loop" : "fxt-block-guide");
            }
            requestLayout();
        }

        @Override
        protected void layoutChildren() {
            if (!loops.isEmpty()) {
                tint.resizeRelocate(0, 0, getWidth(), getHeight());
            }
            for (int i = 0; i < depth; i++) {
                lines.get(i).resizeRelocate(x(i), 0, loops.contains(i) ? 2 : 1, getHeight());
            }
        }

        /** Below the middle of the arrow of the row a level belongs to. */
        private static double x(int level) {
            return Math.floor(LEFT + level * INDENT + ARROW / 2);
        }
    }
}
