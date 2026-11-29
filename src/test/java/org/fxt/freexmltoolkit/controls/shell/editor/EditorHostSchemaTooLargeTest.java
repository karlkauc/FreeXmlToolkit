package org.fxt.freexmltoolkit.controls.shell.editor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

import javafx.scene.Scene;
import javafx.stage.Stage;

import org.fxt.freexmltoolkit.di.ServiceRegistry;
import org.fxt.freexmltoolkit.service.MemoryGuard;
import org.fxt.freexmltoolkit.service.XsdDocumentationService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.testfx.framework.junit5.ApplicationExtension;
import org.testfx.framework.junit5.Start;
import org.testfx.util.WaitForAsyncUtils;

/**
 * A schema too large for IntelliSense is still bound (validation needs no element tree): binding DocBook as RELAX NG
 * ran out of memory and failed as "unloadable", so the document was only checked for well-formedness (telemetry 3.6.0).
 */
@ExtendWith(ApplicationExtension.class)
class EditorHostSchemaTooLargeTest {

    private static final File LARGE = new File("src/test/resources/3elements/FundsXML4.xsd");
    private EditorHost host;

    @Start
    void start(Stage stage) {
        ServiceRegistry.initialize();
        host = new EditorHost();
        stage.setScene(new Scene(host, 900, 600));
        stage.show();
    }

    @AfterEach
    void realGuard() {
        XsdDocumentationService.memoryNearlyFull = MemoryGuard::nearlyFull;
        ServiceRegistry.reset();
    }

    @Test
    void aSchemaThatDoesNotFitIntoMemoryIsBoundWithoutIntelliSense(@TempDir Path tmp) throws Exception {
        Path xml = tmp.resolve("doc.xml");
        Files.writeString(xml, "<FundsXML4/>\n");
        WaitForAsyncUtils.waitForAsyncFx(5000, () -> host.openFile(xml.toFile()));
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS, () -> host.getActiveDocument().isPresent());

        XsdDocumentationService.memoryNearlyFull = () -> true;
        WaitForAsyncUtils.waitForAsyncFx(5000, () -> host.setSchemaForActiveDocument(LARGE)).get(60, TimeUnit.SECONDS);
        WaitForAsyncUtils.waitFor(30, TimeUnit.SECONDS,
                () -> host.activeSchemaStatusProperty().get() == EditorHost.SchemaStatus.READY);

        assertEquals(LARGE.getAbsoluteFile(), host.activeSchemaProperty().get().getAbsoluteFile());
        EditorTab tab = WaitForAsyncUtils.waitForAsyncFx(5000, () -> (EditorTab) host.tabPane.getSelectionModel().getSelectedItem());
        assertTrue(tab.view.schemaTooLargeForIntelliSense());
    }
}
