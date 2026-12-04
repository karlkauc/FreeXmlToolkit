package org.fxt.freexmltoolkit.controls.shell.editor;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;

import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.util.Duration;

import org.fxt.freexmltoolkit.controls.SchematronErrorDetector.SchematronError;
import org.fxt.freexmltoolkit.di.ServiceRegistry;
import org.fxt.freexmltoolkit.service.PropertiesService;

/**
 * The check while typing of a Schematron tab: a pause in typing runs the Schematron check
 * ({@link SchematronCheckRunner}: XML syntax, structure, XPath, semantics, best practice) off the
 * FX thread and lists its findings in the PROBLEMS panel (source {@value #SOURCE}), where the
 * Properties pane shows those of the selected element. Mirrors {@link XsltLiveCheck}.
 */
final class SchematronLiveCheck {

    /** Problem source of the check's findings. */
    static final String SOURCE = "Schematron";
    /** Setting: check Schematron files while typing (default on). */
    static final String SETTING = "schematron.liveCheck";
    /** Pause in typing before a check. */
    static final Duration DELAY = Duration.millis(800);
    /** Larger schemas are not checked while typing. */
    static final int MAX_CHARS = 1024 * 1024;

    /** One worker for all tabs: a check waits for the one before. */
    private static final ExecutorService WORKER = org.fxt.freexmltoolkit.service.telemetry.ErrorReportingThreadPoolExecutor.fixed(1, r -> {
        Thread t = new Thread(r, "schematron-live-check");
        t.setDaemon(true);
        return t;
    }, "worker.schematronlivecheck");

    private final EditorHost host;
    private final EditorTab tab;
    private final PauseTransition pause = new PauseTransition(DELAY);
    private int generation;
    private List<SchematronError> last = List.of();

    private SchematronLiveCheck(EditorHost host, EditorTab tab) {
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

    /** Checks the tab while typing when it holds a Schematron schema. */
    static void install(EditorHost host, EditorTab tab) {
        if (tab.document.getFileType() == EditorFileType.SCHEMATRON) {
            new SchematronLiveCheck(host, tab);
        }
    }

    /** @return whether Schematron files are checked while typing */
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
            List<SchematronError> found;
            try {
                found = SchematronCheckRunner.checkResult(text).issues();
            } catch (RuntimeException e) {
                found = List.of();
            }
            List<SchematronError> result = found;
            Platform.runLater(() -> show(result, gen));
        });
    }

    private void show(List<SchematronError> found, int gen) {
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
        for (SchematronError e : last) {
            problems.add(problem(e));
        }
        if (!problems.equals(host.getActiveProblems())) {
            host.setActiveProblems(problems);
        }
    }

    /** A finding as a PROBLEMS row: errors, warnings, and best-practice notes as hints. */
    static ValidationProblem problem(SchematronError e) {
        String severity = switch (e.severity()) {
            case ERROR -> "error";
            case WARNING -> "warning";
            case INFO -> "info";
        };
        return new ValidationProblem(SOURCE, severity, Math.max(0, e.line()), e.message(),
                e.type() == null ? null : e.type().name(), null, List.of(), Math.max(0, e.column()));
    }
}
