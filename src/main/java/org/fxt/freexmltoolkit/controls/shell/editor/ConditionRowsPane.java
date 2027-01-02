package org.fxt.freexmltoolkit.controls.shell.editor;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Supplier;

import javafx.fxml.FXML;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.util.StringConverter;

import org.fxt.freexmltoolkit.controls.icons.IconifyIcon;
import org.fxt.freexmltoolkit.controls.shell.FxmlViews;
import org.fxt.freexmltoolkit.i18n.I18n;
import org.fxt.freexmltoolkit.service.xslt.blocks.expression.ConditionCatalog;
import org.fxt.freexmltoolkit.service.xslt.blocks.expression.ConditionCatalog.Choice;
import org.fxt.freexmltoolkit.service.xslt.blocks.expression.ConditionExpression;
import org.fxt.freexmltoolkit.service.xslt.blocks.expression.ConditionExpression.Formula;
import org.fxt.freexmltoolkit.service.xslt.blocks.expression.ConditionExpression.Group;
import org.fxt.freexmltoolkit.service.xslt.blocks.expression.ConditionExpression.Item;
import org.fxt.freexmltoolkit.service.xslt.blocks.expression.ConditionExpression.Operator;
import org.fxt.freexmltoolkit.service.xslt.blocks.expression.ConditionExpression.Test;
import org.fxt.freexmltoolkit.service.xslt.blocks.expression.ConditionExpression.Word;
import org.fxt.freexmltoolkit.service.xslt.blocks.values.StepValues;

/** A condition as rows of field, comparison and value, joined by "all" or "any". A row can be a group of rows. */
final class ConditionRowsPane extends VBox implements ExpressionForm {

    private static final int MAX_VALUE = 24;

    /** A row that has values of its own. */
    private final class RowView {
        private final Label result = new Label();
        private final int index;
        /** Offers the values of the field again, which are known only once the input was read. */
        private Runnable offer = () -> { };
        /** What the row starts with; it tells a screen reader what the row gives. */
        private Node start;

        RowView(int index) {
            this.index = index;
            result.setId(id("result", index));
            result.getStyleClass().add("fxt-expr-step-value");
            result.setMinWidth(0);
            result.setPrefWidth(120);
        }

        /** @param value what the field holds, or {@code null} for a row without one; @param holds whether the row holds */
        void show(StepValues.StepValue value, StepValues.StepValue holds) {
            offer.run();
            if (holds == null) {
                result.setText("");
                result.setTooltip(null);
                start.setAccessibleHelp(null);
                result.pseudoClassStateChanged(ExpressionStepsPane.PROBLEM, false);
                return;
            }
            String text = value == null ? "" : ExpressionStepsPane.text(value, MAX_VALUE) + " → ";
            result.setText(text + holds(holds));
            result.setTooltip(new Tooltip(holds.error() == null ? result.getText() : holds.error()));
            start.setAccessibleHelp(result.getTooltip().getText());
            result.pseudoClassStateChanged(ExpressionStepsPane.PROBLEM, holds.error() != null);
        }
    }

    @FXML private ComboBox<Word> wordChoice;
    @FXML private VBox rowsBox;
    @FXML private VBox picker;
    @FXML private Button addRow;
    @FXML private Button addGroup;

    private final ExpressionPlaces places;
    private final Supplier<List<String>> within;
    private final Runnable changed;
    /** The number of the row this group stands in, or empty. */
    private final String outer;
    /** Shows the value of every row; not in a filter, where a row is asked once per item. */
    private final boolean withValues;
    private ConditionExpression condition = ConditionExpression.read("true()");
    private final List<RowView> views = new ArrayList<>();
    private final List<ConditionRowsPane> groups = new ArrayList<>();
    private boolean updating;

    /**
     * @param within  what the condition is a filter of; empty when it stands on its own
     * @param changed told when the user changed something
     */
    ConditionRowsPane(ExpressionPlaces places, Supplier<List<String>> within, boolean withValues, Runnable changed) {
        this(places, within, withValues, changed, "");
    }

    private ConditionRowsPane(ExpressionPlaces places, Supplier<List<String>> within, boolean withValues, Runnable changed,
                              String outer) {
        this.places = places;
        this.within = within;
        this.withValues = withValues;
        this.changed = changed;
        this.outer = outer;
        FxmlViews.load(this, "/pages/views/ConditionRowsPane.fxml");
        String suffix = outer.isEmpty() ? "" : "-" + outer;
        wordChoice.setId("xslt-cond-word" + suffix);
        picker.setId("xslt-cond-picker" + suffix);
        addRow.setId("xslt-cond-add" + suffix);
        addGroup.setId("xslt-cond-add-group" + suffix);
        if (!outer.isEmpty()) {
            getStyleClass().add("fxt-cond-group");
            ExpressionPlaces.setShown(addGroup, false); // one level of groups
        }
        wordChoice.getItems().setAll(Word.values());
        wordChoice.setConverter(converter(w -> I18n.t("ConditionRows.word." + w.name().toLowerCase(Locale.ROOT))));
        wordChoice.valueProperty().addListener((obs, before, now) -> {
            if (!updating && now != null) {
                set(condition.withWord(now));
            }
        });
    }

    private String id(String part, int index) {
        return "xslt-cond-" + part + "-" + (outer.isEmpty() ? "" : outer + "-") + index;
    }

    /** @return the name of a part for a screen reader, with the row it stands in */
    private String named(String key, int index) {
        String number = outer.isEmpty() ? Integer.toString(index + 1) : Integer.parseInt(outer) + 1 + "." + (index + 1);
        return I18n.t("ConditionRows.part", I18n.t("ConditionRows.row", number), I18n.t(key));
    }

    // ----- the form ---------------------------------------------------------------

    @Override
    public Node node() {
        return this;
    }

    @Override
    public void show(String expression) {
        show(ConditionExpression.read(expression));
    }

    @Override
    public void focusStart() {
        rowsBox.lookup(".text-field").requestFocus();
    }

    private void show(ConditionExpression expression) {
        condition = expression;
        showRows();
    }

    @Override
    public String text() {
        return condition.text();
    }

    /** Two for every row with a field, one for a formula, the same for the rows of a group; then the whole condition. */
    @Override
    public List<String> probes() {
        List<String> probes = new ArrayList<>();
        condition.items().forEach(item -> probes(item, probes));
        probes.add(ConditionCatalog.probe(text()));
        return probes;
    }

    private static void probes(Item item, List<String> probes) {
        switch (item) {
            case Test test -> {
                probes.add(test.left());
                probes.add(ConditionCatalog.probe(ConditionExpression.of(Word.ALL, test).text()));
            }
            case Formula formula -> probes.add(ConditionCatalog.probe(formula.text()));
            case Group group -> group.rows().items().forEach(inner -> probes(inner, probes));
        }
    }

    private static int count(Item item) {
        List<String> probes = new ArrayList<>();
        probes(item, probes);
        return probes.size();
    }

    @Override
    public String nameOf(int probe) {
        int at = 0;
        for (int i = 0; i < condition.items().size(); i++) {
            at += count(condition.items().get(i));
            if (probe < at) {
                return I18n.t("ConditionRows.row", i + 1);
            }
        }
        return I18n.t("ExpressionBuilder.subject.condition");
    }

    @Override
    public String sourceTitle() {
        Item first = condition.items().getFirst();
        while (first instanceof Group group) {
            first = group.rows().items().getFirst();
        }
        return first instanceof Test test ? test.left() : nameOf(0);
    }

    @Override
    public void showValues(List<StepValues.StepValue> now, List<Integer> most) {
        showValues(now, 0);
    }

    private int showValues(List<StepValues.StepValue> now, int from) {
        int at = from;
        for (RowView view : views) {
            boolean field = condition.items().get(view.index) instanceof Test;
            StepValues.StepValue value = field && at < now.size() ? now.get(at) : null;
            at += field ? 1 : 0;
            if (condition.items().get(view.index) instanceof Group) {
                at = groups.stream().filter(g -> g.outer.equals(Integer.toString(view.index))).findFirst().orElseThrow()
                        .showValues(now, at);
            } else {
                view.show(value, at < now.size() ? now.get(at) : null);
                at++;
            }
        }
        return at;
    }

    /** @return whether a condition held in a pass, in words; see {@link ConditionCatalog#probe} */
    static String holds(StepValues.StepValue value) {
        return I18n.t(value.error() != null ? "ExpressionBuilder.value.error"
                : value.text().isEmpty() ? "ConditionRows.no" : "ConditionRows.yes");
    }

    // ----- rows ----------------------------------------------------------------------

    /** Changes the rows without showing them again, so that the field that is typed in stays. */
    private void update(int index, Item item) {
        condition = condition.with(index, item);
        changed.run();
    }

    private void set(ConditionExpression now) {
        condition = now;
        showRows();
        changed.run();
    }

    private void showRows() {
        updating = true;
        wordChoice.setValue(condition.word());
        ExpressionPlaces.setShown(wordChoice, condition.items().size() > 1);
        updating = false;
        ExpressionPlaces.setShown(picker, false);
        views.clear();
        groups.clear();
        List<Node> rows = new ArrayList<>();
        for (int i = 0; i < condition.items().size(); i++) {
            rows.add(row(i, condition.items().get(i)));
        }
        rowsBox.getChildren().setAll(rows);
    }

    private Node row(int index, Item item) {
        RowView view = new RowView(index);
        views.add(view);
        HBox row = new HBox(6);
        row.setAlignment(Pos.CENTER_LEFT);
        switch (item) {
            case Test test -> row.getChildren().addAll(test(index, test, view));
            case Formula formula -> {
                TextField text = field("formula", index, formula.text());
                text.textProperty().addListener((obs, before, now) -> update(index, new Formula(now)));
                view.start = text;
                row.getChildren().addAll(new Label(I18n.t("ExpressionBuilder.step.formula")), text);
                HBox.setHgrow(text, Priority.ALWAYS);
            }
            case Group group -> {
                ConditionRowsPane[] pane = new ConditionRowsPane[1];
                pane[0] = new ConditionRowsPane(places, within, withValues,
                        () -> update(index, new Group(pane[0].condition)), Integer.toString(index));
                pane[0].show(group.rows());
                groups.add(pane[0]);
                HBox.setHgrow(pane[0], Priority.ALWAYS);
                row.setAlignment(Pos.TOP_LEFT);
                row.getChildren().add(pane[0]);
            }
        }
        if (withValues && !(item instanceof Group)) {
            row.getChildren().add(view.result);
        }
        row.getChildren().add(remove(index));
        return row;
    }

    private List<Node> test(int index, Test first, RowView view) {
        Test[] now = {first};
        TextField left = field("left", index, first.left());
        view.start = left;
        left.setPrefWidth(210);
        left.setMinWidth(90);
        Button pick = icon("pick", index, "bi-search", "ConditionRows.pick");
        pick.setOnAction(e -> places.pick(picker, within.get(), left::setText, left));
        List<Node> nodes = new ArrayList<>(List.of(left, pick, operator(index, now)));
        ExpressionArgumentField right = first.right() == null ? null : value(index, now);
        if (right != null) {
            view.offer = () -> right.offer(places.values(within.get(), now[0].left()));
            view.offer.run();
            HBox.setHgrow(right, Priority.ALWAYS);
            nodes.add(right);
        } else {
            HBox space = new HBox();
            HBox.setHgrow(space, Priority.ALWAYS);
            nodes.add(space);
        }
        left.textProperty().addListener((obs, before, text) -> {
            now[0] = new Test(text.strip(), now[0].operator(), now[0].right(), now[0].negated());
            view.offer.run();
            update(index, now[0]);
        });
        return nodes;
    }

    private ExpressionArgumentField value(int index, Test[] now) {
        Operator operator = now[0].operator();
        return new ExpressionArgumentField(id("value", index), named("ConditionRows.value", index), now[0].right(),
                new ExpressionArgumentField.Style(a -> ConditionCatalog.typed(operator, a),
                        t -> ConditionCatalog.argument(operator, t),
                        operator == Operator.ONE_OF ? ConditionCatalog::toggled : (typed, chosen) -> chosen), right -> {
                    now[0] = new Test(now[0].left(), operator, right, now[0].negated());
                    update(index, now[0]);
                });
    }

    private ComboBox<Choice> operator(int index, Test[] now) {
        ComboBox<Choice> box = new ComboBox<>();
        Choice current = new Choice(now[0].operator(), now[0].negated());
        box.setId(id("operator", index));
        box.getStyleClass().add("fxt-neutral-combo");
        box.setAccessibleText(named("ConditionRows.operator", index));
        box.setMinWidth(USE_PREF_SIZE);
        if (!ConditionCatalog.CHOICES.contains(current)) {
            box.getItems().add(current);
        }
        box.getItems().addAll(ConditionCatalog.CHOICES);
        box.setConverter(converter(ConditionRowsPane::title));
        box.setValue(current);
        box.valueProperty().addListener((obs, before, choice) -> {
            if (choice != null) {
                set(condition.with(index, ConditionCatalog.change(now[0], choice)));
                rowsBox.lookup("#" + id("operator", index)).requestFocus();
            }
        });
        return box;
    }

    private static String title(Choice choice) {
        String key = "ConditionRows.is." + choice.operator().name().toLowerCase(Locale.ROOT).replace('_', '-');
        return !choice.negated() ? I18n.t(key) : I18n.or(key + ".not", I18n.t("ConditionRows.is.not", I18n.t(key)));
    }

    private static <T> StringConverter<T> converter(java.util.function.Function<T, String> text) {
        return new StringConverter<>() {
            @Override
            public String toString(T item) {
                return item == null ? "" : text.apply(item);
            }

            @Override
            public T fromString(String typed) {
                return null;
            }
        };
    }

    private TextField field(String part, int index, String text) {
        TextField field = new TextField(text);
        field.setId(id(part, index));
        field.getStyleClass().add("fxt-expr-input");
        field.setAccessibleText(named("ConditionRows." + part, index));
        return field;
    }

    private Button icon(String part, int index, String literal, String text) {
        IconifyIcon icon = new IconifyIcon(literal);
        icon.setIconSize(13);
        Button button = new Button(null, icon);
        button.setId(id(part, index));
        button.getStyleClass().addAll("fxt-block-palette-button", "fxt-cond-icon");
        button.setMinWidth(USE_PREF_SIZE);
        button.setTooltip(new Tooltip(I18n.t(text)));
        button.setAccessibleText(named(text, index));
        return button;
    }

    private Button remove(int index) {
        Button button = icon("remove", index, "bi-trash", "ConditionRows.remove");
        button.setDisable(condition.items().size() == 1); // a condition needs a row
        button.setOnAction(e -> {
            set(condition.remove(index));
            addRow.requestFocus();
        });
        return button;
    }

    // ----- adding ----------------------------------------------------------------------

    @FXML
    public void onAddRow() {
        set(condition.insert(condition.items().size(), ConditionCatalog.newRow()));
        Node left = rowsBox.lookup("#" + id("left", condition.items().size() - 1));
        ExpressionPlaces.reveal(addRow);
        left.requestFocus();
    }

    @FXML
    public void onAddGroup() {
        set(condition.insert(condition.items().size(), ConditionCatalog.newGroup(condition.word())));
        ExpressionPlaces.reveal(addRow);
        groups.getLast().rowsBox.lookup(".text-field").requestFocus();
    }
}
