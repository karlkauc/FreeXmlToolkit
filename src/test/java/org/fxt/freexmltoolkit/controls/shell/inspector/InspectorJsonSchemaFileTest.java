package org.fxt.freexmltoolkit.controls.shell.inspector;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;

import javafx.scene.Scene;
import javafx.scene.layout.HBox;
import javafx.stage.Stage;

import org.fxt.freexmltoolkit.controls.shell.editor.EditorHost;
import org.fxt.freexmltoolkit.di.ServiceRegistry;
import org.fxt.freexmltoolkit.service.jsonschema.SchemaStructureTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.testfx.framework.junit5.ApplicationExtension;
import org.testfx.framework.junit5.Start;
import org.testfx.util.WaitForAsyncUtils;

/**
 * The Properties pane for a JSON Schema document: the role of a value, the schema's keywords
 * edited, the required switch, references, the sample, and the check while typing.
 */
@ExtendWith(ApplicationExtension.class)
class InspectorJsonSchemaFileTest {

    private static final String SCHEMA = SchemaStructureTest.SCHEMA;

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
        Path file = dir.resolve("order.schema.json");
        Files.writeString(file, SCHEMA);
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> host.openFile(file));
        WaitForAsyncUtils.waitFor(8, TimeUnit.SECONDS, () -> host.getActiveText().map(t -> t.contains("Order")).orElse(false));
    }

    private void caret(String marker, String name) throws Exception {
        int caret = host.getActiveText().orElseThrow().indexOf(marker) + 2;
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> host.moveActiveCaretTo(caret));
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS, () -> name.equals(inspector.getNodeNameText()));
        WaitForAsyncUtils.waitForFxEvents();
    }

    @Test
    void aPropertySchemaIsShownAndEdited(@TempDir Path dir) throws Exception {
        open(dir);
        caret("\"id\": {", "id");
        assertTrue(inspector.getHeaderSubtitleText().startsWith("Property · required"), inspector.getHeaderSubtitleText());
        assertTrue(inspector.getSchemaKeywordsForTest().contains("pattern=^O-[0-9]+$"), inspector.getSchemaKeywordsForTest().toString());
        assertEquals(Boolean.TRUE, inspector.getSchemaRequiredForTest());
        assertNotNull(inspector.getSchemaSampleForTest());
        List<String> ids = inspector.getVisibleSectionIds();
        assertTrue(ids.indexOf("inspector-json-schema-section") < ids.indexOf("inspector-xslt-section"), ids.toString());

        WaitForAsyncUtils.waitForAsyncFx(2000, () -> inspector.clickSchemaKeywordChipForTest("+ minLength"));
        WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS, () -> host.getActiveText().orElse("").contains("\"minLength\": 0"));
        WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS, () -> inspector.getSchemaKeywordsForTest().contains("minLength=0"));
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> inspector.commitSchemaKeywordForTest("minLength", "3"));
        WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS, () -> host.getActiveText().orElse("").contains("\"minLength\": 3"));

        WaitForAsyncUtils.waitForAsyncFx(2000, inspector::toggleSchemaRequiredForTest);
        WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS, () -> host.getActiveText().orElse("").replaceAll("\\s", "")
                .contains("\"required\":[\"items\",\"missing\"]"));
    }

    @Test
    void referencesDefinitionsAndFindings(@TempDir Path dir) throws Exception {
        open(dir);
        WaitForAsyncUtils.waitFor(20, TimeUnit.SECONDS, () -> WaitForAsyncUtils.waitForAsyncFx(2000,
                () -> host.getActiveProblems().stream().anyMatch(p -> "JSON Schema check".equals(p.source())
                        && p.message().contains("#/$defs/nowhere"))));
        caret("\"$ref\": \"#/$defs/item", "$ref");
        assertTrue(inspector.getXsltTexts().stream().anyMatch(t -> t.startsWith("#/$defs/item · line")), inspector.getXsltTexts().toString());
        caret("\"item\": {", "item");
        assertTrue(inspector.getXsltTexts().contains("Used by (1)"), inspector.getXsltTexts().toString());
        caret("\"missing\"", "missing");
        WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS, () -> inspector.getProblemTexts().stream().anyMatch(t -> t.contains("\"missing\"")));
    }
}
