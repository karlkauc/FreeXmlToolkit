package org.fxt.freexmltoolkit.util;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Starts tools of the operating system. On Windows a bare program name is searched in the current folder before the
 * system folder, and the application is often started in the folder of a double-clicked document: a {@code netsh.exe}
 * lying there would run. So Windows' own tools get their full path here. {@code SystemToolsTest} keeps bare names out
 * of the rest of the code.
 */
public final class SystemTools {

    private static final Map<String, String> WINDOWS = Map.ofEntries(
            Map.entry("cmd", "System32\\cmd.exe"),
            Map.entry("explorer", "explorer.exe"),
            Map.entry("ie4uinit", "System32\\ie4uinit.exe"),
            Map.entry("netsh", "System32\\netsh.exe"),
            Map.entry("powershell", "System32\\WindowsPowerShell\\v1.0\\powershell.exe"),
            Map.entry("reg", "System32\\reg.exe"),
            Map.entry("rundll32", "System32\\rundll32.exe"),
            Map.entry("wmic", "System32\\wbem\\wmic.exe"));

    private SystemTools() {
    }

    /** A process of the command, with the full path of a Windows tool. */
    public static ProcessBuilder process(List<String> command) {
        return new ProcessBuilder(resolve(command, System.getProperty("os.name", ""), System.getenv()));
    }

    /** @see #process(List) */
    public static ProcessBuilder process(String... command) {
        return process(List.of(command));
    }

    static List<String> resolve(List<String> command, String osName, Map<String, String> environment) {
        if (command.isEmpty() || !osName.toLowerCase(Locale.ROOT).startsWith("windows")) {
            return command;
        }
        String name = command.getFirst().toLowerCase(Locale.ROOT).replaceFirst("\\.exe$", "");
        String path = null;
        if (WINDOWS.containsKey(name)) {
            String root = environment.get("SystemRoot");
            path = (root == null || root.isBlank() ? "C:\\Windows" : root) + "\\" + WINDOWS.get(name);
        } else if (name.equals("winget") && environment.get("LOCALAPPDATA") != null) {
            path = environment.get("LOCALAPPDATA") + "\\Microsoft\\WindowsApps\\winget.exe";
        }
        if (path == null) {
            return command;
        }
        List<String> resolved = new ArrayList<>(command);
        resolved.set(0, path);
        return resolved;
    }
}
