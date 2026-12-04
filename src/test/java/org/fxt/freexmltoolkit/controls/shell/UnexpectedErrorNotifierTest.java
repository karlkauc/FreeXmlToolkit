package org.fxt.freexmltoolkit.controls.shell;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.NoSuchFileException;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import javafx.scene.Scene;
import javafx.scene.layout.StackPane;
import javafx.stage.Stage;

import org.fxt.freexmltoolkit.service.ErrorExplanations;
import org.fxt.freexmltoolkit.service.telemetry.ErrorReportingThreadPoolExecutor;
import org.fxt.freexmltoolkit.service.telemetry.Telemetry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.testfx.framework.junit5.ApplicationExtension;
import org.testfx.framework.junit5.Start;
import org.testfx.util.WaitForAsyncUtils;

/** Uncaught and background failures reach the user as a notice (before: only the log and the telemetry). */
@ExtendWith(ApplicationExtension.class)
class UnexpectedErrorNotifierTest {

    private final List<UnexpectedErrorNotifier.Notice> notices = new CopyOnWriteArrayList<>();
    private Stage stage;

    @Start
    void start(Stage stage) {
        this.stage = stage;
        stage.setScene(new Scene(new StackPane(), 300, 200));
        stage.show();
    }

    @BeforeEach
    void install() {
        UnexpectedErrorNotifier.reset();
        UnexpectedErrorNotifier.install(() -> stage, section -> { });
        UnexpectedErrorNotifier.setListener(notices::add);
    }

    @AfterEach
    void remove() {
        UnexpectedErrorNotifier.setListener(null);
        Telemetry.setUnexpectedFailureListener(null);
    }

    @Test
    void aFailedBackgroundTaskShowsANoticeOnce() throws Exception {
        var pool = ErrorReportingThreadPoolExecutor.fixed(1, Thread.ofPlatform().factory(), "test");
        try {
            for (int i = 0; i < 2; i++) {
                Future<?> f = pool.submit(() -> {
                    throw new IllegalStateException("broken");
                });
                assertThrows(Exception.class, () -> f.get(5, TimeUnit.SECONDS));
            }
        } finally {
            pool.shutdown();
        }
        WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS, () -> !notices.isEmpty());
        WaitForAsyncUtils.waitForFxEvents();
        assertEquals(1, notices.size(), "the same failure once per session");
        var notice = notices.getFirst();
        assertEquals(ErrorExplanations.Kind.INTERNAL, notice.explanation().kind());
        assertTrue(notice.actions().contains("unexpected-error-details"), notice.actions().toString());
    }

    @Test
    void anUncaughtExceptionOnTheFxThreadShowsANotice() throws Exception {
        Telemetry.notifyUnexpected(new NullPointerException());
        WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS, () -> !notices.isEmpty());
        assertEquals(ErrorExplanations.Kind.INTERNAL, notices.getFirst().explanation().kind());
    }

    @Test
    void outOfMemoryOffersTheMemorySetting() throws Exception {
        Telemetry.notifyUnexpected(new OutOfMemoryError("Java heap space"));
        WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS, () -> !notices.isEmpty());
        assertTrue(notices.getFirst().actions().contains("unexpected-error-memory"));
    }

    @Test
    void theUsersInputAndCancellationsShowNothing() throws Exception {
        Telemetry.notifyUnexpected(new NoSuchFileException("gone.xml"));
        Telemetry.notifyUnexpected(new java.util.concurrent.CancellationException());
        WaitForAsyncUtils.waitForFxEvents();
        Thread.sleep(200);
        WaitForAsyncUtils.waitForFxEvents();
        assertTrue(notices.isEmpty(), notices.toString());
    }

    @Test
    void atMostThreeNoticesAMinute() throws Exception {
        for (int i = 0; i < 6; i++) {
            Throwable distinct = new IllegalStateException();
            distinct.setStackTrace(new StackTraceElement[] {new StackTraceElement("x.Y", "m" + i, "Y.java", i)});
            Telemetry.notifyUnexpected(distinct);
        }
        WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS, () -> notices.size() >= 3);
        WaitForAsyncUtils.waitForFxEvents();
        assertEquals(UnexpectedErrorNotifier.MAX_PER_MINUTE, notices.size());
    }
}
