package org.fxt.freexmltoolkit.app;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;

/**
 * The packaged application runs on a jlink runtime with only the modules {@code build.gradle.kts} lists
 * ({@code requiredModules}); a module missing there works in {@code ./gradlew run} (full JDK) and fails only in the
 * installed application. Pins the modules whose absence went unnoticed that way.
 */
class JlinkModulesTest {

    private static String requiredModules() throws Exception {
        String build = Files.readString(Path.of("build.gradle.kts"));
        Matcher m = Pattern.compile("val requiredModules = setOf\\((.*?)\\)\\s*\\+", Pattern.DOTALL).matcher(build);
        assertTrue(m.find(), "requiredModules not found in build.gradle.kts");
        return m.group(1);
    }

    @Test
    void theInstalledMemoryCanBeRead() throws Exception {
        // MemoryLimit.physicalMemoryMb needs com.sun.management.OperatingSystemMXBean (module jdk.management):
        // without it the installed memory was unknown and the Maximum memory slider went up to 64 GB
        assertTrue(requiredModules().contains("\"jdk.management\""), "jdk.management missing from the jlink modules");
    }
}
