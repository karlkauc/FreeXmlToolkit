package org.fxt.freexmltoolkit.controls.shell.editor;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import javafx.scene.layout.Region;

import org.fxmisc.richtext.CodeArea;
import org.fxt.freexmltoolkit.controls.jsoneditor.editor.JsonCodeEditor;
import org.fxt.freexmltoolkit.service.JsonService;

/**
 * {@link EditorView} adapter for the JSON text editor ({@code JsonCodeEditor}),
 * with JSON syntax highlighting; {@link #yaml()} gives the same editor for YAML (YAML
 * highlighting, folding by indentation, YAML completion and problem markers). Schema support binds a JSON Schema for
 * validation: {@link EditorHost} keeps the binding per tab, so {@link #loadSchema}
 * only sanity-checks the file (there is no JSON IntelliSense yet that would need
 * the schema inside the editor).
 */
final class JsonEditorView implements EditorView {

    private final JsonCodeEditor editor;
    /** Whether the document is YAML (problem markers from the YAML text). */
    private final boolean yaml;
    /** Lines (0-based) of the node a view switch handed over, or -1. */
    private int linkedFirst = -1;
    private int linkedLast = -1;
    /** Why the last {@link #loadSchema} failed, or {@code null}; written on a worker. */
    private volatile Exception schemaLoadFailure;

    JsonEditorView() {
        this(org.fxt.freexmltoolkit.controls.jsoneditor.editor.CodeSyntax.JSON, false);
    }

    /** @return the editor view for a YAML document */
    static JsonEditorView yaml() {
        return new JsonEditorView(org.fxt.freexmltoolkit.controls.yamleditor.YamlSyntax.YAML, true);
    }

    private JsonEditorView(org.fxt.freexmltoolkit.controls.jsoneditor.editor.CodeSyntax syntax, boolean yaml) {
        this.editor = new JsonCodeEditor(syntax);
        this.yaml = yaml;
        CodeArea area = editor.getCodeArea();
        // The tint goes on the next edit or when the caret leaves it (deferred: re-styling from
        // inside a change re-enters the viewport).
        org.fxt.freexmltoolkit.controls.v2.editor.TextEdits.of(area).subscribe(change -> {
            if (linkedFirst >= 0) {
                javafx.application.Platform.runLater(() -> setLinkedNodeLines(-1, -1));
            }
        });
        area.currentParagraphProperty().addListener((obs, oldP, newP) -> {
            if (linkedFirst >= 0 && (newP < linkedFirst || newP > linkedLast)) {
                javafx.application.Platform.runLater(() -> setLinkedNodeLines(-1, -1));
            }
        });
    }

    @Override
    public void setLinkedNodeLines(int firstLine1, int lastLine1) {
        CodeArea area = editor.getCodeArea();
        int paragraphs = area.getParagraphs().size();
        // at most MAX_LINKED_LINES tinted lines: one RichTextFX call per line (10 s for a 5,889-line root node)
        for (int i = Math.max(0, linkedFirst); linkedFirst >= 0
                && i <= org.fxt.freexmltoolkit.controls.v2.editor.XmlCodeEditorV2.tintedLast(linkedFirst, linkedLast) && i < paragraphs; i++) {
            area.setParagraphStyle(i, java.util.List.of());
        }
        if (firstLine1 > 0 && lastLine1 > 0) {
            linkedFirst = firstLine1 - 1;
            linkedLast = Math.max(firstLine1, lastLine1) - 1;
            for (int i = linkedFirst; i <= org.fxt.freexmltoolkit.controls.v2.editor.XmlCodeEditorV2.tintedLast(linkedFirst, linkedLast) && i < paragraphs; i++) {
                area.setParagraphStyle(i, java.util.List.of("linked-node-line"));
            }
        } else {
            linkedFirst = -1;
            linkedLast = -1;
        }
    }

    @Override
    public int[] getLinkedNodeLines() {
        return linkedFirst < 0 ? null : new int[] {linkedFirst + 1, linkedLast + 1};
    }

    @Override
    public Region getNode() {
        return editor;
    }

    @Override
    public void setText(String text) {
        editor.setText(text);
    }

    @Override
    public org.fxt.freexmltoolkit.controls.v2.editor.XmlCodeEditorV2.PreparedText prepareText(String text) {
        return editor.prepareText(text);
    }

    @Override
    public void setText(org.fxt.freexmltoolkit.controls.v2.editor.XmlCodeEditorV2.PreparedText prepared) {
        editor.setText(prepared, false);
    }

    @Override
    public void setTextAsEdit(org.fxt.freexmltoolkit.controls.v2.editor.XmlCodeEditorV2.PreparedText prepared) {
        editor.setText(prepared, true);
    }

    @Override
    public String getText() {
        return editor.getText();
    }

    @Override
    public CodeArea getCodeArea() {
        return editor.getCodeArea();
    }

    @Override
    public boolean supportsSchema() {
        return true;
    }

    /**
     * Accepts the JSON Schema file when it is readable and parses as JSON.
     * Reads the file: called on worker threads only (detection and manual binding, see EditorSchemaBinding).
     */
    @Override
    public boolean loadSchema(File schema) {
        schemaLoadFailure = null;
        if (schema == null) {
            editor.setSchema(null);
            return true; // clearing a binding always succeeds
        }
        try {
            String text = Files.readString(schema.toPath(), StandardCharsets.UTF_8);
            if (text.isBlank()) {
                throw new com.google.gson.JsonSyntaxException("The file is empty");
            }
            new JsonService().parseAuto(text); // JSONC / JSON5 are fine, anything else throws
            // the walkable model for completion, hover and the inspector (files it references load
            // when first followed)
            editor.setSchema(new org.fxt.freexmltoolkit.service.jsonschema.JsonSchemaResolver(
                    org.fxt.freexmltoolkit.service.jsonschema.JsonSchemaDocument.load(schema)));
            return true;
        } catch (Exception e) {
            schemaLoadFailure = e;
            return false;
        }
    }

    @Override
    public Exception schemaLoadFailure() {
        return schemaLoadFailure;
    }

    @Override
    public void clearSchema() {
        editor.setSchema(null);
    }

    /** @return the bound JSON Schema model, or {@code null} */
    public org.fxt.freexmltoolkit.service.jsonschema.JsonSchemaResolver getSchemaResolver() {
        return editor.getSchema();
    }

    @Override
    public void setProblems(java.util.List<ValidationProblem> problems) {
        String text = editor.getText();
        java.util.List<JsonCodeEditor.ProblemRange> ranges = new java.util.ArrayList<>();
        var markers = yaml ? YamlProblemMarkers.compute(text, problems) : JsonProblemMarkers.compute(text, problems);
        for (JsonProblemMarkers.Marker marker : markers) {
            ranges.add(new JsonCodeEditor.ProblemRange(marker.start(), marker.end(), marker.line(), marker.message()));
        }
        editor.setProblems(ranges);
    }

    @Override
    public boolean setExtraGutterFactory(java.util.function.IntFunction<javafx.scene.Node> factory) {
        editor.setExtraGutterFactory(factory);
        return true;
    }

    @Override
    public void refreshGutter() {
        editor.refreshGutter();
    }

    @Override
    public void setSearchMatchRanges(java.util.Map<Integer, Integer> ranges) {
        editor.setSearchMatchRanges(ranges);
    }

    @Override
    public void clearSearchMatches() {
        editor.setSearchMatchRanges(java.util.Map.of());
    }

    /** @return the wrapped editor (tests) */
    JsonCodeEditor getEditor() {
        return editor;
    }

    /**
     * Installs what Format / Minify / Validate / Sort Keys in the editor's context menu do.
     *
     * @param actions the shell's actions
     */
    void setContextActions(org.fxt.freexmltoolkit.controls.jsoneditor.editor.JsonContextMenuManager.JsonContextActions actions) {
        editor.setContextMenuActions(actions);
    }

    @Override
    public javafx.scene.control.ContextMenu getEditorContextMenu() {
        return editor.getContextMenuManager().getContextMenu();
    }
}
