package org.fxt.freexmltoolkit.app;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;

import javax.imageio.ImageIO;

import org.junit.jupiter.api.Test;

/** The launcher's splash image (issue #68) and the hand-over to the JavaFX splash. */
class NativeSplashTest {

    @Test
    void withoutALauncherSplashNothingIsShownAndClosingIsHarmless() {
        assertFalse(NativeSplash.isShown(), "tests start without -splash:");
        assertDoesNotThrow(NativeSplash::close);
    }

    @Test
    void theSplashImagesMatchTheJavaFxSplash() throws Exception {
        for (var variant : NativeSplashImageGenerator.VARIANTS.entrySet()) {
            File file = new File("release/splash" + variant.getKey() + ".png");
            assertTrue(file.isFile(), "missing " + file + " (NativeSplashImageGenerator)");
            BufferedImage image = ImageIO.read(file);
            // the JavaFX splash is 550 × 350 points: the same size, so the hand-over does not jump
            assertEquals(Math.round(550 * variant.getValue()), image.getWidth(), file.getName());
            assertEquals(Math.round(350 * variant.getValue()), image.getHeight(), file.getName());
            assertEquals(0, image.getRGB(0, 0) >>> 24, "rounded corners stay transparent: " + file.getName());
        }
    }

    @Test
    void theGuiLauncherShowsTheImageOnWindowsAndLinuxOnly() throws Exception {
        String build = Files.readString(Path.of("build.gradle.kts"));
        assertTrue(build.contains("val NATIVE_SPLASH_FILE = \"splash.png\""));
        assertTrue(build.contains("if (platform == \"macos\") guiJavaOptions else guiJavaOptions + \"-splash:"));
    }
}
