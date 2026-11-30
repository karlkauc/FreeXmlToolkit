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
 * The Properties pane for a Schematron schema: catalog descriptions, expression checks, the
 * message of an assertion as text with {xpath}, what an element is connected to (rules with the
 * same context, Quick Fixes, diagnostics, variables), the check while typing and the breakpoint.
 */
@ExtendWith(ApplicationExtension.class)
class InspectorSchematronTest {

    private static final String SCH = """
            <sch:schema xmlns:sch="http://purl.oclc.org/dsdl/schematron" xmlns:sqf="http://www.schematron-quickfix.com/validator/process" queryBinding="xslt2">
              <sch:ns prefix="o" uri="urn:order"/>
              <sch:let name="max" value="100"/>
              <sch:pattern id="totals">
                <sch:rule context="o:order">
                  <sch:assert test="sum(o:item/@price) le $max" id="total-limit" role="error" sqf:fix="cap missing">Total too high: <sch:value-of select="sum(o:item/@price)"/></sch:assert>
                  <sqf:fix id="cap"><sqf:description><sqf:title>Cap</sqf:title></sqf:description></sqf:fix>
                </sch:rule>
                <sch:rule context="o:order">
                  <sch:report test="not(@id">Order without id</sch:report>
                </sch:rule>
              </sch:pattern>
            </sch:schema>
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
        Path file = dir.resolve("rules.sch");
        Files.writeString(file, SCH);
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> host.openFile(file));
        WaitForAsyncUtils.waitFor(8, TimeUnit.SECONDS, () -> host.getActiveText().map(t -> t.contains("totals")).orElse(false));
    }

    private void select(String marker, String name) throws Exception {
        int caret = host.getActiveText().orElseThrow().indexOf(marker) + 2;
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> host.moveActiveCaretTo(caret));
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS, () -> name.equals(inspector.getNodeNameText())
                && inspector.getVisibleSectionIds().contains("inspector-attributes-section"));
        WaitForAsyncUtils.waitForFxEvents();
    }

    @Test
    void anAssertionIsDescribedConnectedAndItsMessageEdited(@TempDir Path dir) throws Exception {
        open(dir);
        select("<sch:assert", "sch:assert");
        assertTrue(inspector.getSchemaDocText().contains("must hold"), inspector.getSchemaDocText());
        assertEquals("Total too high: {sum(o:item/@price)}", inspector.getJsonValueText(), "the message, as text");
        List<String> ids = inspector.getVisibleSectionIds();
        assertTrue(ids.indexOf("inspector-attributes-section") < ids.indexOf("inspector-xslt-section")
                && ids.indexOf("inspector-xslt-section") < ids.indexOf("inspector-node-section"), ids.toString());
        List<String> texts = inspector.getXsltTexts();
        assertTrue(texts.contains("Quick Fixes (2)"), texts.toString());
        assertTrue(texts.contains("missing - not defined"), texts.toString());

        WaitForAsyncUtils.waitForAsyncFx(2000, () -> inspector.setJsonValueTextForTest("Count: {count(o:item)} of {name()}"));
        WaitForAsyncUtils.waitForAsyncFx(2000, inspector::commitValueTextForTest);
        WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS, () -> host.getActiveText().orElse("")
                .contains("Count: <sch:value-of select=\"count(o:item)\"/> of <sch:name/></sch:assert>"));
    }

    @Test
    void rulesWithTheSameContextAndBrokenExpressionsAreFlagged(@TempDir Path dir) throws Exception {
        open(dir);
        select("<sch:rule context=\"o:order\">\n      <sch:report", "sch:rule");
        WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS,
                () -> inspector.getXsltTexts().contains("Same context in this pattern (1)"));

        select("<sch:report", "sch:report");
        assertEquals(1, inspector.getAttributeWarningCount(), "not(@id lacks its )");

        select("<sch:let", "sch:let");
        WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS, () -> inspector.getXsltTexts().contains("Used by (1)"));
    }

    @Test
    void theSchemaIsCheckedWhileTypingAndHasABreakpointGutter(@TempDir Path dir) throws Exception {
        open(dir);
        WaitForAsyncUtils.waitFor(15, TimeUnit.SECONDS, () -> WaitForAsyncUtils.waitForAsyncFx(2000,
                () -> host.getActiveProblems().stream().anyMatch(p -> "Schematron".equals(p.source()))));
        select("<sch:assert", "sch:assert");
        assertEquals(Boolean.FALSE, inspector.getDebugBreakpointState());
    }
}
