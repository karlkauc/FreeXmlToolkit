package org.fxt.freexmltoolkit.controls.shell;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.function.Supplier;

import javafx.application.Platform;
import javafx.stage.Window;

import org.fxt.freexmltoolkit.controls.dialogs.ErrorReportDialog;
import org.fxt.freexmltoolkit.controls.v2.xmleditor.view.ToastNotification;
import org.fxt.freexmltoolkit.i18n.I18n;
import org.fxt.freexmltoolkit.service.ErrorExplanations;
import org.fxt.freexmltoolkit.service.telemetry.ErrorSignature;
import org.fxt.freexmltoolkit.service.telemetry.Telemetry;
import org.fxt.freexmltoolkit.util.DialogHelper;

/**
 * Tells the user about failures nobody else reports: an uncaught exception or a background task that failed. They
 * used to reach only the log and the anonymous telemetry, so an action just did nothing. The notice is a toast that
 * does not interrupt: what happened in plain words ({@link ErrorExplanations}), with <b>Details</b> (the error
 * dialog with the technical details) and <b>Send error report…</b>; for too little memory a link to the memory
 * setting instead of the details.
 *
 * <p>The same failure (by its {@link ErrorSignature} hash) is shown once per session, at most
 * {@value #MAX_PER_MINUTE} notices a minute; failures of the user's input, cancellations and interruptions are not
 * shown, nor anything while {@code fxt.suppressErrorDialogs} is set (tests).
 */
public final class UnexpectedErrorNotifier {

    static final int MAX_PER_MINUTE = 3;
    /** How long the notice stays (the mouse over it keeps it). */
    static final double DISPLAY_MS = 12_000;

    private static final Set<String> SHOWN = ConcurrentHashMap.newKeySet();
    private static final Deque<Long> RECENT = new ArrayDeque<>();

    private static volatile Supplier<Window> owner = () -> null;
    private static volatile Consumer<String> openSettings = section -> { };
    /** Test hook: receives each notice instead of (or before) the toast. */
    private static volatile Consumer<Notice> listener;

    /** A notice shown (tests). */
    public record Notice(Throwable error, ErrorExplanations.Explanation explanation, List<String> actions) {
    }

    private UnexpectedErrorNotifier() {
    }

    /**
     * Installs the notice as the telemetry's unexpected-failure listener.
     *
     * @param ownerSupplier the main window (the toast is anchored to it)
     * @param settingsOpener opens the Settings page at a section key (memory setting)
     */
    public static void install(Supplier<Window> ownerSupplier, Consumer<String> settingsOpener) {
        owner = ownerSupplier;
        openSettings = settingsOpener;
        Telemetry.setUnexpectedFailureListener(UnexpectedErrorNotifier::onFailure);
    }

    /** Handles one failure (any thread). */
    static void onFailure(Throwable failure) {
        if (failure == null || failure instanceof CancellationException || failure instanceof InterruptedException) {
            return;
        }
        ErrorExplanations.Explanation explanation = ErrorExplanations.explain(failure);
        if (explanation.userInput() || !admit(failure)) {
            return;
        }
        Platform.runLater(() -> show(failure, explanation));
    }

    /** Deduplication per session and the rate limit. */
    private static boolean admit(Throwable failure) {
        String key;
        try {
            key = ErrorSignature.of(failure).hash();
        } catch (Throwable e) {
            key = failure.getClass().getName();
        }
        if (!SHOWN.add(key)) {
            return false;
        }
        synchronized (RECENT) {
            long now = System.currentTimeMillis();
            while (!RECENT.isEmpty() && now - RECENT.peekFirst() > 60_000) {
                RECENT.pollFirst();
            }
            if (RECENT.size() >= MAX_PER_MINUTE) {
                return false;
            }
            RECENT.addLast(now);
            return true;
        }
    }

    private static void show(Throwable failure, ErrorExplanations.Explanation explanation) {
        Window window = owner.get();
        List<ToastNotification.Action> actions = new ArrayList<>();
        if (explanation.kind() == ErrorExplanations.Kind.OUT_OF_MEMORY) {
            actions.add(new ToastNotification.Action("unexpected-error-memory",
                    I18n.t("UnexpectedErrorNotifier.memory-settings"), () -> openSettings.accept("appearance")));
        } else {
            actions.add(new ToastNotification.Action("unexpected-error-details", I18n.t("UnexpectedErrorNotifier.details"),
                    () -> DialogHelper.showFailure(I18n.t("UnexpectedErrorNotifier.title"),
                            I18n.t("UnexpectedErrorNotifier.something-went-wrong"), failure, false)));
        }
        if (ErrorReportDialog.isAvailable()) {
            actions.add(new ToastNotification.Action("unexpected-error-report", I18n.t("DialogHelper.send-error-report"),
                    () -> ErrorReportDialog.show(owner.get(), failure)));
        }
        Consumer<Notice> hook = listener;
        if (hook != null) {
            hook.accept(new Notice(failure, explanation, actions.stream().map(ToastNotification.Action::id).toList()));
        }
        if (Boolean.getBoolean("fxt.suppressErrorDialogs")) {
            return;
        }
        String text = explanation.what() + " " + explanation.remedy();
        ToastNotification.notice(window, text, explanation.kind() == ErrorExplanations.Kind.OUT_OF_MEMORY
                ? ToastNotification.Type.WARNING : ToastNotification.Type.ERROR, DISPLAY_MS, actions);
    }

    /** Test hook: notices go here too; {@code null} removes it. */
    static void setListener(Consumer<Notice> hook) {
        listener = hook;
    }

    /** Test hook: forgets what was shown. */
    static void reset() {
        SHOWN.clear();
        synchronized (RECENT) {
            RECENT.clear();
        }
    }
}
