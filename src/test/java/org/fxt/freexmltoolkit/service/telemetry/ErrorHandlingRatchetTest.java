package org.fxt.freexmltoolkit.service.telemetry;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

/**
 * Ratchets for error handling: each count may only go down. Lower the baseline when you fix places.
 *
 * <ul>
 *   <li><b>Logged without the exception</b> - {@code logger.warn/error(…, e.getMessage())}: the log bridge
 *       ({@link TelemetryLogAppender}) reports only log events that carry the throwable, so such a failure never
 *       reaches the error telemetry. Pass the exception as the last argument.</li>
 *   <li><b>Raw exception text in the interface</b> ({@code controls/**}) - {@code "ERROR: " + e.getMessage()} and
 *       {@code I18n.t(…, e.getMessage())}: use {@code DialogHelper.showFailure}, {@code PanelStatus.failure(…, cause)}
 *       or {@code ErrorExplanations.explain(e).what()} instead.</li>
 * </ul>
 */
class ErrorHandlingRatchetTest {

    /** Counted when this test was written (Dec 2026); may only go down. */
    static final int LOGGED_WITHOUT_EXCEPTION_BASELINE = 210;
    static final int RAW_ERROR_TEXT_BASELINE = 100;

    private static final Pattern LOGGED_WITHOUT_EXCEPTION = Pattern.compile(
            "\\blog(?:ger)?\\.(?:warn|error)\\((?:[^;]{0,400}?),\\s*(?:String\\.valueOf\\(\\w+\\)|\\w+\\.getMessage\\(\\)"
                    + "|\\w+\\.toString\\(\\))\\s*\\)\\s*;");
    private static final Pattern RAW_ERROR_TEXT = Pattern.compile(
            "\"ERROR: \"\\s*\\+\\s*\\w+\\.getMessage\\(\\)|I18n\\.t\\([^;]{0,300}?,\\s*\\w+\\.getMessage\\(\\)\\s*\\)");

    @Test
    void failuresAreLoggedWithTheirException() throws IOException {
        List<String> found = scan(Path.of("src/main/java/org/fxt/freexmltoolkit"), LOGGED_WITHOUT_EXCEPTION);
        assertTrue(found.size() <= LOGGED_WITHOUT_EXCEPTION_BASELINE,
                found.size() + " > baseline " + LOGGED_WITHOUT_EXCEPTION_BASELINE + " - pass the exception: "
                        + found.subList(Math.max(0, found.size() - 10), found.size()));
    }

    @Test
    void theInterfaceShowsNoRawExceptionText() throws IOException {
        List<String> found = scan(Path.of("src/main/java/org/fxt/freexmltoolkit/controls"), RAW_ERROR_TEXT);
        assertTrue(found.size() <= RAW_ERROR_TEXT_BASELINE,
                found.size() + " > baseline " + RAW_ERROR_TEXT_BASELINE
                        + " - use DialogHelper.showFailure / ErrorExplanations: "
                        + found.subList(Math.max(0, found.size() - 10), found.size()));
    }

    static List<String> scan(Path root, Pattern pattern) throws IOException {
        List<String> found = new ArrayList<>();
        try (Stream<Path> files = Files.walk(root)) {
            for (Path file : files.filter(p -> p.toString().endsWith(".java")).sorted().toList()) {
                String text = Files.readString(file);
                Matcher m = pattern.matcher(text);
                while (m.find()) {
                    int line = 1 + (int) text.substring(0, m.start()).chars().filter(c -> c == '\n').count();
                    found.add(file.getFileName() + ":" + line);
                }
            }
        }
        return found;
    }
}
