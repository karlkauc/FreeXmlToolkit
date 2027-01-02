package org.fxt.freexmltoolkit.controls.shell.editor;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import java.util.regex.Pattern;

import javafx.collections.FXCollections;
import javafx.css.PseudoClass;
import javafx.event.ActionEvent;
import javafx.fxml.FXML;
import javafx.scene.Node;
import javafx.scene.TraversalDirection;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.MenuButton;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

import org.fxmisc.richtext.CodeArea;
import org.fxt.freexmltoolkit.controls.icons.IconifyIcon;
import org.fxt.freexmltoolkit.controls.shared.XPathSyntaxHighlighter;
import org.fxt.freexmltoolkit.controls.shell.FxmlColumns;
import org.fxt.freexmltoolkit.controls.shell.FxmlViews;
import org.fxt.freexmltoolkit.controls.v2.editor.intellisense.XPathIntelliSenseEngine;
import org.fxt.freexmltoolkit.debugger.ExpressionCheck;
import org.fxt.freexmltoolkit.i18n.I18n;
import org.fxt.freexmltoolkit.service.xslt.blocks.BlockKind;
import org.fxt.freexmltoolkit.service.xslt.blocks.XsltBlock;
import org.fxt.freexmltoolkit.service.xslt.blocks.XsltBlockEdits;
import org.fxt.freexmltoolkit.service.xslt.blocks.XsltBlockField;
import org.fxt.freexmltoolkit.service.xslt.blocks.XsltBlockField.Form;
import org.fxt.freexmltoolkit.service.xslt.blocks.XsltBlockTree;
import org.fxt.freexmltoolkit.service.xslt.blocks.expression.DecimalFormats;
import org.fxt.freexmltoolkit.service.xslt.blocks.expression.ExpressionScope;
import org.fxt.freexmltoolkit.service.xslt.blocks.expression.ExpressionStep.ReplaceEmpty;
import org.fxt.freexmltoolkit.service.xslt.blocks.input.InputStructure;
import org.fxt.freexmltoolkit.service.xslt.blocks.values.ExampleValues;
import org.fxt.freexmltoolkit.service.xslt.blocks.values.StepValues;
import org.fxt.freexmltoolkit.util.DialogHelper;

/**
 * Builds the expression of a value from steps and shows after every step what it gives with the example input; who knows
 * XPath writes it as text instead. The result is one edit of the stylesheet, with the decimal formats the expression needs.
 */
final class ExpressionBuilderDialog extends Dialog<XsltBlockEdits.Edit> {

    private static final Pattern WITH_EXPONENT = Pattern.compile("-?\\d(\\.\\d+)?E-?\\d+");

    /**
     * What the dialog takes from its surroundings.
     *
     * @param input       the example input; asked on the FX thread
     * @param stylesheet  where the stylesheet lies, or {@code null}
     * @param structure   gives the structure of the input, or {@code null} without one
     * @param chooseInput lets the user choose another input
     * @param unchanged   whether the stylesheet still has the text the dialog was opened with
     */
    record Environment(Supplier<Optional<XsltBlockValues.Input>> input, Path stylesheet, Supplier<InputStructure> structure,
                       Runnable chooseInput, BooleanSupplier unchanged) {
    }

    /** How good the expression is. */
    private enum Level { GOOD, NEUTRAL, WARNING, ERROR }

    @FXML private VBox content;
    @FXML private Label heading;
    @FXML private ToggleGroup modes;
    @FXML private ToggleButton stepsToggle;
    @FXML private ToggleButton textToggle;
    @FXML private ScrollPane stepsScroll;
    @FXML private StackPane expressionBox;
    @FXML private Label notice;
    @FXML private TableView<StepValues.Row> table;
    @FXML private TableColumn<StepValues.Row, String> nameColumn;
    @FXML private TableColumn<StepValues.Row, String> sourceColumn;
    @FXML private TableColumn<StepValues.Row, String> resultColumn;
    @FXML private Label tablePlaceholder;
    @FXML private IconifyIcon statusIcon;
    @FXML private ProgressIndicator progress;
    @FXML private Label status;
    @FXML private Hyperlink offer;

    private final XsltBlockTree tree;
    private final XsltBlockField field;
    private final Environment environment;
    private final Form kind;
    private final ExpressionForm form;
    /** The form of a value and of a selection; {@code null} for a condition. */
    private final ExpressionStepsPane steps;
    private final ExpressionStepRuns runs;
    private final CodeArea area = new CodeArea();
    private final XPathIntelliSenseEngine completion;
    private final Button apply;
    private Runnable offered = () -> { };
    /** What is wrong with the expression as it stands, or empty. */
    private String mistake = "";
    /** The user was told what is wrong and may apply it all the same. */
    private boolean warned;
    private boolean updating;

    /** @param value the expression to start with, which may be one typed and not written yet */
    ExpressionBuilderDialog(XsltBlockTree tree, XsltBlockField field, String value, Environment environment) {
        this.tree = tree;
        this.field = field;
        this.environment = environment;
        DialogHelper.prepare(this);
        setTitle(I18n.t("ExpressionBuilder.title"));
        setResizable(true);
        ButtonType applyType = new ButtonType(I18n.t("ExpressionBuilder.apply"), ButtonBar.ButtonData.OK_DONE);
        getDialogPane().getButtonTypes().addAll(applyType, ButtonType.CANCEL);
        getDialogPane().setContent(FxmlViews.loadContent(this, "/pages/dialogs/ExpressionBuilderDialog.fxml"));
        apply = (Button) getDialogPane().lookupButton(applyType);
        apply.setId("xslt-expr-apply");
        heading.setText(I18n.t("ExpressionBuilder.heading", subject(tree, field)));

        XsltBlock block = field.block();
        XsltBlock context = field.isEvaluatedInPlace() ? parentOf(tree, block) : block;
        kind = field.form().orElse(Form.VALUE);
        ExpressionPlaces places = new ExpressionPlaces(tree, context, environment.structure());
        steps = kind == Form.CONDITION ? null : new ExpressionStepsPane(ExpressionScope.of(tree, block),
                DecimalFormats.of(tree), places, kind == Form.SELECTION, this::stepsChanged);
        form = steps == null ? new ConditionRowsPane(places, List::of, true, this::stepsChanged) : steps;
        stepsScroll.setContent(form.node());
        runs = new ExpressionStepRuns(tree, block, field.isEvaluatedInPlace(), environment.input(), environment.stylesheet(),
                this::showValues);

        area.setId("xslt-expr-text-area");
        area.getStyleClass().addAll("fxt-xpath-field", "fxt-query-input", "fxt-expr-area");
        area.setWrapText(true);
        area.setAccessibleText(I18n.t("XsltBlockEditing.field.expression"));
        expressionBox.getChildren().add(area);
        completion = new XPathIntelliSenseEngine(area, false);
        area.textProperty().addListener((obs, before, now) -> {
            if (area.getLength() > 0) {
                area.setStyleSpans(0, XPathSyntaxHighlighter.computeHighlighting(now));
            }
            if (!updating) {
                changed();
            }
        });
        modes.selectedToggleProperty().addListener((obs, before, now) -> {
            if (now == null) {
                before.setSelected(true); // one of them is always chosen
            } else {
                showMode();
            }
        });
        FxmlColumns.text(nameColumn, row -> row.name().isBlank() ? Integer.toString(row.position())
                : row.name().replaceAll("\\s+", " "));
        FxmlColumns.text(sourceColumn, row -> valueText(row, 0));
        FxmlColumns.text(resultColumn, row -> resultText(row));
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        table.getSelectionModel().selectedItemProperty().addListener((obs, before, now) -> showPass());

        apply.addEventFilter(ActionEvent.ACTION, e -> {
            if (!mayApply()) {
                e.consume();
            }
        });
        apply.setTooltip(new Tooltip(I18n.t("ExpressionBuilder.apply.tip")));
        installKeys();
        setResultConverter(button -> button == applyType ? edit() : null);
        setOnCloseRequest(e -> {
            runs.stop();
            completion.dispose();
        });
        form.show(value);
        showExpression(value);
        showMode();
        changed();
        setOnShown(e -> form.focusStart());
    }

    /** Everything works without the mouse: Enter presses the button it is on, Ctrl+Enter applies. */
    private void installKeys() {
        boolean[] held = new boolean[1]; // a key that is held down must not pass the warning
        getDialogPane().addEventFilter(KeyEvent.KEY_PRESSED, e -> {
            if (e.getCode() == KeyCode.ENTER && e.isShortcutDown()) {
                if (!held[0]) {
                    held[0] = true;
                    apply.fire();
                }
                e.consume();
            }
        });
        getDialogPane().addEventFilter(KeyEvent.KEY_RELEASED, e -> held[0] = false);
        content.addEventHandler(KeyEvent.KEY_PRESSED, e -> {
            if (e.getCode() != KeyCode.ENTER || e.isShiftDown() || e.isAltDown()) {
                return;
            }
            switch (content.getScene().getFocusOwner()) {
                case MenuButton menu -> menu.show();
                case ButtonBase button -> button.fire();
                case ComboBox<?> box -> box.show();
                case null, default -> {
                    return; // as usual: applies
                }
            }
            e.consume();
        });
        area.addEventFilter(KeyEvent.KEY_PRESSED, e -> {
            if (e.getCode() == KeyCode.TAB && !e.isConsumed()) { // not the one that takes a suggestion
                area.requestFocusTraversal(e.isShiftDown() ? TraversalDirection.PREVIOUS : TraversalDirection.NEXT);
                e.consume();
            }
        });
    }

    /** @return what the expression belongs to, such as a variable or the element around a value */
    private static String subject(XsltBlockTree tree, XsltBlockField field) {
        XsltBlock block = field.block();
        String name = block.attribute("name").map(XsltBlock.Attr::value).orElse("");
        if (!name.isEmpty() && (block.kind() == BlockKind.VARIABLE || block.kind() == BlockKind.PARAM)) {
            return "$" + name;
        }
        if (!name.isEmpty()) {
            return name;
        }
        switch (field.form().orElse(Form.VALUE)) {
            case CONDITION -> {
                return I18n.t("ExpressionBuilder.subject.condition");
            }
            case SELECTION -> {
                return I18n.t(block.kind() == BlockKind.APPLY ? "ExpressionBuilder.subject.apply"
                        : block.kind() == BlockKind.LOOP ? "ExpressionBuilder.subject.loop" : "ExpressionBuilder.subject.groups");
            }
            default -> {
                // named by what it belongs to
            }
        }
        List<XsltBlock> path = tree.path(block);
        if (block.kind() == BlockKind.PART || block.kind() == BlockKind.GROUP) {
            return I18n.t(block.kind() == BlockKind.GROUP ? "ExpressionBuilder.subject.group" : "ExpressionBuilder.subject.sort");
        }
        for (int i = path.size() - 2; i >= 0; i--) {
            if (path.get(i).kind() == BlockKind.ELEMENT) {
                return "<" + path.get(i).name() + ">";
            }
            if (path.get(i).kind() == BlockKind.ATTRIBUTE) {
                return "@" + path.get(i).attribute("name").map(XsltBlock.Attr::value).orElse("");
            }
        }
        return I18n.t("ExpressionBuilder.subject.value");
    }

    private static XsltBlock parentOf(XsltBlockTree tree, XsltBlock block) {
        List<XsltBlock> path = tree.path(block);
        return path.size() < 2 ? block : path.get(path.size() - 2);
    }

    // ----- the expression -----------------------------------------------------------

    private void showMode() {
        boolean text = textToggle.isSelected();
        if (!text) {
            form.show(area.getText());
        }
        setShown(stepsScroll, !text);
        area.setEditable(text);
        area.setFocusTraversable(text);
        completion.setEnabled(text);
        expressionBox.pseudoClassStateChanged(EDITABLE, text);
        if (text) {
            area.requestFocus();
        }
        changed(); // the steps of a text that was typed are others
    }

    private static final PseudoClass EDITABLE = PseudoClass.getPseudoClass("editable");

    private void stepsChanged() {
        showExpression(form.text());
        changed();
    }

    private void showExpression(String text) {
        updating = true;
        area.replaceText(text);
        updating = false;
    }

    private String expression() {
        return area.getText();
    }

    private void changed() {
        if (textToggle.isSelected()) {
            form.show(expression());
        }
        mistake = "";
        warned = false;
        apply.setText(I18n.t("ExpressionBuilder.apply"));
        List<DecimalFormats.Format> missing = missingFormats();
        notice.setText(missing.isEmpty() ? null : I18n.t("ExpressionBuilder.adds-format", missing.stream()
                .map(DecimalFormats.Format::name).collect(java.util.stream.Collectors.joining(", "))));
        setShown(notice, !missing.isEmpty());
        sayRunning();
        runs.want(new ExpressionStepRuns.Wanted(form.probes(), missing));
    }

    private static void setShown(Node node, boolean shown) {
        node.setVisible(shown);
        node.setManaged(shown);
    }

    // ----- the values ------------------------------------------------------------------

    private void showValues(ExpressionStepRuns.State state, String input, ExpressionStepRuns.Wanted wanted, StepValues values) {
        if (state == ExpressionStepRuns.State.RUNNING) {
            return; // the last values stay until there are others
        }
        int pass = table.getSelectionModel().getSelectedIndex();
        boolean old = values == null;
        mistake = old ? "" : values.mistake();
        sourceColumn.setText(form.sourceTitle());
        sourceColumn.setVisible(wanted.expressions().size() > 1);
        table.setItems(FXCollections.observableArrayList(old ? List.of() : values.rows()));
        table.refresh();
        if (!table.getItems().isEmpty()) {
            table.getSelectionModel().select(pass < 0 || pass >= table.getItems().size() ? 0 : pass);
        }
        showPass();
        switch (state) {
            case LIMIT -> say(Level.WARNING, I18n.t("ExpressionBuilder.status.limit"), null, null);
            case UNREADABLE -> say(Level.WARNING, I18n.t("XsltBlockView.values.unreadable", input), null, null);
            default -> {
                if (!mistake.isEmpty()) {
                    sayMistake(values);
                } else if (state == ExpressionStepRuns.State.TOO_LARGE) {
                    say(Level.NEUTRAL, I18n.t("XsltBlockView.values.too-large", input), null, null);
                } else if (state == ExpressionStepRuns.State.NO_PLACE) {
                    say(Level.NEUTRAL, I18n.t("ExpressionBuilder.status.no-place"), null, null);
                } else if (state == ExpressionStepRuns.State.NO_INPUT) {
                    say(Level.NEUTRAL, I18n.t("ExpressionBuilder.status.no-input"), I18n.t("ExpressionBuilder.choose-input"), () -> {
                        environment.chooseInput().run();
                        changed();
                    });
                } else {
                    judge(values);
                }
            }
        }
        tablePlaceholder.setText(status.getText());
    }

    private void sayMistake(StepValues values) {
        boolean nothing = expression().isBlank();
        say(Level.ERROR, nothing ? I18n.t("ExpressionBuilder.status.nothing")
                : I18n.t("ExpressionBuilder.status.mistake", form.nameOf(values.usable()), values.mistake()), null, null);
    }

    /** Says what the run tells about the expression: the most serious thing first. */
    private void judge(StepValues values) {
        List<StepValues.Result> results = values.results();
        if (values.status() == ExampleValues.Status.FAILED && values.rows().isEmpty()) {
            say(Level.ERROR, I18n.t("ExpressionBuilder.status.stylesheet", values.message()), null, null);
            return;
        }
        int total = results.isEmpty() ? 0 : results.getLast().tally().evaluated() + results.getLast().failed();
        if (total == 0) {
            say(Level.NEUTRAL, I18n.t("ExpressionBuilder.status.never"), null, null);
            return;
        }
        if (kind == Form.CONDITION) {
            judgeCondition(values, total);
            return;
        }
        for (int i = 0; i < results.size(); i++) {
            int at = i;
            StepValues.Row wrong = values.rows().stream().filter(r -> r.values().get(at).error() != null
                    || r.values().get(at).isNotANumber()).findFirst().orElse(null);
            if (results.get(i).failed() > 0 || wrong != null) {
                StepValues.StepValue value = wrong == null ? null : wrong.values().get(i);
                boolean replace = i > 0 && value != null && wrong.values().get(i - 1).items() < 2
                        && wrong.values().get(i - 1).error() == null && wrong.values().get(i - 1).text().isBlank()
                        && !(steps.value().steps().get(i - 1) instanceof ReplaceEmpty);
                String text = value != null && value.error() == null ? I18n.t("ExpressionBuilder.status.nan", form.nameOf(i))
                        : I18n.t("ExpressionBuilder.status.error", form.nameOf(i), results.get(i).failed(), total,
                                value == null ? "" : value.error());
                say(Level.ERROR, text, replace ? I18n.t("ExpressionBuilder.offer.replace-empty") : null,
                        // what follows needs a number
                        () -> inSteps(() -> steps.insert(at, new ReplaceEmpty("0"))));
                return;
            }
        }
        if (values.status() == ExampleValues.Status.LIMIT) {
            say(Level.WARNING, I18n.t("ExpressionBuilder.status.limit"), null, null);
            return;
        }
        int last = results.size() - 1;
        int empty = results.getLast().tally().empty();
        if (kind == Form.SELECTION) {
            judgeSelection(values, total, empty);
            return;
        }
        if (values.rows().stream().anyMatch(r -> WITH_EXPONENT.matcher(r.values().get(last).text()).matches())) {
            say(Level.WARNING, I18n.t("ExpressionBuilder.status.exponent"), I18n.t("ExpressionBuilder.offer.format-number"),
                    () -> inSteps(() -> steps.addFormatNumber(last)));
            return;
        }
        if (empty > 0) {
            say(Level.WARNING, empty == total ? I18n.t("ExpressionBuilder.status.all-empty")
                    : I18n.t("ExpressionBuilder.status.empty", empty, total), null, null);
        } else {
            say(Level.GOOD, total == 1 ? I18n.t("ExpressionBuilder.status.valid-one")
                    : I18n.t("ExpressionBuilder.status.valid", total), null, null);
        }
    }

    /** An error in one row does not matter as long as the whole condition gives an answer: a row before it may guard it. */
    private void judgeCondition(StepValues values, int total) {
        StepValues.Result whole = values.results().getLast();
        if (whole.failed() > 0) {
            int last = values.results().size() - 1;
            StepValues.Row row = values.rows().stream().filter(r -> r.values().get(last).error() != null).findFirst()
                    .orElse(null);
            int at = last;
            for (int i = last; row != null && i >= 0; i--) {
                at = row.values().get(i).error() != null ? i : at;
            }
            say(Level.ERROR, I18n.t("ExpressionBuilder.status.error", form.nameOf(at), whole.failed(), total,
                    row == null ? "" : row.values().get(at).error()), null, null);
            return;
        }
        if (values.status() == ExampleValues.Status.LIMIT) {
            say(Level.WARNING, I18n.t("ExpressionBuilder.status.limit"), null, null);
            return;
        }
        int holds = total - whole.tally().empty();
        say(Level.GOOD, total == 1 ? I18n.t(holds == 1 ? "ConditionRows.holds" : "ConditionRows.holds-not")
                : I18n.t("ConditionRows.holds-in", holds, total), null, null);
    }

    private void judgeSelection(StepValues values, int total, int nothing) {
        if (nothing > 0) {
            say(Level.WARNING, nothing == total ? I18n.t("ExpressionBuilder.status.finds-nothing")
                    : I18n.t("ExpressionBuilder.status.finds-nothing-in", nothing, total), null, null);
        } else if (total == 1 && !values.rows().isEmpty()) {
            say(Level.GOOD, I18n.t("ExpressionBuilder.status.finds", values.rows().getFirst().values().getLast().items()),
                    null, null);
        } else {
            say(Level.GOOD, I18n.t("ExpressionBuilder.status.finds-in-all", total), null, null);
        }
    }

    private List<DecimalFormats.Format> missingFormats() {
        return steps == null ? List.of() : steps.missingFormats(expression());
    }

    /** @param link what can be done about it, or {@code null}; only with the steps shown */
    private void say(Level level, String text, String link, Runnable action) {
        setShown(progress, false);
        setShown(statusIcon, true);
        status.setText(text);
        apply.setAccessibleHelp(text);
        table.setAccessibleHelp(text);
        for (Level each : Level.values()) {
            PseudoClass is = PseudoClass.getPseudoClass(each.name().toLowerCase(java.util.Locale.ROOT));
            status.pseudoClassStateChanged(is, each == level);
            statusIcon.pseudoClassStateChanged(is, each == level);
        }
        statusIcon.setIconLiteral(switch (level) {
            case GOOD -> "bi-check-circle-fill";
            case NEUTRAL -> "bi-info-circle";
            case WARNING, ERROR -> "bi-exclamation-triangle";
        });
        offered = action == null ? () -> { } : action;
        offer.setText(link);
        setShown(offer, link != null);
    }

    /** What was said about the last expression does not hold for this one. */
    private void sayRunning() {
        say(Level.NEUTRAL, I18n.t("XsltBlockView.values.running"), null, null);
        setShown(progress, true);
        setShown(statusIcon, false);
    }

    /** Says why it is not applied; values that arrive now would hide it. */
    private boolean refuse(String reason) {
        runs.stop();
        say(Level.ERROR, reason, null, null);
        return false;
    }

    @FXML
    public void onOffer() {
        offered.run();
    }

    private void inSteps(Runnable change) {
        stepsToggle.setSelected(true);
        change.run();
    }

    private void showPass() {
        StepValues.Row row = table.getSelectionModel().getSelectedItem();
        if (row == null) {
            form.showValues(List.of(), List.of());
            return;
        }
        List<Integer> most = new ArrayList<>();
        for (int i = 0; i < row.values().size(); i++) {
            int at = i;
            most.add(table.getItems().stream().mapToInt(r -> r.values().get(at).items()).max().orElse(1));
        }
        form.showValues(row.values(), most);
    }

    private static String valueText(StepValues.Row row, int step) {
        return step < row.values().size() ? ExpressionStepsPane.text(row.values().get(step), 200) : "";
    }

    private String resultText(StepValues.Row row) {
        return kind == Form.CONDITION ? ConditionRowsPane.holds(row.values().getLast())
                : valueText(row, row.values().size() - 1);
    }

    // ----- applying ----------------------------------------------------------------------

    /** An expression with a mistake can be applied, but only when the user was told. */
    private boolean mayApply() {
        if (!environment.unchanged().getAsBoolean()) {
            return refuse(I18n.t("ExpressionBuilder.status.changed"));
        }
        Optional<String> blocked = field.blocked(tree, expression());
        if (blocked.isPresent()) {
            return refuse(blocked.get());
        }
        String syntax = expression().isBlank() ? I18n.t("ExpressionBuilder.status.nothing")
                : ExpressionCheck.checkXPath(expression());
        String wrong = syntax != null ? syntax : mistake;
        if (!wrong.isEmpty() && !warned) {
            warned = true;
            apply.setText(I18n.t("ExpressionBuilder.apply-anyway"));
            return refuse(I18n.t("ExpressionBuilder.status.warning", wrong));
        }
        return true;
    }

    private XsltBlockEdits.Edit edit() {
        return DecimalFormats.of(tree).declare(field.edit(tree, expression()), missingFormats());
    }

    /** Test seam: the input for the expression as text. */
    CodeArea area() {
        return area;
    }
}
