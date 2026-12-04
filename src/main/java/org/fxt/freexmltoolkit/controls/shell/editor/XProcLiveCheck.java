package org.fxt.freexmltoolkit.controls.shell.editor;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;

import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.util.Duration;

import org.fxt.freexmltoolkit.di.ServiceRegistry;
import org.fxt.freexmltoolkit.service.PropertiesService;

/**
 * The check while typing of an XProc tab: a pause in typing compiles the pipeline with XML Calabash
 * without running it ({@link XProcRunner#check}: static errors with their line, refused and
 * unavailable steps) off the FX thread and lists the findings in the PROBLEMS panel (source
 * {@value #SOURCE}), where the Properties pane shows those of the selected step. Mirrors
 * {@link XsltLiveCheck}.
 */
final class XProcLiveCheck {

    /** Problem source of the check's findings. */
    static final String SOURCE = "XProc";
    /** Setting: check pipelines while typing (default on). */
    static final String SETTING = "xproc.liveCheck";
    /** Pause in typing before a check. */
    static final Duration DELAY = Duration.millis(800);
    /** Larger schemas are not checked while typing. */
    static final int MAX_CHARS = 1024 * 1024;

    /** One worker for all tabs: a check waits for the one before. */
    private static final ExecutorService WORKER = org.fxt.freexmltoolkit.service.telemetry.ErrorReportingThreadPoolExecutor.fixed(1, r -> {
        Thread t = new Thread(r, "xproc-live-check");
        t.setDaemon(true);
        return t;
    }, "worker.xproclivecheck");

    private final EditorHost host;
    private final EditorTab tab;
    private final PauseTransition pause = new PauseTransition(DELAY);
    private int generation;
    private List<XProcRunner.Finding> last = List.of();

    private XProcLiveCheck(EditorHost host, EditorTab tab) {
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

    /** Checks the tab while typing when it holds an XProc pipeline. */
    static void install(EditorHost host, EditorTab tab) {
        if (tab.document.getFileType() == EditorFileType.XPROC) {
            new XProcLiveCheck(host, tab);
        }
    }

    /** @return whether pipelines are checked while typing */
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
        java.io.File file = tab.document.getPath() == null ? null : tab.document.getPath().toFile();
        WORKER.submit(() -> {
            List<XProcRunner.Finding> found;
            try {
                found = XProcRunner.check(text, file);
            } catch (RuntimeException e) {
                found = List.of();
            }
            List<XProcRunner.Finding> result = found;
            Platform.runLater(() -> show(result, gen));
        });
    }

    private void show(List<XProcRunner.Finding> found, int gen) {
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
        for (XProcRunner.Finding f : last) {
            problems.add(problem(f));
        }
        if (!problems.equals(host.getActiveProblems())) {
            host.setActiveProblems(problems);
        }
    }

    /** A finding as a PROBLEMS row. */
    static ValidationProblem problem(XProcRunner.Finding f) {
        return new ValidationProblem(SOURCE, f.warning() ? "warning" : "error", Math.max(0, f.line()), f.message(),
                null, null, List.of(), Math.max(0, f.column()));
    }
}
