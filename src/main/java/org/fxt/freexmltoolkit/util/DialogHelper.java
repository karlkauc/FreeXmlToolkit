package org.fxt.freexmltoolkit.util;

import java.util.Optional;

import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ChoiceDialog;
import javafx.scene.control.Dialog;
import javafx.scene.control.DialogPane;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Separator;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextInputDialog;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.stage.Window;

import org.fxt.freexmltoolkit.controls.dialogs.ErrorReportDialog;
import org.fxt.freexmltoolkit.controls.icons.IconifyIcon;
import org.fxt.freexmltoolkit.controls.shell.DialogTheming;
import org.fxt.freexmltoolkit.controls.shell.ThemeManager;
import org.fxt.freexmltoolkit.i18n.I18n;
import org.fxt.freexmltoolkit.service.ErrorExplanations;
import org.fxt.freexmltoolkit.service.NetworkErrors;
import org.fxt.freexmltoolkit.service.telemetry.Telemetry;

/**
 * Utility class for creating consistent, modern dialogs across the application.
 *
 * <p>Provides factory methods for:
 * <ul>
 *   <li>Standard Alerts (Information, Warning, Error, Confirmation) with icons</li>
 *   <li>Custom dialogs with styled headers</li>
 *   <li>Dialog content builders (sections, feature items, info boxes)</li>
 *   <li>Consistent CSS class application</li>
 * </ul>
 *
 * <p>All dialogs look like the shell: {@link DialogTheming} gives them the shell's stylesheets,
 * the current light/dark theme and the {@code fxt-dialog} root class (the dialog rules live in
 * {@code unified-shell.css}); the factories here also set an owner window
 * ({@link #defaultOwner()}) and a type icon whose colour is a CSS role, not a hex value.
 *
 * @since 2.0
 */
public class DialogHelper {

    /**
     * Private constructor to prevent instantiation of this utility class.
     */
    private DialogHelper() {
        // Utility class
    }

    /**
     * Returns the shell stylesheets for a popup window that is not a {@link Dialog} (the theme
     * sheet sits right before {@code unified-shell.css}, as {@link ThemeManager} places it).
     * Dialogs do not need this: {@link DialogTheming} styles them.
     */
    public static java.util.List<String> getThemeStylesheets() {
        var sheets = new java.util.ArrayList<>(DialogTheming.shellStylesheets());
        var theme = DialogHelper.class.getResource(
                ThemeManager.currentIsDark() ? "/css/dark-theme.css" : "/css/light-theme.css");
        if (theme != null) {
            sheets.add(Math.max(0, sheets.size() - 1), theme.toExternalForm());
        }
        return ThemeManager.withGeneratedSheets(sheets);
    }

    // ============================================
    // OWNER + THEMING OF EVERY DIALOG
    // ============================================

    /**
     * The window a new dialog belongs to: the focused application window, otherwise the first
     * showing one (the main window). {@code null} before any window shows.
     */
    public static Window defaultOwner() {
        Window fallback = null;
        for (Window window : Window.getWindows()) {
            if (!(window instanceof Stage) || !window.isShowing()) {
                continue;
            }
            if (window.isFocused()) {
                return window;
            }
            if (fallback == null) {
                fallback = window;
            }
        }
        return fallback;
    }

    /**
     * Prepares any dialog (also a {@link Dialog} subclass, from its constructor): shell theming
     * and, unless it already has one, the {@link #defaultOwner() default owner}, so it opens
     * centred over the application window. A caller may still {@code initOwner} it afterwards.
     *
     * @return {@code dialog}, for chaining
     */
    public static <D extends Dialog<?>> D prepare(D dialog) {
        DialogTheming.apply(dialog);
        if (dialog.getOwner() == null && !dialog.isShowing()) {
            Window owner = defaultOwner();
            if (owner != null) {
                try {
                    dialog.initOwner(owner);
                } catch (IllegalStateException alreadyShown) {
                    // a reused dialog that has been visible before keeps its owner
                }
            }
        }
        return dialog;
    }

    /** A type icon for a dialog header; its colour comes from the pane's type class in CSS. */
    private static IconifyIcon dialogIcon(String iconLiteral) {
        IconifyIcon icon = new IconifyIcon(iconLiteral);
        icon.setIconSize(28);
        icon.getStyleClass().add(DIALOG_ICON_CLASS);
        return icon;
    }

    private static final String DIALOG_ICON_CLASS = "fxt-dialog-icon";
    /** Pane class of input dialogs (text, choice, forms): primary-coloured icon. */
    private static final String INPUT_CLASS = "input";

    /**
     * Creates a themed, owned text input dialog (pencil icon, OK / Cancel) without showing it.
     *
     * @param title   window title
     * @param header  header text (what is asked, e.g. "Rename element 'order'")
     * @param label   label before the field (nullable)
     * @param initial initial value (nullable)
     */
    public static TextInputDialog createTextInputDialog(String title, String header, String label,
                                                        String initial) {
        TextInputDialog dialog = new TextInputDialog(initial == null ? "" : initial);
        dialog.setTitle(title);
        dialog.setHeaderText(header);
        dialog.setContentText(label);
        dialog.setGraphic(dialogIcon("bi-pencil-square"));
        dialog.getDialogPane().getStyleClass().add(INPUT_CLASS);
        return prepare(dialog);
    }

    /** As {@link #createTextInputDialog(String, String, String, String)}, title etc. set by the caller. */
    public static TextInputDialog createTextInputDialog(String initial) {
        return createTextInputDialog(null, null, null, initial);
    }

    /**
     * Asks for a text in a themed input dialog.
     *
     * @return the entered text, empty when cancelled
     */
    public static Optional<String> promptText(String title, String header, String label, String initial) {
        return createTextInputDialog(title, header, label, initial).showAndWait();
    }

    /** Creates a themed, owned choice dialog (list icon, OK / Cancel) without showing it. */
    public static <T> ChoiceDialog<T> createChoiceDialog(String title, String header, String label,
                                                         T initial, java.util.Collection<T> choices) {
        ChoiceDialog<T> dialog = new ChoiceDialog<>(initial, choices);
        dialog.setTitle(title);
        dialog.setHeaderText(header);
        dialog.setContentText(label);
        dialog.setGraphic(dialogIcon("bi-list-check"));
        dialog.getDialogPane().getStyleClass().add(INPUT_CLASS);
        return prepare(dialog);
    }

    /**
     * Lets the user pick one of {@code choices} in a themed choice dialog.
     *
     * @return the chosen value, empty when cancelled
     */
    public static <T> Optional<T> choose(String title, String header, String label, T initial,
                                         java.util.Collection<T> choices) {
        return createChoiceDialog(title, header, label, initial, choices).showAndWait();
    }

    /**
     * Creates a themed, owned, application-modal dialog for custom content (the caller adds
     * content, button types and a result converter).
     *
     * @param title       window title
     * @param header      header text (nullable)
     * @param iconLiteral header icon (nullable: none)
     */
    public static <R> Dialog<R> createDialog(String title, String header, String iconLiteral) {
        Dialog<R> dialog = new Dialog<>();
        dialog.setTitle(title);
        dialog.setHeaderText(header);
        if (iconLiteral != null) {
            dialog.setGraphic(dialogIcon(iconLiteral));
        }
        dialog.getDialogPane().getStyleClass().add(INPUT_CLASS);
        return prepare(dialog);
    }

    /**
     * Enumeration of dialog header color themes.
     *
     * <p>Each theme provides a consistent color scheme for dialog headers,
     * including CSS style class and hex color code.
     */
    public enum HeaderTheme {
        /** Primary blue theme for main actions */
        PRIMARY("dialog-header-primary", "#007bff"),
        /** Success green theme for confirmations */
        SUCCESS("dialog-header-success", "#28a745"),
        /** Info cyan theme for informational dialogs */
        INFO("dialog-header-info", "#17a2b8"),
        /** Warning yellow theme for cautions */
        WARNING("dialog-header-warning", "#ffc107"),
        /** Danger red theme for errors and destructive actions */
        DANGER("dialog-header-danger", "#dc3545"),
        /** Purple theme for special dialogs */
        PURPLE("dialog-header-purple", "#9c27b0");

        private final String styleClass;
        private final String color;

        HeaderTheme(String styleClass, String color) {
            this.styleClass = styleClass;
            this.color = color;
        }

        /**
         * Gets the style class.
         *
         * @return The style class.
         */
        public String getStyleClass() {
            return styleClass;
        }

        /**
         * Gets the color.
         *
         * @return The color hex string.
         */
        public String getColor() {
            return color;
        }
    }

    /**
     * Enumeration of info box type variants.
     *
     * <p>Each type provides a visual style for information boxes including
     * CSS style class and icon literal.
     */
    public enum InfoBoxType {
        /** Info style with circle icon */
        INFO("dialog-info-box-info", "bi-info-circle"),
        /** Success style with check icon */
        SUCCESS("dialog-info-box-success", "bi-check-circle"),
        /** Warning style with exclamation icon */
        WARNING("dialog-info-box-warning", "bi-exclamation-triangle"),
        /** Danger style with X icon */
        DANGER("dialog-info-box-danger", "bi-x-circle");

        private final String styleClass;
        private final String iconLiteral;

        InfoBoxType(String styleClass, String iconLiteral) {
            this.styleClass = styleClass;
            this.iconLiteral = iconLiteral;
        }

        /**
         * Gets the style class.
         *
         * @return The style class.
         */
        public String getStyleClass() {
            return styleClass;
        }

        /**
         * Gets the icon literal.
         *
         * @return The icon literal.
         */
        public String getIconLiteral() {
            return iconLiteral;
        }
    }

    // ============================================
    // STANDARD ALERTS
    // ============================================

    /**
     * Shows an information alert with icon.
     *
     * @param title the alert title
     * @param header the alert header text
     * @param content the alert content text
     */
    public static void showInformation(String title, String header, String content) {
        showAlert(Alert.AlertType.INFORMATION, title, header, content, "bi-info-circle");
    }

    /**
     * Shows a warning alert with icon.
     *
     * @param title the alert title
     * @param header the alert header text
     * @param content the alert content text
     */
    public static void showWarning(String title, String header, String content) {
        showAlert(Alert.AlertType.WARNING, title, header, content, "bi-exclamation-triangle");
    }

    /**
     * Shows an information with an action button next to the close button (e.g. "Open Report").
     *
     * @param actionText the action button's text
     * @param closeText  the close button's text
     * @return true when the user chose the action
     */
    public static boolean showInformationWithAction(String title, String header, String content,
                                                    String actionText, String closeText) {
        Alert alert = createAlert(Alert.AlertType.INFORMATION, title, header, content, "bi-info-circle");
        ButtonType action = new ButtonType(actionText, ButtonBar.ButtonData.OK_DONE);
        ButtonType close = new ButtonType(closeText, ButtonBar.ButtonData.CANCEL_CLOSE);
        alert.getButtonTypes().setAll(action, close);
        Optional<ButtonType> result = alert.showAndWait();
        return result.isPresent() && result.get() == action;
    }

    /**
     * Shows a warning with an action button next to the close button (e.g. "Go to Error").
     *
     * @param actionText the action button's text
     * @param closeText  the close button's text
     * @return true when the user chose the action
     */
    public static boolean showWarningWithAction(String title, String header, String content,
                                                String actionText, String closeText) {
        Alert alert = createAlert(Alert.AlertType.WARNING, title, header, content, "bi-exclamation-triangle");
        ButtonType action = new ButtonType(actionText, ButtonBar.ButtonData.OK_DONE);
        ButtonType close = new ButtonType(closeText, ButtonBar.ButtonData.CANCEL_CLOSE);
        alert.getButtonTypes().setAll(action, close);
        Optional<ButtonType> result = alert.showAndWait();
        return result.isPresent() && result.get() == action;
    }

    /**
     * Shows an error alert with icon.
     *
     * @param title the alert title
     * @param header the alert header text
     * @param content the alert content text
     */
    public static void showError(String title, String header, String content) {
        showError(title, header, content, null);
    }

    /**
     * Shows an error alert for a failure whose cause is known: the cause is reported to the
     * anonymous error telemetry (exception classes and code locations only), the texts are shown.
     *
     * @param cause the failure behind the dialog (nullable: falls back to the fixed code)
     */
    public static void showError(String title, String header, String content, Throwable cause) {
        if (cause != null) {
            Telemetry.reportUnlessUserInput(cause, dialogWhere(title));
        } else {
            Telemetry.reportError(ERROR_DIALOG_CODE, dialogWhere(title));
        }
        if (Boolean.getBoolean("fxt.suppressErrorDialogs")) {
            return;
        }
        showAlert(Alert.AlertType.ERROR, title, header, content, "bi-x-circle");
    }

    /**
     * The telemetry {@code where} of a dialog: {@code dialog.<English title>} for a title from the bundle,
     * {@code dialog.other} for a title built in code (it may carry names or paths).
     */
    static String dialogWhere(String title) {
        String english = I18n.englishIfKnown(title);
        return "dialog." + (english == null ? "other" : english);
    }

    /** Fixed telemetry error code for plain error alerts that carry no throwable. */
    private static final String ERROR_DIALOG_CODE = "ui.error_dialog";

    /**
     * Raises an unmistakable modal error dialog for a failed action (an operation
     * that could not be performed).
     *
     * <p>This is the single entry point the activity panels use to surface real
     * failures. It is suppressed when the system property
     * {@code fxt.suppressErrorDialogs} is set (the test task sets it) so that
     * headless TestFX runs, which deliberately exercise error paths, are never
     * blocked by a modal {@code showAndWait()} on the FX thread.
     *
     * @param title   the error dialog's window title (e.g. "PDF generation failed")
     * @param message the failure message
     */
    public static void notifyActionFailure(String title, String message) {
        notifyActionFailure(title, message, true);
    }

    /**
     * Same as {@link #notifyActionFailure(String, String)}, with control over the error
     * telemetry.
     *
     * @param reportError {@code false} when the failure is already recorded by the action's
     *                    own usage event (e.g. a failed transformation is an
     *                    {@code xslt_transform} event with status {@code error} /
     *                    {@code invalid_input}); reporting it again as an app error would
     *                    count a broken user stylesheet as an application failure
     */
    public static void notifyActionFailure(String title, String message, boolean reportError) {
        if (reportError) {
            // Anonymous error telemetry: only a fixed code + the dialog title slug, never the message.
            Telemetry.reportError(ACTION_FAILED_CODE, dialogWhere(title));
        }
        if (Boolean.getBoolean("fxt.suppressErrorDialogs")) {
            return;
        }
        // Not showError: that reports every alert itself, which made reportError=false count user
        // errors as app errors (ui.error_dialog next to an invalid_input event) and reportError=true
        // count the same failure twice (ui.action_failed + ui.error_dialog).
        showErrorAlert(title, null, message);
    }

    /**
     * Shows an error alert without reporting it, for failures whose telemetry is already recorded
     * (by the action's own usage event, or by the caller).
     *
     * @param title   the alert title
     * @param header  the alert header text (nullable)
     * @param content the alert content text
     */
    public static void showErrorAlert(String title, String header, String content) {
        if (Boolean.getBoolean("fxt.suppressErrorDialogs")) {
            return;
        }
        showAlert(Alert.AlertType.ERROR, title, header, content, "bi-x-circle");
    }

    /**
     * Raises a modal error dialog for a failed action following the app-wide
     * <em>"what happened · (technical detail) · what to do"</em> template.
     *
     * <p>The dialog's <b>header</b> states, in plain language, what went wrong; the
     * <b>content</b> tells the user how to fix it or what options they have (a
     * remedy). This is the recommended way to surface failures — a bare
     * {@code exception.getMessage()} rarely tells the user what to do next.
     *
     * <p>Like {@link #notifyActionFailure(String, String)}, this is suppressed when
     * the system property {@code fxt.suppressErrorDialogs} is set, so headless
     * TestFX runs that deliberately exercise error paths are never blocked by a
     * modal {@code showAndWait()}.
     *
     * @param title        the error dialog's window title (e.g. "Open from URL")
     * @param whatHappened a plain-language summary of the failure (shown as header)
     * @param remedy       what the user can do about it / which options they have
     */
    public static void showActionError(String title, String whatHappened, String remedy) {
        showActionErrorWithDetail(title, whatHappened, remedy, null, null, true);
    }

    /**
     * Same as {@link #showActionError(String, String, String)} but attaches the raw
     * technical detail of a {@link Throwable} as expandable content, so the plain
     * headline/remedy stays readable while power users can still inspect the cause.
     *
     * @param title        the error dialog's window title
     * @param whatHappened a plain-language summary of the failure (shown as header)
     * @param remedy       what the user can do about it / which options they have
     * @param detail       the underlying cause; its message + stack trace are shown
     *                     in a collapsible "Technical details" section (may be null)
     */
    public static void showActionError(String title, String whatHappened, String remedy, Throwable detail) {
        showActionError(title, whatHappened, remedy, detail, true);
    }

    /**
     * As {@link #showActionError(String, String, String, Throwable)}, with control over the error
     * telemetry.
     *
     * @param reportError {@code false} when the failure is already recorded by the action's own
     *                    usage event (otherwise it would count twice)
     */
    public static void showActionError(String title, String whatHappened, String remedy, Throwable detail,
                                       boolean reportError) {
        if ((remedy == null || remedy.isBlank()) && detail != null) {
            // no remedy of the caller's own: why it failed and what to do, from the failure itself
            remedy = explanationText(ErrorExplanations.explain(detail));
        }
        showActionErrorWithDetail(title, whatHappened, remedy,
                detail == null ? null : getStackTraceAsString(detail), detail, reportError);
    }

    /**
     * Same as {@link #showActionError(String, String, String)} but attaches a raw
     * technical detail string (e.g. a runner's {@code "ERROR: …"} output) as
     * collapsible content. Use this when the failure is reported as a message rather
     * than an exception.
     *
     * @param title           the error dialog's window title
     * @param whatHappened    a plain-language summary of the failure (shown as header)
     * @param remedy          what the user can do about it / which options they have
     * @param technicalDetail the raw technical message shown in a collapsible
     *                        "Technical details" section (may be null/blank)
     */
    public static void showActionError(String title, String whatHappened, String remedy, String technicalDetail) {
        showActionErrorWithDetail(title, whatHappened, remedy, technicalDetail, null, true);
    }

    /**
     * As {@link #showActionError(String, String, String, String)}, with control over the error
     * telemetry.
     *
     * @param reportError {@code false} when the failure is already recorded by the action's own
     *                    usage event (otherwise it would count twice)
     */
    public static void showActionError(String title, String whatHappened, String remedy, String technicalDetail,
                                       boolean reportError) {
        showActionErrorWithDetail(title, whatHappened, remedy, technicalDetail, null, reportError);
    }

    /**
     * Shows a failed action in words the user understands, whatever the cause: the header says what did not work
     * ({@code whatHappened}), the text why and what to do ({@link ErrorExplanations}: missing or locked file, full
     * disk, network, not well-formed XML, too little memory, an internal error …); the raw failure stays in the
     * technical details, with "Send error report…". A failure caused by the user's input or environment is not
     * reported as an application error.
     *
     * @param title        the dialog's window title
     * @param whatHappened what did not work, e.g. "The file could not be saved."
     * @param cause        the failure (nullable: then only the texts are shown)
     */
    public static void showFailure(String title, String whatHappened, Throwable cause) {
        showFailure(title, whatHappened, cause, true);
    }

    /**
     * As {@link #showFailure(String, String, Throwable)}, with control over the error telemetry.
     *
     * @param reportError {@code false} when the action's own usage event recorded the failure already
     */
    public static void showFailure(String title, String whatHappened, Throwable cause, boolean reportError) {
        ErrorExplanations.Explanation explanation = ErrorExplanations.explain(cause);
        showActionErrorWithDetail(title, whatHappened, explanationText(explanation),
                cause == null ? null : getStackTraceAsString(cause), cause,
                reportError && !explanation.userInput());
    }

    /** @return why an action failed and what to do, as the text of an error dialog or a status line */
    public static String explanationText(ErrorExplanations.Explanation explanation) {
        return explanation.whatWithDetail() + "\n\n" + explanation.remedy();
    }

    /**
     * Shows a failed network action: the header says what did not work ({@code whatHappened}), the text why (proxy
     * sign-in, certificate, unknown server, HTTP status …) and what to do ({@link NetworkErrors#reason},
     * {@link NetworkErrors#remedy}); the raw failure stays in the technical details. A recognised network failure is
     * the user's environment, so it is not reported as an application error.
     *
     * @param title        the dialog's window title
     * @param whatHappened what did not work, e.g. "The update could not be downloaded."
     * @param cause        the failure (a {@link org.fxt.freexmltoolkit.service.NetworkException} or any exception)
     */
    public static void showNetworkError(String title, String whatHappened, Throwable cause) {
        showActionErrorWithDetail(title, whatHappened, networkExplanation(cause),
                cause == null ? null : getStackTraceAsString(cause), cause,
                !NetworkErrors.isNetworkFailure(cause));
    }

    /** @return why a network action failed and what to do, as the text of an error dialog */
    public static String networkExplanation(Throwable cause) {
        String reason = NetworkErrors.reason(cause);
        String remedy = NetworkErrors.remedy(cause);
        if (remedy.isEmpty()) {
            remedy = I18n.t("NetworkErrors.generic-remedy");
        }
        if (reason.isEmpty()) {
            return remedy;
        }
        return Character.toUpperCase(reason.charAt(0)) + reason.substring(1) + "\n\n" + remedy;
    }

    /** Fixed telemetry error code for action-failure dialogs that have no throwable. */
    private static final String ACTION_FAILED_CODE = "ui.action_failed";

    private static void showActionErrorWithDetail(String title, String whatHappened, String remedy,
                                                  String detailText, Throwable cause, boolean reportError) {
        // Anonymous error telemetry (never the message / detail text, which may contain paths);
        // skipped when the action's own usage event already recorded the failure.
        if (reportError) {
            if (cause != null) {
                Telemetry.reportUnlessUserInput(cause, dialogWhere(title));
            } else {
                Telemetry.reportError(ACTION_FAILED_CODE, dialogWhere(title));
            }
        }
        if (Boolean.getBoolean("fxt.suppressErrorDialogs")) {
            return;
        }
        Alert alert = createAlert(Alert.AlertType.ERROR, title, whatHappened, remedy, "bi-x-circle");
        if (detailText != null && !detailText.isBlank()) {
            VBox expandableContent = new VBox(5);
            expandableContent.setPadding(new Insets(10));
            Label label = new Label(I18n.t("DialogHelper.technical-details"));
            TextArea textArea = new TextArea(detailText);
            textArea.setEditable(false);
            textArea.setWrapText(false);
            textArea.setMaxWidth(Double.MAX_VALUE);
            textArea.setMaxHeight(Double.MAX_VALUE);
            VBox.setVgrow(textArea, Priority.ALWAYS);
            expandableContent.getChildren().addAll(label, textArea);
            addErrorReportButton(expandableContent, alert, cause);
            alert.getDialogPane().setExpandableContent(expandableContent);
        } else {
            addErrorReportButtonToButtonBar(alert, cause);
        }
        alert.showAndWait();
    }

    /**
     * Appends a right-aligned "Send error report…" button to an error dialog's detail area
     * (only when anonymous error reporting is enabled).
     */
    private static void addErrorReportButton(VBox detailArea, Alert alert, Throwable cause) {
        Button report = ErrorReportDialog.createReportButton(
                () -> alert.getDialogPane().getScene() == null ? null : alert.getDialogPane().getScene().getWindow(),
                cause);
        if (report != null) {
            HBox row = new HBox(report);
            row.setAlignment(Pos.CENTER_RIGHT);
            detailArea.getChildren().add(row);
        }
    }

    /**
     * For error dialogs without a detail area: offers "Send error report…" as a left-aligned
     * button in the button bar (the dialog stays open while the report dialog is shown).
     */
    private static void addErrorReportButtonToButtonBar(Alert alert, Throwable cause) {
        if (!ErrorReportDialog.isAvailable()) {
            return;
        }
        ButtonType reportType = new ButtonType(I18n.t("DialogHelper.send-error-report"), ButtonBar.ButtonData.LEFT);
        alert.getButtonTypes().add(reportType);
        Button report = (Button) alert.getDialogPane().lookupButton(reportType);
        IconifyIcon icon = new IconifyIcon("bi-send");
        icon.setIconSize(16);
        report.setGraphic(icon);
        report.addEventFilter(javafx.event.ActionEvent.ACTION, evt -> {
            evt.consume();
            ErrorReportDialog.show(alert.getDialogPane().getScene() == null ? null
                    : alert.getDialogPane().getScene().getWindow(), cause);
        });
    }

    /**
     * Curated, reusable remedy texts for the most common failure classes, so error
     * dialogs consistently tell the user <em>what to do next</em> instead of dumping
     * a raw exception message. Compose with {@link #showActionError} /
     * {@link PanelStatus}-style failure reporting.
     */
    public static final class Remedies {
        private Remedies() {
        }

        /** A file could not be read. */
        public static final String FILE_UNREADABLE = I18n.t("DialogHelper.remedy-file-unreadable");
        /** A file could not be written / saved. */
        public static final String FILE_UNWRITABLE = I18n.t("DialogHelper.remedy-file-unwritable");
        /** @return the remedy when a network / remote resource could not be reached */
        public static String network() {
            return I18n.t("NetworkErrors.generic-remedy");
        }

        /** @return the remedy when a URL could not be fetched */
        public static String urlFetch() {
            return I18n.t("DialogHelper.remedy-url-fetch");
        }
        /** A schema was invalid or could not be applied. */
        public static final String INVALID_SCHEMA = I18n.t("DialogHelper.remedy-invalid-schema");
        /** An XSLT / XQuery transformation failed. */
        public static final String TRANSFORM = I18n.t("DialogHelper.remedy-transform");
        /** An export could not be completed. */
        public static final String EXPORT = I18n.t("DialogHelper.remedy-export");
    }

    /**
     * Shows a confirmation dialog with icon.
     *
     * @param title the dialog title
     * @param header the dialog header text
     * @param content the dialog content text
     * @return true if user clicked OK, false otherwise
     */
    public static boolean showConfirmation(String title, String header, String content) {
        Alert alert = createAlert(Alert.AlertType.CONFIRMATION, title, header, content, "bi-question-circle");
        Optional<ButtonType> result = alert.showAndWait();
        return result.isPresent() && result.get() == ButtonType.OK;
    }

    /**
     * Creates a themed, icon-decorated alert WITHOUT showing it, so callers can
     * customize it first (custom button types, owner window, …) and call
     * {@code showAndWait()} themselves. The icon follows the alert type
     * (info/question/warning/error in the matching semantic color).
     *
     * @param type    the alert type
     * @param title   the alert window title
     * @param header  the alert header text
     * @param content the alert content text
     * @return the configured, styled alert
     */
    public static Alert createStyledAlert(Alert.AlertType type, String title, String header, String content) {
        String iconLiteral = iconFor(type);
        if (type == Alert.AlertType.ERROR) {
            // An error the user is shown counts as an error, wherever the alert is built.
            Telemetry.reportError(ERROR_DIALOG_CODE, dialogWhere(title));
        }
        return createAlert(type, title, header, content, iconLiteral);
    }

    /**
     * Creates a themed, owned alert of {@code type} with its type icon and no texts yet (the
     * caller sets title, header, content and buttons). Unlike {@link #createStyledAlert} it
     * reports nothing to the error telemetry.
     */
    public static Alert createAlert(Alert.AlertType type) {
        return createAlert(type, null, null, null, iconFor(type));
    }

    private static String iconFor(Alert.AlertType type) {
        return switch (type) {
            case WARNING -> "bi-exclamation-triangle";
            case ERROR -> "bi-x-circle";
            case CONFIRMATION -> "bi-question-circle";
            default -> "bi-info-circle";
        };
    }

    /**
     * Shows a confirmation dialog with custom button labels.
     *
     * @param title the dialog title
     * @param header the dialog header text
     * @param content the dialog content text
     * @param yesText the text for the "yes" button
     * @param noText the text for the "no" button
     * @return true if user clicked yes, false otherwise
     */
    public static boolean showConfirmation(String title, String header, String content,
                                          String yesText, String noText) {
        Alert alert = createAlert(Alert.AlertType.CONFIRMATION, title, header, content, "bi-question-circle");

        ButtonType yesButton = new ButtonType(yesText, ButtonBar.ButtonData.YES);
        ButtonType noButton = new ButtonType(noText, ButtonBar.ButtonData.NO);
        alert.getButtonTypes().setAll(yesButton, noButton);

        Optional<ButtonType> result = alert.showAndWait();
        return result.isPresent() && result.get() == yesButton;
    }

    /**
     * Shows an error alert for an exception.
     *
     * @param title the alert title
     * @param header the alert header
     * @param exception the exception to display
     */
    public static void showException(String title, String header, Exception exception) {
        Telemetry.reportError(exception, dialogWhere(title));
        Alert alert = createAlert(Alert.AlertType.ERROR, title, header,
                                  exception.getMessage(), "bi-bug");

        // Create expandable Exception content
        VBox expandableContent = new VBox(5);
        expandableContent.setPadding(new Insets(10));

        TextArea textArea = new TextArea(getStackTraceAsString(exception));
        textArea.setEditable(false);
        textArea.setWrapText(false);
        textArea.setMaxWidth(Double.MAX_VALUE);
        textArea.setMaxHeight(Double.MAX_VALUE);

        VBox.setVgrow(textArea, Priority.ALWAYS);
        expandableContent.getChildren().add(textArea);
        addErrorReportButton(expandableContent, alert, exception);
        alert.getDialogPane().setExpandableContent(expandableContent);

        alert.showAndWait();
    }

    // ============================================
    // CUSTOM DIALOGS
    // ============================================

    /**
     * Creates a dialog header with icon and text.
     *
     * @param title the header title
     * @param subtitle the header subtitle (can be null)
     * @param iconLiteral the icon literal
     * @param theme the color theme
     * @return the header VBox
     */
    public static VBox createDialogHeader(String title, String subtitle,
                                         String iconLiteral, HeaderTheme theme) {
        VBox header = new VBox();
        header.getStyleClass().addAll("dialog-header", theme.getStyleClass());

        HBox headerContent = new HBox(12);
        headerContent.setAlignment(Pos.CENTER_LEFT);

        // Icon: colour from the header class (dialog-header-<theme> in unified-shell.css)
        IconifyIcon icon = new IconifyIcon(iconLiteral);
        icon.setIconSize(28);

        // Title and subtitle
        VBox textBox = new VBox(2);
        Label titleLabel = new Label(title);
        titleLabel.getStyleClass().add("dialog-header-title");
        textBox.getChildren().add(titleLabel);

        if (subtitle != null && !subtitle.isEmpty()) {
            Label subtitleLabel = new Label(subtitle);
            subtitleLabel.getStyleClass().add("dialog-header-subtitle");
            textBox.getChildren().add(subtitleLabel);
        }

        headerContent.getChildren().addAll(icon, textBox);
        header.getChildren().add(headerContent);

        return header;
    }

    // ============================================
    // CONTENT BUILDERS
    // ============================================

    /**
     * Creates a dialog section (card) with title.
     *
     * @param title the section title
     * @param subtitle the section subtitle (can be null)
     * @return the section VBox
     */
    public static VBox createSection(String title, String subtitle) {
        VBox section = new VBox(12);
        section.getStyleClass().add("dialog-section");
        section.setPadding(new Insets(20));

        if (title != null) {
            Label titleLabel = new Label(title);
            titleLabel.getStyleClass().add("dialog-section-title");
            section.getChildren().add(titleLabel);
        }

        if (subtitle != null) {
            Label subtitleLabel = new Label(subtitle);
            subtitleLabel.getStyleClass().add("dialog-section-subtitle");
            section.getChildren().add(subtitleLabel);
        }

        return section;
    }

    /**
     * Creates a feature item with icon, title, and description.
     *
     * @param iconLiteral the icon literal
     * @param iconColor the icon color (hex string)
     * @param title the feature title
     * @param description the feature description
     * @return the feature HBox
     */
    public static HBox createFeatureItem(String iconLiteral, String iconColor,
                                        String title, String description) {
        HBox feature = new HBox(15);
        feature.getStyleClass().add("dialog-feature-item");
        feature.setAlignment(Pos.TOP_LEFT);

        // Icon
        IconifyIcon icon = new IconifyIcon(iconLiteral);
        icon.setIconSize(24);
        icon.setIconColor(Color.web(iconColor));
        icon.getStyleClass().add("dialog-feature-icon");

        // Text
        VBox textBox = new VBox(5);
        HBox.setHgrow(textBox, Priority.ALWAYS);

        Label titleLabel = new Label(title);
        titleLabel.getStyleClass().add("dialog-feature-title");

        Label descLabel = new Label(description);
        descLabel.getStyleClass().add("dialog-feature-description");
        descLabel.setWrapText(true);

        textBox.getChildren().addAll(titleLabel, descLabel);
        feature.getChildren().addAll(icon, textBox);

        return feature;
    }

    /**
     * Creates an info box (tip, note, warning, etc.).
     *
     * @param type the info box type
     * @param title the info box title
     * @param text the info box text
     * @return the info box VBox
     */
    public static VBox createInfoBox(InfoBoxType type, String title, String text) {
        VBox infoBox = new VBox(10);
        infoBox.getStyleClass().addAll("dialog-info-box", type.getStyleClass());
        infoBox.setPadding(new Insets(15));

        HBox header = new HBox(10);
        header.setAlignment(Pos.CENTER_LEFT);

        IconifyIcon icon = new IconifyIcon(type.getIconLiteral());
        icon.setIconSize(20);

        Label titleLabel = new Label(title);
        titleLabel.getStyleClass().add("dialog-info-box-title");

        header.getChildren().addAll(icon, titleLabel);
        infoBox.getChildren().add(header);

        if (text != null && !text.isEmpty()) {
            Label textLabel = new Label(text);
            textLabel.getStyleClass().add("dialog-info-box-text");
            textLabel.setWrapText(true);
            infoBox.getChildren().add(textLabel);
        }

        return infoBox;
    }

    /**
     * Creates a group label for categorizing content.
     *
     * @param text the label text
     * @param styleClass the CSS style class (e.g., "dialog-group-label-primary")
     * @return the label
     */
    public static Label createGroupLabel(String text, String styleClass) {
        Label label = new Label(text);
        label.getStyleClass().addAll("dialog-group-label", styleClass);
        return label;
    }

    /**
     * Creates a separator.
     *
     * @return the separator
     */
    public static Separator createSeparator() {
        Separator separator = new Separator();
        separator.getStyleClass().add("dialog-separator");
        return separator;
    }

    // ============================================
    // PRIVATE HELPERS
    // ============================================

    /**
     * Creates and shows a standard alert dialog.
     *
     * @param type        the alert type
     * @param title       the alert window title
     * @param header      the alert header text
     * @param content     the alert content text
     * @param iconLiteral the Bootstrap icon literal for the alert graphic
     */
    private static void showAlert(Alert.AlertType type, String title, String header,
                                 String content, String iconLiteral) {
        Alert alert = createAlert(type, title, header, content, iconLiteral);
        alertPresenter.accept(alert);
    }

    /** Shows a plain alert; tests replace it to run the display path without a modal dialog. */
    static java.util.function.Consumer<Alert> alertPresenter = Alert::showAndWait;

    /**
     * Creates a standard alert with icon and themed styling.
     *
     * @param type        the alert type (INFORMATION, WARNING, ERROR, CONFIRMATION)
     * @param title       the alert window title
     * @param header      the alert header text
     * @param content     the alert content text
     * @param iconLiteral the Bootstrap icon literal for the alert graphic
     * @return the configured Alert instance
     */
    private static Alert createAlert(Alert.AlertType type, String title, String header,
                                    String content, String iconLiteral) {
        Alert alert = new Alert(type);
        alert.setTitle(title);
        alert.setHeaderText(header);
        alert.setContentText(content);

        // Type icon: its colour follows the pane's type class (unified-shell.css, -fxt-* tokens)
        if (iconLiteral != null) {
            alert.setGraphic(dialogIcon(iconLiteral));
        }

        DialogPane dialogPane = alert.getDialogPane();
        prepare(alert);

        // Add type-specific style class
        String typeClass = switch (type) {
            case INFORMATION -> "information";
            case WARNING -> "warning";
            case ERROR -> "error";
            case CONFIRMATION -> "confirmation";
            default -> "";
        };
        if (!typeClass.isEmpty()) {
            dialogPane.getStyleClass().add(typeClass);
        }

        return alert;
    }

    // ============================================
    // HELP DIALOGS
    // ============================================

    /**
     * Creates a keyboard shortcut item for help dialogs.
     *
     * @param shortcut    the keyboard shortcut text (e.g., "Ctrl+Z")
     * @param description the shortcut description
     * @return the shortcut HBox
     */
    public static HBox createShortcutItem(String shortcut, String description) {
        HBox item = new HBox(15);
        item.setAlignment(Pos.CENTER_LEFT);
        item.getStyleClass().add("dialog-shortcut-item");

        // Shortcut key badge
        Label keyLabel = new Label(shortcut);
        keyLabel.getStyleClass().add("dialog-shortcut-key");
        keyLabel.setMinWidth(120);

        // Description
        Label descLabel = new Label(description);
        descLabel.getStyleClass().add("dialog-shortcut-description");

        item.getChildren().addAll(keyLabel, descLabel);
        return item;
    }

    /**
     * Creates a section title for help dialogs.
     *
     * @param iconLiteral the icon literal
     * @param iconColor   the icon color
     * @param title       the section title
     * @return the section title HBox
     */
    public static HBox createHelpSectionTitle(String iconLiteral, String iconColor, String title) {
        HBox titleBox = new HBox(10);
        titleBox.setAlignment(Pos.CENTER_LEFT);
        titleBox.setPadding(new Insets(0, 0, 5, 0));

        IconifyIcon icon = new IconifyIcon(iconLiteral);
        icon.setIconSize(20);
        icon.setIconColor(Color.web(iconColor));

        Label label = new Label(title);
        label.getStyleClass().add("dialog-section-title");

        titleBox.getChildren().addAll(icon, label);
        return titleBox;
    }

    /**
     * Creates a styled help dialog with features and keyboard shortcuts.
     *
     * @param title          the window title
     * @param headerTitle    the header title
     * @param headerSubtitle the header subtitle
     * @param iconLiteral    the header icon
     * @param theme          the header theme
     * @param features       list of feature items (each String[3]: iconLiteral, title, description)
     * @param shortcuts      list of shortcut items (each String[2]: shortcut, description)
     * @return the configured dialog
     */
    public static Dialog<ButtonType> createHelpDialog(
            String title,
            String headerTitle,
            String headerSubtitle,
            String iconLiteral,
            HeaderTheme theme,
            java.util.List<String[]> features,
            java.util.List<String[]> shortcuts) {

        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.setTitle(title);
        dialog.initModality(Modality.APPLICATION_MODAL);
        prepare(dialog);

        DialogPane dialogPane = dialog.getDialogPane();

        // Create header
        VBox header = createDialogHeader(headerTitle, headerSubtitle, iconLiteral, theme);

        // Create content
        VBox content = new VBox(20);
        content.setPadding(new Insets(25));
        content.getStyleClass().add("dialog-help-content");

        // Features section
        if (features != null && !features.isEmpty()) {
            VBox featuresSection = createSection("Features", null);
            featuresSection.getStyleClass().add("dialog-help-section");

            VBox featuresContent = new VBox(12);
            String[] colors = {"#007bff", "#28a745", "#17a2b8", "#fd7e14", "#6f42c1", "#e83e8c"};
            int colorIndex = 0;

            for (String[] feature : features) {
                if (feature.length >= 3) {
                    HBox featureItem = createFeatureItem(
                            feature[0],
                            colors[colorIndex % colors.length],
                            feature[1],
                            feature[2]
                    );
                    featuresContent.getChildren().add(featureItem);
                    colorIndex++;
                }
            }
            featuresSection.getChildren().add(featuresContent);
            content.getChildren().add(featuresSection);
        }

        // Keyboard shortcuts section
        if (shortcuts != null && !shortcuts.isEmpty()) {
            VBox shortcutsSection = new VBox(15);
            shortcutsSection.getStyleClass().add("dialog-help-section");

            // Section header
            HBox sectionHeader = createHelpSectionTitle("bi-keyboard", "#6f42c1", "Keyboard Shortcuts");
            shortcutsSection.getChildren().add(sectionHeader);

            // Shortcuts grid
            VBox shortcutsContent = new VBox(8);
            for (String[] shortcut : shortcuts) {
                if (shortcut.length >= 2) {
                    shortcutsContent.getChildren().add(
                            createShortcutItem(shortcut[0], shortcut[1])
                    );
                }
            }
            shortcutsSection.getChildren().add(shortcutsContent);
            content.getChildren().add(shortcutsSection);
        }

        // Wrap in ScrollPane
        ScrollPane scrollPane = new ScrollPane(content);
        scrollPane.setFitToWidth(true);
        scrollPane.setPrefViewportHeight(400);

        // Main layout
        BorderPane root = new BorderPane();
        root.setTop(header);
        root.setCenter(scrollPane);

        dialogPane.setContent(root);
        dialogPane.setPrefWidth(550);
        dialogPane.getButtonTypes().add(ButtonType.OK);

        // Style the OK button
        Button okButton = (Button) dialogPane.lookupButton(ButtonType.OK);
        if (okButton != null) {
            okButton.getStyleClass().add("dialog-help-ok-button");
        }

        return dialog;
    }

    /**
     * Converts an exception's stack trace to a formatted string representation.
     *
     * <p>The output includes the exception class, message, full stack trace,
     * and any chained causes with their stack traces.
     *
     * @param exception the exception to convert
     * @return the formatted stack trace string
     */
    private static String getStackTraceAsString(Throwable exception) {
        StringBuilder sb = new StringBuilder();
        sb.append(exception.getClass().getName()).append(": ")
          .append(exception.getMessage()).append("\n\n");

        for (StackTraceElement element : exception.getStackTrace()) {
            sb.append("\tat ").append(element.toString()).append("\n");
        }

        // every cause: the root (proxy, certificate, DNS) is usually the deepest one
        java.util.Set<Throwable> seen = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        seen.add(exception);
        for (Throwable cause = exception.getCause(); cause != null && seen.add(cause); cause = cause.getCause()) {
            sb.append("\nCaused by: ").append(cause.getClass().getName())
              .append(": ").append(cause.getMessage()).append("\n");
            for (StackTraceElement element : cause.getStackTrace()) {
                sb.append("\tat ").append(element.toString()).append("\n");
            }
        }

        return sb.toString();
    }
}
