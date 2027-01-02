package org.fxt.freexmltoolkit.controls.shell.editor;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import javafx.fxml.FXML;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

import org.fxt.freexmltoolkit.controls.icons.IconifyIcon;
import org.fxt.freexmltoolkit.controls.shell.FxmlViews;
import org.fxt.freexmltoolkit.controls.v2.editor.intellisense.xpath.XPathFunctionLibrary;
import org.fxt.freexmltoolkit.i18n.I18n;
import org.fxt.freexmltoolkit.service.xslt.blocks.expression.DecimalFormats;
import org.fxt.freexmltoolkit.service.xslt.blocks.expression.ExpressionScope;
import org.fxt.freexmltoolkit.service.xslt.blocks.expression.ExpressionStep;
import org.fxt.freexmltoolkit.service.xslt.blocks.expression.ExpressionStep.Change;
import org.fxt.freexmltoolkit.service.xslt.blocks.expression.ExpressionStep.Source;
import org.fxt.freexmltoolkit.service.xslt.blocks.expression.StepCatalog;
import org.fxt.freexmltoolkit.service.xslt.blocks.expression.StepCatalog.Offer;
import org.fxt.freexmltoolkit.service.xslt.blocks.expression.ValueExpression;
import org.fxt.freexmltoolkit.service.xslt.blocks.values.StepValues;

/** The chain of steps in the expression builder: choosing, adding, changing and removing them. */
final class ExpressionStepsPane extends VBox implements ExpressionForm, ExpressionStepFields.Context {

    private static final int MAX_VALUE = 40;

    /** A function in the list of all. */
    private record FunctionItem(String name, String description, ExpressionScope.Function own) {
    }

    /** One step of the chain with the value under it. */
    private final class Card extends HBox {

        private final ToggleButton button = new ToggleButton();
        private final Label title = new Label();
        private final Label detail = new Label();
        private final IconifyIcon icon = new IconifyIcon("bi-braces");
        private final Label result = new Label();

        Card(int index) {
            super(8);
            icon.setIconSize(14);
            StackPane tile = new StackPane(icon);
            tile.getStyleClass().addAll("fxt-block-tile", index == 0 ? "fxt-block-value" : "fxt-block-neutral");
            title.getStyleClass().add("fxt-expr-step-title");
            detail.getStyleClass().add("fxt-expr-step-detail");
            VBox words = new VBox(1, title, detail);
            words.setMaxWidth(220);
            button.setGraphic(new HBox(8, tile, words));
            button.setId("xslt-expr-step-" + index);
            button.getStyleClass().add("fxt-expr-step");
            button.setToggleGroup(group);
            button.setOnAction(e -> select(index)); // a click on the chosen one keeps it chosen
            button.addEventFilter(KeyEvent.KEY_PRESSED, e -> onKey(e, index));
            result.setId("xslt-expr-value-" + index);
            result.getStyleClass().add("fxt-expr-step-value");
            result.setMaxWidth(240);
            VBox box = new VBox(4, button, result);
            box.setAlignment(javafx.geometry.Pos.TOP_CENTER);
            if (index > 0) {
                IconifyIcon arrow = new IconifyIcon("bi-arrow-right");
                arrow.setIconSize(16);
                StackPane between = new StackPane(arrow);
                between.getStyleClass().add("fxt-expr-arrow");
                getChildren().add(between);
            }
            getChildren().add(box);
        }

        void show(ExpressionStep step) {
            icon.setIconLiteral(ExpressionStepLabels.icon(step));
            title.setText(ExpressionStepLabels.title(step));
            String text = ExpressionStepLabels.detail(step).replaceAll("\\s+", " ");
            detail.setText(text);
            detail.setVisible(!text.isEmpty());
            detail.setManaged(!text.isEmpty());
            tell();
            button.setTooltip(text.length() < 28 ? null : new Tooltip(text));
        }

        /** Names the step for a screen reader, with what it gives. */
        private void tell() {
            button.setAccessibleText(Stream.of(title.getText(), detail.getText(), result.getText())
                    .filter(t -> t != null && !t.isEmpty()).collect(Collectors.joining(", ")));
        }
    }

    @FXML private FlowPane chain;
    @FXML private FlowPane offers;
    @FXML private VBox details;
    @FXML private Label detailsTitle;
    @FXML private Button removeButton;
    @FXML private VBox fieldsBox;
    @FXML private VBox picker;
    @FXML private VBox functionPicker;
    @FXML private TextField functionSearch;
    @FXML private ListView<FunctionItem> functionList;

    private final ToggleGroup group = new ToggleGroup();
    private final List<Card> cards = new ArrayList<>();
    private final Map<Offer, Button> offerButtons = new LinkedHashMap<>();
    private final MenuButton summaries = menu("summarize", "bi-collection", StepCatalog.SUMMARIES);
    private final Map<String, DecimalFormats.Format> added = new LinkedHashMap<>();
    private final ExpressionScope scope;
    private final DecimalFormats formats;
    private final ExpressionPlaces places;
    /** Whether it says what a loop works on, which is no single value. */
    private final boolean selection;
    private final Runnable changed;
    private ValueExpression value = ValueExpression.read(".");
    private int selected;
    private List<StepValues.StepValue> values = List.of();
    /** The most items a step gave in any pass. */
    private List<Integer> items = List.of();

    /**
     * @param selection whether it says what a loop, groups or templates work on
     * @param changed told when the user changed a step
     */
    ExpressionStepsPane(ExpressionScope scope, DecimalFormats formats, ExpressionPlaces places, boolean selection,
                        Runnable changed) {
        this.scope = scope;
        this.formats = formats;
        this.places = places;
        this.selection = selection;
        this.changed = changed;
        FxmlViews.load(this, "/pages/views/ExpressionStepsPane.fxml");
        for (Offer offer : selection ? List.of(Offer.WHERE, Offer.FIRST)
                : List.of(Offer.FORMAT_NUMBER, Offer.JOIN, Offer.REPLACE_EMPTY, Offer.CALCULATE, Offer.FORMAT_DATE,
                        Offer.LOOK_UP, Offer.FIRST_OF, Offer.WHERE)) {
            Button button = offerButton(ExpressionStepLabels.key(offer), ExpressionStepLabels.icon(offer),
                    ExpressionStepLabels.title(offer));
            button.setOnAction(e -> add(offer));
            offerButtons.put(offer, button);
        }
        offers.getChildren().addAll(offerButtons.values());
        Button all = offerButton("function", "bi-search", I18n.t("ExpressionBuilder.functions"));
        all.setOnAction(e -> showFunctions(!functionPicker.isVisible()));
        if (!selection) {
            offers.getChildren().addAll(summaries, menu("text-menu", "bi-fonts", StepCatalog.TEXTS));
        }
        offers.getChildren().add(all);
        functionSearch.textProperty().addListener((obs, before, now) -> fillFunctions());
        functionSearch.addEventHandler(KeyEvent.KEY_PRESSED, e -> {
            if (e.getCode() == KeyCode.DOWN) {
                functionList.requestFocus();
                functionList.getSelectionModel().selectFirst();
                e.consume();
            } else if (e.getCode() == KeyCode.ENTER) {
                functionList.getItems().stream().findFirst().ifPresent(this::add);
                e.consume();
            }
        });
        ExpressionPlaces.closeOnEscape(functionPicker, all);
        functionList.setCellFactory(list -> new FunctionCell());
        functionList.addEventHandler(KeyEvent.KEY_PRESSED, e -> {
            if (e.getCode() == KeyCode.ENTER) {
                Optional.ofNullable(functionList.getSelectionModel().getSelectedItem()).ifPresent(this::add);
                e.consume();
            }
        });
    }

    // ----- what is shown ---------------------------------------------------------

    @Override
    public Node node() {
        return this;
    }

    @Override
    public String text() {
        return value.text();
    }

    @Override
    public List<String> probes() {
        return value.results();
    }

    @Override
    public String nameOf(int probe) {
        return ExpressionStepLabels.title(value.steps().get(Math.min(probe, value.steps().size() - 1)));
    }

    @Override
    public String sourceTitle() {
        String detail = ExpressionStepLabels.detail(value.steps().getFirst());
        return detail.isEmpty() ? nameOf(0) : detail;
    }

    /** Shows an expression; its last step is chosen. */
    @Override
    public void show(String expression) {
        value = ValueExpression.read(expression);
        values = List.of();
        items = List.of();
        selected = value.steps().size() - 1;
        showChain();
    }

    @Override
    public void focusStart() {
        cards.get(selected).button.requestFocus();
    }

    ValueExpression value() {
        return value;
    }

    /** @return the formats used by the expression that the stylesheet does not declare */
    List<DecimalFormats.Format> missingFormats(String expression) {
        return formats.missing(added.values().stream().filter(f -> expression.contains("format-number")
                && (expression.contains("'" + f.name() + "'") || expression.contains("\"" + f.name() + "\""))).toList());
    }

    @Override
    public void showValues(List<StepValues.StepValue> now, List<Integer> most) {
        values = now;
        items = most;
        for (int i = 0; i < cards.size(); i++) {
            StepValues.StepValue given = i < now.size() ? now.get(i) : null;
            Label result = cards.get(i).result;
            result.setText(given == null ? "" : ExpressionStepsPane.text(given, MAX_VALUE));
            result.setTooltip(given == null || given.error() == null && given.text().length() < MAX_VALUE ? null
                    : new Tooltip(given.error() == null ? given.text() : given.error()));
            result.pseudoClassStateChanged(PROBLEM, given != null && (given.error() != null || given.isNotANumber()));
            cards.get(i).tell();
        }
        fieldsBox.getChildren().stream().filter(ExpressionStepFields.class::isInstance)
                .forEach(f -> ((ExpressionStepFields) f).offerValues());
        showOffers();
    }

    static final javafx.css.PseudoClass PROBLEM = javafx.css.PseudoClass.getPseudoClass("problem");

    /** @return the value as it is shown, in one line */
    static String text(StepValues.StepValue value, int length) {
        if (value.error() != null) {
            return I18n.t("ExpressionBuilder.value.error");
        }
        String text = value.text().replaceAll("\\s+", " ");
        if (text.isBlank() && value.items() < 2) {
            return I18n.t("XsltBlockView.values.empty");
        }
        String times = value.items() > 1 ? I18n.t("XsltBlockView.values.times", value.items()) + " " : "";
        return times + (text.length() > length ? text.substring(0, length) + "…" : text);
    }

    private void showChain() {
        cards.clear();
        for (int i = 0; i < value.steps().size(); i++) {
            cards.add(new Card(i));
        }
        chain.getChildren().setAll(cards);
        showCards();
        showValues(List.of(), List.of());
        select(selected);
    }

    private void showCards() {
        for (int i = 0; i < cards.size(); i++) {
            cards.get(i).show(value.steps().get(i));
        }
        detailsTitle.setText(ExpressionStepLabels.title(value.steps().get(selected)));
    }

    private void select(int index) {
        selected = index;
        cards.get(index).button.setSelected(true);
        ExpressionStep step = value.steps().get(index);
        detailsTitle.setText(ExpressionStepLabels.title(step));
        removeButton.setVisible(index > 0);
        hidePickers();
        fieldsBox.getChildren().setAll(new ExpressionStepFields(step, value.results().get(index), this));
        showOffers();
    }

    private void hidePickers() {
        setShown(picker, false);
        setShown(functionPicker, false);
    }

    private static void setShown(Node node, boolean shown) {
        node.setVisible(shown);
        node.setManaged(shown);
    }

    // ----- changes ------------------------------------------------------------------

    private void onKey(KeyEvent event, int index) {
        switch (event.getCode()) {
            case LEFT, RIGHT -> {
                int next = index + (event.getCode() == KeyCode.RIGHT ? 1 : -1);
                if (next >= 0 && next < cards.size()) {
                    select(next);
                    cards.get(next).button.requestFocus();
                }
                event.consume();
            }
            case DELETE, BACK_SPACE -> {
                if (index > 0) {
                    select(index);
                    onRemove();
                }
                event.consume();
            }
            case ENTER -> { // not the default button of the dialog
                select(index);
                focusFields();
                event.consume();
            }
            default -> {
                // not for the chain
            }
        }
    }

    @FXML
    public void onRemove() {
        value = value.remove(selected);
        selected--;
        showChain();
        changed.run();
        focusStart(); // the button is gone with the step
    }

    private void add(Offer offer) {
        String example = selected < values.size() && values.get(selected).error() == null ? values.get(selected).text() : "";
        Change change = StepCatalog.create(offer, scope, example, formats, I18n.locale().getLanguage().equals("de"));
        if (change instanceof ExpressionStep.FormatNumber) {
            char decimal = I18n.locale().getLanguage().equals("de") ? ',' : '.';
            DecimalFormats.Format format = formats.with(decimal, decimal == ',' ? '.' : ',');
            formats.missing(List.of(format)).forEach(f -> added.put(f.name(), f));
        }
        insert(selected + 1, change);
    }

    private void add(FunctionItem item) {
        insert(selected + 1, item.own() == null ? ExpressionStepFields.newCall(item.name()) : StepCatalog.call(item.own()));
    }

    /** Adds a step and chooses it, so that its fields can be filled in. */
    void insert(int index, Change change) {
        value = value.insert(index, change);
        selected = index;
        showChain();
        changed.run();
        focusFields();
    }

    private void focusFields() {
        Node field = fieldsBox.lookup("#xslt-expr-after"); // a unit stands behind more often than before
        field = field == null ? fieldsBox.lookup(".text-field") : field;
        field = field == null ? fieldsBox.lookup(".combo-box") : field;
        (field == null ? cards.get(selected).button : field).requestFocus();
    }

    /** Adds the step that formats a number behind another one. */
    void addFormatNumber(int behind) {
        selected = behind;
        add(Offer.FORMAT_NUMBER);
    }

    @Override
    public void changed(ExpressionStep step) {
        value = selected == 0 ? value.withSource((Source) step) : value.with(selected, (Change) step);
        showCards();
        changed.run();
    }

    @Override
    public void replaced(ExpressionStep step) {
        Node focused = getScene() == null ? null : getScene().getFocusOwner();
        changed(step);
        select(selected);
        // the fields are others now; the keyboard stays at the one it was in
        Node again = focused == null || focused.getId() == null ? null : fieldsBox.lookup("#" + focused.getId());
        if (again != null) {
            again.requestFocus();
        }
    }

    @Override
    public ExpressionScope scope() {
        return scope;
    }

    @Override
    public DecimalFormats formats() {
        return formats;
    }

    @Override
    public Map<String, DecimalFormats.Format> added() {
        return added;
    }

    // ----- what can be added ----------------------------------------------------------

    private static Button offerButton(String key, String icon, String title) {
        IconifyIcon graphic = new IconifyIcon(icon);
        graphic.setIconSize(13);
        Button button = new Button(title, graphic);
        button.setId("xslt-expr-add-" + key);
        button.getStyleClass().add("fxt-block-palette-button");
        return button;
    }

    private MenuButton menu(String key, String icon, List<Offer> steps) {
        IconifyIcon graphic = new IconifyIcon(icon);
        graphic.setIconSize(13);
        MenuButton menu = new MenuButton(I18n.t("ExpressionBuilder.menu." + key), graphic);
        menu.setId("xslt-expr-add-" + key);
        menu.getStyleClass().add("fxt-block-palette-button");
        for (Offer offer : steps) {
            IconifyIcon itemIcon = new IconifyIcon(ExpressionStepLabels.icon(offer));
            itemIcon.setIconSize(16);
            MenuItem item = new MenuItem(ExpressionStepLabels.title(offer), itemIcon);
            item.setId("xslt-expr-add-" + ExpressionStepLabels.key(offer));
            item.setOnAction(e -> add(offer));
            menu.getItems().add(item);
        }
        return menu;
    }

    /** What makes one value of several stands first where there are several. */
    private void showOffers() {
        int here = selected < items.size() ? items.get(selected) : 1;
        offerButtons.forEach((offer, button) -> {
            Optional<String> reason = StepCatalog.blocked(offer, scope, here);
            button.setDisable(reason.isPresent()
                    || offer == Offer.WHERE && !StepCatalog.canBeFiltered(value.results().get(selected)));
        });
        if (selection) {
            return;
        }
        int wanted = here > 1 ? 1 : 1 + offerButtons.size();
        if (offers.getChildren().indexOf(summaries) != wanted) {
            offers.getChildren().remove(summaries);
            offers.getChildren().add(wanted, summaries);
        }
    }

    private void showFunctions(boolean shown) {
        hidePickers();
        if (shown) {
            functionSearch.clear();
            fillFunctions();
            setShown(functionPicker, true);
            ExpressionPlaces.reveal(functionPicker);
            functionSearch.requestFocus();
        }
    }

    private void fillFunctions() {
        String wanted = functionSearch.getText().strip().toLowerCase(Locale.ROOT);
        List<FunctionItem> all = Stream.concat(
                scope.functions().stream().filter(f -> !f.parameters().isEmpty()).map(f -> new FunctionItem(f.name(),
                        I18n.t("ExpressionBuilder.functions.own"), f)),
                XPathFunctionLibrary.functionNames().stream().filter(n -> !n.contains(":"))
                        .filter(n -> StepCatalog.fewestArguments(n) > 0)
                        .map(n -> new FunctionItem(n, XPathFunctionLibrary.describe(n)
                                .map(XPathFunctionLibrary.Description::description).orElse(""), null))).toList();
        List<FunctionItem> found = new ArrayList<>(all.stream()
                .filter(f -> f.name().toLowerCase(Locale.ROOT).contains(wanted)).toList());
        all.stream().filter(f -> !found.contains(f) && f.description().toLowerCase(Locale.ROOT).contains(wanted))
                .forEach(found::add);
        functionList.getItems().setAll(found);
    }

    private final class FunctionCell extends ListCell<FunctionItem> {

        private final Label name = new Label();
        private final Label description = new Label();
        private final HBox row = new HBox(8, name, description);

        FunctionCell() {
            name.setMinWidth(USE_PREF_SIZE);
            name.getStyleClass().add("fxt-expr-step-detail");
            description.getStyleClass().add("fxt-expr-function-text");
            HBox.setHgrow(description, Priority.ALWAYS);
            row.setAlignment(javafx.geometry.Pos.BASELINE_LEFT);
            setPrefWidth(0);
            setOnMouseClicked(e -> {
                if (getItem() != null && e.getButton() == MouseButton.PRIMARY) {
                    add(getItem());
                }
            });
        }

        @Override
        protected void updateItem(FunctionItem item, boolean empty) {
            super.updateItem(item, empty);
            setText(null);
            setGraphic(empty || item == null ? null : row);
            if (!empty && item != null) {
                name.setText(item.name());
                description.setText(item.description());
                setAccessibleText(item.name() + ", " + item.description());
            } else {
                setAccessibleText(null);
            }
        }
    }

    // ----- a place of the input ---------------------------------------------------------

    @Override
    public Runnable placePicker(Consumer<String> chosen, Node back) {
        return () -> {
            setShown(functionPicker, false);
            places.pick(picker, List.of(), chosen, back);
        };
    }

    @Override
    public ExpressionPlaces places() {
        return places;
    }

    @Override
    public List<String> input() {
        return selected == 0 ? List.of() : List.of(value.results().get(selected - 1));
    }
}
