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

    @Test
    void aModuleWithThousandsOfFunctionsListsTheFirstOnesAndMoreOnRequest(@TempDir Path dir) throws Exception {
        // a 1 MB module (~7,000 functions) built one row per function on every caret move and
        // stalled the UI for 20-40 s
        StringBuilder xq = new StringBuilder("xquery version \"3.1\";\n");
        int functions = 3000;
        for (int i = 0; i < functions; i++) {
            xq.append("declare function local:f").append(i).append("($x) { $x + ").append(i).append(" };\n");
        }
        xq.append("<r/>\n");
        Path file = dir.resolve("many.xq");
        Files.writeString(file, xq);
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> host.openFile(file));
        WaitForAsyncUtils.waitFor(8, TimeUnit.SECONDS, () -> host.getActiveText().map(t -> t.contains("local:f2999")).orElse(false));
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> host.moveActiveCaretTo(1));
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS, () -> "Main module".equals(inspector.getNodeNameText()));
        WaitForAsyncUtils.waitForFxEvents();

        List<String> texts = inspector.getXsltTexts();
        assertTrue(texts.contains("local:f0#1 · line 2"), texts.toString());
        assertFalse(texts.contains("local:f2999#1 · line 3001"), "the list is cut off");
        String more = "Show more (" + (functions - InspectorPanel.LINK_ROWS_SHOWN) + " not shown)";
        assertTrue(texts.contains(more), texts.toString());
        assertTrue(texts.size() < 200, "rows built: " + texts.size());

        WaitForAsyncUtils.waitForAsyncFx(2000, () -> {
            var label = (javafx.scene.control.Label) inspector.lookup(".fxt-inspector-show-more");
            label.getOnMouseClicked().handle(null);
        });
        texts = inspector.getXsltTexts();
        int shown = InspectorPanel.LINK_ROWS_SHOWN + InspectorPanel.LINK_ROWS_MORE;
        assertTrue(texts.contains("local:f" + (shown - 1) + "#1 · line " + (shown + 1)), texts.toString());
        assertFalse(texts.contains(more), "the old 'show more' row is replaced");

        // moving the caret within the prolog rebuilds the overview: it must stay quick
        org.fxt.freexmltoolkit.test.FxThreadBudget.assertFast(400, 3, "Inspector refresh of a 3,000-function module",
                () -> inspector.refreshForTest());
    }
}
