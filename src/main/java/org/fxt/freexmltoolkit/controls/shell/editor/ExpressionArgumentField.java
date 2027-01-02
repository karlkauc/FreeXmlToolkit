package org.fxt.freexmltoolkit.controls.shell.editor;

import java.util.List;
import java.util.Optional;
import java.util.function.BinaryOperator;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.UnaryOperator;

import javafx.geometry.Pos;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;

import org.fxt.freexmltoolkit.controls.icons.IconifyIcon;
import org.fxt.freexmltoolkit.i18n.I18n;
import org.fxt.freexmltoolkit.service.xslt.blocks.expression.StepCatalog;

/** A value of a step: a text typed without quotes or, with its button pressed, an XPath expression. */
final class ExpressionArgumentField extends HBox {

    /**
     * How a value is typed.
     *
     * @param typed    what a person would type for an argument; empty when it is shown as XPath
     * @param argument the argument for what was typed
     * @param chosen   what is typed after a value was chosen, from what was typed before and that value
     */
    record Style(Function<String, Optional<String>> typed, UnaryOperator<String> argument, BinaryOperator<String> chosen) {
    }

    private static final Style TEXT = new Style(StepCatalog::unquoted, StepCatalog::quoted, (typed, chosen) -> chosen);

    private final TextField text = new TextField();
    private final MenuButton values = new MenuButton();
    private final ToggleButton xpath = new ToggleButton("XPath");
    private final Style style;

    /**
     * @param argument the argument as it is in the expression
     * @param changed  told the new argument; an empty field gives {@code ''} or, as an expression, nothing
     */
    ExpressionArgumentField(String id, String label, String argument, Consumer<String> changed) {
        this(id, label, argument, TEXT, changed);
    }

    ExpressionArgumentField(String id, String label, String argument, Style style, Consumer<String> changed) {
        super(4);
        setAlignment(Pos.CENTER_LEFT);
        this.style = style;
        getStyleClass().add("fxt-expr-argument");
        Optional<String> typed = style.typed().apply(argument);
        xpath.setSelected(!argument.isEmpty() && typed.isEmpty());
        text.setText(typed.orElse(argument));
        text.setId(id);
        text.setAccessibleText(label);
        xpath.setId(id + "-xpath");
        xpath.getStyleClass().add("fxt-expr-xpath-toggle");
        xpath.setMinWidth(USE_PREF_SIZE);
        xpath.setAccessibleText(I18n.t("ConditionRows.part", label, "XPath"));
        xpath.setTooltip(new Tooltip(I18n.t("ExpressionBuilder.argument.xpath")));
        IconifyIcon list = new IconifyIcon("bi-list-ul");
        list.setIconSize(13);
        values.setGraphic(list);
        values.setId(id + "-values");
        values.getStyleClass().addAll("fxt-block-palette-button", "fxt-cond-icon");
        values.setMinWidth(USE_PREF_SIZE);
        values.setTooltip(new Tooltip(I18n.t("ConditionRows.values")));
        values.setAccessibleText(I18n.t("ConditionRows.part", label, I18n.t("ConditionRows.values")));
        ExpressionPlaces.setShown(values, false);
        HBox.setHgrow(text, Priority.ALWAYS);
        setMaxWidth(420);
        getChildren().addAll(text, values, xpath);
        text.textProperty().addListener((obs, before, now) -> changed.accept(argument()));
        xpath.selectedProperty().addListener((obs, before, now) -> changed.accept(argument()));
    }

    private String argument() {
        return xpath.isSelected() ? text.getText().strip() : style.argument().apply(text.getText());
    }

    /** Offers values to choose from; none hides the button. */
    void offer(List<String> choices) {
        if (choices.equals(values.getItems().stream().map(MenuItem::getUserData).toList())) {
            return;
        }
        values.getItems().setAll(choices.stream().map(choice -> {
            MenuItem item = new MenuItem(choice, new IconifyIcon("bi-quote"));
            item.setMnemonicParsing(false);
            item.setUserData(choice);
            item.setOnAction(e -> {
                String before = xpath.isSelected() ? "" : text.getText();
                xpath.setSelected(false);
                text.setText(style.chosen().apply(before, choice));
                text.requestFocus();
            });
            return item;
        }).toList());
        ExpressionPlaces.setShown(values, !choices.isEmpty());
    }
}
