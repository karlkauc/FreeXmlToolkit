package org.fxt.freexmltoolkit.controls.shell.editor;

import java.io.File;

import javafx.scene.layout.Region;

import org.fxmisc.richtext.CodeArea;
import org.fxt.freexmltoolkit.controls.v2.editor.XmlCodeEditorV2;
import org.fxt.freexmltoolkit.controls.v2.editor.services.MutableXmlSchemaProvider;

/**
 * {@link EditorView} adapter for the XML-family text editor ({@code XmlCodeEditorV2}),
 * including schema-aware IntelliSense via a mutable schema provider.
 */
final class XmlEditorView implements EditorView {

    private final MutableXmlSchemaProvider schemaProvider = new MutableXmlSchemaProvider();
    private final XmlCodeEditorV2 editor = new XmlCodeEditorV2(schemaProvider);

    XmlEditorView() {
        // The Unified Shell provides a single global status bar; hide the editor's own status
        // line so Text view does not show a duplicate Ln/Col · encoding · schema strip.
        editor.setStatusLineVisible(false);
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
    public XmlCodeEditorV2.PreparedText prepareText(String text) {
        return editor.prepareText(text);
    }

    @Override
    public void setText(XmlCodeEditorV2.PreparedText prepared) {
        editor.setText(prepared);
    }

    @Override
    public void setTextAsEdit(XmlCodeEditorV2.PreparedText prepared) {
        editor.setTextAsEdit(prepared);
    }

    @Override
    public String getText() {
        return editor.getText();
    }

    @Override
    public void replaceTextRegion(int start, int oldEnd, String replacement) {
        editor.replaceTextRegion(start, oldEnd, replacement);
    }

    @Override
    public void replaceTextRegion(int start, int oldEnd, XmlCodeEditorV2.PreparedText replacement) {
        editor.replaceTextRegion(start, oldEnd, replacement);
    }

    @Override
    public CodeArea getCodeArea() {
        return editor.getCodeArea();
    }

    @Override
    public void setSearchMatchRanges(java.util.Map<Integer, Integer> ranges) {
        editor.setSearchMatchRanges(ranges);
    }

    @Override
    public void setCheckMarks(java.util.Map<Integer, Integer> ranges) {
        editor.setCheckErrorRanges(ranges);
    }

    @Override
    public void clearSearchMatches() {
        editor.clearSearchMatches();
    }

    @Override
    public boolean supportsSchema() {
        return true;
    }

    @Override
    public boolean loadSchema(File xsd) {
        return schemaProvider.loadSchema(xsd);
    }

    @Override
    public boolean schemaTooLargeForIntelliSense() {
        return schemaProvider.lastLoadTooLarge();
    }

    @Override
    public Exception schemaLoadFailure() {
        return schemaProvider.lastLoadFailure();
    }

    /**
     * @return the parsed model of {@code xsd} if it is the schema this view has loaded, else {@code null};
     *         lets the inspector's schema provider reuse it instead of parsing the same XSD a second time
     */
    org.fxt.freexmltoolkit.domain.XsdDocumentationData loadedSchemaData(File xsd) {
        return schemaProvider.getXsdDocumentationDataFor(xsd);
    }

    @Override
    public void clearSchema() {
        schemaProvider.clearSchema();
    }

    @Override
    public void invalidateIntelliSenseCache() {
        editor.invalidateIntelliSenseCache();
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
    public void setDebugInputLine(int line1Based) {
        editor.setDebugInputLine(line1Based);
    }

    @Override
    public void setLinkedNodeLines(int firstLine1, int lastLine1) {
        editor.setLinkedNodeRange(firstLine1, lastLine1);
    }

    @Override
    public int[] getLinkedNodeLines() {
        return editor.getLinkedNodeRange();
    }

    @Override
    public void setDebugInlineValues(java.util.Map<Integer, String> lineValues) {
        editor.setDebugInlineValues(lineValues);
    }

    @Override
    public javafx.scene.control.ContextMenu getEditorContextMenu() {
        return editor.getContextMenuManager().getContextMenu();
    }

    @Override
    public java.util.Map<Integer, String> getDebugInlineValues() {
        return editor.getDebugInlineValues();
    }

    @Override
    public void setDebugCurrentLine(int line1Based) {
        editor.setDebugCurrentLine(line1Based);
    }

    @Override
    public void setGoToDefinitionHandler(
            java.util.function.Consumer<org.fxt.freexmltoolkit.controls.v2.editor.core.NavigationRequest> handler) {
        editor.getEditorContext().setGoToDefinitionHandler(handler);
    }

    /** @return the wrapped editor's context (for go-to-definition wiring / tests). */
    org.fxt.freexmltoolkit.controls.v2.editor.core.EditorContext getEditorContext() {
        return editor.getEditorContext();
    }

    /** @return the wrapped editor's context-menu manager (for go-to-definition tests). */
    org.fxt.freexmltoolkit.controls.v2.editor.managers.ContextMenuManagerV2 getContextMenuManager() {
        return editor.getContextMenuManager();
    }
}
