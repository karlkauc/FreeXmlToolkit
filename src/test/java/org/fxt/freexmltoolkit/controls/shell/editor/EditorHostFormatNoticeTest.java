package org.fxt.freexmltoolkit.controls.shell.editor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;

import javafx.scene.Scene;
import javafx.stage.Stage;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.testfx.framework.junit5.ApplicationExtension;
import org.testfx.framework.junit5.Start;
import org.testfx.util.WaitForAsyncUtils;

/**
 * Format / Minify that leave the text as it is say why (telemetry 3.9.0: Format pressed again and again on an
 * already formatted document and on JSON that did not parse, with no visible reaction).
 */
@ExtendWith(ApplicationExtension.class)
class EditorHostFormatNoticeTest {

    private EditorHost host;
    private final List<RewriteNotice> notices = new CopyOnWriteArrayList<>();

    @Start
    void start(Stage stage) {
        host = new EditorHost();
        host.setRewriteNoticeHandler(notices::add);
        stage.setScene(new Scene(host, 1000, 700));
        stage.show();
    }

    private void open(Path file, String text) throws Exception {
        Files.writeString(file, text);
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> host.openFile(file));
        WaitForAsyncUtils.waitFor(3, TimeUnit.SECONDS,
                () -> host.getActiveText().map(t -> t.equals(text)).orElse(false));
    }

    private boolean format() throws Exception {
        return WaitForAsyncUtils.waitForAsyncFx(2000, () -> host.formatActive()).get(5, TimeUnit.SECONDS);
    }

    @Test
    void anAlreadyFormattedDocumentSaysSo(@TempDir Path tmp) throws Exception {
        open(tmp.resolve("a.xml"), "<a><b>x</b></a>");
        assertTrue(format(), "the first run formats");
        assertTrue(notices.isEmpty(), notices::toString);
        String formatted = host.getActiveText().orElseThrow();
        assertFalse(format(), "the second run has nothing to do");
        assertEquals(formatted, host.getActiveText().orElseThrow());
        assertEquals(1, notices.size(), notices::toString);
        assertFalse(notices.getFirst().warning());
        assertTrue(notices.getFirst().message().contains("already formatted"), notices::toString);
    }

    @Test
    void xmlThatDoesNotParseIsAWarningWithItsLine(@TempDir Path tmp) throws Exception {
        String broken = "<a>\n  <b>x</c>\n</a>";
        open(tmp.resolve("broken.xml"), broken);
        assertFalse(format());
        assertEquals(broken, host.getActiveText().orElseThrow(), "the text stays");
        assertEquals(1, notices.size(), notices::toString);
        assertTrue(notices.getFirst().warning());
        assertTrue(notices.getFirst().message().contains("line 2"), notices::toString);
        assertFalse(notices.getFirst().message().contains("already formatted"), notices::toString);
    }

    @Test
    void jsonThatDoesNotParseNamesLineAndColumn(@TempDir Path tmp) throws Exception {
        String broken = "{\n  \"a\": 1,\n  \"b\" 2\n}\n";
        open(tmp.resolve("broken.json"), broken);
        assertFalse(format());
        assertEquals(1, notices.size(), notices::toString);
        assertTrue(notices.getFirst().warning());
        assertTrue(notices.getFirst().message().contains("line 3"), notices::toString);
    }

    @Test
    void minifyingAMinifiedDocumentSaysSo(@TempDir Path tmp) throws Exception {
        open(tmp.resolve("m.xml"), "<a><b>x</b></a>");
        assertFalse(WaitForAsyncUtils.waitForAsyncFx(2000, () -> host.minifyActive()).get(5, TimeUnit.SECONDS));
        assertTrue(notices.getFirst().message().contains("already minified"), notices::toString);
    }

    @Test
    void lineAndColumnOfAnOffset() {
        assertEquals(List.of(1, 1), toList(org.fxt.freexmltoolkit.service.ParseFailures.lineAndColumn("ab\ncd", 0)));
        assertEquals(List.of(2, 2), toList(org.fxt.freexmltoolkit.service.ParseFailures.lineAndColumn("ab\ncd", 4)));
        assertEquals(List.of(2, 3), toList(org.fxt.freexmltoolkit.service.ParseFailures.lineAndColumn("ab\ncd", 99)));
    }

    private static List<Integer> toList(int[] values) {
        return List.of(values[0], values[1]);
    }
}
