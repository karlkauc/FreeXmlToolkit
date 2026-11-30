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
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.testfx.framework.junit5.ApplicationExtension;
import org.testfx.framework.junit5.Start;
import org.testfx.util.WaitForAsyncUtils;

/**
 * The Properties pane for an XProc pipeline: the catalog's description with the step's ports,
 * option tooltips and checks, where each input comes from (explicit or implicit) and who reads
 * each output, the steps of the pipeline in order, and the check while typing.
 */
@ExtendWith(ApplicationExtension.class)
class InspectorXProcTest {

    private static final String XPL = """
            <p:declare-step xmlns:p="http://www.w3.org/ns/xproc" version="3.0" name="main">
              <p:input port="source" primary="true"/>
              <p:output port="result"/>
              <p:option name="limit" select="10"/>
              <p:xslt name="report">
                <p:with-input port="stylesheet" href="report.xsl"/>
              </p:xslt>
              <p:filter name="pick" select="//item[position() le $limit"/>
              <p:identity name="last"/>
            </p:declare-step>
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
        Files.writeString(dir.resolve("report.xsl"), "<xsl:stylesheet xmlns:xsl=\"http://www.w3.org/1999/XSL/Transform\" version=\"3.0\"/>");
        Path file = dir.resolve("pipe.xpl");
        Files.writeString(file, XPL);
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> host.openFile(file));
        WaitForAsyncUtils.waitFor(8, TimeUnit.SECONDS, () -> host.getActiveText().map(t -> t.contains("report")).orElse(false));
    }

    private void select(String marker, String name) throws Exception {
        int caret = XPL.indexOf(marker) + 2;
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> host.moveActiveCaretTo(caret));
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS, () -> name.equals(inspector.getNodeNameText())
                && inspector.getVisibleSectionIds().contains("inspector-attributes-section"));
        WaitForAsyncUtils.waitForFxEvents();
    }

    @Test
    void aStepIsDescribedAndItsConnectionsShown(@TempDir Path dir) throws Exception {
        open(dir);
        select("<p:xslt", "p:xslt");
        assertTrue(inspector.getSchemaDocText().contains("stylesheet"), inspector.getSchemaDocText());
        assertTrue(inspector.getSchemaDocText().contains("source (primary, sequence)"), inspector.getSchemaDocText());
        List<String> texts = inspector.getXsltTexts();
        assertTrue(texts.contains("Input source (1)"), texts.toString());
        assertTrue(texts.contains("the pipeline input source · line 2"), texts.toString());
        assertTrue(texts.contains("report.xsl"), texts.toString());
        assertTrue(texts.contains("pick (implicit) · line 8"), "the next step reads the primary output: " + texts);
        assertTrue(inspector.getMissingAttributeChips().contains("+ initial-mode"), inspector.getMissingAttributeChips().toString());
        List<String> ids = inspector.getVisibleSectionIds();
        assertTrue(ids.indexOf("inspector-attributes-section") < ids.indexOf("inspector-xslt-section"), ids.toString());

        select("<p:filter", "p:filter");
        assertEquals(1, inspector.getAttributeWarningCount(), "the select lacks its ]");

        select("<p:identity", "p:identity");
        assertTrue(inspector.getXsltTexts().contains("the pipeline output result (implicit) · line 3"), inspector.getXsltTexts().toString());

        select("<p:declare-step", "p:declare-step");
        assertTrue(inspector.getXsltTexts().contains("Steps (3)"), inspector.getXsltTexts().toString());
        assertTrue(inspector.getXsltTexts().contains("1. report (p:xslt) · line 5"), inspector.getXsltTexts().toString());
    }

    @Test
    void thePipelineIsCheckedWhileTyping(@TempDir Path dir) throws Exception {
        // compiled, not run: a static error (an unknown step) is reported with its line
        Path file = dir.resolve("broken.xpl");
        Files.writeString(file, """
                <p:declare-step xmlns:p="http://www.w3.org/ns/xproc" version="3.0">
                  <p:input port="source"/>
                  <p:output port="result"/>
                  <p:no-such-step/>
                </p:declare-step>
                """);
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> host.openFile(file));
        WaitForAsyncUtils.waitFor(20, TimeUnit.SECONDS, () -> WaitForAsyncUtils.waitForAsyncFx(2000,
                () -> host.getActiveProblems().stream().anyMatch(p -> "XProc".equals(p.source()) && p.line() == 4)));
    }
}
