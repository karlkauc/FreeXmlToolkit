package org.fxt.freexmltoolkit.controls.shell.inspector;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;

import javafx.scene.Scene;
import javafx.scene.layout.HBox;
import javafx.stage.Stage;

import org.fxt.freexmltoolkit.controls.jsoneditor.model.JsonNodeType;
import org.fxt.freexmltoolkit.controls.shell.editor.EditorHost;
import org.fxt.freexmltoolkit.controls.shell.editor.ValidationProblem;
import org.fxt.freexmltoolkit.di.ServiceRegistry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.testfx.framework.junit5.ApplicationExtension;
import org.testfx.framework.junit5.Start;
import org.testfx.util.WaitForAsyncUtils;

/**
 * The Properties pane for JSON: follows the caret in the Text view, says why a value was not
 * taken over, checks the typed value against the JSON Schema, converts types, picks booleans and
 * enumerations from a drop-down, lists the value's problems, marks missing required properties
 * and puts VALUE and JSON SCHEMA first.
 */
@ExtendWith(ApplicationExtension.class)
class InspectorJsonEditingTest {

    private static final String SCHEMA = """
            {"type": "object", "required": ["age", "email"],
             "properties": {"$schema": {"type": "string"},
               "age": {"type": "integer", "minimum": 0, "maximum": 150, "description": "Age in years"},
               "active": {"type": "boolean"},
               "email": {"type": "string"},
               "tags": {"type": "array", "items": {"type": "string"}}}}
            """;

    private static final String DATA = """
            {
              "$schema": "./s.json",
              "age": 30,
              "active": true,
              "tags": ["a"]
            }
            """;

    private EditorHost host;
    private InspectorPanel inspector;

    @Start
    void start(Stage stage) {
        ServiceRegistry.initialize();
        host = new EditorHost();
        inspector = new InspectorPanel(host);
        stage.setScene(new Scene(new HBox(host, inspector), 1300, 900));
        stage.show();
    }

    private void open(Path dir) throws Exception {
        Files.writeString(dir.resolve("s.json"), SCHEMA);
        Path file = dir.resolve("data.json");
        Files.writeString(file, DATA);
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> host.openFile(file));
        WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS,
                () -> WaitForAsyncUtils.waitForAsyncFx(2000, () -> host.getActiveJsonSchema().isPresent()));
    }

    /** Text view: the caret selects the value (no Tree or Graphic needed). */
    private void caretTo(int line, int column, String name) throws Exception {
        WaitForAsyncUtils.asyncFx(() -> host.goToLine(line, column));
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS, () -> name.equals(inspector.getNodeNameText())
                && inspector.getVisibleSectionIds().contains("inspector-value-section"));
        WaitForAsyncUtils.waitForFxEvents();
    }

    @Test
    void theTextViewCaretSelectsTheValue(@TempDir Path dir) throws Exception {
        open(dir);
        caretTo(3, 5, "age");
        assertEquals("30", inspector.getJsonValueText());
        assertEquals("Number · integer", inspector.getHeaderSubtitleText());
        assertEquals("Age in years", inspector.getJsonSchemaDocText());
        assertEquals(List.of("$"), inspector.getAncestorTexts());
        List<String> ids = inspector.getVisibleSectionIds();
        assertTrue(ids.indexOf("inspector-value-section") < ids.indexOf("inspector-json-schema-section")
                && ids.indexOf("inspector-json-schema-section") < ids.indexOf("inspector-structure-section")
                && ids.indexOf("inspector-structure-section") < ids.indexOf("inspector-node-section"), ids.toString());

        // an edit from the pane goes into the text
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> inspector.setJsonValueTextForTest("31"));
        WaitForAsyncUtils.waitForAsyncFx(2000, inspector::commitValueTextForTest);
        WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS,
                () -> host.getActiveText().orElse("").contains("\"age\": 31"));
    }

    @Test
    void aRefusedValueSaysWhyAndTheSchemaCheckFollowsTheTyping(@TempDir Path dir) throws Exception {
        open(dir);
        caretTo(3, 5, "age");
        WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS, () -> inspector.isValueCheckOk());

        WaitForAsyncUtils.waitForAsyncFx(2000, () -> inspector.setJsonValueTextForTest("200"));
        WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS,
                () -> inspector.getShownValueCheckText().contains("at most 150"));

        WaitForAsyncUtils.waitForAsyncFx(2000, () -> inspector.setJsonValueTextForTest("abc"));
        WaitForAsyncUtils.waitForAsyncFx(2000, inspector::commitValueTextForTest);
        WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS,
                () -> inspector.getShownValueCheckText().contains("is a number"));
        assertTrue(host.getActiveText().orElse("").contains("\"age\": 30"), "nothing was saved");
    }

    @Test
    void typesAreConvertedAndBooleansPicked(@TempDir Path dir) throws Exception {
        open(dir);
        caretTo(4, 5, "active");
        assertTrue(inspector.isValueChoiceShown());
        assertEquals(List.of("true", "false"), inspector.getValueChoices());
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> inspector.pickValueForTest("false"));
        WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS,
                () -> host.getActiveText().orElse("").contains("\"active\": false"));

        caretTo(3, 5, "age");
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> inspector.pickJsonTypeForTest(JsonNodeType.STRING));
        WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS,
                () -> host.getActiveText().orElse("").contains("\"age\": \"30\""));
    }

    @Test
    void problemsAndMissingRequiredPropertiesAreShown(@TempDir Path dir) throws Exception {
        open(dir);
        caretTo(3, 5, "age");
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> host.setActiveProblems(List.of(
                new ValidationProblem("JSON Schema", "error", 3, "too old", "maximum", "/age"),
                new ValidationProblem("JSON Schema", "error", 1, "email is missing", "required", ""))));
        WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS, () -> inspector.getProblemTexts().equals(List.of("too old")));

        // the root object: its own problem, and the missing required property in red
        WaitForAsyncUtils.asyncFx(() -> host.goToLine(1, 1));
        // problem and chips can land in different refreshes: wait for both
        // read on the FX thread: a refresh rebuilds these lists while the test looks
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS,
                () -> WaitForAsyncUtils.asyncFx(() -> inspector.getProblemTexts().equals(List.of("email is missing"))
                        && inspector.getMissingChildChipTexts().equals(List.of("email *"))).get());
        assertTrue(inspector.getAncestorTexts().isEmpty(), "the root value has no ancestors");
    }

    @Test
    void yamlFollowsTheCaretToo(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("data.yaml");
        Files.writeString(file, "name: x\nsize:\n  width: 3\n");
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> host.openFile(file));
        WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS, () -> host.getActiveText().orElse("").contains("width"));
        caretTo(3, 4, "width");
        assertEquals("3", inspector.getJsonValueText());
        assertEquals(List.of("$", "size"), inspector.getAncestorTexts());
    }
}
