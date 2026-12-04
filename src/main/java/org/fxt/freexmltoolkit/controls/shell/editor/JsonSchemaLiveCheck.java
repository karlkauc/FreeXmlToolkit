package org.fxt.freexmltoolkit.controls.shell.editor;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;

import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.util.Duration;

import org.fxt.freexmltoolkit.di.ServiceRegistry;
import org.fxt.freexmltoolkit.service.JsonService;
import org.fxt.freexmltoolkit.service.PropertiesService;
import org.fxt.freexmltoolkit.service.jsonschema.JsonSchemaLint;
import org.fxt.freexmltoolkit.service.jsonschema.SchemaStructure;
import org.fxt.freexmltoolkit.util.JsonPointerLocator;

/**
 * The check while typing of a JSON tab that holds a JSON Schema: a pause in typing checks the schema
 * ({@link JsonSchemaLint}: its meta-schema, references, required names, own default / examples,
 * patterns, limits, unused definitions, draft mismatches) off the FX thread and lists the findings in
 * the PROBLEMS panel (source {@value #SOURCE}) with the JSON Pointer of their place, so the Properties
 * pane shows those of the selected value. Mirrors {@link XsltLiveCheck}.
 */
final class JsonSchemaLiveCheck {

    /** Problem source of the check's findings. */
    static final String SOURCE = "JSON Schema check";
    /** Setting: check JSON Schema files while typing (default on). */
    static final String SETTING = "jsonSchema.liveCheck";
    /** Pause in typing before a check. */
    static final Duration DELAY = Duration.millis(800);
    /** Larger schemas are not checked while typing. */
    static final int MAX_CHARS = 1024 * 1024;

    /** One worker for all tabs: a check waits for the one before. */
    private static final ExecutorService WORKER = org.fxt.freexmltoolkit.service.telemetry.ErrorReportingThreadPoolExecutor.fixed(1, r -> {
        Thread t = new Thread(r, "json-schema-live-check");
        t.setDaemon(true);
        return t;
    }, "worker.jsonschemalivecheck");

    private final EditorHost host;
    private final EditorTab tab;
    private final PauseTransition pause = new PauseTransition(DELAY);
    private int generation;
    private List<ValidationProblem> last = List.of();

    private JsonSchemaLiveCheck(EditorHost host, EditorTab tab) {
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

    /** Checks the tab while typing when it holds JSON (a schema is recognised at each check). */
    static void install(EditorHost host, EditorTab tab) {
        if (tab.document.getFileType() == EditorFileType.JSON) {
            new JsonSchemaLiveCheck(host, tab);
        }
    }

    /** @return whether JSON Schema files are checked while typing */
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
            List<ValidationProblem> found;
            try {
                found = new JsonService().isJsonSchemaDocument(text) ? findings(text, dir) : List.of();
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

    /** The lint findings as PROBLEMS rows: line from their JSON Pointer, the pointer as context. */
    static List<ValidationProblem> findings(String text, java.nio.file.Path dir) {
        JsonPointerLocator locator = new JsonPointerLocator(text);
        List<ValidationProblem> rows = new ArrayList<>();
        for (JsonSchemaLint.Finding f : JsonSchemaLint.check(text, dir)) {
            String pointer = SchemaStructure.pointer(f.path());
            int line = Math.max(1, locator.lineOf(f.path()));
            rows.add(new ValidationProblem(SOURCE, f.severity(), line, f.message(), "json-schema-" + f.code(), pointer,
                    List.of(), 0));
        }
        return rows;
    }
}
