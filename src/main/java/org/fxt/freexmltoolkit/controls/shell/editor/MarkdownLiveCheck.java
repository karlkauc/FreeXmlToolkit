package org.fxt.freexmltoolkit.controls.shell.editor;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;

import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.util.Duration;

import org.fxt.freexmltoolkit.di.ServiceRegistry;
import org.fxt.freexmltoolkit.service.PropertiesService;
import org.fxt.freexmltoolkit.service.markdown.MarkdownIndex;
import org.fxt.freexmltoolkit.service.markdown.MarkdownLint;

/**
 * The check while typing of a Markdown file ({@code .md}, {@code .markdown}): a pause in typing checks
 * the text ({@link MarkdownLint}: links, anchors and images, references, headings, tables, code fences,
 * front matter) off the FX thread and lists the findings in the PROBLEMS panel (source {@value #SOURCE}).
 */
final class MarkdownLiveCheck {

    /** Problem source of the check's findings. */
    static final String SOURCE = "Markdown";
    /** Setting: check Markdown files while typing (default on). */
    static final String SETTING = "markdown.liveCheck";
    /** Pause in typing before a check. */
    static final Duration DELAY = Duration.millis(800);
    /** Larger schemas are not checked while typing. */
    static final int MAX_CHARS = 1024 * 1024;

    /** One worker for all tabs: a check waits for the one before. */
    private static final ExecutorService WORKER = org.fxt.freexmltoolkit.service.telemetry.ErrorReportingThreadPoolExecutor.fixed(1, r -> {
        Thread t = new Thread(r, "markdown-live-check");
        t.setDaemon(true);
        return t;
    }, "worker.markdownlivecheck");

    private final EditorHost host;
    private final EditorTab tab;
    private final PauseTransition pause = new PauseTransition(DELAY);
    private int generation;
    private List<MarkdownLint.Finding> last = List.of();

    private MarkdownLiveCheck(EditorHost host, EditorTab tab) {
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

    /** Checks the tab while typing when it holds Markdown. */
    static void install(EditorHost host, EditorTab tab) {
        if (tab.markdown()) {
            new MarkdownLiveCheck(host, tab);
        }
    }

    /** @return whether Markdown files are checked while typing */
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
            List<MarkdownLint.Finding> found;
            try {
                found = MarkdownLint.check(MarkdownIndex.of(text), dir, MarkdownLint::readSmall);
            } catch (RuntimeException e) {
                found = List.of();
            }
            List<MarkdownLint.Finding> result = found;
            Platform.runLater(() -> show(result, gen));
        });
    }

    private void show(List<MarkdownLint.Finding> found, int gen) {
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
        for (MarkdownLint.Finding f : last) {
            problems.add(problem(f));
        }
        if (!problems.equals(host.getActiveProblems())) {
            host.setActiveProblems(problems);
        }
    }

    /** A finding as a PROBLEMS row. */
    static ValidationProblem problem(MarkdownLint.Finding f) {
        return new ValidationProblem(SOURCE, f.severity(), Math.max(1, f.line()), f.message(), "markdown-" + f.code(), null,
                List.of(), f.column());
    }
}
