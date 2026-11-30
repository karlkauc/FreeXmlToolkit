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
 * The Properties pane for an XQuery: the construct at the caret instead of an XML reading of the
 * text, its connections in the XQUERY section, the module overview, the findings of the check
 * while typing in PROBLEMS and the breakpoint of the line.
 */
@ExtendWith(ApplicationExtension.class)
class InspectorXQueryTest {

    private static final String XQ = """
            xquery version "3.1";
            declare variable $limit external := 10;
            declare function local:total($order) {
              sum($order/item/@price)
            };
            <report>{
              for $o in //order
              let $unused := 1
              where local:total($o) gt $limit
              return <order id="{$o/@id}"/>
            }</report>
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
        Path file = dir.resolve("q.xq");
        Files.writeString(file, XQ);
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> host.openFile(file));
        WaitForAsyncUtils.waitFor(8, TimeUnit.SECONDS, () -> host.getActiveText().map(t -> t.contains("report")).orElse(false));
    }

    private void caret(String marker, int plus, String name) throws Exception {
        int caret = XQ.indexOf(marker) + plus;
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> host.moveActiveCaretTo(caret));
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS, () -> name.equals(inspector.getNodeNameText()));
        WaitForAsyncUtils.waitForFxEvents();
    }

    @Test
    void theConstructAtTheCaretAndItsConnections(@TempDir Path dir) throws Exception {
        open(dir);
        caret("local:total($order)", 2, "local:total#1");
        List<String> texts = inspector.getXsltTexts();
        assertTrue(texts.contains("Called by (1)"), texts.toString());
        assertTrue(texts.contains("query body · line 9"), texts.toString());
        assertTrue(texts.contains("sum#1 · line 4"), texts.toString());
        List<String> ids = inspector.getVisibleSectionIds();
        assertTrue(ids.indexOf("inspector-xslt-section") < ids.indexOf("inspector-doc-section")
                && ids.indexOf("inspector-doc-section") < ids.indexOf("inspector-debug-section"), ids.toString());
        assertEquals(Boolean.FALSE, inspector.getDebugBreakpointState());

        caret("$limit\n", 1, "$limit");
        assertTrue(inspector.getXsltTexts().contains("$limit (External variable) · line 2"), inspector.getXsltTexts().toString());

        caret("sum(", 1, "sum");
        assertTrue(inspector.getSchemaDocText().contains("sum($values"), inspector.getSchemaDocText());

        caret("xquery", 1, "Main module");
        assertTrue(inspector.getXsltTexts().contains("local:total#1 · line 3"), inspector.getXsltTexts().toString());
    }

    @Test
    void findingsOfTheCheckWhileTypingAreListed(@TempDir Path dir) throws Exception {
        open(dir);
        WaitForAsyncUtils.waitFor(20, TimeUnit.SECONDS, () -> WaitForAsyncUtils.waitForAsyncFx(2000,
                () -> host.getActiveProblems().stream().anyMatch(p -> "XQuery".equals(p.source()) && p.line() == 8)));
        caret("$unused", 1, "$unused");
        WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS, () -> inspector.getProblemTexts().stream()
                .anyMatch(t -> t.contains("$unused")));
    }
}
