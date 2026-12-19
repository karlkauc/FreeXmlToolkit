package org.fxt.freexmltoolkit.controls.shell.inspector;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;

import javafx.scene.Scene;
import javafx.scene.layout.HBox;
import javafx.stage.Stage;

import org.fxt.freexmltoolkit.controls.jsoneditor.model.JsonObject;
import org.fxt.freexmltoolkit.controls.shell.editor.EditorHost;
import org.fxt.freexmltoolkit.controls.shell.editor.JsonGridView;
import org.fxt.freexmltoolkit.controls.shell.editor.ViewMode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.testfx.framework.junit5.ApplicationExtension;
import org.testfx.framework.junit5.Start;
import org.testfx.util.WaitForAsyncUtils;

/** The entry helpers of a JSON value (from its bound JSON Schema) in the Properties pane. */
@ExtendWith(ApplicationExtension.class)
class InspectorJsonEntryHelpersTest {

    private EditorHost host;
    private InspectorPanel inspector;

    @Start
    void start(Stage stage) {
        org.fxt.freexmltoolkit.di.ServiceRegistry.initialize();
        host = new EditorHost();
        inspector = new InspectorPanel(host);
        stage.setScene(new Scene(new HBox(host, inspector), 1100, 700));
        stage.show();
    }

    @Test
    void membersValuesAndInsertingFromTheSchema(@TempDir Path tmp) throws Exception {
        Files.writeString(tmp.resolve("s.json"), """
                {"type": "object", "required": ["name", "size"],
                 "properties": {"$schema": {"type": "string"}, "name": {"type": "string"},
                   "size": {"enum": ["S", "M"]}, "note": {"type": "string"}}}
                """);
        Path file = tmp.resolve("data.json");
        Files.writeString(file, "{\n  \"$schema\": \"./s.json\",\n  \"name\": \"x\",\n  \"size\": \"S\"\n}\n");
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> host.openFile(file));
        WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS,
                () -> WaitForAsyncUtils.waitForAsyncFx(2000, () -> host.getActiveJsonSchema().isPresent()));
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> {
            host.setActiveViewMode(ViewMode.GRAPHIC);
            return null;
        });
        WaitForAsyncUtils.waitForFxEvents();
        JsonGridView grid = WaitForAsyncUtils.waitForAsyncFx(2000, () -> (JsonGridView) host.lookupAll("*").stream()
                .filter(n -> n instanceof JsonGridView).findFirst().orElseThrow());
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> {
            JsonObject root = (JsonObject) grid.getContext().getDocument().getRootValue();
            grid.getCanvasView().setSelectedNode(root.getProperty("size"));
            return null;
        });

        // read on the FX thread: the chips are rebuilt there (reading them from here threw a
        // ConcurrentModificationException in a full suite run)
        WaitForAsyncUtils.waitFor(4, TimeUnit.SECONDS,
                () -> WaitForAsyncUtils.waitForAsyncFx(2000, () -> inspector.getSiblingChipTexts().size() == 4));
        assertEquals(List.of("$schema", "name *", "size *", "note"), inspector.getSiblingChipTexts());
        assertEquals(List.of("$schema", "name *", "size *"), inspector.getDisabledSiblingChipTexts(),
                "present members are greyed out");
        // the allowed values are a drop-down (no chips repeat them)
        assertTrue(inspector.isValueChoiceShown());
        assertEquals(List.of("\"S\"", "\"M\""), inspector.getValueChoices());
        assertEquals(List.of(), inspector.getExampleValueChipTexts());

        var values = WaitForAsyncUtils.waitForAsyncFx(2000,
                () -> host.activeJsonEntryHelpers(EditorHost.EntryHelperList.VALUES));
        assertTrue(WaitForAsyncUtils.waitForAsyncFx(2000, () -> host.setActiveJsonHelperValue(values.get(1))));
        WaitForAsyncUtils.waitFor(3, TimeUnit.SECONDS,
                () -> host.getActiveText().orElse("").contains("\"size\": \"M\""));

        // Select the root object: its declared members are the valid properties
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> {
            grid.getCanvasView().setSelectedNode(grid.getContext().getDocument().getRootValue());
            return null;
        });
        WaitForAsyncUtils.waitFor(4, TimeUnit.SECONDS, () -> inspector.getValidChildChipTexts().contains("note"));
        var children = WaitForAsyncUtils.waitForAsyncFx(2000,
                () -> host.activeJsonEntryHelpers(EditorHost.EntryHelperList.CHILDREN));
        var note = children.stream().filter(e -> "note".equals(e.name())).findFirst().orElseThrow();
        assertTrue(WaitForAsyncUtils.waitForAsyncFx(2000, () -> host.addActiveJsonChild(note)));
        WaitForAsyncUtils.waitFor(3, TimeUnit.SECONDS,
                () -> host.getActiveText().orElse("").contains("\"note\": \"\""));
    }
}
