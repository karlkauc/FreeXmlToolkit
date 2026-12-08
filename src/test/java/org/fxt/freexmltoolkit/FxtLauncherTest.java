package org.fxt.freexmltoolkit;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;

/**
 * The application starts through {@link FxtLauncher} on every platform. With a {@code javafx.application.Application}
 * main class the Java launcher starts the JavaFX toolkit before {@code main}, so the {@code prism.order} that
 * {@link FxtGui#main} sets (rendering setting, software fallback after a render error) would be ignored.
 */
class FxtLauncherTest {

    @Test
    void theLauncherIsNoApplication() {
        assertFalse(javafx.application.Application.class.isAssignableFrom(FxtLauncher.class));
        assertTrue(javafx.application.Application.class.isAssignableFrom(FxtGui.class));
    }

    @Test
    void everyBuildStartsThroughTheLauncher() throws Exception {
        String build = Files.readString(Path.of("build.gradle.kts"));
        assertTrue(build.contains("mainClass.set(\"org.fxt.freexmltoolkit.FxtLauncher\")"), "application / jar / run");
        assertTrue(build.contains("val guiMainClass = \"org.fxt.freexmltoolkit.FxtLauncher\""), "jpackage, all platforms");
        assertFalse(build.contains("mainClass.set(\"org.fxt.freexmltoolkit.FxtGui\")"));
    }
}
