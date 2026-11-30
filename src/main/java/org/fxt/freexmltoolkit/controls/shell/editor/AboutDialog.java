package org.fxt.freexmltoolkit.controls.shell.editor;

import java.util.Objects;

import javafx.application.Platform;
import javafx.event.ActionEvent;
import javafx.fxml.FXML;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Dialog;
import javafx.scene.control.DialogPane;
import javafx.scene.control.Label;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.stage.Modality;
import javafx.stage.Window;
import javafx.util.Duration;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.fxt.freexmltoolkit.controls.dialogs.UpdateNotificationDialog;
import org.fxt.freexmltoolkit.controls.dialogs.UpdateProgressDialog;
import org.fxt.freexmltoolkit.controls.icons.IconifyIcon;
import org.fxt.freexmltoolkit.controls.shell.FxmlViews;
import org.fxt.freexmltoolkit.di.ServiceRegistry;
import org.fxt.freexmltoolkit.domain.UpdateInfo;
import org.fxt.freexmltoolkit.i18n.I18n;
import org.fxt.freexmltoolkit.service.UpdateCheckService;
import org.fxt.freexmltoolkit.service.telemetry.SessionMarker;
import org.fxt.freexmltoolkit.util.DialogHelper;
import org.fxt.freexmltoolkit.util.ProjectLinks;
import org.fxt.freexmltoolkit.util.VersionUtil;

/** Shell "About" dialog (ported from the legacy MainController). */
public final class AboutDialog {

    private static final Logger logger = LogManager.getLogger(AboutDialog.class);

    @FXML private HBox header;
    @FXML private ImageView logo;
    @FXML private Label versionPill;
    @FXML private GridPane info;
    @FXML private Label copyright;
    @FXML private HBox links;
    @FXML private Button sponsorButton;
    @FXML private Button reportButton;

    /** Controller instance of {@code /pages/dialogs/AboutDialog.fxml}; created by {@link #build(Window)}. */
    private AboutDialog() {
    }

    /** Builds the dialog. {@code owner} may be null (no owner window). */
    public static Dialog<Void> build(Window owner) {
        final String version = VersionUtil.getVersion();
        final String buildTs = VersionUtil.getBuildTimestampFormatted();

        Dialog<Void> dialog = DialogHelper.createDialog(null, null, null);
        dialog.setTitle(I18n.t("AboutDialog.about-freexmltoolkit"));
        dialog.initModality(Modality.APPLICATION_MODAL);
        if (owner != null) {
            dialog.initOwner(owner);
        }

        DialogPane dialogPane = dialog.getDialogPane();
        dialogPane.setPrefWidth(560);

        // Set the window icon once the dialog is showing (the Scene/Window does not
        // exist yet at build time, so this cannot be done here directly).
        dialog.setOnShowing(evt -> {
            try {
                javafx.stage.Stage stage = (javafx.stage.Stage) dialogPane.getScene().getWindow();
                stage.getIcons().setAll(org.fxt.freexmltoolkit.FxtGui.appIcons());
            } catch (Exception e) {
                logger.warn("Could not load logo for about dialog window.", e);
            }
        });

        AboutDialog view = new AboutDialog();
        dialogPane.setContent(FxmlViews.loadContent(view, "/pages/dialogs/AboutDialog.fxml"));
        view.fill(version, buildTs);

        ButtonType copyVersionType = new ButtonType(I18n.t("AboutDialog.copy-version"), ButtonBar.ButtonData.LEFT);
        ButtonType checkUpdatesType = new ButtonType(I18n.t("AboutDialog.check-for-updates"), ButtonBar.ButtonData.LEFT);
        dialogPane.getButtonTypes().addAll(copyVersionType, checkUpdatesType, ButtonType.CLOSE);

        Button copyBtn = (Button) dialogPane.lookupButton(copyVersionType);
        copyBtn.setGraphic(new IconifyIcon("bi-clipboard"));
        copyBtn.addEventFilter(ActionEvent.ACTION, evt -> {
            javafx.scene.input.Clipboard.getSystemClipboard().setContent(
                    java.util.Map.of(javafx.scene.input.DataFormat.PLAIN_TEXT,
                            "FreeXmlToolkit " + version
                                    + (buildTs.isBlank() ? "" : " (build " + buildTs + ")")));
            copyBtn.setText(I18n.t("AboutDialog.copied"));
            javafx.animation.PauseTransition pt = new javafx.animation.PauseTransition(Duration.seconds(1.5));
            pt.setOnFinished(e -> copyBtn.setText(I18n.t("AboutDialog.copy-version")));
            pt.play();
            evt.consume();
        });

        Button updatesBtn = (Button) dialogPane.lookupButton(checkUpdatesType);
        updatesBtn.setGraphic(new IconifyIcon("bi-arrow-clockwise"));
        if (!org.fxt.freexmltoolkit.service.AdminPolicy.current().updatesAllowed()) {
            updatesBtn.setDisable(true);
            updatesBtn.setTooltip(new javafx.scene.control.Tooltip(I18n.t("AboutDialog.updates-are-managed-by-your")));
        }
        updatesBtn.addEventFilter(ActionEvent.ACTION, evt -> {
            evt.consume();
            checkForUpdatesFromAbout(updatesBtn);
        });

        return dialog;
    }

    /** Fills the data-dependent parts of the loaded layout. */
    private void fill(String version, String buildTs) {
        try {
            logo.setImage(new Image(Objects.requireNonNull(
                    AboutDialog.class.getResourceAsStream("/img/logo.png"))));
        } catch (Exception e) {
            logger.warn("Could not load logo for about dialog graphic.", e);
            header.getChildren().remove(logo);
        }
        versionPill.setText("v" + version);

        int row = 0;
        addInfoRow(info, row++, I18n.t("AboutDialog.version"), version);
        if (!buildTs.isBlank()) {
            addInfoRow(info, row++, I18n.t("AboutDialog.build"), buildTs);
        }
        addInfoRow(info, row++, "Java", System.getProperty("java.version", "?")
                + "  (" + System.getProperty("java.vm.vendor", "?") + ")");
        addInfoRow(info, row++, "JavaFX", System.getProperty("javafx.runtime.version", "?"));
        addInfoRow(info, row++, I18n.t("AboutDialog.os"), System.getProperty("os.name", "?") + " "
                + System.getProperty("os.version", "") + "  (" + System.getProperty("os.arch", "?") + ")");
        addLinkRow(info, row++, I18n.t("AboutDialog.website"), "about-website",
                ProjectLinks.WEBSITE_URL.replaceFirst("^https://", ""),
                () -> openExternalUrl(ProjectLinks.WEBSITE_URL));
        addLinkRow(info, row++, I18n.t("AboutDialog.contact"), "about-contact",
                ProjectLinks.CONTACT_EMAIL, ProjectLinks::writeMail);

        copyright.setText(I18n.t("AboutDialog.copyright-2024-2026-all-rights", VersionUtil.getVendor()));
        sponsorButton.setGraphic(ProjectLinks.sponsorIcon(16));
        if (!org.fxt.freexmltoolkit.controls.dialogs.ErrorReportDialog.isAvailable()) {
            links.getChildren().remove(reportButton);
        }
    }

    @FXML
    public void onLicense() {
        openExternalUrl("http://www.apache.org/licenses/LICENSE-2.0");
    }

    @FXML
    public void onGitHub() {
        openExternalUrl(ProjectLinks.GITHUB_URL);
    }

    @FXML
    public void onSponsor() {
        openExternalUrl(ProjectLinks.SPONSORS_URL);
    }

    @FXML
    public void onDocs() {
        openExternalUrl(ProjectLinks.DOCS_URL);
    }

    @FXML
    public void onIssues() {
        openExternalUrl(ProjectLinks.ISSUES_URL);
    }

    @FXML
    public void onReportProblem() {
        org.fxt.freexmltoolkit.controls.dialogs.ErrorReportDialog.show(
                links.getScene() == null ? null : links.getScene().getWindow(), null);
    }

    /** Convenience: build and show. */
    public static void show(Window owner) {
        build(owner).showAndWait();
    }

    private static void addInfoRow(GridPane grid, int row, String key, String value) {
        Label k = new Label(key);
        k.getStyleClass().add("fxt-about-key");
        Label v = new Label(value);
        v.getStyleClass().add("fxt-about-value");
        v.setWrapText(true);
        grid.add(k, 0, row);
        grid.add(v, 1, row);
    }

    private static void addLinkRow(GridPane grid, int row, String key, String id, String text, Runnable action) {
        Label k = new Label(key);
        k.getStyleClass().add("fxt-about-key");
        javafx.scene.control.Hyperlink link = new javafx.scene.control.Hyperlink(text);
        link.setId(id);
        link.getStyleClass().add("fxt-about-value");
        // a Hyperlink has its own padding and focus border; aligned with the plain values beside it
        link.setStyle("-fx-padding: 0; -fx-border-width: 0;");
        link.setOnAction(e -> action.run());
        grid.add(k, 0, row);
        grid.add(link, 1, row);
    }

    private static void openExternalUrl(String url) {
        ProjectLinks.openInBrowser(url);
    }

    // Ported verbatim from MainController.checkForUpdatesFromAbout.
    private static void checkForUpdatesFromAbout(Button trigger) {
        String original = trigger.getText();
        trigger.setText(I18n.t("AboutDialog.checking"));
        trigger.setDisable(true);

        UpdateCheckService service = ServiceRegistry.get(UpdateCheckService.class);
        service.checkForUpdates()
                .whenComplete((updateInfo, ex) -> {
                    org.fxt.freexmltoolkit.service.telemetry.UsageEvents.updateCheck(
                            "manual", UpdateActionRunner.usageResult(updateInfo, ex),
                            UpdateActionRunner.failureReason(updateInfo, ex));
                    Platform.runLater(() -> {
                        trigger.setText(original);
                        trigger.setDisable(false);
                        if (ex != null) {
                            showUpdateCheckError(ex);
                            return;
                        }
                        if (updateInfo != null && updateInfo.updateAvailable()) {
                            showUpdateDialog(updateInfo);
                        } else if (updateInfo != null && updateInfo.checkFailed()
                                && !org.fxt.freexmltoolkit.service.UpdateCheckServiceImpl.FAILURE_DISABLED_BY_POLICY
                                        .equals(updateInfo.failureReason())) {
                            // a failed check is no "you are running the latest version"
                            org.fxt.freexmltoolkit.util.DialogHelper.showWarning(I18n.t("AboutDialog.update-check-failed"),
                                    I18n.t("AboutDialog.could-not-check-for-updates"),
                                    UpdateActionRunner.describe(updateInfo));
                        } else {
                            Alert info = org.fxt.freexmltoolkit.util.DialogHelper.createStyledAlert(
                                    Alert.AlertType.INFORMATION, I18n.t("AboutDialog.up-to-date"),
                                    I18n.t("AboutDialog.you-are-running-the-latest"),
                                    I18n.t("AboutDialog.freexmltoolkit-is-current",
                                            updateInfo != null ? updateInfo.currentVersion()
                                                    : VersionUtil.getVersion()));
                            info.initOwner(trigger.getScene().getWindow());
                            info.showAndWait();
                        }
                    });
                });
    }

    // Ported from MainController.showUpdateCheckError (helper of checkForUpdatesFromAbout).
    private static void showUpdateCheckError(Throwable ex) {
        org.fxt.freexmltoolkit.util.DialogHelper.showWarning(I18n.t("AboutDialog.update-check-failed"),
                I18n.t("AboutDialog.could-not-check-for-updates"),
                org.fxt.freexmltoolkit.service.NetworkErrors.describe(ex));
    }

    // Ported from MainController.showUpdateDialog (helper of checkForUpdatesFromAbout).
    public static void showUpdateDialog(UpdateInfo updateInfo) {
        try {
            UpdateNotificationDialog dialog = new UpdateNotificationDialog(updateInfo);
            dialog.showAndWait().ifPresent(action -> {
                if (action == UpdateNotificationDialog.UpdateAction.DOWNLOAD_AND_INSTALL) {
                    startAutoUpdate(updateInfo);
                }
            });
        } catch (Exception e) {
            logger.error("Failed to show update dialog", e);
        }
    }

    // Ported from MainController.startAutoUpdate (helper of showUpdateDialog).
    private static void startAutoUpdate(UpdateInfo updateInfo) {
        if (!confirmNoOtherInstances()) {
            logger.info("Auto-update postponed: other application instances are running");
            return;
        }
        logger.info("Starting auto-update to version {}", updateInfo.latestVersion());
        try {
            UpdateProgressDialog progressDialog = new UpdateProgressDialog(updateInfo);
            progressDialog.startUpdate(result -> {
                if (result.success()) {
                    logger.info("Auto-update initiated successfully. Application will restart.");
                } else {
                    logger.warn("Auto-update failed: {}", result.errorMessage());
                    // update_download / update_apply already carry the failure: show, don't report again
                    Platform.runLater(() -> org.fxt.freexmltoolkit.util.DialogHelper.showErrorAlert(
                            I18n.t("AboutDialog.update-failed"), I18n.t("AboutDialog.could-not-complete-the-update"),
                            I18n.t("AboutDialog.update-failed-try-again", result.errorMessage())));
                }
            });
        } catch (Exception | LinkageError e) {
            // A LinkageError here means the installation changed under this process,
            // typically because another instance has already installed the update.
            logger.error("Could not start the auto-update", e);
            org.fxt.freexmltoolkit.util.DialogHelper.showError(I18n.t("AboutDialog.update-failed"),
                    I18n.t("AboutDialog.the-update-could-not-be"),
                    I18n.t("AboutDialog.the-installation-was-changed-while"), e);
        }
    }

    /**
     * The updater replaces the installation, which breaks every other running instance
     * (they lose their JARs mid-session). Asks the user to close them first.
     *
     * @return {@code true} when no other instance runs (any more), {@code false} on cancel
     */
    private static boolean confirmNoOtherInstances() {
        SessionMarker marker = SessionMarker.createDefault();
        long ownPid = ProcessHandle.current().pid();
        int others;
        while ((others = marker.otherLiveSessions(ownPid)) > 0) {
            boolean retry = org.fxt.freexmltoolkit.util.DialogHelper.showConfirmation(I18n.t("AboutDialog.update"),
                    I18n.t("AboutDialog.close-the-other-freexmltoolkit-windows"), otherInstancesMessage(others),
                    I18n.t("AboutDialog.retry"), I18n.t("AboutDialog.cancel"));
            if (!retry) {
                return false;
            }
        }
        return true;
    }

    static String otherInstancesMessage(int others) {
        return (others == 1
                ? I18n.t("AboutDialog.running-in-one-other-window")
                : I18n.t("AboutDialog.running-in-other-windows", others))
                + " " + I18n.t("AboutDialog.the-update-replaces-the-installed");
    }
}
