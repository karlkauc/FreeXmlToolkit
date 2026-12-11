/*
 * FreeXMLToolkit - Universal Toolkit for XML
 * Copyright (c) Karl Kauc 2026.
 *
 *  Licensed under the Apache License, Version 2.0 (the "License");
 *  you may not use this file except in compliance with the License.
 *  You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 *  Unless required by applicable law or agreed to in writing, software
 *  distributed under the License is distributed on an "AS IS" BASIS,
 *  WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 *  See the License for the specific language governing permissions and
 *  limitations under the License.
 *
 */

package org.fxt.freexmltoolkit.plugins.pkmeldewesen;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import javafx.beans.property.BooleanProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.StringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.collections.transformation.FilteredList;
import javafx.fxml.FXML;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.control.cell.CheckBoxTableCell;
import javafx.scene.control.cell.TextFieldTableCell;

import org.fxt.freexmltoolkit.controls.shell.FxmlViews;
import org.fxt.freexmltoolkit.i18n.I18n;
import org.fxt.freexmltoolkit.util.DialogHelper;

/**
 * Edits the rules the regulator does not check as specified ({@link PkRuleCheck.Options#relaxedRules}): every rule
 * of the catalogue with a check box and a reason. The result is the marked rules (id → reason) in catalogue order.
 */
public class PkRelaxedRulesDialog extends Dialog<Map<String, String>> {

    /** One rule of the table. */
    static final class Row {
        final PkRuleCatalog.Rule rule;
        final BooleanProperty marked = new SimpleBooleanProperty();
        final StringProperty reason = new SimpleStringProperty("");

        Row(PkRuleCatalog.Rule rule, boolean marked, String reason) {
            this.rule = rule;
            this.marked.set(marked);
            this.reason.set(reason == null ? "" : reason);
        }
    }

    @FXML private TextField filterField;
    @FXML private CheckBox markedOnly;
    @FXML private TableView<Row> table;
    @FXML private TableColumn<Row, Boolean> markColumn;
    @FXML private TableColumn<Row, String> codeColumn;
    @FXML private TableColumn<Row, String> nameColumn;
    @FXML private TableColumn<Row, String> reasonColumn;
    @FXML private Label countLabel;

    private final ObservableList<Row> rows = FXCollections.observableArrayList(
            row -> new javafx.beans.Observable[] {row.marked});

    /**
     * @param catalog the rules to choose from
     * @param current the rules marked so far (id → reason); ids not in the catalogue are kept
     */
    public PkRelaxedRulesDialog(PkRuleCatalog catalog, Map<String, String> current) {
        DialogHelper.prepare(this);
        setTitle(I18n.t("PkRelaxedRulesDialog.title"));
        setHeaderText(I18n.t("PkRelaxedRulesDialog.header"));
        setResizable(true);
        getDialogPane().getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);
        getDialogPane().setContent(FxmlViews.loadContent(this, "/pages/dialogs/PkRelaxedRulesDialog.fxml"));
        Map<String, String> unknown = new LinkedHashMap<>(current);
        for (PkRuleCatalog.Rule rule : catalog.rules()) {
            String key = current.containsKey(rule.id()) ? rule.id()
                    : !rule.fmaCode().isEmpty() && current.containsKey(rule.fmaCode()) ? rule.fmaCode() : null;
            rows.add(new Row(rule, key != null, key == null ? "" : current.get(key)));
            if (key != null) {
                unknown.remove(key);
            }
        }
        FilteredList<Row> filtered = new FilteredList<>(rows);
        Runnable refilter = () -> filtered.setPredicate(row -> matches(row, filterField.getText(), markedOnly.isSelected()));
        filterField.textProperty().addListener((obs, o, n) -> refilter.run());
        markedOnly.selectedProperty().addListener((obs, o, n) -> refilter.run());
        table.setItems(filtered);

        markColumn.setCellValueFactory(cell -> cell.getValue().marked);
        markColumn.setCellFactory(CheckBoxTableCell.forTableColumn(markColumn));
        codeColumn.setCellValueFactory(cell -> new SimpleStringProperty(cell.getValue().rule.code()));
        nameColumn.setCellValueFactory(cell -> new SimpleStringProperty(cell.getValue().rule.name()));
        reasonColumn.setCellValueFactory(cell -> cell.getValue().reason);
        reasonColumn.setCellFactory(TextFieldTableCell.forTableColumn());
        reasonColumn.setOnEditCommit(edit -> {
            Row row = edit.getRowValue();
            row.reason.set(edit.getNewValue() == null ? "" : edit.getNewValue().strip());
            if (!row.reason.get().isEmpty()) {
                row.marked.set(true);
            }
        });
        rows.addListener((javafx.collections.ListChangeListener<Row>) change -> updateCount());
        updateCount();
        setResultConverter(button -> {
            if (button != ButtonType.OK) {
                return null;
            }
            Map<String, String> result = new LinkedHashMap<>(selection());
            unknown.forEach(result::putIfAbsent);
            return result;
        });
    }

    /** @return whether the row passes the filter text (code, id, name; case-insensitive) and the "marked only" switch */
    static boolean matches(Row row, String filter, boolean markedOnly) {
        if (markedOnly && !row.marked.get()) {
            return false;
        }
        String text = filter == null ? "" : filter.strip().toLowerCase(Locale.ROOT);
        if (text.isEmpty()) {
            return true;
        }
        PkRuleCatalog.Rule rule = row.rule;
        return rule.code().toLowerCase(Locale.ROOT).contains(text) || rule.id().toLowerCase(Locale.ROOT).contains(text)
                || rule.name().toLowerCase(Locale.ROOT).contains(text);
    }

    /** @return the marked rules of the table (id → reason) in catalogue order */
    Map<String, String> selection() {
        Map<String, String> result = new LinkedHashMap<>();
        for (Row row : rows) {
            if (row.marked.get()) {
                result.put(row.rule.id(), row.reason.get().strip());
            }
        }
        return result;
    }

    /** @return the table rows (tests) */
    List<Row> rowsForTest() {
        return new ArrayList<>(rows);
    }

    private void updateCount() {
        long marked = rows.stream().filter(row -> row.marked.get()).count();
        countLabel.setText(I18n.t("PkRelaxedRulesDialog.count", marked, rows.size()));
    }
}
