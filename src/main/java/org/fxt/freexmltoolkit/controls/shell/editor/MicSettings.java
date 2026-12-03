package org.fxt.freexmltoolkit.controls.shell.editor;

import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;

import javafx.application.Platform;
import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.Spinner;
import javafx.scene.control.SpinnerValueFactory;
import javafx.scene.layout.VBox;

import org.fxt.freexmltoolkit.FxtGui;
import org.fxt.freexmltoolkit.controls.shell.FxmlViews;
import org.fxt.freexmltoolkit.i18n.I18n;
import org.fxt.freexmltoolkit.service.AdminPolicy;
import org.fxt.freexmltoolkit.service.PropertiesService;
import org.fxt.freexmltoolkit.service.PropertiesServiceImpl;
import org.fxt.freexmltoolkit.service.finance.mic.Mic;

/**
 * Settings → MIC list (ISO 10383): whether a validation checks the document's MICs (off by default; the Check
 * Identifiers Online action and {@code fxt-cli mic} always may), after how many days the downloaded list is renewed,
 * its date and a button that downloads it now. Only the public list is downloaded - no code of a document is sent.
 * Changes are saved at once. With {@code mic.allowed=false} everything is disabled.
 */
public class MicSettings extends VBox {

    @FXML private Label policyNote;
    @FXML private CheckBox onValidation;
    @FXML private Label daysLabel;
    @FXML private Spinner<Integer> days;
    @FXML private Label status;
    @FXML private Button updateButton;

    private final PropertiesService properties;

    public MicSettings() {
        this(PropertiesServiceImpl.getInstance());
    }

    MicSettings(PropertiesService properties) {
        this.properties = properties;
        FxmlViews.load(this, "/pages/views/MicSettings.fxml");
        AdminPolicy policy = AdminPolicy.current();
        boolean allowed = Mic.allowed();
        policyNote.setVisible(!allowed);
        policyNote.setManaged(!allowed);
        onValidation.setSelected(allowed && Mic.onValidation());
        days.setValueFactory(new SpinnerValueFactory.IntegerSpinnerValueFactory(1, 90, Mic.maxAgeDays()));
        days.valueProperty().addListener((obs, o, n) -> {
            if (n != null) {
                properties.set(Mic.KEY_MAX_AGE_DAYS, String.valueOf(n));
            }
        });
        daysLabel.setLabelFor(days);
        onValidation.setDisable(!allowed || policy.isLocked(Mic.KEY_ON_VALIDATION));
        days.setDisable(!allowed || policy.isLocked(Mic.KEY_MAX_AGE_DAYS));
        updateButton.setDisable(!allowed);
        showStatus();
    }

    @FXML
    public void onValidationChanged() {
        properties.set(Mic.KEY_ON_VALIDATION, String.valueOf(onValidation.isSelected()));
    }

    /** Downloads the list now, in the background. */
    @FXML
    public void onUpdate() {
        updateButton.setDisable(true);
        status.setText(I18n.t("MicSettings.updating"));
        FxtGui.executorService.submit(() -> {
            String failure = null;
            try {
                Mic.list().refresh();
            } catch (Exception e) {
                failure = e.getMessage();
            }
            String error = failure;
            Platform.runLater(() -> {
                updateButton.setDisable(false);
                if (error != null) {
                    status.setText(I18n.t("MicSettings.failed", error));
                } else {
                    showStatus();
                }
            });
        });
    }

    private void showStatus() {
        status.setText(Mic.list().lastUpdated()
                .map(t -> I18n.t("MicSettings.status", DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)
                        .withLocale(I18n.locale()).format(t.atZone(ZoneId.systemDefault())),
                        Mic.list().records().size()))
                .orElse(I18n.t("MicSettings.none")));
    }

    // test access
    String statusForTesting() {
        return status.getText();
    }
}
