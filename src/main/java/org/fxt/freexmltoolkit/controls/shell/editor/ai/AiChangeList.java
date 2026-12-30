package org.fxt.freexmltoolkit.controls.shell.editor.ai;

import java.util.List;

import javafx.collections.FXCollections;
import javafx.fxml.FXML;
import javafx.scene.control.Label;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.layout.VBox;

import org.fxt.freexmltoolkit.controls.shell.FxmlColumns;
import org.fxt.freexmltoolkit.controls.shell.FxmlViews;
import org.fxt.freexmltoolkit.i18n.I18n;
import org.fxt.freexmltoolkit.service.ai.agent.GroupFixVerifier.Change;

/** Every place a fix for a group of problems changes, with its value before and after - not only a sample. */
final class AiChangeList extends VBox {

    @FXML private Label count;
    @FXML private TableView<Change> table;
    @FXML private TableColumn<Change, Number> lineColumn;
    @FXML private TableColumn<Change, String> pathColumn;
    @FXML private TableColumn<Change, String> beforeColumn;
    @FXML private TableColumn<Change, String> afterColumn;

    AiChangeList(List<Change> changes) {
        FxmlViews.load(this, "/pages/views/AiChangeList.fxml");
        lineColumn.setCellValueFactory(c -> new javafx.beans.property.SimpleIntegerProperty(c.getValue().line()));
        FxmlColumns.text(pathColumn, Change::path);
        FxmlColumns.text(beforeColumn, Change::before);
        FxmlColumns.text(afterColumn, Change::after);
        table.setItems(FXCollections.observableArrayList(changes));
        count.setText(I18n.t("AiChangeList.count", changes.size()));
    }
}
