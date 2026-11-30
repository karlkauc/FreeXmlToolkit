package org.fxt.freexmltoolkit.service;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

/**
 * Network failures are put into words in one place ({@link NetworkErrors}): twice users saw only Java's bare
 * "Authentication failure" / "PKIX path building failed" behind a company proxy. This keeps new code from building its
 * own "HTTP 404" texts or pointing to a settings page that does not exist.
 */
class NetworkErrorTextGuardTest {

    /** {@code "… HTTP " + status} or {@code "(HTTP " + status}: a status text of its own. */
    private static final Pattern OWN_STATUS_TEXT = Pattern.compile("\"[^\"]*HTTP \" *\\+");
    /** The proxy settings live under Settings → Network & Security. */
    private static final Pattern OLD_SETTINGS_PATH = Pattern.compile("Settings ▸ HTTP Proxy");

    /** The one place that may say what a status means (and the AI provider, which adds the provider's own detail). */
    private static final Set<String> ALLOWED = Set.of("NetworkErrors.java", "ProviderException.java");

    @Test
    void httpStatusTextsComeFromNetworkErrors() throws IOException {
        List<String> offenders = scan(OWN_STATUS_TEXT);
        assertTrue(offenders.isEmpty(), "Use NetworkErrors.httpStatus / NetworkException.httpStatus:\n"
                + String.join("\n", offenders));
    }

    @Test
    void noRemedyPointsToTheOldSettingsPage() throws IOException {
        List<String> offenders = scan(OLD_SETTINGS_PATH);
        assertTrue(offenders.isEmpty(), "The page is Settings → Network & Security (NetworkErrors.generic-remedy):\n"
                + String.join("\n", offenders));
    }

    private static List<String> scan(Pattern pattern) throws IOException {
        List<String> offenders = new ArrayList<>();
        try (Stream<Path> files = Files.walk(Path.of("src/main/java"))) {
            for (Path file : files.filter(f -> f.toString().endsWith(".java")).toList()) {
                if (ALLOWED.contains(file.getFileName().toString())) {
                    continue;
                }
                List<String> lines = Files.readAllLines(file);
                for (int i = 0; i < lines.size(); i++) {
                    String line = lines.get(i).strip();
                    if (line.startsWith("*") || line.startsWith("//") || line.startsWith("/*")
                            || line.contains("logger.") || line.contains("LOG.")) {
                        continue; // documentation and log lines may name statuses
                    }
                    if (pattern.matcher(line).find()) {
                        offenders.add(file + ":" + (i + 1) + "  " + line);
                    }
                }
            }
        }
        return offenders;
    }
}
