package org.fxt.freexmltoolkit.app;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * The splash image the Java launcher shows before the first class is loaded ({@code -splash:} in the
 * packaged launcher's options, Windows and Linux). On a machine whose virus scanner checks every JAR at
 * start, the JavaFX splash came after up to 20 s of nothing (issue #68); this image is up at once and
 * gives way to the JavaFX splash, drawn at the same place in the same look.
 */
public final class NativeSplash {

    private static final Logger logger = LogManager.getLogger(NativeSplash.class);

    private NativeSplash() {
    }

    /** @return whether the launcher shows a splash image now; false headless, without one or on an error */
    public static boolean isShown() {
        try {
            if (unavailable()) {
                return false;
            }
            java.awt.SplashScreen splash = java.awt.SplashScreen.getSplashScreen();
            return splash != null && splash.isVisible();
        } catch (Throwable e) { // NOPMD - a splash must never stop the start (UnsatisfiedLinkError, HeadlessException)
            logger.debug("No native splash", e);
            return false;
        }
    }

    /**
     * Headless, or macOS: the packages there start without {@code -splash:}, and loading AWT's splash
     * library next to Glass is not worth the risk for nothing.
     */
    private static boolean unavailable() {
        return java.awt.GraphicsEnvironment.isHeadless()
                || System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT).startsWith("mac");
    }

    /** Closes the launcher's splash image if it is shown; never throws. */
    public static void close() {
        try {
            if (unavailable()) {
                return;
            }
            java.awt.SplashScreen splash = java.awt.SplashScreen.getSplashScreen();
            if (splash != null && splash.isVisible()) {
                splash.close();
            }
        } catch (Throwable e) { // NOPMD - see isShown
            logger.debug("Could not close the native splash", e);
        }
    }
}
