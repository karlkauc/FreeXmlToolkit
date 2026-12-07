package org.fxt.freexmltoolkit.controls.shell.editor;

import javafx.scene.control.Label;

import org.fxt.freexmltoolkit.controls.icons.IconifyIcon;
import org.fxt.freexmltoolkit.util.DialogHelper;

/**
 * Severity-aware status reporting for the activity side panels.
 *
 * <p>The panels show progress, success and failure of an action in a single inline
 * status {@link Label}. Historically that label was always rendered muted (grey),
 * so a failure was barely distinguishable from a routine progress message. This
 * helper colours the message by severity (and adds a leading icon), and — for a
 * real failure where an action could not be performed — additionally raises an
 * unmistakable modal error dialog via {@link DialogHelper#notifyActionFailure}.
 *
 * <p>The three severity style classes ({@code fxt-status-info},
 * {@code fxt-status-success}, {@code fxt-status-error}) are mutually exclusive;
 * each call replaces whichever was set before. They are defined in
 * {@code unified-shell.css} and override the panels' base label styling.
 */
public final class PanelStatus {

    private static final String INFO = "fxt-status-info";
    private static final String SUCCESS = "fxt-status-success";
    private static final String ERROR = "fxt-status-error";
    private static final String WARNING = "fxt-status-warning";

    private PanelStatus() {
    }

    /** Neutral / progress message (muted, no icon) — e.g. "Generating…". */
    public static void info(Label status, String text) {
        apply(status, text, INFO, null);
    }

    /** A result with a catch (warning colour and icon) - e.g. "Well-formed · schema "a.xsd" not found". */
    public static void warning(Label status, String text) {
        apply(status, text, WARNING, "bi-exclamation-triangle");
    }

    /** Success message (green, check icon) — e.g. "Generated: report.pdf". */
    public static void success(Label status, String text) {
        apply(status, text, SUCCESS, "bi-check-circle");
    }

    /**
     * A precondition that blocks the action (red inline, error icon, <b>no</b> dialog) —
     * e.g. "Select a stylesheet first." / "No document open.". These are expected,
     * mild guards, so they are made visible but do not interrupt with a popup.
     */
    public static void precondition(Label status, String text) {
        apply(status, text, ERROR, "bi-exclamation-triangle");
    }

    /**
     * A real failure: an action could not be performed. The message is shown red
     * inline (error icon) <b>and</b> raised as a modal error dialog so the user is
     * unmistakably informed. A leading {@code "ERROR: "} prefix (as returned by the
     * runners) is stripped for display.
     *
     * @param status      the inline status label
     * @param dialogTitle the error dialog's window title (e.g. "PDF generation failed")
     * @param message     the failure message (may carry an "ERROR: " prefix)
     */
    public static void failure(Label status, String dialogTitle, String message) {
        failure(status, dialogTitle, message, true);
    }

    /**
     * As {@link #failure(Label, String, String)}, with control over the error telemetry: pass
     * {@code reportError=false} when the action's own usage event already records the failure.
     */
    public static void failure(Label status, String dialogTitle, String message, boolean reportError) {
        String clean = strip(message);
        apply(status, clean, ERROR, "bi-x-circle");
        DialogHelper.notifyActionFailure(dialogTitle, clean, reportError);
    }

    /**
     * A real failure, reported with a remedy: the message is shown red inline
     * (error icon) <b>and</b> raised as a modal error dialog that additionally tells
     * the user how to fix it / what options they have (see
     * {@link DialogHelper#showActionError(String, String, String, Throwable)}).
     * This is the preferred variant — a bare failure message rarely tells the user
     * what to do next.
     *
     * @param status       the inline status label
     * @param dialogTitle  the error dialog's window title (e.g. "PDF generation failed")
     * @param whatHappened the failure message (may carry an "ERROR: " prefix)
     * @param remedy       what the user can do about it / which options they have
     * @param detail       the underlying cause for the expandable details (may be null)
     */
    public static void failure(Label status, String dialogTitle, String whatHappened,
                               String remedy, Throwable detail) {
        failure(status, dialogTitle, whatHappened, remedy, detail, true);
    }

    /**
     * As {@link #failure(Label, String, String, String, Throwable)}, with control over the error
     * telemetry: pass {@code reportError=false} when the action's own usage event already records
     * the failure.
     */
    public static void failure(Label status, String dialogTitle, String whatHappened,
                               String remedy, Throwable detail, boolean reportError) {
        String clean = strip(whatHappened);
        apply(status, clean, ERROR, "bi-x-circle");
        DialogHelper.showActionError(dialogTitle, clean, remedy, detail, reportError);
    }

    /**
     * A failure whose cause is known, in words the user understands: the label says what did not work and why
     * (missing or locked file, full disk, network, not well-formed XML, memory …), the dialog adds what to do and
     * the technical details ({@link DialogHelper#showFailure}). Failures caused by the user's input or environment
     * are not reported as application errors.
     *
     * @param whatHappened what did not work, e.g. "The PDF could not be written."
     * @param cause        the failure
     */
    public static void failure(Label status, String dialogTitle, String whatHappened, Throwable cause) {
        String clean = strip(whatHappened);
        var explanation = org.fxt.freexmltoolkit.service.ErrorExplanations.explain(cause);
        apply(status, clean + " " + explanation.what(), ERROR, "bi-x-circle");
        DialogHelper.showFailure(dialogTitle, clean, cause);
    }

    /**
     * A failed network action: the label says what did not work, the dialog why and what to do
     * ({@link DialogHelper#showNetworkError}).
     *
     * @param whatHappened what did not work, e.g. "Download failed"
     * @param cause        the failure
     */
    public static void networkFailure(Label status, String dialogTitle, String whatHappened, Throwable cause) {
        String clean = strip(whatHappened);
        String reason = org.fxt.freexmltoolkit.service.NetworkErrors.reason(cause);
        apply(status, reason.isEmpty() ? clean : clean + ": " + reason, ERROR, "bi-x-circle");
        DialogHelper.showNetworkError(dialogTitle, clean, cause);
    }

    /**
     * As {@link #failure(Label, String, String, String, Throwable)} but with a raw
     * technical <em>string</em> detail (e.g. a runner's {@code "ERROR: …"} output)
     * shown in the dialog's collapsible "Technical details" section.
     */
    public static void failure(Label status, String dialogTitle, String whatHappened,
                               String remedy, String detail) {
        failure(status, dialogTitle, whatHappened, remedy, detail, true);
    }

    /**
     * As {@link #failure(Label, String, String, String, String)}, with control over the error
     * telemetry: pass {@code reportError=false} when the action's own usage event already records
     * the failure, so it is not counted a second time as a dialog error.
     */
    public static void failure(Label status, String dialogTitle, String whatHappened,
                               String remedy, String detail, boolean reportError) {
        String clean = strip(whatHappened);
        apply(status, clean, ERROR, "bi-x-circle");
        DialogHelper.showActionError(dialogTitle, clean, remedy, detail, reportError);
    }

    private static void apply(Label status, String text, String severityClass, String iconLiteral) {
        status.setText(text);
        status.getStyleClass().removeAll(INFO, SUCCESS, ERROR, WARNING);
        status.getStyleClass().add(severityClass);
        if (iconLiteral != null) {
            IconifyIcon icon = new IconifyIcon(iconLiteral);
            icon.setIconSize(13);
            status.setGraphic(icon);
        } else {
            status.setGraphic(null);
        }
    }

    /** Removes a leading {@code "ERROR:"} / {@code "ERROR "} prefix from a runner message. */
    public static String strip(String message) {
        if (message == null) {
            return "";
        }
        String trimmed = message.strip();
        if (trimmed.regionMatches(true, 0, "ERROR", 0, 5)) {
            String rest = trimmed.substring(5).strip();
            if (rest.startsWith(":")) {
                rest = rest.substring(1).strip();
            }
            return rest;
        }
        return message;
    }
}
