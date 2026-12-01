package org.fxt.freexmltoolkit.service.text;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** {@link LogFile}: formats, exceptions, ids, times; {@link SourceFinder}. */
public class LogFileTest {

    public static final String LOG = """
            2026-12-01 10:00:00.120 [main] INFO  org.fxt.App - Starting (pid 4711)
            2026-12-01 10:00:01.003 [worker-1] DEBUG org.fxt.db.Pool - pool size=10 req=ab12
            2026-12-01 10:00:02.500 [worker-2] ERROR org.fxt.Service - Request failed req=ab12 in 1520 ms
            java.lang.IllegalStateException: boom
            \tat org.fxt.Service.run(Service.java:42)
            \tat java.base/java.lang.Thread.run(Thread.java:1583)
            Caused by: java.io.IOException: disk full
            \tat org.fxt.Store.write(Store.java:99)
            2026-12-01 10:00:03.000 [worker-1] WARN  org.fxt.Service - Slow request req=cd34 took 3.2 s
            {"ts":"2026-12-01T10:00:04","level":"error","logger":"api","msg":"timeout","traceId":"cd34"}
            2026-12-01 10:00:05.000 [main] INFO  org.fxt.App - Stopped
            """;

    @Test
    void entriesWithTheirFields() {
        LogFile log = LogFile.of(LOG);
        assertEquals(6, log.entries().size());
        LogFile.Entry error = log.entryAt(5);
        assertEquals(3, error.line());
        assertEquals(8, error.endLine());
        assertEquals("ERROR", error.level());
        assertEquals("worker-2", error.thread());
        assertEquals("org.fxt.Service", error.logger());
        assertEquals("Request failed req=ab12 in 1520 ms", error.message());
        assertEquals(1520, error.durationMs());
        assertEquals(List.of("ab12"), error.ids());
        assertEquals(List.of("java.lang.IllegalStateException", "java.io.IOException"),
                error.failures().stream().map(LogFile.Failure::type).toList());
        assertEquals("org.fxt.Service.run", error.failures().get(0).frames().get(0).method());
        assertEquals(42, error.failures().get(0).frames().get(0).line());
        assertEquals(5, error.failures().get(0).frames().get(0).logLine());

        LogFile.Entry json = log.entryAt(10);
        assertEquals("ERROR", json.level());
        assertEquals("api", json.logger());
        assertEquals("timeout", json.message());
        assertEquals(List.of("cd34"), json.ids());
        assertEquals(3200, log.entryAt(9).durationMs());
        assertEquals(2, log.withId("cd34").size());
        assertEquals(java.util.Map.of("ERROR", 2, "WARN", 1, "INFO", 2, "DEBUG", 1), log.counts());
        assertEquals("1.5 s", LogFile.format(log.sincePrevious(error)));
        assertEquals(10, log.next("ERROR", 3).line());
        assertEquals(10, log.previous("ERROR", 3).line(), "wraps to the last one");
        assertEquals("Request failed req=<…> in <n> ms", LogFile.template(error.message()));
        assertEquals(2, log.errorGroups(5).size());
    }

    @Test
    void otherFormats() {
        assertEquals("WARN", LogFile.of("Dec 01, 2026 10:21:57 AM javafx.scene.CssStyleHelper calculateValue\n"
                + "WARNING: Could not resolve\n").entries().get(0).level());
        var access = LogFile.of("127.0.0.1 - - [01/Dec/2026:10:00:00 +0100] \"GET /x HTTP/1.1\" 503 12\n").entries().get(0);
        assertEquals("ERROR", access.level());
        assertEquals("GET /x HTTP/1.1", access.fields().get("request"));
        assertNotNull(access.time());
        var spring = LogFile.of("2026-12-01 10:00:00.000  INFO 4711 --- [           main] o.s.boot.App : Started\n").entries().get(0);
        assertEquals("main", spring.thread());
        assertEquals("o.s.boot.App", spring.logger());
        var syslog = LogFile.of("Dec  1 10:00:00 host sshd[42]: error: auth failed\n").entries().get(0);
        assertEquals("sshd", syslog.logger());
        assertEquals("ERROR", syslog.level());
    }

    @Test
    void theSourceOfAFrameIsFound(@TempDir Path dir) throws Exception {
        Path source = dir.resolve("src/main/java/org/fxt/Service.java");
        Files.createDirectories(source.getParent());
        Files.writeString(source, "class Service {}");
        var frame = new LogFile.Frame("org.fxt.Service.run", "Service.java", 42, 5);
        java.util.concurrent.CountDownLatch done = new java.util.concurrent.CountDownLatch(1);
        assertTrue(SourceFinder.find(frame, List.of(dir), done::countDown).isEmpty(), "not indexed yet");
        assertTrue(done.await(10, TimeUnit.SECONDS));
        assertEquals(source, SourceFinder.find(frame, List.of(dir), null).orElseThrow());
        assertEquals("org/fxt", SourceFinder.packagePath("org.fxt.Service$Inner"));
    }
}
