package org.fxt.freexmltoolkit.service.telemetry;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Properties;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.fxt.freexmltoolkit.service.ConnectionService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

class TelemetryServiceImplTest {

    private static final TelemetryEnvironment ENV = new TelemetryEnvironment("2.2.0", "Linux", "x64", 25, "en");

    private record Request(URI uri, String body) {
    }

    private final List<Request> requests = new CopyOnWriteArrayList<>();
    private final AtomicInteger status = new AtomicInteger(202);
    private TelemetrySettings.InMemory settings;
    private TelemetryServiceImpl service;

    @BeforeEach
    void setUp() {
        settings = new TelemetrySettings.InMemory();
        service = newService(false);
    }

    @AfterEach
    void tearDown() {
        service.shutdown(Duration.ofMillis(100));
    }

    private TelemetryServiceImpl newService(boolean killed) {
        TelemetryQueue queue = new TelemetryQueue(null, 5000, Duration.ofDays(14), Clock.systemUTC());
        return new TelemetryServiceImpl(settings, queue, (uri, body, timeout) -> {
            requests.add(new Request(uri, body));
            String resp = uri.getPath().endsWith("/error-report") ? "{\"feedback_id\":\"abc\"}" : "{}";
            return new ConnectionService.HttpPostResult(status.get(), resp);
        }, ENV, Clock.systemUTC(), killed);
    }

    private List<TelemetryEvent> queued() {
        service.awaitIdle();
        return service.queue().snapshot().stream().map(TelemetryQueue.QueuedEvent::event).toList();
    }

    private static JsonArray sentEvents(Request r) {
        return JsonParser.parseString(r.body()).getAsJsonObject().getAsJsonArray("events");
    }

    @Test
    void killSwitchDecision() {
        Properties p = new Properties();
        assertFalse(TelemetryServiceImpl.isKillSwitchActive(p, "2.2.0"));
        assertTrue(TelemetryServiceImpl.isKillSwitchActive(p, "0.0.0-dev"));
        p.setProperty("fxt.telemetry.force", "true");
        assertFalse(TelemetryServiceImpl.isKillSwitchActive(p, "0.0.0-dev"));
        p.setProperty("fxt.telemetry.disabled", "true");
        assertTrue(TelemetryServiceImpl.isKillSwitchActive(p, "2.2.0"));
        // The Gradle test tasks set the kill switch, so a default instance can never send.
        assertTrue(TelemetryServiceImpl.isKillSwitchActive(System.getProperties(), "2.2.0"));
    }

    @Test
    void anEnvironmentVariableSwitchesTelemetryOffMachineWide() {
        Properties p = new Properties();
        assertFalse(TelemetryServiceImpl.isKillSwitchActive(p, java.util.Map.of(), "2.2.0"));
        assertTrue(TelemetryServiceImpl.isKillSwitchActive(p, java.util.Map.of("FXT_TELEMETRY_DISABLED", "true"), "2.2.0"));
        assertTrue(TelemetryServiceImpl.isKillSwitchActive(p, java.util.Map.of("FXT_TELEMETRY_DISABLED", " YES "), "2.2.0"));
        assertTrue(TelemetryServiceImpl.isKillSwitchActive(p, java.util.Map.of("DO_NOT_TRACK", "1"), "2.2.0"));
        assertFalse(TelemetryServiceImpl.isKillSwitchActive(p, java.util.Map.of("DO_NOT_TRACK", "0"), "2.2.0"));
        assertFalse(TelemetryServiceImpl.isKillSwitchActive(p, java.util.Map.of("FXT_TELEMETRY_DISABLED", ""), "2.2.0"));
    }

    @Test
    void killedServiceRecordsAndSendsNothing() {
        service.shutdown(Duration.ofMillis(100));
        service = newService(true);
        settings.setNoticeShown(true);
        service.trackAction("validate");
        service.trackError(new IllegalStateException(), "test");
        service.flushAsync();
        assertTrue(queued().isEmpty());
        assertTrue(requests.isEmpty());
        assertFalse(service.isActive());
        assertFalse(service.sendErrorReport("x", null, null, false).join().success());
    }

    @Test
    void usageToggleGatesUsageEventsButNotErrors() {
        settings.setUsageEnabled(false);
        service.trackAction("validate");
        service.trackError(new IllegalStateException(), "test");
        List<TelemetryEvent> events = queued();
        assertEquals(1, events.size());
        assertEquals(TelemetryEvent.Category.ERROR, events.getFirst().category());
    }

    @Test
    void errorToggleGatesErrorEvents() {
        settings.setErrorsEnabled(false);
        service.trackError(new IllegalStateException(), "test");
        service.trackError("ui.action_failed", "dialog.x");
        service.track("error", TelemetryEvent.Category.ERROR);
        service.trackAction("validate");
        List<TelemetryEvent> events = queued();
        assertEquals(1, events.size());
        assertEquals("validate", events.getFirst().eventType());
    }

    @Test
    void disablingAToggleClearsQueuedEventsOfThatKind() {
        service.trackAction("validate");
        service.trackError(new IllegalStateException(), "test");
        assertEquals(2, queued().size());

        service.setUsageEnabled(false);
        assertEquals(1, queued().size());
        assertEquals(TelemetryEvent.Category.ERROR, queued().getFirst().category());

        service.setErrorReportingEnabled(false);
        assertTrue(queued().isEmpty());
        assertFalse(settings.isUsageEnabled());
        assertFalse(settings.isErrorsEnabled());
    }

    @Test
    void errorEventHasSignatureAndWhere() {
        service.trackError(new IllegalStateException("/home/alice/secret.xml"), "Quick Fix");
        TelemetryEvent e = queued().getFirst();
        assertEquals("error", e.eventType());
        assertEquals(TelemetryEvent.Status.ERROR, e.status());
        assertEquals("java.lang.IllegalStateException", e.errorCode());
        assertTrue(e.errorHash().matches("[0-9a-f]{16}"));
        assertEquals("quick_fix", e.meta().get("where"));
        assertFalse(e.toJson().toString().contains("alice"));
    }

    @Test
    void errorsAreDeduplicatedPerSessionWithRepeatCounter() {
        settings.setNoticeShown(true);
        for (int i = 0; i < 4; i++) {
            service.trackError(sameException(), "loop");
        }
        assertEquals(1, queued().size());

        TelemetrySender.FlushResult r = service.flushNow(Duration.ofSeconds(1));
        assertEquals(TelemetrySender.Outcome.SENT, r.outcome());
        JsonObject sent = sentEvents(requests.getFirst()).get(0).getAsJsonObject();
        assertEquals(3, sent.getAsJsonObject("meta").get("repeat").getAsInt());

        // after sending, further repeats are dropped (no new event)
        service.trackError(sameException(), "loop");
        assertTrue(queued().isEmpty());
    }

    private static RuntimeException sameException() {
        RuntimeException e = new RuntimeException("varying message " + System.nanoTime());
        e.setStackTrace(new StackTraceElement[]{
                new StackTraceElement("org.fxt.freexmltoolkit.Foo", "bar", "Foo.java", 1)});
        return e;
    }

    @Test
    void atMostThirtyErrorEventsPerSession() {
        for (int i = 0; i < 45; i++) {
            RuntimeException e = new RuntimeException();
            e.setStackTrace(new StackTraceElement[]{
                    new StackTraceElement("org.fxt.freexmltoolkit.Foo", "m" + i, "Foo.java", 1)});
            service.trackError(e, "cap");
        }
        assertEquals(TelemetryServiceImpl.MAX_ERRORS_PER_SESSION, queued().size());
    }

    @Test
    void recursionAndFailingThrowablesAreSafe() {
        AtomicInteger innerCalls = new AtomicInteger();
        RuntimeException reentrant = new RuntimeException() {
            @Override
            public StackTraceElement[] getStackTrace() {
                innerCalls.incrementAndGet();
                service.trackError(new IllegalArgumentException(), "inner"); // must be ignored
                return super.getStackTrace();
            }
        };
        assertDoesNotThrow(() -> service.trackError(reentrant, "outer"));
        assertTrue(innerCalls.get() > 0);
        List<TelemetryEvent> events = queued();
        assertEquals(1, events.size());
        assertEquals("outer", events.getFirst().meta().get("where"));

        RuntimeException broken = new RuntimeException() {
            @Override
            public StackTraceElement[] getStackTrace() {
                throw new IllegalStateException("boom");
            }
        };
        assertDoesNotThrow(() -> service.trackError(broken, "broken"));
        assertDoesNotThrow(() -> service.trackError((Throwable) null, "null"));
        assertDoesNotThrow(() -> service.trackError((String) null, null));
    }

    @Test
    void trackErrorFromManyThreadsIsSafe() throws Exception {
        Thread[] threads = new Thread[8];
        for (int t = 0; t < threads.length; t++) {
            threads[t] = new Thread(() -> {
                for (int i = 0; i < 50; i++) {
                    service.trackError(sameException(), "threads");
                }
            });
            threads[t].start();
        }
        for (Thread t : threads) {
            t.join(TimeUnit.SECONDS.toMillis(10));
        }
        assertEquals(1, queued().size());
    }

    @Test
    void nothingIsSentBeforeTheNoticeWasShown() {
        service.trackAction("validate");
        assertEquals(TelemetrySender.Outcome.NOT_ALLOWED, service.flushNow(Duration.ofSeconds(1)).outcome());
        assertTrue(requests.isEmpty());

        service.markNoticeShown(); // triggers an async flush
        service.awaitIdle();
        assertEquals(1, requests.size());
        assertTrue(requests.getFirst().uri().toString().endsWith("/v1/events"));
        assertTrue(queued().isEmpty());
    }

    @Test
    void firstRunCreatesInstallIdAndFlagsAppStart() {
        assertTrue(service.isFirstRun());
        String id = settings.getInstallId();
        assertNotNull(id);
        assertEquals(36, id.length());

        service.trackAppStart();
        service.trackAppStart(); // only once per session
        List<TelemetryEvent> events = queued();
        assertEquals(1, events.size());
        assertEquals(Boolean.TRUE, events.getFirst().isFirstRun());

        TelemetryServiceImpl second = newService(false);
        try {
            assertFalse(second.isFirstRun());
            assertEquals(id, second.getInstallId());
        } finally {
            second.shutdown(Duration.ofMillis(100));
        }
    }

    @Test
    void appStartCarriesChannelInstallAgeAndLaunchContext() {
        service.trackAppStart(b -> b.durationMs(1234).meta("package", "portable"));
        TelemetryEvent e = queued().getFirst();
        assertEquals("release", e.meta().get("channel"));
        assertEquals(0L, ((Number) e.meta().get("days_since_install")).longValue());
        assertEquals("portable", e.meta().get("package"));
        assertEquals(1234L, e.durationMs());
    }

    @Test
    void installAgeIsCountedFromTheStoredDate() {
        settings.setInstallDate(java.time.LocalDate.now(java.time.ZoneOffset.UTC).minusDays(10).toString());
        service.trackAppStart();
        assertEquals(10L, ((Number) queued().getFirst().meta().get("days_since_install")).longValue());
    }

    @Test
    void installAgeIsUnknownForInstallationsWithoutDate() {
        settings.setInstallDate(null);
        service.trackAppStart();
        TelemetryEvent e = queued().getFirst();
        assertFalse(e.meta().containsKey("days_since_install"));
        assertNotNull(settings.getInstallDate(), "the date is recorded for the next launch");
    }

    @Test
    void channelClassification() {
        assertEquals("release", TelemetryServiceImpl.channel("2.4.0"));
        assertEquals("dev", TelemetryServiceImpl.channel("0.0.0-dev"));
        assertEquals("dev", TelemetryServiceImpl.channel("2.4.0-rc1"));
        assertEquals("dev", TelemetryServiceImpl.channel(null));

        // IDE / gradlew run: real version, but no native launcher
        assertEquals("dev", TelemetryServiceImpl.channel("2.5.1", LaunchContext.PACKAGE_NONE, null));
        assertEquals("release", TelemetryServiceImpl.channel("2.5.1", LaunchContext.PACKAGE_INSTALLER, null));
        assertEquals("release", TelemetryServiceImpl.channel("2.5.1", LaunchContext.PACKAGE_PORTABLE, null));
        assertEquals("release", TelemetryServiceImpl.channel("2.5.1", null, null));
        // -Dfxt.telemetry.channel=dev
        assertEquals("dev", TelemetryServiceImpl.channel("2.5.1", LaunchContext.PACKAGE_INSTALLER, "dev"));
        assertEquals("dev", TelemetryServiceImpl.channel("2.5.1", LaunchContext.PACKAGE_PORTABLE, " DEV "));
        assertEquals("release", TelemetryServiceImpl.channel("2.5.1", LaunchContext.PACKAGE_INSTALLER, "release"));
        assertEquals("release", TelemetryServiceImpl.channel("2.5.1", LaunchContext.PACKAGE_INSTALLER, ""));
    }

    @Test
    void appStartWithoutNativeLauncherReportsDevChannel() {
        service.trackAppStart(b -> b.meta("package", LaunchContext.PACKAGE_NONE));
        TelemetryEvent e = queued().getFirst();
        assertEquals("dev", e.meta().get("channel"));
        assertEquals("channel", e.meta().keySet().iterator().next(), "channel stays the first meta key");
    }

    @Test
    void appStartHonorsChannelProperty() {
        String previous = System.getProperty(TelemetryServiceImpl.PROP_CHANNEL);
        System.setProperty(TelemetryServiceImpl.PROP_CHANNEL, "dev");
        try {
            service.trackAppStart(b -> b.meta("package", LaunchContext.PACKAGE_INSTALLER));
            assertEquals("dev", queued().getFirst().meta().get("channel"));
        } finally {
            if (previous == null) {
                System.clearProperty(TelemetryServiceImpl.PROP_CHANNEL);
            } else {
                System.setProperty(TelemetryServiceImpl.PROP_CHANNEL, previous);
            }
        }
    }

    @Test
    void eventsKeepTheInstallIdTheyWereRecordedWith() {
        settings.setNoticeShown(true);
        String before = service.getInstallId();
        service.trackAction("validate");
        service.awaitIdle();
        service.resetInstallId();
        service.trackAction("format");
        service.flushAsync();
        service.awaitIdle();
        List<String> ids = requests.stream()
                .map(r -> JsonParser.parseString(r.body()).getAsJsonObject().get("install_id").getAsString())
                .toList();
        assertTrue(ids.contains(before), "the old event is sent under the old id: " + ids);
        assertTrue(ids.contains(settings.getInstallId()), "the new event under the new id: " + ids);
    }

    @Test
    void deadPreviousSessionIsReportedAndCleanExitRemovesTheMarker(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir)
            throws Exception {
        new SessionMarker(dir, m -> false).begin("old-session", "2.3.0"); // crashed earlier
        service.setSessionMarker(new SessionMarker(dir, m -> false));

        service.trackAppStart();
        service.awaitIdle();
        TelemetryEvent crashed = queued().stream()
                .filter(e -> e.eventType().equals("prev_session_crashed")).findFirst().orElseThrow();
        assertEquals("old-session", crashed.meta().get("prev_session"));
        assertEquals("2.3.0", crashed.meta().get("prev_version"));
        assertEquals(TelemetryEvent.Category.LIFECYCLE, crashed.category());

        service.trackAppExit(Duration.ofSeconds(1));
        try (var files = java.nio.file.Files.list(dir)) {
            assertEquals(0, files.count());
        }
    }

    @Test
    void jvmCrashFileOfTheDeadSessionIsReportedWithTheCrash(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir)
            throws Exception {
        java.nio.file.Path markers = dir.resolve("sessions");
        java.nio.file.Path crashDir = dir.resolve("crashes");
        java.nio.file.Files.createDirectories(crashDir);
        new SessionMarker(markers, m -> false).begin("old-session", "2.6.0"); // crashed earlier
        long pid = ProcessHandle.current().pid(); // the marker holds this process' pid
        java.nio.file.Files.writeString(crashDir.resolve("hs_err_pid" + pid + ".log"), """
                #
                # A fatal error has been detected by the Java Runtime Environment:
                #
                #  EXCEPTION_ACCESS_VIOLATION (0xc0000005) at pc=0x00007ffb12345678, pid=%d, tid=4321
                #
                # JRE version: OpenJDK Runtime Environment (25.0+36) (build 25+36)
                # Java VM: OpenJDK 64-Bit Server VM (25+36, mixed mode, sharing, tiered, compressed oops, g1 gc, windows-amd64)
                # Problematic frame:
                # C  [fontmanager.dll+0x1a2b3]
                #

                ---------------  T H R E A D  ---------------

                Current thread (0x000001d2c3b4a000):  JavaThread "JavaFX Application Thread" [_thread_in_native, id=4321]
                """.formatted(pid));
        service.setSessionMarker(new SessionMarker(markers, m -> false));
        service.setJvmCrashLog(new JvmCrashLog(List.of(crashDir)));

        service.trackAppStart();
        service.awaitIdle();

        TelemetryEvent crashed = queued().stream()
                .filter(e -> e.eventType().equals("prev_session_crashed")).findFirst().orElseThrow();
        assertEquals("old-session", crashed.meta().get("prev_session"));
        assertEquals(true, crashed.meta().get("jvm_crash"));
        assertEquals("EXCEPTION_ACCESS_VIOLATION", crashed.meta().get("crash_signal"));
        assertEquals("C fontmanager.dll", crashed.meta().get("crash_frame"));
        assertEquals("JavaFX Application Thread", crashed.meta().get("crash_thread"));
    }

    @Test
    void aDeadSessionCarriesWhatItWasDoing(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir) throws Exception {
        for (String state : List.of(SessionMarker.STATE_FROZEN, SessionMarker.STATE_OOM, "")) {
            java.nio.file.Path markers = dir.resolve("m-" + state);
            SessionMarker old = new SessionMarker(markers, m -> false);
            old.begin("old-" + state, "3.8.0");
            old.setState(SessionMarker.STATE_FROZEN);
            old.setState(state); // the last state counts
            TelemetryServiceImpl fresh = newService(false);
            fresh.setSessionMarker(new SessionMarker(markers, m -> false));
            fresh.setJvmCrashLog(new JvmCrashLog(List.of(dir.resolve("nowhere"))));
            fresh.trackAppStart();
            fresh.awaitIdle();
            TelemetryEvent crashed = fresh.queue().snapshot().stream().map(TelemetryQueue.QueuedEvent::event)
                    .filter(e -> e.eventType().equals("prev_session_crashed")).findFirst().orElseThrow();
            assertEquals(state.isEmpty() ? "unknown" : state, crashed.meta().get("reason"));
        }
    }

    @Test
    void aSessionEndedByTheOperatingSystemIsNoCrash(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir)
            throws Exception {
        SessionMarker old = new SessionMarker(dir, m -> false);
        old.begin("old-session", "3.8.0");
        old.setState(SessionMarker.STATE_TERMINATED); // the shutdown hook
        service.setSessionMarker(new SessionMarker(dir, m -> false));
        service.setJvmCrashLog(new JvmCrashLog(List.of(dir.resolve("nowhere"))));
        service.trackAppStart();
        service.awaitIdle();
        assertTrue(queued().stream().noneMatch(e -> e.eventType().equals("prev_session_crashed")));
        TelemetryEvent ended = queued().stream().filter(e -> e.eventType().equals("prev_session_ended"))
                .findFirst().orElseThrow();
        assertEquals("os_terminated", ended.meta().get("reason"));
        assertEquals(TelemetryEvent.Status.OK, ended.status());
    }

    @Test
    void deadSessionWithoutCrashFileHasNoCrashFields(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir)
            throws Exception {
        new SessionMarker(dir, m -> false).begin("old-session", "2.6.0");
        service.setSessionMarker(new SessionMarker(dir, m -> false));
        service.setJvmCrashLog(new JvmCrashLog(List.of(dir.resolve("nowhere"))));

        service.trackAppStart();
        service.awaitIdle();

        TelemetryEvent crashed = queued().stream()
                .filter(e -> e.eventType().equals("prev_session_crashed")).findFirst().orElseThrow();
        assertFalse(crashed.meta().containsKey("jvm_crash"));
        assertFalse(crashed.meta().containsKey("crash_frame"));
    }

    @Test
    void markedCleanShutdownIsNotReportedAsCrashEvenWithoutAppExit(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir)
            throws Exception {
        service.setSessionMarker(new SessionMarker(dir, m -> false));
        service.trackAppStart();
        service.awaitIdle();
        try (var files = java.nio.file.Files.list(dir)) {
            assertEquals(1, files.count(), "a running session has a marker");
        }

        // Shutdown began, then the process is killed before app_exit is recorded.
        service.markCleanShutdown();
        service.markCleanShutdown(); // idempotent

        assertTrue(new SessionMarker(dir, m -> false).begin("next-session", "2.3.0").isEmpty(),
                "a session that began an orderly shutdown must not count as crashed");
    }

    @Test
    void appExitCarriesSessionDuration() {
        service.trackAppExit(Duration.ofSeconds(90));
        TelemetryEvent e = queued().getFirst();
        assertEquals("app_exit", e.eventType());
        assertEquals(TelemetryEvent.Category.LIFECYCLE, e.category());
        assertEquals(90_000L, e.durationMs());
    }

    @Test
    void resetInstallIdCreatesNewId() {
        String before = service.getInstallId();
        String after = service.resetInstallId();
        assertFalse(before.equals(after));
        assertEquals(after, settings.getInstallId());
    }

    @Test
    void errorReportIsPostedWithoutMessages() {
        status.set(201);
        IllegalStateException ex = new IllegalStateException("contains /home/alice/secret.xml");
        ErrorReportResult r = service.sendErrorReport("It crashed when saving", " me@example.com ", ex, true).join();
        assertTrue(r.success(), r.message());
        assertEquals("abc", r.feedbackId());

        Request req = requests.getFirst();
        assertTrue(req.uri().toString().endsWith("/v1/error-report"));
        JsonObject body = JsonParser.parseString(req.body()).getAsJsonObject();
        assertEquals("It crashed when saving", body.get("description").getAsString());
        assertEquals("me@example.com", body.get("contact").getAsString());
        assertEquals("java.lang.IllegalStateException", body.get("error_code").getAsString());
        assertTrue(body.has("stack_signature"));
        assertFalse(req.body().contains("alice"));

        String preview = service.previewErrorReport("d", null, ex, false);
        assertFalse(preview.contains("stack_signature"));
        assertFalse(service.sendErrorReport("  ", null, null, false).join().success());
    }

    @Test
    void errorReportFailureStatusesAreMapped() {
        status.set(429);
        ErrorReportResult r = service.sendErrorReport("x", null, null, false).join();
        assertFalse(r.success());
        assertEquals(429, r.httpStatus());
    }

    @Test
    void previewPayloadIsAnEnvelope() {
        JsonObject o = JsonParser.parseString(service.previewPayload()).getAsJsonObject();
        assertEquals(service.getInstallId(), o.get("install_id").getAsString());
        assertTrue(o.getAsJsonArray("events").size() > 0);
    }

    // ------------------------------------------------------------------ M5: out-of-memory context

    @Test
    void outOfMemoryErrorsCarryHeapAndActiveDocumentContext() {
        UsageEvents.resetSession();
        try {
            UsageEvents.activeDocumentChanged(DocKind.XSD, "text", null, () -> 9_000_000L);
            service.trackError(new OutOfMemoryError("Java heap space"), "editor.schema_load");
            TelemetryEvent e = queued().getFirst();
            assertEquals("error", e.eventType());
            assertEquals("java.lang.OutOfMemoryError", e.errorCode());
            assertTrue(((Number) e.meta().get("heap_max_mb")).longValue() >= 64);
            assertTrue(((Number) e.meta().get("heap_used_mb")).longValue() >= 64);
            assertEquals(DocKind.XSD, e.docKind());
            assertEquals(9_000_000L, e.inputBytes());
            assertEquals("editor.schema_load", e.meta().get("where"));
        } finally {
            UsageEvents.resetSession();
        }
    }

    @Test
    void wrappedOutOfMemoryErrorsAreRecognized() {
        UsageEvents.resetSession();
        service.trackError(new RuntimeException(new java.util.concurrent.ExecutionException(new OutOfMemoryError())),
                "executor");
        TelemetryEvent e = queued().getFirst();
        assertTrue(e.meta().containsKey("heap_max_mb"));
        assertNull(e.docKind(), "no active document known");
        assertNull(e.inputBytes());
    }

    @Test
    void otherErrorsCarryNoHeapContext() {
        UsageEvents.activeDocumentChanged(DocKind.XML, "text", null, () -> 100L);
        try {
            service.trackError(new IllegalStateException(), "test");
            TelemetryEvent e = queued().getFirst();
            assertFalse(e.meta().containsKey("heap_max_mb"));
            assertNull(e.inputBytes());
        } finally {
            UsageEvents.resetSession();
        }
    }

    @Test
    void outOfMemoryDetectionIsBoundedAndCycleSafe() {
        assertTrue(TelemetryServiceImpl.isOutOfMemory(new OutOfMemoryError()));
        assertFalse(TelemetryServiceImpl.isOutOfMemory(null));
        assertFalse(TelemetryServiceImpl.isOutOfMemory(new StackOverflowError()));
        Exception a = new Exception();
        Exception b = new Exception(a);
        a.initCause(b); // cycle
        assertFalse(TelemetryServiceImpl.isOutOfMemory(b));
    }

    @Test
    void aFailingDocumentProbeStillReportsTheError() {
        UsageEvents.activeDocumentChanged(DocKind.XML, "text", null, () -> {
            throw new IllegalStateException("gone");
        });
        try {
            service.trackError(new OutOfMemoryError(), "test");
            TelemetryEvent e = queued().getFirst();
            assertEquals("java.lang.OutOfMemoryError", e.errorCode());
            assertNull(e.inputBytes());
        } finally {
            UsageEvents.resetSession();
        }
    }

    @Test
    void activeDocumentLengthIsReadThroughTheSupplier() {
        UsageEvents.resetSession();
        assertEquals(-1, UsageEvents.activeDocChars());
        UsageEvents.activeDocumentChanged(DocKind.XML, "text", null, () -> 42L);
        assertEquals(42L, UsageEvents.activeDocChars());
        UsageEvents.activeDocumentChanged(DocKind.XML, "text", null, () -> {
            throw new IllegalStateException();
        });
        assertEquals(-1, UsageEvents.activeDocChars());
        UsageEvents.resetSession();
    }
}
