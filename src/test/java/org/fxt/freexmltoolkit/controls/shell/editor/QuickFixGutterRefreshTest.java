package org.fxt.freexmltoolkit.controls.shell.editor;

import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;

import javafx.scene.Scene;
import javafx.stage.Stage;

import org.fxt.freexmltoolkit.service.sqf.SqfFixSuggestion;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.testfx.framework.junit5.ApplicationExtension;
import org.testfx.framework.junit5.Start;
import org.testfx.util.WaitForAsyncUtils;

/**
 * Publishing problems re-renders the editor gutter only when the quick-fix lightbulbs change:
 * a live check republishing problems without fixes on every edit used to rebuild every visible
 * paragraph graphic twice (telemetry 9e8e3cde, a 5.3 s stall).
 */
@ExtendWith(ApplicationExtension.class)
class QuickFixGutterRefreshTest {

    private EditorHost host;

    @Start
    void start(Stage stage) {
        org.fxt.freexmltoolkit.di.ServiceRegistry.initialize();
        host = new EditorHost();
        stage.setScene(new Scene(host, 900, 500));
        stage.show();
    }

    @Test
    void problemsWithoutFixesLeaveTheGutterAlone(@TempDir Path tmp) throws Exception {
        Path xml = tmp.resolve("doc.xml");
        Files.writeString(xml, "<root>\n  <a/>\n  <b/>\n</root>\n");
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> host.openFile(xml));
        WaitForAsyncUtils.waitFor(3, TimeUnit.SECONDS,
                () -> host.getActiveText().map(t -> t.contains("<b/>")).orElse(false));

        Object initial = graphicFactory();
        fx(() -> host.setActiveProblems(List.of(
                new ValidationProblem("xslt-live", "error", 2, "first"))));
        fx(() -> host.setActiveProblems(List.of(
                new ValidationProblem("xslt-live", "error", 3, "second"))));
        fx(() -> host.setActiveProblems(List.of()));
        assertSame(initial, graphicFactory(), "problems without fixes must not re-render the gutter");

        SqfFixSuggestion fix = new SqfFixSuggestion("k", "f", "Fix it", null, null, "/root", false);
        ValidationProblem fixable = new ValidationProblem("schematron", "error", 2, "needs a fix",
                null, null, List.of(fix));
        fx(() -> host.setActiveProblems(List.of(fixable)));
        Object withLightbulb = graphicFactory();
        assertNotSame(initial, withLightbulb, "a fixable problem adds the lightbulb gutter");
        assertTrue(host.selectedTab() instanceof EditorTab et && et.gutter.get("quickfix") != null);

        fx(() -> host.setActiveProblems(List.of(fixable,
                new ValidationProblem("xslt-live", "error", 3, "other"))));
        assertSame(withLightbulb, graphicFactory(), "the same lightbulbs need no re-render");

        fx(() -> host.setActiveProblems(List.of()));
        assertNotSame(withLightbulb, graphicFactory(), "the lightbulbs go again");
        assertTrue(host.selectedTab() instanceof EditorTab et && et.gutter.get("quickfix") == null);
    }

    private Object graphicFactory() throws Exception {
        return WaitForAsyncUtils.<Object>asyncFx(() -> ((EditorTab) host.selectedTab()).view.getCodeArea()
                .getParagraphGraphicFactory()).get();
    }

    private static void fx(Runnable action) {
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> {
            action.run();
            return null;
        });
    }
}
