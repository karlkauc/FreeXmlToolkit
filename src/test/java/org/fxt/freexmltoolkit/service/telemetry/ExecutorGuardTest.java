package org.fxt.freexmltoolkit.service.telemetry;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

/**
 * Background pools report the failures of their tasks: a plain {@code Executors.new…} pool keeps an exception of a
 * {@code submit()}ted task in a future nobody reads, so it reached neither the user nor the telemetry. New pools are
 * created with {@link ErrorReportingThreadPoolExecutor} ({@code fixed}, {@code cached}, {@code scheduled}).
 *
 * <p>Allowed: the telemetry package itself (it must not report into itself), the command line (no telemetry),
 * virtual-thread-per-task executors (their tasks are awaited in place) and a pool whose futures the caller reads,
 * marked by the comment {@code futures read by the caller} on the line before.
 */
class ExecutorGuardTest {

    private static final Pattern PLAIN_POOL = Pattern.compile(
            "Executors\\.new(SingleThreadExecutor|CachedThreadPool|FixedThreadPool|ScheduledThreadPool"
                    + "|SingleThreadScheduledExecutor|WorkStealingPool)\\(");

    @Test
    void backgroundPoolsReportTheirFailures() throws IOException {
        Path root = Path.of("src/main/java/org/fxt/freexmltoolkit");
        List<String> offenders = new ArrayList<>();
        try (Stream<Path> files = Files.walk(root)) {
            for (Path file : files.filter(p -> p.toString().endsWith(".java")).toList()) {
                String path = file.toString().replace('\\', '/');
                if (path.contains("/service/telemetry/") || path.contains("/cli/")) {
                    continue;
                }
                List<String> lines = Files.readAllLines(file);
                for (int i = 0; i < lines.size(); i++) {
                    if (PLAIN_POOL.matcher(lines.get(i)).find()
                            && !(i > 0 && lines.get(i - 1).contains("futures read by the caller"))) {
                        offenders.add(path + ":" + (i + 1));
                    }
                }
            }
        }
        assertTrue(offenders.isEmpty(), "use ErrorReportingThreadPoolExecutor: " + offenders);
    }
}
