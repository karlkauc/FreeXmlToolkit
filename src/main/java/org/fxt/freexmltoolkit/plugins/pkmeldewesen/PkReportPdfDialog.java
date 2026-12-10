package org.fxt.freexmltoolkit.plugins.pkmeldewesen;

import java.io.File;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;

import javafx.event.ActionEvent;
import javafx.fxml.FXML;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TextField;
import javafx.scene.layout.GridPane;
import javafx.stage.FileChooser;

import org.fxt.freexmltoolkit.controls.shell.FxmlViews;
import org.fxt.freexmltoolkit.i18n.I18n;
import org.fxt.freexmltoolkit.service.pdf.PdfSigner;
import org.fxt.freexmltoolkit.util.DialogHelper;
import org.fxt.freexmltoolkit.util.FileChooserHelper;

/**
 * Asks where the QMV rule report is saved as an audit-proof PDF and what it contains: PDF/A-3 always; optionally the
 * check data with the SHA-256 fingerprint, the checked report XML, and a signature with a certificate from a keystore
 * (with a time-stamp server). The key is read when the dialog is confirmed, so a wrong password is shown here.
 * Everything but the password is remembered ({@code pk.reportPdf.*}).
 */
public class PkReportPdfDialog extends Dialog<PkReportPdfDialog.Result> {

    /** The target file and what the PDF contains. */
    public record Result(Path target, PkReportPdf.Choice choice) {
    }

    /** The "Save PDF" button. */
    static final ButtonType SAVE = new ButtonType(I18n.t("PkReportPdfDialog.save"), ButtonBar.ButtonData.OK_DONE);

    static final String KEY = "pk.reportPdf.";

    @FXML private TextField targetField;
    @FXML private CheckBox fingerprintBox;
    @FXML private CheckBox embedBox;
    @FXML private CheckBox signBox;
    @FXML private GridPane signGrid;
    @FXML private TextField keystoreField;
    @FXML private PasswordField passwordField;
    @FXML private ComboBox<String> aliasBox;
    @FXML private TextField reasonField;
    @FXML private TextField locationField;
    @FXML private TextField tsaField;
    @FXML private Label errorLabel;

    /** The signing key read when the dialog was confirmed. */
    private PdfSigner.SigningKey key;

    /**
     * @param reportLabel the report's label (header)
     * @param target      the PDF file proposed
     */
    public PkReportPdfDialog(String reportLabel, Path target) {
        DialogHelper.prepare(this);
        setTitle(I18n.t("PkReportPdfDialog.title"));
        setHeaderText(I18n.t("PkReportPdfDialog.header", reportLabel));
        getDialogPane().getButtonTypes().addAll(SAVE, ButtonType.CANCEL);
        getDialogPane().setContent(FxmlViews.loadContent(this, "/pages/dialogs/PkReportPdfDialog.fxml"));
        targetField.setText(target == null ? "" : target.toString());
        fingerprintBox.setSelected(Boolean.parseBoolean(PkSettings.get(KEY + "fingerprint", "true")));
        embedBox.setSelected(Boolean.parseBoolean(PkSettings.get(KEY + "embedXml", "true")));
        signBox.setSelected(Boolean.parseBoolean(PkSettings.get(KEY + "sign", "false")));
        keystoreField.setText(PkSettings.get(KEY + "keystore", ""));
        aliasBox.setValue(PkSettings.get(KEY + "alias", ""));
        reasonField.setText(PkSettings.get(KEY + "reason", I18n.t("PkReportPdfDialog.default-reason")));
        locationField.setText(PkSettings.get(KEY + "location", ""));
        tsaField.setText(PkSettings.get(KEY + "tsa", ""));
        signGrid.disableProperty().bind(signBox.selectedProperty().not());
        // the certificate entries of the keystore, once its password is known
        passwordField.focusedProperty().addListener((obs, was, now) -> {
            if (!now) {
                loadAliases();
            }
        });
        targetField.textProperty().addListener((obs, o, n) -> update());
        signBox.selectedProperty().addListener((obs, o, n) -> update());
        keystoreField.textProperty().addListener((obs, o, n) -> update());
        tsaField.textProperty().addListener((obs, o, n) -> update());
        update();
        // the key is read on "Save": a wrong password keeps the dialog open with the reason
        getDialogPane().lookupButton(SAVE).addEventFilter(ActionEvent.ACTION, event -> {
            if (!readKey()) {
                event.consume();
            }
        });
        setResultConverter(button -> button == SAVE ? result() : null);
    }

    private Path target() {
        String text = targetField.getText() == null ? "" : targetField.getText().strip();
        try {
            return text.isEmpty() ? null : Path.of(text);
        } catch (RuntimeException e) {
            return null;
        }
    }

    private Path keystore() {
        String text = keystoreField.getText() == null ? "" : keystoreField.getText().strip();
        try {
            return text.isEmpty() ? null : Path.of(text);
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** @return the time-stamp server, {@code null} for none; throws for an address that is not http(s) */
    private URI tsa() {
        String text = tsaField.getText() == null ? "" : tsaField.getText().strip();
        if (text.isEmpty()) {
            return null;
        }
        URI uri = URI.create(text);
        if (!"http".equalsIgnoreCase(uri.getScheme()) && !"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null) {
            throw new IllegalArgumentException(text);
        }
        return uri;
    }

    /** Checks the inputs: a target in an existing folder, a keystore file when signing, a usable TSA address. */
    private void update() {
        Path target = target();
        String error = null;
        if (target == null || target.toAbsolutePath().getParent() == null
                || !Files.isDirectory(target.toAbsolutePath().getParent())) {
            error = I18n.t("PkReportPdfDialog.no-folder");
        } else if (signBox.isSelected() && (keystore() == null || !Files.isRegularFile(keystore()))) {
            error = I18n.t("PkReportPdfDialog.no-keystore");
        } else {
            try {
                tsa();
            } catch (IllegalArgumentException e) {
                error = I18n.t("PkReportPdfDialog.bad-tsa");
            }
        }
        showError(error == null && target != null && Files.exists(target)
                ? I18n.t("PkReportPdfDialog.replaces", target.getFileName().toString()) : error, error != null);
    }

    private void showError(String text, boolean blocking) {
        errorLabel.setText(text == null ? "" : text);
        var save = getDialogPane().lookupButton(SAVE);
        if (save != null) {
            save.setDisable(blocking);
        }
    }

    /** Fills the certificate entries from the keystore (quietly: a wrong password is reported on "Save"). */
    private void loadAliases() {
        Path store = keystore();
        if (store == null || !Files.isRegularFile(store) || passwordField.getText().isEmpty()) {
            return;
        }
        try {
            var aliases = PdfSigner.SigningKey.aliases(store, passwordField.getText().toCharArray());
            String chosen = aliasBox.getValue();
            aliasBox.getItems().setAll(aliases);
            if ((chosen == null || chosen.isBlank() || !aliases.contains(chosen)) && !aliases.isEmpty()) {
                aliasBox.setValue(aliases.get(0));
            }
        } catch (Exception e) {
            // reported when the dialog is confirmed
        }
    }

    /** Reads the signing key (when signing); shows why it failed. */
    private boolean readKey() {
        key = null;
        if (!signBox.isSelected()) {
            return true;
        }
        try {
            String alias = aliasBox.getEditor() != null && aliasBox.isEditable()
                    ? aliasBox.getEditor().getText() : aliasBox.getValue();
            key = PdfSigner.SigningKey.fromKeystore(keystore(), passwordField.getText().toCharArray(),
                    alias == null || alias.isBlank() ? null : alias.strip(), null);
            return true;
        } catch (java.io.IOException e) {
            // PKCS#12 reports a wrong password as an IOException
            showError(I18n.t("PkReportPdfDialog.wrong-password"), false);
            return false;
        } catch (Exception e) {
            showError(I18n.t("PkReportPdfDialog.key-failed", String.valueOf(e.getMessage())), false);
            return false;
        }
    }

    private Result result() {
        remember();
        PkReportPdf.Signing signing = signBox.isSelected() && key != null
                ? new PkReportPdf.Signing(key, blankToNull(reasonField.getText()), blankToNull(locationField.getText()), tsa())
                : null;
        return new Result(target(), new PkReportPdf.Choice(fingerprintBox.isSelected(), embedBox.isSelected(), signing));
    }

    private void remember() {
        PkSettings.set(KEY + "fingerprint", String.valueOf(fingerprintBox.isSelected()));
        PkSettings.set(KEY + "embedXml", String.valueOf(embedBox.isSelected()));
        PkSettings.set(KEY + "sign", String.valueOf(signBox.isSelected()));
        PkSettings.set(KEY + "keystore", keystoreField.getText() == null ? "" : keystoreField.getText().strip());
        String alias = aliasBox.isEditable() && aliasBox.getEditor() != null ? aliasBox.getEditor().getText() : aliasBox.getValue();
        PkSettings.set(KEY + "alias", alias == null ? "" : alias.strip());
        PkSettings.set(KEY + "reason", reasonField.getText() == null ? "" : reasonField.getText().strip());
        PkSettings.set(KEY + "location", locationField.getText() == null ? "" : locationField.getText().strip());
        PkSettings.set(KEY + "tsa", tsaField.getText() == null ? "" : tsaField.getText().strip());
    }

    private static String blankToNull(String text) {
        return text == null || text.isBlank() ? null : text.strip();
    }

    @FXML
    public void onBrowseTarget() {
        FileChooser chooser = new FileChooser();
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("PDF", "*.pdf"));
        Path target = target();
        if (target != null && target.toAbsolutePath().getParent() != null
                && Files.isDirectory(target.toAbsolutePath().getParent())) {
            chooser.setInitialDirectory(target.toAbsolutePath().getParent().toFile());
            chooser.setInitialFileName(target.getFileName().toString());
        }
        File chosen = FileChooserHelper.showSaveDialog(chooser, getDialogPane().getScene() == null ? null
                : getDialogPane().getScene().getWindow());
        if (chosen != null) {
            targetField.setText(chosen.getAbsolutePath());
        }
    }

    @FXML
    public void onBrowseKeystore() {
        FileChooser chooser = new FileChooser();
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter(I18n.t("PkReportPdfDialog.keystore-filter"),
                "*.p12", "*.pfx", "*.jks"));
        Path store = keystore();
        if (store != null && store.toAbsolutePath().getParent() != null
                && Files.isDirectory(store.toAbsolutePath().getParent())) {
            chooser.setInitialDirectory(store.toAbsolutePath().getParent().toFile());
        }
        File chosen = FileChooserHelper.showOpenDialog(chooser, getDialogPane().getScene() == null ? null
                : getDialogPane().getScene().getWindow());
        if (chosen != null) {
            keystoreField.setText(chosen.getAbsolutePath());
            loadAliases();
        }
    }

    /** Test hooks. */
    TextField targetField() {
        return targetField;
    }

    CheckBox fingerprintBox() {
        return fingerprintBox;
    }

    CheckBox embedBox() {
        return embedBox;
    }

    CheckBox signBox() {
        return signBox;
    }

    TextField keystoreField() {
        return keystoreField;
    }

    PasswordField passwordField() {
        return passwordField;
    }

    TextField tsaField() {
        return tsaField;
    }

    String errorText() {
        return errorLabel.getText();
    }

    /** Confirms as the "Save" button does (reads the key); @return the result, or {@code null} when it failed */
    Result confirmForTest() {
        return readKey() && !getDialogPane().lookupButton(SAVE).isDisabled() ? result() : null;
    }
}
