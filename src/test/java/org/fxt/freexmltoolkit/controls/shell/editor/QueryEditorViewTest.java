package org.fxt.freexmltoolkit.controls.shell.editor;

import static org.junit.jupiter.api.Assertions.*;

import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

import javafx.event.Event;
import javafx.scene.Scene;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.stage.Stage;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.testfx.framework.junit5.ApplicationExtension;
import org.testfx.framework.junit5.Start;
import org.testfx.util.WaitForAsyncUtils;

/**
 * Verifies {@link QueryEditorView}: text roundtrip, XPath/XQuery syntax
 * highlighting on the embedded CodeArea, and the Ctrl+Enter run handler wired
 * via {@link EditorView#configureQuerySupport}.
 */
@ExtendWith(ApplicationExtension.class)
class QueryEditorViewTest {

    private QueryEditorView view;

    @Start
    void start(Stage stage) {
        view = new QueryEditorView(true);
        stage.setScene(new Scene(view.getNode(), 600, 400));
        stage.show();
    }

    @Test
    void textRoundTripAndUndoBaseline() {
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> {
            view.setText("for $i in /a return $i");
            return null;
        });
        assertEquals("for $i in /a return $i", view.getText());
        // setText resets the undo baseline — loading a file must not be undoable.
        assertFalse(WaitForAsyncUtils.waitForAsyncFx(2000,
                () -> view.getCodeArea().getUndoManager().isUndoAvailable()));
    }

    @Test
    void highlightingEmitsXQueryStyleClasses() {
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> {
            view.setText("(: comment :) for $i in /a/b return \"x\"");
            return null;
        });
        Set<String> classes = WaitForAsyncUtils.waitForAsyncFx(2000, () -> {
            Set<String> all = new HashSet<>();
            view.getCodeArea().getStyleSpans(0, view.getCodeArea().getLength())
                    .forEach(span -> all.addAll(span.getStyle()));
            return all;
        });
        assertTrue(classes.contains("xq-keyword"), "keywords must be highlighted: " + classes);
        assertTrue(classes.contains("xq-comment"), "comments must be highlighted: " + classes);
        assertTrue(classes.contains("xq-var"), "variables must be highlighted: " + classes);
        assertTrue(classes.contains("xq-string"), "strings must be highlighted: " + classes);
    }

    @Test
    void ctrlEnterFiresTheConfiguredRunHandler() {
        AtomicBoolean ran = new AtomicBoolean();
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> {
            view.configureQuerySupport(() -> ran.set(true), () -> "");
            Event.fireEvent(view.getCodeArea(), new KeyEvent(KeyEvent.KEY_PRESSED,
                    "", "", KeyCode.ENTER, false, true, false, false));
            return null;
        });
        assertTrue(ran.get(), "Ctrl+Enter must fire the run handler");
    }

    @Test
    void plainEnterDoesNotFireTheRunHandler() {
        AtomicBoolean ran = new AtomicBoolean();
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> {
            view.configureQuerySupport(() -> ran.set(true), () -> "");
            Event.fireEvent(view.getCodeArea(), new KeyEvent(KeyEvent.KEY_PRESSED,
                    "", "", KeyCode.ENTER, false, false, false, false));
            return null;
        });
        assertFalse(ran.get(), "a plain Enter must not run the query");
    }

    @Test
    void typingInALargeModuleStaysOffTheFxThreadAndIsHighlightedAfterwards() throws Exception {
        // every keystroke highlighted the whole module on the FX thread: 2-6 s per key for 1-5 MB
        StringBuilder xq = new StringBuilder("xquery version \"3.1\";\n");
        for (int i = 0; xq.length() < 1_000_000; i++) {
            xq.append("declare function local:f").append(i).append("($o) { if ($o gt ").append(i)
                    .append(") then \"big\" else $o };\n");
        }
        String text = xq.append("local:f1(1)\n").toString();
        WaitForAsyncUtils.waitForAsyncFx(10_000, () -> view.setText(text));
        int[] at = {text.length() - 1};
        org.fxt.freexmltoolkit.test.FxThreadBudget.assertFast(60, 5, "a keystroke in a 1 MB XQuery module",
                () -> view.getCodeArea().insertText(at[0]++, " "));
        int keyword = text.lastIndexOf("declare") + 2;
        WaitForAsyncUtils.waitFor(10, java.util.concurrent.TimeUnit.SECONDS, () -> WaitForAsyncUtils.waitForAsyncFx(2000,
                () -> view.getCodeArea().getStyleOfChar(keyword).contains("xq-keyword")));
    }
}
