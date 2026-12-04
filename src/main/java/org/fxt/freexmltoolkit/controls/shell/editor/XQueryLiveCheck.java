package org.fxt.freexmltoolkit.controls.shell.editor;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;

import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.util.Duration;

import org.fxt.freexmltoolkit.di.ServiceRegistry;
import org.fxt.freexmltoolkit.service.PropertiesService;
import org.fxt.freexmltoolkit.service.query.QueryError;
import org.fxt.freexmltoolkit.service.query.QueryErrors;
import org.fxt.freexmltoolkit.service.query.QueryLanguage;
import org.fxt.freexmltoolkit.service.query.QueryWarning;
import org.fxt.freexmltoolkit.service.query.XQueryIndex;
import org.fxt.freexmltoolkit.service.query.XQueryLint;

/**
 * The check while typing of an XQuery tab for the PROBLEMS panel (source {@value #SOURCE}), where
 * the Properties pane shows the findings of the caret's line: after a pause in typing the query
 * is compiled, not run ({@link QueryErrors#check}, with the run target's prefixes, in the
 * version from the settings), and {@link XQueryLint} adds hints a compiler does not give (unused
 * declarations, wrong arities, missing modules). The editor's own wavy marks stay as they are.
 */
final class XQueryLiveCheck {

    /** Problem source of the check's findings. */
    static final String SOURCE = "XQuery";
    /** Setting: list the findings of XQuery files in PROBLEMS while typing (default on). */
    static final String SETTING = "xquery.liveCheck";
    /** Pause in typing before a check. */
    static final Duration DELAY = Duration.millis(800);
    /** Larger schemas are not checked while typing. */
    static final int MAX_CHARS = 1024 * 1024;

    /** One worker for all tabs: a check waits for the one before. */
    private static final ExecutorService WORKER = org.fxt.freexmltoolkit.service.telemetry.ErrorReportingThreadPoolExecutor.fixed(1, r -> {
        Thread t = new Thread(r, "xquery-live-check");
        t.setDaemon(true);
        return t;
    }, "worker.xquerylivecheck");

    private final EditorHost host;
    private final EditorTab tab;
    private final PauseTransition pause = new PauseTransition(DELAY);
    private int generation;
    private List<ValidationProblem> last = List.of();

    private final java.util.function.Supplier<String> context;

    private XQueryLiveCheck(EditorHost host, EditorTab tab, java.util.function.Supplier<String> context) {
        this.host = host;
        this.tab = tab;
        this.context = context;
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

    /**
     * Checks the tab while typing when it holds an XQuery.
     *
     * @param context the text of the run target (its prefixes are declared for the check)
     */
    static void install(EditorHost host, EditorTab tab, java.util.function.Supplier<String> context) {
        if (tab.document.getFileType() == EditorFileType.XQUERY) {
            new XQueryLiveCheck(host, tab, context);
        }
    }

    /** @return whether XQuery findings are listed while typing */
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
        String document;
        try {
            String full = context == null ? null : context.get();
            document = full == null ? null : full.substring(0, Math.min(full.length(), 16_384));
        } catch (RuntimeException e) {
            document = null;
        }
        var standards = org.fxt.freexmltoolkit.service.standards.StandardsSettings.current()
                .forTool(org.fxt.freexmltoolkit.service.standards.StandardsSettings.TOOL_QUERY_CONSOLE, null);
        String head = document;
        WORKER.submit(() -> {
            List<ValidationProblem> found;
            try {
                found = findings(text, standards.xquery(), head, dir);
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

    /** The compiler's error and warnings plus the lint hints, as PROBLEMS rows. */
    static List<ValidationProblem> findings(String text, org.fxt.freexmltoolkit.service.standards.XQueryVersion version,
            String document, java.nio.file.Path dir) {
        List<ValidationProblem> rows = new ArrayList<>();
        var check = QueryErrors.check(text, QueryLanguage.XQUERY, version.xpathVersion(), version, document);
        QueryError error = check.error();
        if (error != null) {
            rows.add(new ValidationProblem(SOURCE, "error", Math.max(0, error.line()), error.message(), error.code(),
                    null, List.of(), Math.max(0, error.column())));
        }
        for (QueryWarning w : check.warnings()) {
            rows.add(new ValidationProblem(SOURCE, "warning", Math.max(0, w.line()), w.message(), w.code(), null,
                    List.of(), Math.max(0, w.column())));
        }
        var index = XQueryIndex.of(text);
        for (XQueryLint.Finding f : XQueryLint.check(index, version.cliValue(), dir)) {
            boolean reported = error != null && "arity".equals(f.code()) && f.line() == error.line();
            if (!reported) {
                rows.add(new ValidationProblem(SOURCE, f.severity(), f.line(), f.message(), "xquery-" + f.code(), null,
                        List.of(), f.column()));
            }
        }
        return rows;
    }
}
