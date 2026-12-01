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
import org.fxt.freexmltoolkit.controls.shell.editor.ValidationProblem;
import org.fxt.freexmltoolkit.di.ServiceRegistry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.testfx.framework.junit5.ApplicationExtension;
import org.testfx.framework.junit5.Start;
import org.testfx.util.WaitForAsyncUtils;

/**
 * The Properties pane for a stylesheet: the qualified name and XPath, the XSLT 3.0 catalog's
 * description and attributes, XPath checks, what an instruction is connected to (modes,
 * priorities, calls, uses, modules), the breakpoint on its line, problems reported anywhere in a
 * multi-line start tag, and a caret that selects the element under it in compact markup.
 */
@ExtendWith(ApplicationExtension.class)
class InspectorXsltTest {

    private static final String XSL = """
            <xsl:stylesheet xmlns:xsl="http://www.w3.org/1999/XSL/Transform" version="3.0">
              <xsl:include href="common.xsl"/>
              <xsl:param name="title" select="'Report'"/>
              <xsl:template match="order" mode="list" priority="2">
                <h1>{$title}</h1>
                <xsl:value-of select="sum(item/@price"/>
                <xsl:call-template name="footer"/>
              </xsl:template>
              <xsl:template match="order" mode="list">
                <xsl:apply-templates select="item" mode="list"/>
              </xsl:template>
              <xsl:template name="footer">
                <xsl:iterate select="1 to 3"><xsl:value-of select="."/></xsl:iterate>
              </xsl:template>
              <xsl:template match="item"
                            mode="list">
                <li/>
              </xsl:template>
            </xsl:stylesheet>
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
        Files.writeString(dir.resolve("common.xsl"), """
                <xsl:stylesheet xmlns:xsl="http://www.w3.org/1999/XSL/Transform" version="3.0">
                  <xsl:template name="other"><xsl:call-template name="footer"/></xsl:template>
                </xsl:stylesheet>
                """);
        Path file = dir.resolve("main.xsl");
        Files.writeString(file, XSL);
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> host.openFile(file));
        WaitForAsyncUtils.waitFor(8, TimeUnit.SECONDS, () -> host.getActiveText().map(t -> t.contains("footer")).orElse(false));
    }

    /** Text view: the caret on {@code marker} (+2) selects {@code name}. */
    private void select(String marker, String name) throws Exception {
        int caret = XSL.indexOf(marker) + 2;
        assertTrue(caret >= 2, marker);
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> host.moveActiveCaretTo(caret));
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS, () -> name.equals(inspector.getNodeNameText())
                && inspector.getVisibleSectionIds().contains("inspector-attributes-section"));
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

    private static int lineOf(String marker) {
        return (int) XSL.substring(0, XSL.indexOf(marker)).chars().filter(c -> c == '\n').count() + 1;
    }

    @Test
    void anInstructionIsDescribedAndConnected(@TempDir Path dir) throws Exception {
        open(dir);
        select("<xsl:template match=\"order\" mode=\"list\" priority", "xsl:template");
        assertEquals("/xsl:stylesheet/xsl:template[1]", inspector.getXPathText());
        assertFalse(inspector.getSchemaDocText().isBlank(), "the catalog describes xsl:template");
        assertTrue(inspector.getMissingAttributeChips().contains("+ name"), inspector.getMissingAttributeChips().toString());
        List<String> ids = inspector.getVisibleSectionIds();
        assertTrue(ids.indexOf("inspector-attributes-section") < ids.indexOf("inspector-node-section"), ids.toString());

        String otherRule = "match=\"order\" · line " + lineOf("<xsl:template match=\"order\" mode=\"list\">");
        expectXsltTexts(texts -> texts.contains("2") && texts.contains("list")
                && texts.contains("Same pattern in the same mode (1)") && texts.contains(otherRule));

        select("<xsl:template name=\"footer\"", "xsl:template");
        expectXsltTexts(texts -> texts.contains("Called by (2)") && texts.contains("call-template · common.xsl:2"));

        select("<xsl:param name=\"title\"", "xsl:param");
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS, () -> inspector.getXsltTexts().contains("Used by (1)"));

        select("<xsl:include", "xsl:include");
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS, () -> inspector.getXsltTexts().contains("Open common.xsl"));
    }

    @Test
    void xpathAttributesAreCheckedAndCompactMarkupSelectsUnderTheCaret(@TempDir Path dir) throws Exception {
        open(dir);
        select("<xsl:value-of select=\"sum", "xsl:value-of");
        assertEquals(1, inspector.getAttributeWarningCount(), "sum(item/@price lacks its )");

        // two elements on one line: the caret on xsl:iterate selects it, not its child
        select("<xsl:iterate", "xsl:iterate");
        assertEquals(0, inspector.getAttributeWarningCount());
    }

    @Test
    void theBreakpointIsSetFromThePaneAndProblemsOfAMultiLineStartTagShow(@TempDir Path dir) throws Exception {
        open(dir);
        select("<xsl:template match=\"item\"", "xsl:template");
        assertEquals(Boolean.FALSE, inspector.getDebugBreakpointState());
        WaitForAsyncUtils.waitForAsyncFx(2000, inspector::toggleDebugBreakpointForTest);
        WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS, () -> Boolean.TRUE.equals(inspector.getDebugBreakpointState()));

        // let the stylesheet's live check publish its own findings first (it replaces the list)
        Thread.sleep(2500);
        // a parser reports the start tag at its end line
        int endLine = lineOf("mode=\"list\">\n    <li/>");
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> host.setActiveProblems(List.of(
                new ValidationProblem("XSLT", "error", endLine, "in the item rule"))));
        WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS, () -> inspector.getProblemTexts().equals(List.of("in the item rule")));
    }
}
