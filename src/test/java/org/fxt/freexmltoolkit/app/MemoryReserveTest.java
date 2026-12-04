package org.fxt.freexmltoolkit.app;

import static org.junit.jupiter.api.Assertions.*;

import java.util.concurrent.atomic.AtomicInteger;

import org.fxt.freexmltoolkit.service.telemetry.RecordingTelemetryService;
import org.fxt.freexmltoolkit.service.telemetry.Telemetry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** An OutOfMemoryError releases the reserve before it is reported, so the report and the notice have room. */
class MemoryReserveTest {

    @AfterEach
    void reset() {
        Telemetry.setOutOfMemoryHook(null);
        Telemetry.install(null);
        MemoryReserve.retakeNow();
    }

    @Test
    void anOutOfMemoryReportReleasesTheReserveOnce() {
        AtomicInteger noted = new AtomicInteger();
        MemoryReserve.setHeapRecovered(() -> false);
        MemoryReserve.install(noted::incrementAndGet);
        assertTrue(MemoryReserve.held());
        RecordingTelemetryService telemetry = new RecordingTelemetryService();
        Telemetry.install(telemetry);
        int before = MemoryReserve.releases();

        Telemetry.reportError(new RuntimeException("wrapped", new OutOfMemoryError("Java heap space")), "test");
        assertFalse(MemoryReserve.held(), "released before the report");
        assertEquals(java.util.List.of("test"), telemetry.errorReports(), "and reported");
        Telemetry.notifyUnexpected(new OutOfMemoryError());
        assertEquals(before + 1, MemoryReserve.releases(), "once per shortage");
        assertEquals(1, noted.get(), "the session notes it");
    }

    @Test
    void otherFailuresKeepTheReserve() {
        MemoryReserve.install(null);
        Telemetry.reportError(new IllegalStateException(), "test");
        assertTrue(MemoryReserve.held());
    }
}
