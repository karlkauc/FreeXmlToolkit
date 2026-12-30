package org.fxt.freexmltoolkit.controls.shell.editor.ai;

import java.io.File;
import java.util.List;

import javafx.fxml.FXML;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.stage.FileChooser;
import javafx.util.StringConverter;

import org.fxt.freexmltoolkit.controls.shell.FxmlViews;
import org.fxt.freexmltoolkit.controls.shell.editor.OpenDocument;
import org.fxt.freexmltoolkit.i18n.I18n;
import org.fxt.freexmltoolkit.util.DialogHelper;

/**
 * Validation panel → Schematron rule with AI…: the rule in the user's words, a correct document (the active one, or a
 * file), optionally a wrong one, and where the rule goes: a new Schematron or one that is open.
 */
public class SchematronRuleDialog extends Dialog<SchematronRuleDialog.Input> {

    /**
     * What the user entered; the files are not read yet.
     *
     * @param correctFile the correct document, or {@code null} for the active one
     * @param wrongFile   a wrong document, or {@code null}
     * @param target      the open Schematron the rule goes into, or {@code null} for a new one
     */
    public record Input(String description, File correctFile, File wrongFile, OpenDocument target) {
    }

    @FXML private TextArea ruleArea;
    @FXML private TextField correctField;
    @FXML private TextField wrongField;
    @FXML private ComboBox<OpenDocument> targetChoice;
    @FXML private Label error;

    private final String activeName;
    private final File folder;

    /**
     * @param active      the active XML document, or {@code null}
     * @param schematrons the open Schematron documents
     */
    public SchematronRuleDialog(OpenDocument active, List<OpenDocument> schematrons) {
        DialogHelper.prepare(this);
        this.activeName = active == null ? null : active.getDisplayName();
        this.folder = active == null || active.getPath() == null ? null : active.getPath().toFile().getParentFile();
        setTitle(I18n.t("SchematronRuleDialog.title"));
        setHeaderText(I18n.t("SchematronRuleDialog.header"));
        getDialogPane().getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);
        getDialogPane().setContent(FxmlViews.loadContent(this, "/pages/dialogs/SchematronRuleDialog.fxml"));
        if (activeName != null) {
            correctField.setPromptText(I18n.t("SchematronRuleDialog.correct.active", activeName));
        }
        targetChoice.setConverter(new StringConverter<>() {
            @Override
            public String toString(OpenDocument document) {
                return document == null ? I18n.t("SchematronRuleDialog.target.new")
                        : I18n.t("SchematronRuleDialog.target.open", document.getDisplayName());
            }

            @Override
            public OpenDocument fromString(String text) {
                return null; // not editable
            }
        });
        targetChoice.setPromptText(I18n.t("SchematronRuleDialog.target.new")); // what a combo box shows for null
        targetChoice.getItems().add(null);
        targetChoice.getItems().addAll(schematrons);
        targetChoice.setValue(null);
        ruleArea.textProperty().addListener((obs, o, n) -> validate());
        correctField.textProperty().addListener((obs, o, n) -> validate());
        wrongField.textProperty().addListener((obs, o, n) -> validate());
        validate();
        setResultConverter(button -> button == ButtonType.OK && validate() == null ? new Input(ruleArea.getText().strip(),
                file(correctField), file(wrongField), targetChoice.getValue()) : null);
    }

    private String validate() {
        String problem = null;
        if (ruleArea.getText() == null || ruleArea.getText().isBlank()) {
            problem = I18n.t("SchematronRuleDialog.error.rule");
        } else if (file(correctField) == null && activeName == null) {
            problem = I18n.t("SchematronRuleDialog.error.correct");
        }
        error.setText(problem == null ? "" : problem);
        error.setVisible(problem != null);
        error.setManaged(problem != null);
        getDialogPane().lookupButton(ButtonType.OK).setDisable(problem != null);
        return problem;
    }

    private static File file(TextField field) {
        return field.getText() == null || field.getText().isBlank() ? null : new File(field.getText().strip());
    }

    @FXML
    public void onBrowseCorrect() {
        browse(correctField);
    }

    @FXML
    public void onBrowseWrong() {
        browse(wrongField);
    }

    private void browse(TextField field) {
        FileChooser chooser = new FileChooser();
        chooser.getExtensionFilters().addAll(new FileChooser.ExtensionFilter("*.xml", "*.xml"),
                new FileChooser.ExtensionFilter("*.*", "*.*"));
        if (folder != null) {
            chooser.setInitialDirectory(folder);
        }
        File chosen = chooser.showOpenDialog(getDialogPane().getScene().getWindow());
        if (chosen != null) {
            field.setText(chosen.getAbsolutePath());
        }
    }
}
