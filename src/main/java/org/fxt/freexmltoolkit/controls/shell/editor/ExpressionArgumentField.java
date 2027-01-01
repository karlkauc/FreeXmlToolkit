package org.fxt.freexmltoolkit.controls.shell.editor;

import java.util.function.Consumer;

import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;

import org.fxt.freexmltoolkit.i18n.I18n;
import org.fxt.freexmltoolkit.service.xslt.blocks.expression.StepCatalog;

/** A value of a step: a text typed without quotes or, with its button pressed, an XPath expression. */
final class ExpressionArgumentField extends HBox {

    private final TextField text = new TextField();
    private final ToggleButton xpath = new ToggleButton("XPath");

    /**
     * @param argument the argument as it is in the expression
     * @param changed  told the new argument; an empty field gives {@code ''} or, as an expression, nothing
     */
    ExpressionArgumentField(String id, String label, String argument, Consumer<String> changed) {
        super(4);
        getStyleClass().add("fxt-expr-argument");
        xpath.setSelected(!argument.isEmpty() && StepCatalog.unquoted(argument).isEmpty());
        text.setText(StepCatalog.unquoted(argument).orElse(argument));
        text.setId(id);
        text.setAccessibleText(label);
        xpath.setId(id + "-xpath");
        xpath.getStyleClass().add("fxt-expr-xpath-toggle");
        xpath.setMinWidth(USE_PREF_SIZE);
        xpath.setTooltip(new Tooltip(I18n.t("ExpressionBuilder.argument.xpath")));
        HBox.setHgrow(text, Priority.ALWAYS);
        setMaxWidth(420);
        getChildren().addAll(text, xpath);
        text.textProperty().addListener((obs, before, now) -> changed.accept(argument()));
        xpath.selectedProperty().addListener((obs, before, now) -> changed.accept(argument()));
    }

    private String argument() {
        return xpath.isSelected() ? text.getText().strip() : StepCatalog.quoted(text.getText());
    }

    /** @return whether nothing is typed */
    boolean isBlank() {
        return text.getText().isEmpty();
    }
}
