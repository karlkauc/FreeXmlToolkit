package org.fxt.freexmltoolkit.app;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Map;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.sun.jna.Library;
import com.sun.jna.NativeLibrary;

/**
 * Loads the WebKit library of JavaFX on macOS in the background, before the first WebView needs it.
 *
 * <p>The first {@code new WebView()} loads {@code libjfxwebkit.dylib} on the FX thread. On macOS
 * the cost is in the {@code dlopen} itself: the kernel registers the library's code signature
 * ({@code dyld4::Loader::mapSegments → fcntl}), 1.7-2.3 s cold on an Intel Mac, and under Rosetta 2
 * the translation comes on top - a first HTML preview froze the window for 29 s (telemetry
 * {@code 26343d2daf7e1909}). That happens once per file; afterwards a {@code dlopen} of the same
 * file takes about 20 ms, in any process. Reading the file ahead (enough on Windows, where the
 * virus scanner was the cost) does not help.
 *
 * <p>So this class {@code dlopen}s the file once on the warm-up thread, {@code RTLD_LAZY |
 * RTLD_LOCAL} (no symbols in the global namespace), and keeps the handle so it is never closed.
 * It does not run {@code JNI_OnLoad}: the JVM still loads the library itself on the FX thread, as
 * before, and only finds the image mapped already. A WebView opened while this runs waits at
 * dyld's lock - never longer than without it.
 *
 * <p>Only a speed-up: never throws, macOS only, off with {@code -Dfxt.webkitPreload=false}.
 */
public final class WebKitPreload {

    private static final Logger logger = LogManager.getLogger(WebKitPreload.class);

    /** System property that switches the preload off ({@code false}). */
    static final String PROPERTY = "fxt.webkitPreload";

    /** {@code RTLD_LAZY | RTLD_LOCAL} of macOS's {@code <dlfcn.h>}. */
    static final int OPEN_FLAGS = 0x1 | 0x4;

    /**
     * What a preload did.
     *
     * @param loaded  whether the library is mapped now
     * @param millis  how long the {@code dlopen} took (0 when skipped)
     * @param skipped why nothing was loaded, or {@code null}
     */
    public record Result(boolean loaded, long millis, String skipped) {
    }

    /** Kept so the library is never closed (and a second call is a no-op). */
    private static NativeLibrary library;
    private static Result result;

    private WebKitPreload() {
    }

    /** @return the WebKit library of the runtime at {@code javaHome} on macOS, else {@code null} */
    static Path libraryFor(Path javaHome, String osName) {
        if (javaHome == null || osName == null || !osName.toLowerCase(Locale.ROOT).startsWith("mac")) {
            return null;
        }
        return javaHome.resolve("lib").resolve("libjfxwebkit.dylib");
    }

    /** Maps the WebKit library once (macOS); the result of the first call is kept. */
    public static synchronized Result preload() {
        if (result != null) {
            return result;
        }
        result = load();
        return result;
    }

    private static Result load() {
        if ("false".equalsIgnoreCase(System.getProperty(PROPERTY))) {
            return skipped("switched off (-D" + PROPERTY + "=false)");
        }
        Path path = libraryFor(Path.of(System.getProperty("java.home", "")), System.getProperty("os.name"));
        if (path == null) {
            return skipped("not macOS");
        }
        if (!Files.isRegularFile(path)) {
            return skipped("no " + path);
        }
        try {
            long t0 = System.nanoTime();
            library = NativeLibrary.getInstance(path.toString(), Map.of(Library.OPTION_OPEN_FLAGS, OPEN_FLAGS));
            long millis = (System.nanoTime() - t0) / 1_000_000;
            logger.info("WebKit library preloaded in {} ms", millis);
            return new Result(true, millis, null);
        } catch (Throwable t) {
            logger.debug("WebKit preload failed: {}", t.toString());
            return skipped(t.toString());
        }
    }

    private static Result skipped(String why) {
        logger.debug("WebKit preload skipped: {}", why);
        return new Result(false, 0, why);
    }

    /** @return whether the library is mapped and held by this class */
    static synchronized boolean mapped() {
        return library != null;
    }

    /** Forgets the kept result so tests can call {@link #preload()} again (the library stays mapped). */
    static synchronized void resetForTest() {
        result = null;
    }
}
