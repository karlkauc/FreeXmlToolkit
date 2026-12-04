package org.fxt.freexmltoolkit.controls.shell.editor;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;

import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.util.Duration;

import org.fxt.freexmltoolkit.di.ServiceRegistry;
import org.fxt.freexmltoolkit.service.PropertiesService;
import org.fxt.freexmltoolkit.service.html.HtmlIndex;
import org.fxt.freexmltoolkit.service.html.HtmlLint;

/**
 * The check while typing of an HTML tab: a pause in typing parses the page like a browser
 * ({@link HtmlLint}: parse errors, duplicate ids, missing anchors, ids and local files, images
 * without alt, skipped heading levels, obsolete markup) off the FX thread and lists the findings in
 * the PROBLEMS panel (source {@value #SOURCE}), where the Properties pane shows those of the
 * selected element. Mirrors {@link XsltLiveCheck}.
 */
final class HtmlLiveCheck {

    /** Problem source of the check's findings. */
    static final String SOURCE = "HTML";
    /** Setting: check HTML files while typing (default on). */
    static final String SETTING = "html.liveCheck";
    /** Pause in typing before a check. */
    static final Duration DELAY = Duration.millis(800);
    /** Larger schemas are not checked while typing. */
    static final int MAX_CHARS = HtmlIndex.MAX_CHARS;

    /** One worker for all tabs: a check waits for the one before. */
    private static final ExecutorService WORKER = org.fxt.freexmltoolkit.service.telemetry.ErrorReportingThreadPoolExecutor.fixed(1, r -> {
        Thread t = new Thread(r, "html-live-check");
        t.setDaemon(true);
        return t;
    }, "worker.htmllivecheck");

    private final EditorHost host;
    private final EditorTab tab;
    private final PauseTransition pause = new PauseTransition(DELAY);
    private int generation;
    private List<HtmlLint.Finding> last = List.of();

    private HtmlLiveCheck(EditorHost host, EditorTab tab) {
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

    /** Checks the tab while typing when it holds an HTML page. */
    static void install(EditorHost host, EditorTab tab) {
        if (tab.document.getFileType() == EditorFileType.HTML) {
            new HtmlLiveCheck(host, tab);
        }
    }

    /** @return whether HTML files are checked while typing */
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
        java.nio.file.Path dir = tab.document.getPath() == null ? null : tab.document.getPath().toAbsolutePath().getParent();
        WORKER.submit(() -> {
            List<HtmlLint.Finding> found;
            try {
                found = HtmlLint.check(HtmlIndex.of(text), dir);
            } catch (RuntimeException e) {
                found = List.of();
            }
            List<HtmlLint.Finding> result = found;
            Platform.runLater(() -> show(result, gen));
        });
    }

    private void show(List<HtmlLint.Finding> found, int gen) {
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
        for (HtmlLint.Finding f : last) {
            problems.add(problem(f));
        }
        if (!problems.equals(host.getActiveProblems())) {
            host.setActiveProblems(problems);
        }
    }

    /** A finding as a PROBLEMS row. */
    static ValidationProblem problem(HtmlLint.Finding f) {
        return new ValidationProblem(SOURCE, f.severity(), Math.max(0, f.line()), f.message(), "html-" + f.code(), null,
                List.of(), Math.max(0, f.column()));
    }
}
