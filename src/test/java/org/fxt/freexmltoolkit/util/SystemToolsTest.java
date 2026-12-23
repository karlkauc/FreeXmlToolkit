package org.fxt.freexmltoolkit.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

/** Windows tools start by their full path, never by a name searched in the current folder first. */
class SystemToolsTest {

    /** Start a configured or computed absolute program, or tools of macOS only. */
    private static final Set<String> OWN_PROGRAMS = Set.of("SystemTools.java", "ArelleRunner.java", "MemoryLimit.java",
            "AutoUpdateServiceImpl.java", "ExternalProcess.java", "MacBundleUpdater.java");

    @Test
    void windowsToolsGetTheirFullPath() {
        Map<String, String> env = Map.of("SystemRoot", "D:\\Win", "LOCALAPPDATA", "C:\\U\\L");
        assertEquals(List.of("D:\\Win\\System32\\netsh.exe", "winhttp"), resolve(env, "netsh", "winhttp"));
        assertEquals(List.of("D:\\Win\\System32\\WindowsPowerShell\\v1.0\\powershell.exe"), resolve(env, "powershell.exe"));
        assertEquals(List.of("D:\\Win\\explorer.exe"), resolve(env, "explorer.exe"));
        assertEquals(List.of("C:\\U\\L\\Microsoft\\WindowsApps\\winget.exe"), resolve(env, "winget"));
        assertEquals(List.of("C:\\Windows\\System32\\reg.exe"), resolve(Map.of(), "reg"));
        List<String> open = List.of("open", "x");
        assertSame(open, SystemTools.resolve(open, "Mac OS X", env));
    }

    private static List<String> resolve(Map<String, String> env, String... command) {
        return SystemTools.resolve(List.of(command), "Windows 11", env);
    }

    @Test
    void processesStartThroughSystemTools() throws IOException {
        List<String> offenders = new ArrayList<>();
        try (Stream<Path> files = Files.walk(Path.of("src/main/java"))) {
            for (Path file : files.filter(f -> f.toString().endsWith(".java")).toList()) {
                String text = Files.readString(file);
                if (!OWN_PROGRAMS.contains(file.getFileName().toString())
                        && (text.contains("new ProcessBuilder(") || text.contains("getRuntime().exec("))
                        || text.matches("(?s).*new ProcessBuilder\\(\\s*\"[^/\"]*\".*")) {
                    offenders.add(file.toString());
                }
            }
        }
        assertEquals(List.of(), offenders, "use SystemTools.process");
    }
}
