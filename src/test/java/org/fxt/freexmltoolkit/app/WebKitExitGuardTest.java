package org.fxt.freexmltoolkit.app;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

/** The guard is active in the application and in every test JVM, and a JVM that uses it ends like any other. */
@EnabledOnOs(OS.LINUX)
class WebKitExitGuardTest {

    @Test
    void everyTestJvmHasTheGuard() {
        assertTrue(WebKitExitGuard.isInstalled(), "registered in META-INF/services");
    }

    @Test
    void theApplicationInstallsTheGuardBeforeTheToolkitStarts() throws Exception {
        String main = Files.readString(Path.of("src/main/java/org/fxt/freexmltoolkit/FxtGui.java"));
        int install = main.indexOf("WebKitExitGuard.install()");
        assertTrue(install > 0 && install < main.indexOf("        launch(args);"), "FxtGui.main installs it");
    }

    @Test
    void theExitValueAndTheOtherShutdownHooksAreKept(@TempDir Path tmp) throws Exception {
        Path written = tmp.resolve("hook.txt");
        Path output = tmp.resolve("output.txt");
        Process process = new ProcessBuilder(
                Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "--enable-preview", "--enable-native-access=ALL-UNNAMED",
                "-cp", System.getProperty("java.class.path"), Exits.class.getName(), written.toString())
                .redirectErrorStream(true).redirectOutput(output.toFile()).start();
        assertTrue(process.waitFor(60, TimeUnit.SECONDS), "the JVM ends");
        assertEquals(7, process.exitValue(), () -> read(output));
        assertEquals("done", Files.readString(written), "a slower hook (JaCoCo writes its data in one) still finishes");
        assertEquals("", Files.readString(output));
    }

    private static String read(Path file) {
        try {
            return Files.readString(file);
        } catch (java.io.IOException e) {
            return e.toString();
        }
    }

    /** Ends with a value of its own while another shutdown hook is still at work. */
    static final class Exits {
        public static void main(String[] args) {
            WebKitExitGuard.install(true);
            Runtime.getRuntime().addShutdownHook(new Thread(() -> {
                try {
                    Thread.sleep(300);
                    Files.writeString(Path.of(args[0]), "done");
                } catch (Exception e) {
                    e.printStackTrace();
                }
            }));
            System.exit(7);
        }
    }
}
