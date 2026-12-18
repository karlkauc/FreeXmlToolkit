package org.fxt.freexmltoolkit.controls.shell.editor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

import javafx.application.Platform;
import javafx.stage.Stage;

import org.fxt.freexmltoolkit.di.ServiceRegistry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.testfx.framework.junit5.ApplicationExtension;
import org.testfx.framework.junit5.Start;
import org.testfx.util.WaitForAsyncUtils;

/**
 * {@link EditorHost#getActiveTextSupplier()}: the text as it stood when asked, built on a worker thread - the
 * Spreadsheet Converter no longer copies a large document on the FX thread before its dialog opens.
 */
@ExtendWith(ApplicationExtension.class)
class EditorHostTextSupplierTest {

    private EditorHost host;

    @Start
    void start(Stage stage) {
        ServiceRegistry.initialize();
        host = new EditorHost();
    }

    @Test
    void theSupplierKeepsTheTextOfItsMomentAndIsReadOffTheFxThread(@TempDir Path tmp) throws Exception {
        Path file = tmp.resolve("doc.xml");
        Files.writeString(file, "<root><a>1</a></root>");
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> host.openFile(file));
        WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS,
                () -> host.getActiveText().map(t -> t.contains("<a>1</a>")).orElse(false));

        Supplier<String> supplier = WaitForAsyncUtils.waitForAsyncFx(2000,
                () -> host.getActiveTextSupplier().orElseThrow());
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> {
            host.insertTextAtCaret("<!-- later -->");
            return null;
        });
        assertTrue(host.getActiveText().orElseThrow().contains("later"), "the editor changed");

        String[] thread = new String[1];
        String text = CompletableFuture.supplyAsync(() -> {
            thread[0] = Platform.isFxApplicationThread() ? "fx" : "worker";
            return supplier.get();
        }).get(5, TimeUnit.SECONDS);

        assertEquals("worker", thread[0]);
        assertEquals("<root><a>1</a></root>", text.strip(), "the text when the supplier was taken");
    }
}
