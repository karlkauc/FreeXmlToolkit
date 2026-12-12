package org.fxt.freexmltoolkit.controls.shell.editor;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.fxml.FXML;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.MenuButton;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.util.StringConverter;

import org.fxt.freexmltoolkit.controls.icons.IconifyIcon;
import org.fxt.freexmltoolkit.controls.shell.FxmlViews;
import org.fxt.freexmltoolkit.i18n.I18n;
import org.fxt.freexmltoolkit.service.largefile.LargeRecordExport;
import org.fxt.freexmltoolkit.service.largefile.LargeRecordFilter;
import org.fxt.freexmltoolkit.service.largefile.LargeRecordFilter.Condition;
import org.fxt.freexmltoolkit.service.largefile.LargeRecordFilter.Op;
import org.fxt.freexmltoolkit.service.largefile.LargeXmlStructure;
import org.fxt.freexmltoolkit.service.largefile.LargeXmlStructure.Node;

/**
 * The record filter of the Large File Viewer's Structure tab: conditions on the records' fields (AND / OR) or
 * an XPath expression per record. The bar only collects the filter; the pane runs it.
 */
public final class LargeRecordFilterBar extends VBox {

    /** What the pane does for the bar's buttons. */
    interface Actions {
        void apply();

        void clear();

        void exportMatches(LargeRecordExport.Format format);

        void extractMatches();
    }

    private static final int MODE_CONDITIONS = 0;
    private static final int MODE_XPATH = 1;

    @FXML private ComboBox<Integer> modeBox;
    @FXML private ComboBox<Boolean> combineBox;
    @FXML private CheckBox matchCase;
    @FXML private Button applyButton;
    @FXML private Button clearButton;
    @FXML private MenuButton matchesButton;
    @FXML private VBox conditionsBox;
    @FXML private VBox conditionRows;
    @FXML private HBox xpathBox;
    @FXML private TextField xpathField;

    private final Actions actions;
    private final ObservableList<String> fields = FXCollections.observableArrayList();

    /** One condition row. */
    private record Row(HBox box, ComboBox<String> field, ComboBox<Op> op, TextField value) {
        Condition condition() {
            String name = field.getEditor().getText() == null || field.getEditor().getText().isBlank()
                    ? field.getValue() : field.getEditor().getText().strip();
            return new Condition(name, op.getValue(), value.getText());
        }
    }

    private final List<Row> rows = new ArrayList<>();

    LargeRecordFilterBar(Actions actions) {
        this.actions = actions;
        FxmlViews.load(this, "/pages/views/LargeRecordFilterBar.fxml");
        modeBox.getItems().setAll(MODE_CONDITIONS, MODE_XPATH);
        modeBox.setConverter(converter(mode -> I18n.t(mode == MODE_XPATH ? "LargeRecordFilterBar.mode-xpath"
                : "LargeRecordFilterBar.mode-conditions")));
        modeBox.setValue(MODE_CONDITIONS);
        modeBox.valueProperty().addListener((obs, o, mode) -> showMode());
        combineBox.getItems().setAll(false, true);
        combineBox.setConverter(converter(any -> I18n.t(Boolean.TRUE.equals(any) ? "LargeRecordFilterBar.any"
                : "LargeRecordFilterBar.all")));
        combineBox.setValue(false);
        matchesButton.setDisable(true);
        clearButton.setDisable(true);
        addRow();
    }

    private static <T> StringConverter<T> converter(java.util.function.Function<T, String> text) {
        return new StringConverter<>() {
            @Override
            public String toString(T value) {
                return value == null ? "" : text.apply(value);
            }

            @Override
            public T fromString(String string) {
                return null;
            }
        };
    }

    private void showMode() {
        boolean xpath = modeBox.getValue() != null && modeBox.getValue() == MODE_XPATH;
        conditionsBox.setVisible(!xpath);
        conditionsBox.setManaged(!xpath);
        combineBox.setVisible(!xpath);
        combineBox.setManaged(!xpath);
        matchCase.setVisible(!xpath);
        matchCase.setManaged(!xpath);
        xpathBox.setVisible(xpath);
        xpathBox.setManaged(xpath);
    }

    /** The fields offered in the condition rows (the columns of the records table). */
    void setFields(List<String> available) {
        List<String> all = new ArrayList<>(available);
        all.add(LargeRecordFilter.FIELD_ELEMENT);
        all.add(LargeRecordFilter.FIELD_TEXT);
        fields.setAll(all);
        for (Row row : rows) {
            if (row.field().getValue() == null && !fields.isEmpty()) {
                row.field().setValue(fields.getFirst());
            }
        }
    }

    private Row addRow() {
        ComboBox<String> field = new ComboBox<>(fields);
        field.setEditable(true);
        field.setPrefWidth(170);
        field.setAccessibleText(I18n.t("LargeRecordFilterBar.field"));
        field.setTooltip(new Tooltip(I18n.t("LargeRecordFilterBar.field")));
        if (!fields.isEmpty()) {
            field.setValue(fields.getFirst());
        }
        ComboBox<Op> op = new ComboBox<>(FXCollections.observableArrayList(Op.values()));
        op.setConverter(converter(o -> I18n.t("LargeRecordFilterBar.op." + o.name())));
        op.setValue(Op.EQUALS);
        op.setAccessibleText(I18n.t("LargeRecordFilterBar.operator"));
        op.setTooltip(new Tooltip(I18n.t("LargeRecordFilterBar.operator")));
        TextField value = new TextField();
        value.setPromptText(I18n.t("LargeRecordFilterBar.value"));
        value.setAccessibleText(I18n.t("LargeRecordFilterBar.value"));
        value.setOnAction(e -> onApply());
        value.disableProperty().bind(javafx.beans.binding.Bindings.createBooleanBinding(
                () -> op.getValue() != null && !op.getValue().takesValue(), op.valueProperty()));
        HBox.setHgrow(value, Priority.ALWAYS);
        Button remove = new Button(null, new IconifyIcon("bi-trash"));
        remove.setTooltip(new Tooltip(I18n.t("LargeRecordFilterBar.remove-condition")));
        remove.setAccessibleText(I18n.t("LargeRecordFilterBar.remove-condition"));
        HBox box = new HBox(8, field, op, value, remove);
        box.setAlignment(Pos.CENTER_LEFT);
        Row row = new Row(box, field, op, value);
        remove.setOnAction(e -> {
            rows.remove(row);
            conditionRows.getChildren().remove(box);
            if (rows.isEmpty()) {
                addRow();
            }
        });
        rows.add(row);
        conditionRows.getChildren().add(box);
        return row;
    }

    @FXML
    public void onAddCondition() {
        addRow().value().requestFocus();
    }

    @FXML
    public void onApply() {
        actions.apply();
    }

    @FXML
    public void onClear() {
        actions.clear();
    }

    @FXML
    public void onExportCsv() {
        actions.exportMatches(LargeRecordExport.Format.CSV);
    }

    @FXML
    public void onExportExcel() {
        actions.exportMatches(LargeRecordExport.Format.XLSX);
    }

    @FXML
    public void onExtract() {
        actions.extractMatches();
    }

    /**
     * The filter the bar describes, for the children of {@code parent}.
     *
     * @throws IllegalArgumentException when a regular expression or the XPath expression is invalid, or no
     *                                  condition has a field
     */
    Predicate<Node> build(LargeXmlStructure structure, Node parent, List<Node> ancestors) throws IOException {
        if (isXPath()) {
            String expression = xpathField.getText() == null ? "" : xpathField.getText().strip();
            if (expression.isEmpty()) {
                throw new IllegalArgumentException(I18n.t("LargeRecordFilterBar.enter-xpath"));
            }
            return LargeRecordFilter.xpath(structure, parent, ancestors, expression);
        }
        List<Condition> conditions = new ArrayList<>();
        for (Row row : rows) {
            Condition condition = row.condition();
            if (condition.field() == null || condition.field().isBlank()) {
                continue;
            }
            conditions.add(condition);
        }
        if (conditions.isEmpty()) {
            throw new IllegalArgumentException(I18n.t("LargeRecordFilterBar.enter-condition"));
        }
        return LargeRecordFilter.conditions(conditions, Boolean.TRUE.equals(combineBox.getValue()), matchCase.isSelected());
    }

    boolean isXPath() {
        return modeBox.getValue() != null && modeBox.getValue() == MODE_XPATH;
    }

    /** While a filter runs, Apply is off; once matches exist, their actions are on. */
    void setState(boolean running, boolean active) {
        applyButton.setDisable(running);
        clearButton.setDisable(!active && !running);
        matchesButton.setDisable(running || !active);
    }

    /** Replaces the bar's filter with one condition (conditions mode). */
    void setSingleCondition(String field, Op op, String value) {
        modeBox.setValue(MODE_CONDITIONS);
        while (rows.size() > 1) {
            Row last = rows.removeLast();
            conditionRows.getChildren().remove(last.box());
        }
        if (rows.isEmpty()) {
            addRow();
        }
        Row row = rows.getFirst();
        row.field().setValue(field);
        row.field().getEditor().setText(field);
        row.op().setValue(op);
        row.value().setText(value);
    }

    // ---- test access --------------------------------------------------------------------------

    void setConditionForTesting(int index, String field, Op op, String value) {
        while (rows.size() <= index) {
            addRow();
        }
        Row row = rows.get(index);
        row.field().setValue(field);
        row.field().getEditor().setText(field);
        row.op().setValue(op);
        row.value().setText(value);
    }

    void setXPathForTesting(String expression) {
        modeBox.setValue(MODE_XPATH);
        xpathField.setText(expression);
    }

    void setAnyForTesting(boolean any) {
        combineBox.setValue(any);
    }
}
