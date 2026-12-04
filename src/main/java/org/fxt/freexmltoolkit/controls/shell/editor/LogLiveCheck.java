package org.fxt.freexmltoolkit.controls.shell.editor;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;

import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.util.Duration;

import org.fxt.freexmltoolkit.di.ServiceRegistry;
import org.fxt.freexmltoolkit.service.PropertiesService;
import org.fxt.freexmltoolkit.service.text.LogFile;

/**
 * The error list of a log file ({@code .log}): a pause in typing (or the load) reads the log
 * ({@link LogFile}) off the FX thread and lists its ERROR / FATAL entries as errors and WARN entries as
 * warnings in the PROBLEMS panel (source {@value #SOURCE}); the rule is the message with its numbers and
 * ids left out, so grouping by rule gathers the same error.
 */
final class LogLiveCheck {

    /** Problem source of the check's findings. */
    static final String SOURCE = "Log";
    /** Setting: list a log's errors and warnings (default on). */
    static final String SETTING = "log.liveCheck";
    /** Pause in typing before a check. */
    static final Duration DELAY = Duration.millis(800);
    /** Larger schemas are not checked while typing. */
    static final int MAX_CHARS = 5 * 1024 * 1024;

    /** One worker for all tabs: a check waits for the one before. */
    private static final ExecutorService WORKER = org.fxt.freexmltoolkit.service.telemetry.ErrorReportingThreadPoolExecutor.fixed(1, r -> {
        Thread t = new Thread(r, "log-live-check");
        t.setDaemon(true);
        return t;
    }, "worker.loglivecheck");

    private final EditorHost host;
    private final EditorTab tab;
    private final PauseTransition pause = new PauseTransition(DELAY);
    private int generation;
    private List<ValidationProblem> last = List.of();

    private LogLiveCheck(EditorHost host, EditorTab tab) {
        this.host = host;
        this.tab = tab;
        pause.setOnFinished(e -> check());
        tab.view.getCodeArea().textProperty().addListener((obs, oldText, newText) -> pause.playFromStart());
        tab.selectedProperty().addListener((obs, was, now) -> {
            if (now) {
                // after the host replaced the panel's rows with the newly active document's kept result
                Platform.runLater(this::publish);
            }
        });
        pause.playFromStart();
    }

    /** Lists the errors of the tab when it holds a log. */
    static void install(EditorHost host, EditorTab tab) {
        if (tab.document.getFileType() == EditorFileType.OTHER && LogFile.isLog(tab.document.getPath())) {
            new LogLiveCheck(host, tab);
        }
    }

    /** @return whether a log's errors are listed */
    static boolean enabled() {
        try {
            return !"false".equalsIgnoreCase(ServiceRegistry.get(PropertiesService.class).get(SETTING));
        } catch (RuntimeException e) {
            return true;
        }
    }

    private void check() {
        String text = tab.view.getText();
        if (!enabled() || text == null || text.isBlank() || text.length() > MAX_CHARS) {
            show(List.of(), ++generation);
            return;
        }
        int gen = ++generation;
        WORKER.submit(() -> {
            List<ValidationProblem> found;
            try {
                found = findings(text);
            } catch (RuntimeException e) {
                found = List.of();
            }
            List<ValidationProblem> result = found;
            Platform.runLater(() -> show(result, gen));
        });
    }

    private void show(List<ValidationProblem> found, int gen) {
        if (gen != generation) {
            return; // a newer check is on its way
        }
        last = found;
        if (tab.isSelected()) {
            publish();
        }
    }

    /** Replaces this check's entries in the PROBLEMS panel (other sources stay). */
    private void publish() {
        List<ValidationProblem> problems = new ArrayList<>();
        for (ValidationProblem p : host.getActiveProblems()) {
            if (!SOURCE.equals(p.source())) {
                problems.add(p);
            }
        }
        problems.addAll(last);
        if (!problems.equals(host.getActiveProblems())) {
            host.setActiveProblems(problems);
        }
    }

    /** Most entries listed. */
    static final int LIMIT = 5000;

    /** The ERROR / FATAL / WARN entries as PROBLEMS rows. */
    static List<ValidationProblem> findings(String text) {
        List<ValidationProblem> rows = new ArrayList<>();
        for (LogFile.Entry e : LogFile.of(text).entries()) {
            String severity = "ERROR".equals(e.level()) || "FATAL".equals(e.level()) ? "error" : "WARN".equals(e.level()) ? "warning" : null;
            if (severity == null) {
                continue;
            }
            if (rows.size() >= LIMIT) {
                break;
            }
            String failure = e.failures().isEmpty() ? "" : " - " + e.failures().get(e.failures().size() - 1).type();
            String message = (e.logger() == null ? "" : e.logger() + ": ") + (e.message() == null ? "" : e.message()) + failure;
            rows.add(new ValidationProblem(SOURCE, severity, e.line(), message, LogFile.template(e.message()) + failure, null,
                    List.of(), 0));
        }
        return rows;
    }
}
