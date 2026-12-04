package org.fxt.freexmltoolkit.controls.shell.editor;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;

import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.util.Duration;

import org.fxt.freexmltoolkit.di.ServiceRegistry;
import org.fxt.freexmltoolkit.service.PropertiesService;
import org.fxt.freexmltoolkit.service.yaml.YamlLint;
import org.fxt.freexmltoolkit.service.yaml.YamlStructure;

/**
 * The check while typing of a YAML tab: a pause in typing runs what Validate runs - the syntax and,
 * with a bound JSON Schema, each document against it ({@link ValidationRunner#validateYaml}) - plus the
 * hints of {@link YamlLint} (values read differently than they look, unused anchors), off the FX
 * thread. Its rows replace the PROBLEMS rows of the sources {@code YAML} and {@code JSON Schema}, so
 * they are what a Validate would show, kept current while typing.
 */
final class YamlLiveCheck {

    /** Problem source of the syntax and the hints. */
    static final String SOURCE = "YAML";
    /** Problem source of the schema validation (as Validate reports it). */
    static final String SCHEMA_SOURCE = "JSON Schema";
    /** Setting: check YAML files while typing (default on). */
    static final String SETTING = "yaml.liveCheck";
    /** Pause in typing before a check. */
    static final Duration DELAY = Duration.millis(800);
    /** Larger schemas are not checked while typing. */
    static final int MAX_CHARS = 1024 * 1024;

    /** One worker for all tabs: a check waits for the one before. */
    private static final ExecutorService WORKER = org.fxt.freexmltoolkit.service.telemetry.ErrorReportingThreadPoolExecutor.fixed(1, r -> {
        Thread t = new Thread(r, "yaml-live-check");
        t.setDaemon(true);
        return t;
    }, "worker.yamllivecheck");

    private final EditorHost host;
    private final EditorTab tab;
    private final PauseTransition pause = new PauseTransition(DELAY);
    private int generation;
    private List<ValidationProblem> last = List.of();

    private YamlLiveCheck(EditorHost host, EditorTab tab) {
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

    /** Checks the tab while typing when it holds YAML. */
    static void install(EditorHost host, EditorTab tab) {
        if (tab.document.getFileType() == EditorFileType.YAML) {
            new YamlLiveCheck(host, tab);
        }
    }

    /** @return whether YAML files are checked while typing */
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
        java.io.File schema = tab.schemaFile;
        WORKER.submit(() -> {
            List<ValidationProblem> found;
            try {
                found = findings(text, schema);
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
            if (!SOURCE.equals(p.source()) && !SCHEMA_SOURCE.equals(p.source())) {
                problems.add(p);
            }
        }
        problems.addAll(last);
        if (!problems.equals(host.getActiveProblems())) {
            host.setActiveProblems(problems);
        }
    }

    /** The validation's problems plus the lint hints (pointer as context, so the pane finds them). */
    static List<ValidationProblem> findings(String text, java.io.File schema) {
        List<ValidationProblem> rows = new ArrayList<>(ValidationRunner.validateYaml(text,
                schema != null && schema.isFile() && schema.getName().toLowerCase(java.util.Locale.ROOT).endsWith(".json") ? schema : null));
        if (rows.stream().anyMatch(p -> SOURCE.equals(p.source()))) {
            return rows; // a syntax error: nothing else can be read
        }
        for (YamlLint.Finding f : YamlLint.check(YamlStructure.of(text))) {
            rows.add(new ValidationProblem(SOURCE, f.severity(), f.line(), f.message(), "yaml-" + f.code(),
                    JsonSchemaPointer.of(f.path()), List.of(), 0));
        }
        return rows;
    }

    /** JSON Pointers of paths. */
    private static final class JsonSchemaPointer {
        static String of(List<Object> path) {
            StringBuilder pointer = new StringBuilder();
            for (Object segment : path) {
                pointer.append('/').append(String.valueOf(segment).replace("~", "~0").replace("/", "~1"));
            }
            return pointer.toString();
        }
    }
}
