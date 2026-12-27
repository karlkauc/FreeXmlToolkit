package org.fxt.freexmltoolkit.controls.shell.editor;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;

import javafx.scene.Scene;
import javafx.stage.Stage;

import org.fxt.freexmltoolkit.service.telemetry.DocKind;
import org.fxt.freexmltoolkit.service.telemetry.RecordingTelemetryService;
import org.fxt.freexmltoolkit.service.telemetry.Telemetry;
import org.fxt.freexmltoolkit.service.telemetry.TelemetryEvent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.testfx.framework.junit5.ApplicationExtension;
import org.testfx.framework.junit5.Start;
import org.testfx.util.WaitForAsyncUtils;

/**
 * Verifies the EditorHost usage hooks (file_open / file_save / view_mode / format) and that
 * they never carry a file name.
 */
@ExtendWith(ApplicationExtension.class)
class EditorHostUsageEventsTest {

    private EditorHost host;
    private RecordingTelemetryService telemetry;

    @Start
    void start(Stage stage) {
        host = new EditorHost();
        stage.setScene(new Scene(host, 800, 600));
        stage.show();
    }

    @BeforeEach
    void installTelemetry() {
        telemetry = new RecordingTelemetryService();
        Telemetry.install(telemetry);
    }

    @AfterEach
    void resetTelemetry() {
        Telemetry.reset();
    }

    @Test
    void openingAFileRecordsKindAndSizeButNoName(@TempDir Path tmp) throws Exception {
        Path xsd = tmp.resolve("confidential-schema.xsd");
        String content = "<xs:schema xmlns:xs=\"http://www.w3.org/2001/XMLSchema\"/>";
        Files.writeString(xsd, content);

        WaitForAsyncUtils.waitForAsyncFx(2000, () -> host.openFile(xsd));
        WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS, () -> !telemetry.events("file_open").isEmpty());

        TelemetryEvent e = telemetry.events("file_open").get(0);
        assertEquals(DocKind.XSD, e.docKind());
        assertEquals(Files.size(xsd), e.inputBytes());
        assertEquals(1, e.elementCount(), "element count from the worker thread");
        assertEquals("file", e.meta().get("source"));
        assertFalse(e.toJson().toString().contains("confidential"), "file names must never be sent");
    }

    @Test
    void aChosenSchemaThatIsNotWellFormedIsExplainedAndCountsAsInput(@TempDir Path tmp) throws Exception {
        assertChosenSchemaExplained(tmp, "doc.xml", "<a/>", "secret.xsd", "<xs:schema>");
    }

    @Test
    void aChosenJsonSchemaThatIsNoJsonIsExplainedAndCountsAsInput(@TempDir Path tmp) throws Exception {
        assertChosenSchemaExplained(tmp, "doc.json", "{}", "secret.json", "{ \"type\": ");
    }

    /** The user saw only "XSD error" in the status bar, and the next validation passed without a schema. */
    private void assertChosenSchemaExplained(Path tmp, String doc, String text, String schema, String schemaText)
            throws Exception {
        Path document = Files.writeString(tmp.resolve(doc), text);
        Path broken = Files.writeString(tmp.resolve(schema), schemaText);
        var told = new java.util.concurrent.CompletableFuture<Throwable>();
        host.schemaBinding.loadFailureHandler = (file, cause) -> told.complete(cause);

        WaitForAsyncUtils.waitForAsyncFx(2000, () -> host.openFile(document));
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS, () -> !telemetry.events("schema_bind").isEmpty());
        assertFalse(WaitForAsyncUtils.waitForAsyncFx(2000, () -> host.setSchemaForActiveDocument(broken.toFile()))
                .get(30, TimeUnit.SECONDS));

        var explanation = org.fxt.freexmltoolkit.service.ErrorExplanations.explain(told.get(5, TimeUnit.SECONDS));
        assertEquals(org.fxt.freexmltoolkit.service.ErrorExplanations.Kind.NOT_WELL_FORMED, explanation.kind());
        TelemetryEvent e = telemetry.events("schema_bind").getLast();
        assertEquals("manual", e.meta().get("source"));
        assertEquals(TelemetryEvent.Status.INVALID_INPUT, e.status());
        assertEquals("not_well_formed", e.meta().get("reason"));
        assertFalse(e.toJson().toString().contains("secret"), "file names must never be sent");
    }

    @Test
    void aFileTheSystemHandedOverIsReportedAsSuch(@TempDir Path tmp) throws Exception {
        Path xml = tmp.resolve("handed-over.xml");
        Path sniffed = tmp.resolve("handed-over.gpx"); // unknown extension: its first bytes are read first
        Files.writeString(xml, "<a/>");
        Files.writeString(sniffed, "<gpx/>");

        WaitForAsyncUtils.waitForAsyncFx(2000, () -> {
            host.openFileFromSystem(xml);
            host.openFileFromSystem(sniffed);
            return null;
        });
        WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS, () -> telemetry.events("file_open").size() == 2);

        for (TelemetryEvent e : telemetry.events("file_open")) {
            assertEquals("os", e.meta().get("source"), e.toJson().toString());
        }
    }

    @Test
    void newDocumentAndSaveAreRecorded(@TempDir Path tmp) throws Exception {
        Path target = tmp.resolve("out.xml");
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> {
            host.newDocument(EditorFileType.XML);
            return host.saveActiveAs(target);
        }).get(30, java.util.concurrent.TimeUnit.SECONDS);

        TelemetryEvent open = telemetry.events("file_open").get(0);
        assertEquals("new", open.meta().get("source"));
        assertEquals(DocKind.XML, open.docKind());
        assertEquals(1, telemetry.events("file_save").size());
        assertEquals(DocKind.XML, telemetry.events("file_save").get(0).docKind());
    }

    @Test
    void onlyActualViewModeChangesAreRecorded(@TempDir Path tmp) throws Exception {
        Path xml = tmp.resolve("doc.xml");
        Files.writeString(xml, "<a><b>x</b></a>");
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> host.openFile(xml));
        WaitForAsyncUtils.waitFor(3, TimeUnit.SECONDS,
                () -> host.getActiveText().map(t -> t.contains("b>x")).orElse(false));

        WaitForAsyncUtils.waitForAsyncFx(2000, () -> {
            host.setActiveViewMode(ViewMode.TEXT); // already TEXT → no event
            host.setActiveViewMode(ViewMode.TREE);
            host.setActiveViewMode(ViewMode.TREE); // unchanged → no second event
            return null;
        });
        // The event is recorded on the next pulse (render time included).
        WaitForAsyncUtils.waitFor(3, TimeUnit.SECONDS, () -> !telemetry.events("view_mode").isEmpty());
        WaitForAsyncUtils.waitForFxEvents();

        List<TelemetryEvent> modes = telemetry.events("view_mode");
        assertEquals(1, modes.size(), "only actual view-mode changes are recorded: " + modes);
        assertEquals("tree", modes.get(0).meta().get("mode"));
        assertEquals(TelemetryEvent.Category.NAVIGATION, modes.get(0).category());
    }

    @Test
    void formattingIsRecorded(@TempDir Path tmp) throws Exception {
        Path xml = tmp.resolve("doc.xml");
        Files.writeString(xml, "<a><b>x</b></a>");
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> host.openFile(xml));
        WaitForAsyncUtils.waitFor(3, TimeUnit.SECONDS,
                () -> host.getActiveText().map(t -> t.contains("b>x")).orElse(false));

        assertTrue(WaitForAsyncUtils.waitForAsyncFx(2000, () -> host.formatActive()).get(30, java.util.concurrent.TimeUnit.SECONDS));

        TelemetryEvent e = telemetry.events("format").get(0);
        assertEquals(TelemetryEvent.Status.OK, e.status());
        assertEquals(DocKind.XML, e.docKind());
    }

    @Test
    void theLargeFileViewerRecordsAFileOpen(@TempDir Path tmp) throws Exception {
        Path xml = tmp.resolve("confidential-orders.xml");
        Files.writeString(xml, "<orders>\n" + "  <order/>\n".repeat(1000) + "</orders>\n");
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> host.openLargeFileViewer(xml));
        WaitForAsyncUtils.waitFor(20, TimeUnit.SECONDS, () -> !telemetry.events("file_open").isEmpty());
        TelemetryEvent e = telemetry.events("file_open").get(0);
        assertEquals("large_viewer", e.meta().get("source"));
        assertEquals(Files.size(xml), e.inputBytes());
        assertEquals(DocKind.XML, e.docKind());
        assertFalse(e.toJson().toString().contains("confidential"), "file names must never be sent");
    }
}
