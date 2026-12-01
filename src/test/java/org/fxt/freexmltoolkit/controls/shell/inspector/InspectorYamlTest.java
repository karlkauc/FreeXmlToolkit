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
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.testfx.framework.junit5.ApplicationExtension;
import org.testfx.framework.junit5.Start;
import org.testfx.util.WaitForAsyncUtils;

/**
 * The Properties pane for YAML: each document of a multi-document file against the schema, the
 * check while typing, anchors / aliases / merge keys, the style of a value and quoting it, the
 * overview with the schema binding.
 */
@ExtendWith(ApplicationExtension.class)
class InspectorYamlTest {

    private static final String SCHEMA = """
            {"type":"object","properties":{"name":{"type":"string"},"port":{"type":"integer","maximum":65535},
             "version":{"type":"string"},"db":{"type":"object"}}}
            """;

    private static final String YAML = """
            # yaml-language-server: $schema=./app.schema.json
            name: shop
            version: 1.10
            defaults: &defaults
              host: localhost
              pool: 5
            db:
              <<: *defaults
              pool: 10
            ---
            name: other
            port: 99999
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

    @AfterEach
    void resetChooser() {
        InspectorPanel.yamlSchemaChooser = null;
    }

    private Path open(Path dir) throws Exception {
        Files.writeString(dir.resolve("app.schema.json"), SCHEMA);
        Path file = dir.resolve("app.yaml");
        Files.writeString(file, YAML);
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> host.openFile(file));
        WaitForAsyncUtils.waitFor(8, TimeUnit.SECONDS, () -> host.getActiveText().map(t -> t.contains("shop")).orElse(false));
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS, () -> host.getActiveJsonSchema().isPresent());
        return file;
    }

    private void caret(String marker, String name) throws Exception {
        int caret = host.getActiveText().orElseThrow().indexOf(marker) + 1;
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> host.moveActiveCaretTo(caret));
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS, () -> name.equals(inspector.getNodeNameText()));
        WaitForAsyncUtils.waitForFxEvents();
    }


    /**
     * Waits until the RELATED texts satisfy {@code ok}: they fill in after the node name (schema
     * resolution, included modules), so a check right after the name is set races on slow CI runners.
     */
    private void expectXsltTexts(java.util.function.Predicate<List<String>> ok) throws Exception {
        try {
            WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS,
                    () -> ok.test(WaitForAsyncUtils.waitForAsyncFx(2000, inspector::getXsltTexts)));
        } catch (java.util.concurrent.TimeoutException e) {
            org.junit.jupiter.api.Assertions.fail("RELATED texts: " + inspector.getXsltTexts());
        }
    }

    @Test
    void eachDocumentIsCheckedAgainstTheSchema(@TempDir Path dir) throws Exception {
        open(dir);
        WaitForAsyncUtils.waitFor(20, TimeUnit.SECONDS, () -> WaitForAsyncUtils.waitForAsyncFx(2000,
                () -> host.getActiveProblems().stream().anyMatch(p -> p.message().startsWith("Document 2:") && p.line() == 12)));
        caret("port: 99999", "port");
        assertEquals("Number · integer", inspector.getHeaderSubtitleText(), "the schema describes the second document too");
        assertEquals(List.of("Documents", "Document 2"), inspector.getAncestorTexts());
        WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS, () -> inspector.getProblemTexts().stream().anyMatch(t -> t.contains("65535")));
    }

    @Test
    void anchorsMergesAndTheStyleOfAValue(@TempDir Path dir) throws Exception {
        open(dir);
        caret("defaults: &", "defaults");
        expectXsltTexts(texts -> texts.contains("&defaults"));
        caret("db:", "db");
        expectXsltTexts(texts -> texts.contains("host ← *defaults") && texts.contains("pool overrides *defaults"));
        List<String> ids = inspector.getVisibleSectionIds();
        assertTrue(ids.indexOf("inspector-json-schema-section") < ids.indexOf("inspector-xslt-section"), ids.toString());

        caret("version:", "version");
        expectXsltTexts(texts -> texts.contains("decimal number"));
        WaitForAsyncUtils.waitFor(15, TimeUnit.SECONDS, () -> inspector.getProblemTexts().stream().anyMatch(t -> t.contains("1.1")));
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> inspector.clickXsltLinkForTest("Put the value in quotes"));
        WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS, () -> host.getActiveText().orElse("").contains("version: \"1.10\""));
    }

    @Test
    void theOverviewBindsASchemaWithAComment(@TempDir Path dir) throws Exception {
        open(dir);
        Path other = dir.resolve("other.schema.json");
        Files.writeString(other, "{\"type\":\"object\"}");
        caret("# yaml", "—");
        expectXsltTexts(texts -> texts.stream().anyMatch(t -> t.startsWith("app.schema.json · declared in the file")));
        InspectorPanel.yamlSchemaChooser = window -> other.toFile();
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> inspector.clickXsltLinkForTest("Bind another JSON Schema…"));
        WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS, () -> host.getActiveText().orElse("")
                .startsWith("# yaml-language-server: $schema=./other.schema.json\nname: shop"));
    }
}
