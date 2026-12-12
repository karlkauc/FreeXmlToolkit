package org.fxt.freexmltoolkit.controls.shell.editor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.BufferedWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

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

import javafx.scene.Scene;
import javafx.stage.Stage;

/** What the Large File Viewer reports to the usage statistics: its jobs as fixed words, never names or texts. */
@ExtendWith(ApplicationExtension.class)
class LargeFileViewTelemetryTest {

    private EditorHost host;
    private RecordingTelemetryService telemetry;

    @Start
    void start(Stage stage) {
        host = new EditorHost();
        stage.setScene(new Scene(host, 1000, 600));
        stage.show();
    }

    @BeforeEach
    void record() {
        telemetry = new RecordingTelemetryService();
        Telemetry.install(telemetry);
    }

    @AfterEach
    void reset() {
        Telemetry.reset();
    }

    private LargeFileView open(Path dir) throws Exception {
        Path file = dir.resolve("secret-orders.xml");
        try (BufferedWriter out = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
            out.write("<orders>\n");
            for (int i = 1; i <= 2_500; i++) {
                out.write("  <order id=\"" + i + "\"><amount>" + (i * 3) + "</amount></order>\n");
            }
            out.write("</orders>\n");
        }
        LargeFileView view = WaitForAsyncUtils.waitForAsyncFx(5000, () -> host.openLargeFileViewer(file));
        WaitForAsyncUtils.waitFor(30, TimeUnit.SECONDS,
                () -> WaitForAsyncUtils.waitForAsyncFx(2000, () -> view.indexForTesting() != null));
        return view;
    }

    private List<TelemetryEvent> jobs(String action) {
        return telemetry.events("large_viewer_job").stream().filter(e -> action.equals(e.meta().get("action"))).toList();
    }

    private void waitForJob(String action) throws Exception {
        WaitForAsyncUtils.waitFor(20, TimeUnit.SECONDS, () -> !jobs(action).isEmpty());
    }

    @Test
    void jobsAreReportedByActionAndTheSummaryCountsThemAll(@TempDir Path dir) throws Exception {
        LargeFileView view = open(dir);
        long size = Files.size(view.path());
        waitForJob("index");
        TelemetryEvent index = jobs("index").getFirst();
        assertEquals(TelemetryEvent.Status.OK, index.status());
        assertEquals(size, index.inputBytes());
        assertTrue(((Number) index.meta().get("heap_mb")).longValue() > 0);

        WaitForAsyncUtils.waitForAsyncFx(2000, () -> {
            view.setFindForTesting("amount>4242<", false);
            view.onFind();
            return null;
        });
        waitForJob("search");

        // the Structure tab pages through the children: counted, but not reported one by one while fast
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> {
            view.selectStructureForTesting();
            return null;
        });
        WaitForAsyncUtils.waitFor(20, TimeUnit.SECONDS, () -> WaitForAsyncUtils.waitForAsyncFx(2000,
                () -> view.recordsForTesting().size() == LargeFileView.PAGE));
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> {
            view.onValidateWellFormed();
            return null;
        });
        waitForJob("well_formed");
        assertTrue(jobs("children").isEmpty() && jobs("structure_root").isEmpty(), telemetry.events().toString());

        // a job that fails, one that is cancelled, one that runs out of memory
        AtomicBoolean failed = new AtomicBoolean();
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> {
            view.background("children", "Reading secret-element", (cancelled, progress) -> {
                throw new java.io.IOException("cannot read /home/someone/secret-orders.xml");
            }, r -> { }, () -> failed.set(true));
            view.background("export", "Exporting", (cancelled, progress) -> {
                throw new java.util.concurrent.CancellationException();
            }, r -> { }, () -> { });
            return null;
        });
        WaitForAsyncUtils.waitFor(20, TimeUnit.SECONDS, () -> !jobs("children").isEmpty() && !jobs("export").isEmpty());
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS, () -> WaitForAsyncUtils.waitForAsyncFx(2000,
                () -> !view.isBusyForTesting()));
        // last, so its message is the one the status line keeps (the jobs run at the same time)
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> {
            view.background("statistics", "Scanning", (cancelled, progress) -> {
                throw new OutOfMemoryError("Java heap space");
            }, r -> { }, () -> { });
            return null;
        });
        WaitForAsyncUtils.waitFor(20, TimeUnit.SECONDS, () -> !jobs("statistics").isEmpty());
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS, () -> WaitForAsyncUtils.waitForAsyncFx(2000,
                () -> !view.isBusyForTesting()));
        assertTrue(failed.get());
        TelemetryEvent children = jobs("children").getFirst();
        assertEquals(TelemetryEvent.Status.ERROR, children.status(), "a failed paging job is reported");
        assertEquals("java.io.IOException", children.errorCode());
        assertEquals(TelemetryEvent.Status.CANCELLED, jobs("export").getFirst().status());
        assertEquals("java.lang.OutOfMemoryError", jobs("statistics").getFirst().errorCode());
        assertEquals("Scanning failed: not enough memory. Raise the maximum heap under Settings, or close other documents.",
                WaitForAsyncUtils.waitForAsyncFx(2000, view::statusForTesting), "the progress ends and says why");
        assertTrue(telemetry.errorReports().stream().anyMatch(r -> r.contains("large_viewer")),
                telemetry.errorReports().toString());

        WaitForAsyncUtils.waitForAsyncFx(2000, () -> {
            view.close();
            view.close();
            return null;
        });
        List<TelemetryEvent> summaries = telemetry.events("large_viewer_summary");
        assertEquals(1, summaries.size(), "once, also when closed twice");
        TelemetryEvent summary = summaries.getFirst();
        assertEquals(size, summary.inputBytes());
        assertEquals(2_502L, ((Number) summary.meta().get("rows")).longValue());
        String counted = (String) summary.meta().get("jobs");
        assertTrue(counted.contains("index:1") && counted.contains("search:1") && counted.contains("structure_root:1")
                && counted.contains("well_formed:1") && counted.contains("export:1") && counted.contains("statistics:1"),
                counted);
        assertTrue(counted.matches(".*children:[2-9].*"), "the fast pages and the failed one: " + counted);
        assertEquals("problems,structure,text", summary.meta().get("tabs"));
        assertEquals(2, summary.errorCount());

        String all = telemetry.events().toString();
        assertFalse(all.contains("secret") || all.contains("4242") || all.contains("someone"), all);
    }
}
