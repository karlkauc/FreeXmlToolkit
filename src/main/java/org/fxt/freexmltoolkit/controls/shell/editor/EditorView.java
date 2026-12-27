package org.fxt.freexmltoolkit.controls.shell.editor;

import java.io.File;

import javafx.scene.layout.Region;

import org.fxmisc.richtext.CodeArea;
import org.fxt.freexmltoolkit.controls.v2.editor.XmlCodeEditorV2;

/**
 * Abstraction over the concrete text editors the Unified host can embed, so the
 * host stays file-type-agnostic. Adapters wrap the reused widgets:
 * {@code XmlCodeEditorV2} (XML family) and {@code JsonCodeEditor} (JSON).
 * <p>
 * Both widgets expose a RichTextFX {@link CodeArea}, so caret/undo concerns are
 * handled here via {@link #getCodeArea()} default methods.
 */
public interface EditorView {

    /** @return the embeddable UI node. */
    Region getNode();

    /** Sets the editor text (clears the dirty/undo baseline as the widget sees fit). */
    void setText(String text);

    /**
     * Prepares a large text for {@link #setText(XmlCodeEditorV2.PreparedText)} off the FX thread.
     * Thread-safe.
     *
     * @return the prepared text, or null when this editor has nothing to prepare (use {@link #setText(String)})
     */
    default XmlCodeEditorV2.PreparedText prepareText(String text) {
        return null;
    }

    /** Sets a text prepared by {@link #prepareText}. */
    default void setText(XmlCodeEditorV2.PreparedText prepared) {
        setText(prepared.text());
    }

    /** Replaces the text with one prepared by {@link #prepareText} as an edit the user can undo (Format, Minify). */
    default void setTextAsEdit(XmlCodeEditorV2.PreparedText prepared) {
        setText(prepared.text());
    }

    /** @return the current editor text. */
    String getText();

    /**
     * Replaces only the {@code [start, oldEnd)} character region with
     * {@code replacement}, preserving the caret/scroll in the untouched parts of the
     * document (the thin diff layer, P6). The default replaces the region on the code
     * area directly; editors with extra refresh work (e.g. syntax highlighting) override.
     *
     * @param start       region start offset
     * @param oldEnd      region end offset (exclusive) in the current text
     * @param replacement the text to put in place of the region
     */
    default void replaceTextRegion(int start, int oldEnd, String replacement) {
        getCodeArea().replaceText(start, oldEnd, replacement);
    }

    /** Same as {@link #replaceTextRegion(int, int, String)} with a replacement built by {@link #prepareText}. */
    default void replaceTextRegion(int start, int oldEnd, XmlCodeEditorV2.PreparedText replacement) {
        replaceTextRegion(start, oldEnd, replacement.text());
    }

    /** @return the underlying code area (caret, undo, text property). */
    CodeArea getCodeArea();

    /**
     * Highlights search-match ranges (start offset → length) on top of the syntax
     * highlighting. No-op for editors without a match-overlay layer.
     */
    default void setSearchMatchRanges(java.util.Map<Integer, Integer> ranges) {
        // no overlay support by default
    }

    /** Removes the search-match highlight overlay (no-op by default). */
    default void clearSearchMatches() {
        // no overlay support by default
    }

    default void undo() {
        getCodeArea().undo();
    }

    default void redo() {
        getCodeArea().redo();
    }

    /** @return {@code true} if this editor supports XSD-driven IntelliSense. */
    default boolean supportsSchema() {
        return false;
    }

    /** Binds an XSD for IntelliSense. @return {@code true} on success (false if unsupported). */
    default boolean loadSchema(File xsd) {
        return false;
    }

    /**
     * @return whether the last {@link #loadSchema} failed only because the schema's element tree did not fit into
     *         memory: the schema can still be bound for validation, without IntelliSense
     */
    default boolean schemaTooLargeForIntelliSense() {
        return false;
    }

    /** @return why the last {@link #loadSchema} failed, for the user; {@code null} if it did not or that is unknown */
    default Exception schemaLoadFailure() {
        return null;
    }

    /** Unbinds the XSD again (the document no longer references one). No-op if unsupported. */
    default void clearSchema() {
    }

    /** Invalidates IntelliSense caches after a schema change (no-op if unsupported). */
    default void invalidateIntelliSenseCache() {
    }

    /**
     * Installs (or clears, when {@code factory} is null) an extra gutter component
     * (breakpoint dots / execution arrow) on the editor's line strip.
     *
     * @return {@code true} if this editor supports a gutter (XML family); {@code false} otherwise.
     */
    default boolean setExtraGutterFactory(java.util.function.IntFunction<javafx.scene.Node> factory) {
        return false;
    }

    /**
     * Shows the document's validation problems in the text (underline, gutter badge, hover).
     * No-op by default: the XML editor validates live on its own.
     *
     * @param problems the problems of the current text; empty clears them
     */
    default void setProblems(java.util.List<ValidationProblem> problems) {
    }

    /** Re-renders the gutter (e.g. after breakpoint/execution-line changes). No-op if unsupported. */
    default void refreshGutter() {
    }

    /** Marks the debugger's current input node line (XML views only); {@code <= 0} clears it. */
    default void setDebugInputLine(int line1Based) {
    }

    /**
     * Tints the lines of the node a view switch handed over (1-based, inclusive); {@code <= 0}
     * clears it. The tint goes away by itself on the next edit or when the caret leaves it.
     */
    default void setLinkedNodeLines(int firstLine1, int lastLine1) {
        // no paragraph styles by default
    }

    /** @return the tinted lines (1-based first and last) or {@code null}. */
    default int[] getLinkedNodeLines() {
        return null;
    }

    /** Shows the XSLT debugger's inline values (1-based line → text; empty clears). No-op by default. */
    default void setDebugInlineValues(java.util.Map<Integer, String> lineValues) {
    }

    /** @return the text editor's context menu (to add document actions), or {@code null}. */
    default javafx.scene.control.ContextMenu getEditorContextMenu() {
        return null;
    }

    /** @return the XSLT debugger's inline values shown (1-based line → text). */
    default java.util.Map<Integer, String> getDebugInlineValues() {
        return java.util.Map.of();
    }

    /**
     * Tints {@code line1Based} as the XSLT debugger's current execution line ({@code -1}
     * clears the tint). No-op for editors without a text gutter.
     */
    default void setDebugCurrentLine(int line1Based) {
    }

    /**
     * Installs a handler invoked when the user triggers "Go to Definition" on an XML element
     * that has a bound XSD. No-op for editors without an XSD-navigation concept (e.g. JSON).
     */
    default void setGoToDefinitionHandler(
            java.util.function.Consumer<org.fxt.freexmltoolkit.controls.v2.editor.core.NavigationRequest> handler) {
    }

    /**
     * Wires query-editor support: the run handler fired on Ctrl+Enter and the XML
     * context supplier feeding element/attribute IntelliSense. No-op for
     * non-query editors.
     */
    default void configureQuerySupport(Runnable runHandler,
            java.util.function.Supplier<String> xmlContextSupplier) {
    }

    /**
     * Marks a failed query run's error in a query editor until the next edit ({@code null} removes the mark).
     * No-op for non-query editors.
     */
    default void showQueryError(org.fxt.freexmltoolkit.service.query.QueryError error) {
    }

    /** Marks the ranges a check of the text found (an XSLT stylesheet's static errors); no-op where unsupported. */
    default void setCheckMarks(java.util.Map<Integer, Integer> ranges) {
    }
}
