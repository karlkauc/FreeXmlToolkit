package org.fxt.freexmltoolkit.controls.shell.editor;

import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;

import org.fxt.freexmltoolkit.controls.shell.FxmlViews;
import org.fxt.freexmltoolkit.i18n.I18n;

/**
 * The bar above a document whose schema reference could not be loaded ({@link MissingSchema}): which schema,
 * why, and one click to load it - <b>Download</b> / <b>Try again</b> for an address, <b>Locate file…</b> (the
 * choice is remembered in the Schema Library), <b>Schema Library…</b>, <b>Close</b>. Never a dialog: the document
 * stays usable, only validation and IntelliSense against the schema are off until it is loaded.
 */
public final class MissingSchemaBar extends HBox {

    /** The bar's id; {@link EditorTab#topBar(String)} finds it by it. */
    static final String ID = "missing-schema-bar";

    /** What the buttons do (the host's). */
    interface Actions {
        void download(MissingSchema missing);

        void locate(MissingSchema missing);

        void library(MissingSchema missing);

        void dismiss(MissingSchema missing);
    }

    @FXML private Label message;
    @FXML private Button downloadButton;
    @FXML private Button locateButton;
    @FXML private Button libraryButton;
    @FXML private Button dismissButton;

    private final MissingSchema missing;
    private final Actions actions;

    public MissingSchemaBar(MissingSchema missing, Actions actions) {
        this.missing = missing;
        this.actions = actions;
        FxmlViews.load(this, "/pages/views/MissingSchemaBar.fxml");
        message.setText(I18n.t("MissingSchemaBar.message", missing.fileName(), missing.why()));
        StringBuilder tip = new StringBuilder(I18n.t("MissingSchemaBar.tip-location", missing.location()));
        if (missing.triedPath() != null) {
            tip.append('\n').append(I18n.t("MissingSchemaBar.tip-tried", missing.triedPath().toString()));
        }
        message.setTooltip(new Tooltip(tip.toString()));
        boolean remote = missing.remote();
        downloadButton.setText(I18n.t(remote && missing.reason() != null
                && missing.reason() != org.fxt.freexmltoolkit.service.XmlService.SchemaLoadReason.SKIPPED
                ? "MissingSchemaBar.retry.text" : "MissingSchemaBar.download.text"));
        downloadButton.setVisible(remote);
        downloadButton.setManaged(remote);
        if (!remote) {
            // without an address to fetch, finding the file is the main action
            locateButton.getStyleClass().setAll("button", "fxt-primary-button");
        }
    }

    @FXML
    public void onDownload() {
        loading();
        actions.download(missing);
    }

    @FXML
    public void onLocate() {
        actions.locate(missing);
    }

    @FXML
    public void onLibrary() {
        actions.library(missing);
    }

    @FXML
    public void onDismiss() {
        actions.dismiss(missing);
    }

    /** While a download runs: the buttons are off, the text says so. */
    void loading() {
        message.setText(I18n.t("MissingSchemaBar.loading", missing.fileName()));
        downloadButton.setDisable(true);
        locateButton.setDisable(true);
        libraryButton.setDisable(true);
    }

    MissingSchema missing() {
        return missing;
    }

    // test access
    String messageForTesting() {
        return message.getText();
    }
}
