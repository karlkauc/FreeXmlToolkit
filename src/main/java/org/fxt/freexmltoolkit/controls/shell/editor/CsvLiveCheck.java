package org.fxt.freexmltoolkit.controls.shell.editor;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;

import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.util.Duration;

import org.fxt.freexmltoolkit.di.ServiceRegistry;
import org.fxt.freexmltoolkit.service.PropertiesService;
import org.fxt.freexmltoolkit.service.csv.CsvDocumentSettings;
import org.fxt.freexmltoolkit.service.csv.CsvLint;

/**
 * The check while typing of a CSV file ({@code .csv}, {@code .tsv}): a pause in typing reads the text
 * ({@link CsvLint}: quotes, row widths, column names, values that do not fit their column, white space; the
 * values are left to a plugin whose validator takes the file, such as FinDatEx)
 * off the FX thread and lists the findings in the PROBLEMS panel (source {@value #SOURCE}, the cell
 * reference as context), where the Properties pane shows those of the cell or row at the caret.
 */
final class CsvLiveCheck {

    /** Problem source of the check's findings. */
    static final String SOURCE = "CSV";
    /** Setting: check CSV files while typing (default on). */
    static final String SETTING = "csv.liveCheck";
    /** Pause in typing before a check. */
    static final Duration DELAY = Duration.millis(800);
    /** Larger schemas are not checked while typing. */
    static final int MAX_CHARS = 5 * 1024 * 1024;

    /** One worker for all tabs: a check waits for the one before. */
    private static final ExecutorService WORKER = org.fxt.freexmltoolkit.service.telemetry.ErrorReportingThreadPoolExecutor.fixed(1, r -> {
        Thread t = new Thread(r, "csv-live-check");
        t.setDaemon(true);
        return t;
    }, "worker.csvlivecheck");

    /** Property of the tab that holds its check (a static weak map never let go of the tab the check refers to). */
    private static final Object CHECK = CsvLiveCheck.class;

    private final EditorHost host;
    private final EditorTab tab;
    private final PauseTransition pause = new PauseTransition(DELAY);
    private int generation;
    private List<CsvLint.Finding> last = List.of();

    private CsvLiveCheck(EditorHost host, EditorTab tab) {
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

    /** Checks the tab while typing when it holds a CSV file. */
    static void install(EditorHost host, EditorTab tab) {
        if (tab.document.isCsv()) {
            tab.getProperties().put(CHECK, new CsvLiveCheck(host, tab));
        }
    }

    /** @return whether CSV files are checked while typing */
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
        String name = tab.document.displayNameProperty().get();
        WORKER.submit(() -> {
            List<CsvLint.Finding> found;
            try {
                found = CsvLint.check(CsvDocumentSettings.index(text, file));
                if (org.fxt.freexmltoolkit.plugin.PluginManager.getInstance().hasValidatorFor(text, name)) {
                    found = CsvLint.withoutValueChecks(found); // the plugin knows the columns' kinds
                }
            } catch (RuntimeException e) {
                found = List.of();
            }
            List<CsvLint.Finding> result = found;
            Platform.runLater(() -> show(result, gen));
        });
    }

    private void show(List<CsvLint.Finding> found, int gen) {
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
        for (CsvLint.Finding f : last) {
            problems.add(problem(f));
        }
        if (!problems.equals(host.getActiveProblems())) {
            host.setActiveProblems(problems);
        }
    }

    /** A finding as a PROBLEMS row (the cell reference as context). */
    static ValidationProblem problem(CsvLint.Finding f) {
        return new ValidationProblem(SOURCE, f.severity(), Math.max(0, f.line()), f.message(), "csv-" + f.code(), f.cell(),
                List.of(), Math.max(0, f.column()));
    }

    /** Checks the tab again at once (after the delimiter or header setting changed). */
    static void recheck(EditorTab tab) {
        if (tab.getProperties().get(CHECK) instanceof CsvLiveCheck check) {
            check.pause.stop();
            check.check();
        }
    }
}
