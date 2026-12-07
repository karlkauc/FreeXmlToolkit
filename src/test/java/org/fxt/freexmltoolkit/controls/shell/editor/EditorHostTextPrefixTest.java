package org.fxt.freexmltoolkit.controls.shell.editor;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

import javafx.scene.Scene;
import javafx.stage.Stage;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.testfx.framework.junit5.ApplicationExtension;
import org.testfx.framework.junit5.Start;
import org.testfx.util.WaitForAsyncUtils;

/** Document badges read only the start of the text (telemetry 3.8.0: 2.9 s for the whole of a 191 MB file). */
@ExtendWith(ApplicationExtension.class)
class EditorHostTextPrefixTest {

    private EditorHost host;

    @Start
    void start(Stage stage) {
        org.fxt.freexmltoolkit.di.ServiceRegistry.initialize();
        host = new EditorHost();
        stage.setScene(new Scene(host, 800, 600));
        stage.show();
    }

    @Test
    void thePrefixIsTheStartOfTheText(@TempDir Path dir) throws Exception {
        String xml = "<FundsXML4 xmlns=\"x\">" + "<a>1</a>".repeat(2000) + "</FundsXML4>";
        Path file = Files.writeString(dir.resolve("f.xml"), xml);
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> {
            host.openFile(file);
            return null;
        });
        WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS, () -> host.getActiveText().map(t -> !t.isEmpty()).orElse(false));
        String prefix = WaitForAsyncUtils.waitForAsyncFx(2000, () -> host.getActiveTextPrefix(100).orElseThrow());
        assertEquals(100, prefix.length());
        assertTrue(xml.startsWith(prefix));
        assertEquals(xml.length(), WaitForAsyncUtils.waitForAsyncFx(2000,
                () -> host.getActiveTextPrefix(1_000_000).orElseThrow()).length(), "a short text whole");
        assertTrue(org.fxt.freexmltoolkit.service.fundsxml.FundsXmlDataQuality.isFundsXml(prefix),
                "the root start tag is enough to recognise the document");
    }
}
