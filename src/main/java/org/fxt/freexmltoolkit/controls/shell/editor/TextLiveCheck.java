package org.fxt.freexmltoolkit.controls.shell.editor;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;

import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.util.Duration;

import org.fxt.freexmltoolkit.di.ServiceRegistry;
import org.fxt.freexmltoolkit.service.PropertiesService;
import org.fxt.freexmltoolkit.service.text.KeyValueFile;
import org.fxt.freexmltoolkit.service.text.TextIndex;
import org.fxt.freexmltoolkit.service.text.TextLint;

/**
 * The check while typing of a plain text file (no CSV, Markdown or log): a pause in typing checks the text
 * ({@link TextLint}: invisible characters, mixed line endings and indentation, duplicate keys of a
 * properties / ini / env file, invalid identifiers and dates) off the FX thread and lists the findings
 * in the PROBLEMS panel (source {@value #SOURCE}).
 */
final class TextLiveCheck {

    /** Problem source of the check's findings. */
    static final String SOURCE = "Text";
    /** Setting: check text files while typing (default on). */
    static final String SETTING = "text.liveCheck";
    /** Pause in typing before a check. */
    static final Duration DELAY = Duration.millis(800);
    /** Larger schemas are not checked while typing. */
    static final int MAX_CHARS = 5 * 1024 * 1024;

    /** One worker for all tabs: a check waits for the one before. */
    private static final ExecutorService WORKER = org.fxt.freexmltoolkit.service.telemetry.ErrorReportingThreadPoolExecutor.fixed(1, r -> {
        Thread t = new Thread(r, "text-live-check");
        t.setDaemon(true);
        return t;
    }, "worker.textlivecheck");

    private final EditorHost host;
    private final EditorTab tab;
    private final PauseTransition pause = new PauseTransition(DELAY);
    private int generation;
    private List<TextLint.Finding> last = List.of();

    private TextLiveCheck(EditorHost host, EditorTab tab) {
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

    /** Checks the tab while typing when it holds plain text (not CSV, not Markdown). */
    static void install(EditorHost host, EditorTab tab) {
        if (tab.document.getFileType() == EditorFileType.OTHER && !tab.markdown()
                && !org.fxt.freexmltoolkit.service.csv.CsvDocumentSettings.isCsv(tab.document.getPath())
                && !org.fxt.freexmltoolkit.service.text.LogFile.isLog(tab.document.getPath())) {
            new TextLiveCheck(host, tab);
        }
    }

    /** @return whether text files are checked while typing */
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
        java.nio.file.Path file = tab.document.getPath();
        WORKER.submit(() -> {
            List<TextLint.Finding> found;
            try {
                var kind = KeyValueFile.kindOf(file);
                found = TextLint.check(TextIndex.of(text), kind == null ? null : KeyValueFile.of(text, kind));
            } catch (RuntimeException e) {
                found = List.of();
            }
            List<TextLint.Finding> result = found;
            Platform.runLater(() -> show(result, gen));
        });
    }

    private void show(List<TextLint.Finding> found, int gen) {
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
        for (TextLint.Finding f : last) {
            problems.add(problem(f));
        }
        if (!problems.equals(host.getActiveProblems())) {
            host.setActiveProblems(problems);
        }
    }

    /** A finding as a PROBLEMS row. */
    static ValidationProblem problem(TextLint.Finding f) {
        return new ValidationProblem(SOURCE, f.severity(), Math.max(1, f.line()), f.message(), "text-" + f.code(), null,
                List.of(), Math.max(0, f.column()));
    }
}
