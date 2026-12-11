package org.fxt.freexmltoolkit.service.telemetry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SessionMarkerTest {

    @TempDir
    Path dir;

    private static long markerCount(Path dir) throws Exception {
        try (var files = Files.list(dir)) {
            return files.count();
        }
    }

    @Test
    void cleanExitLeavesNothingToReport() throws Exception {
        SessionMarker first = new SessionMarker(dir, m -> false);
        assertTrue(first.begin("s1", "2.4.0").isEmpty());
        assertEquals(1, markerCount(dir));
        first.end();
        assertEquals(0, markerCount(dir));

        assertTrue(new SessionMarker(dir, m -> false).begin("s2", "2.4.0").isEmpty());
    }

    @Test
    void deadSessionIsReportedOnceOnTheNextStart() throws Exception {
        new SessionMarker(dir, m -> false).begin("crashed", "2.3.0"); // never ended

        List<SessionMarker.DeadSession> dead = new SessionMarker(dir, m -> false).begin("s2", "2.4.0");
        assertEquals(1, dead.size());
        assertEquals("crashed", dead.get(0).sessionId());
        assertEquals("2.3.0", dead.get(0).appVersion());
        assertEquals(ProcessHandle.current().pid(), dead.get(0).pid(), "the marker keeps the pid of the dead process");
        assertTrue(dead.get(0).processStartMillis() > 0, "and its start time");
        assertTrue(new SessionMarker(dir, m -> false).begin("s3", "2.4.0").stream()
                .noneMatch(d -> d.sessionId().equals("crashed")), "reported only once");
    }

    @Test
    void runningInstancesAreNotReported() throws Exception {
        new SessionMarker(dir, m -> true).begin("other-instance", "2.4.0");
        Set<String> alive = Set.of("other-instance");
        List<SessionMarker.DeadSession> dead =
                new SessionMarker(dir, m -> alive.contains(m.sessionId())).begin("me", "2.4.0");
        assertTrue(dead.isEmpty());
        assertEquals(2, markerCount(dir));
    }

    @Test
    void endBeforeBeginLeavesNoMarker() throws Exception {
        SessionMarker marker = new SessionMarker(dir, m -> false);
        marker.end();
        marker.begin("late", "2.4.0");
        assertEquals(0, markerCount(dir));
    }

    @Test
    void reportsAreCapped() throws Exception {
        for (int i = 0; i < 6; i++) {
            new SessionMarker(dir, m -> true).begin("dead-" + i, "2.4.0"); // keeps the others
        }
        List<SessionMarker.DeadSession> dead = new SessionMarker(dir, m -> false).begin("new", "2.4.0");
        assertEquals(SessionMarker.MAX_REPORTED, dead.size());
        assertEquals(1, markerCount(dir), "all dead markers are cleaned up, only the new one stays");
    }

    @Test
    void countsOtherLiveInstancesOnly() throws Exception {
        long own = ProcessHandle.current().pid();
        SessionMarker mine = new SessionMarker(dir, m -> true);
        mine.begin("mine", "2.4.0");
        assertEquals(0, mine.otherLiveSessions(own), "the own marker does not count");

        Files.writeString(dir.resolve("other-1.running"), "other-1\n2.4.0\n" + (own + 1) + "\n0\n");
        Files.writeString(dir.resolve("other-2.running"), "other-2\n2.4.0\n" + (own + 2) + "\n0\n");
        Files.writeString(dir.resolve("garbage.running"), "not a marker");
        assertEquals(2, mine.otherLiveSessions(own));

        Set<Long> dead = Set.of(own + 2);
        assertEquals(1, new SessionMarker(dir, m -> !dead.contains(m.pid())).otherLiveSessions(own),
                "a marker whose process is gone is not a running instance");
        assertEquals(4, markerCount(dir), "counting never removes markers");
    }

    @Test
    void missingMarkerFolderCountsAsNoOtherInstance() {
        assertEquals(0, new SessionMarker(dir.resolve("missing"), m -> true).otherLiveSessions(1));
    }

    @Test
    void ownProcessIsAliveAndGarbageIsNot() {
        long pid = ProcessHandle.current().pid();
        assertTrue(SessionMarker.processAlive(new SessionMarker.Marker("s", "v", pid, 0)));
        assertFalse(SessionMarker.processAlive(new SessionMarker.Marker("s", "v", Long.MAX_VALUE, 0)));
    }

    @Test
    void theStateIsKeptInTheMarkerAndReadBack(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir) {
        SessionMarker running = new SessionMarker(dir, m -> false);
        running.begin("s1", "3.8.0");
        running.setState(SessionMarker.STATE_OOM);
        var dead = new SessionMarker(dir, m -> false).begin("s2", "3.8.0");
        assertEquals(1, dead.size());
        assertEquals(SessionMarker.STATE_OOM, dead.getFirst().state());
    }

    @Test
    void anEndedSessionWritesNoState(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir) throws Exception {
        SessionMarker marker = new SessionMarker(dir, m -> false);
        marker.begin("s1", "3.8.0");
        marker.end();
        marker.setState(SessionMarker.STATE_TERMINATED); // the shutdown hook after a clean exit
        try (var files = java.nio.file.Files.list(dir)) {
            assertEquals(0, files.count());
        }
    }

    @Test
    void anActivityIsTheReasonUnlessAStateExplainsMore(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir) {
        SessionMarker running = new SessionMarker(dir, m -> false);
        running.begin("s1", "3.9.2");
        running.setActivity(SessionMarker.ACTIVITY_ONLINE_LOOKUP);
        running.setState(SessionMarker.STATE_FROZEN);
        assertEquals(SessionMarker.STATE_FROZEN, deadState(dir), "a freeze wins");
        running.setState(""); // the freeze is over, the lookup still runs
        assertEquals(SessionMarker.ACTIVITY_ONLINE_LOOKUP, deadState(dir));
        running.setActivity("");
        assertEquals("", deadState(dir));
    }

    /** @return the state a later start would read from the (still running) session's marker */
    private static String deadState(java.nio.file.Path dir) {
        try (var files = java.nio.file.Files.list(dir)) {
            java.nio.file.Path file = files.findFirst().orElseThrow();
            return SessionMarker.read(file).orElseThrow().state();
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }
}
