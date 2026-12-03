package org.fxt.freexmltoolkit.controls.v2.view;

import static org.junit.jupiter.api.Assertions.*;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.layout.StackPane;
import javafx.stage.Stage;

import org.fxt.freexmltoolkit.service.telemetry.RecordingTelemetryService;
import org.fxt.freexmltoolkit.service.telemetry.Telemetry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.testfx.framework.junit5.ApplicationExtension;
import org.testfx.framework.junit5.Start;
import org.testfx.util.WaitForAsyncUtils;

/**
 * {@link CanvasThreadGuard}: a canvas drawn off the FX thread corrupts its command buffer (telemetry: InternalError in
 * NGCanvas.renderStream on macOS); such a call is reported once and redone on the FX thread.
 */
@ExtendWith(ApplicationExtension.class)
class CanvasThreadGuardTest {

    @Start
    void start(Stage stage) {
        stage.setScene(new Scene(new StackPane(), 100, 100));
        stage.show();
    }

    @AfterEach
    void reset() {
        Telemetry.install(null);
        CanvasThreadGuard.reset();
    }

    @Test
    void aCallOffTheFxThreadIsReportedOnceAndRedoneOnIt() throws Exception {
        RecordingTelemetryService telemetry = new RecordingTelemetryService();
        Telemetry.install(telemetry);
        AtomicInteger redone = new AtomicInteger();
        AtomicBoolean onFx = new AtomicBoolean(true);
        CountDownLatch done = new CountDownLatch(2);
        Runnable redo = () -> {
            onFx.compareAndSet(true, Platform.isFxApplicationThread());
            redone.incrementAndGet();
            done.countDown();
        };
        for (int i = 0; i < 2; i++) {
            AtomicBoolean skipped = new AtomicBoolean();
            Thread worker = Thread.ofPlatform().name("model-worker").start(
                    () -> skipped.set(CanvasThreadGuard.offFxThread("test-view", redo)));
            worker.join();
            assertTrue(skipped.get(), "the caller must not draw off the FX thread");
        }
        assertTrue(done.await(5, TimeUnit.SECONDS));
        assertEquals(2, redone.get());
        assertTrue(onFx.get(), "redone on the FX thread");
        assertEquals(java.util.List.of("render.offthread.test-view"), telemetry.errorReports(), "reported once");
    }

    @Test
    void onTheFxThreadNothingHappens() throws Exception {
        RecordingTelemetryService telemetry = new RecordingTelemetryService();
        Telemetry.install(telemetry);
        assertFalse(WaitForAsyncUtils.waitForAsyncFx(2000, () -> CanvasThreadGuard.offFxThread("test-view", () -> { })));
        assertTrue(telemetry.errorReports().isEmpty());
    }
}
