package org.fxt.freexmltoolkit.testsupport;

import java.io.IOException;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.foreign.ValueLayout;
import java.lang.invoke.MethodHandle;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;

import org.junit.platform.launcher.LauncherSession;
import org.junit.platform.launcher.LauncherSessionListener;

/**
 * Keeps WebKit from aborting a test JVM whose tests have all passed (Linux).
 *
 * <p>When a process ends, the C library runs the destructors of every loaded library. Those of JavaFX's
 * {@code libjfxwebkit.so} run while WebKit's own threads are still at work, and about one run in 200 one of
 * them calls {@code abort()}: exit value 134, no {@code hs_err} file, and Gradle reports the failure only at
 * the end of the suite. Measured with a program that only shows a WebView and exits; without a WebView it
 * never happened.
 *
 * <p>So the last thing a test JVM that loaded WebKit does is to ask the C library to leave with
 * {@code _exit}. That happens after Java's shutdown hooks were started, keeps the exit value and skips only
 * the destructors. Registered for all tests in {@code META-INF/services}; the application itself is not
 * affected.
 */
public final class WebKitExitGuard implements LauncherSessionListener {

    private static final String WEBKIT = "libjfxwebkit.so";
    private static boolean installed;

    @Override
    public void launcherSessionOpened(LauncherSession session) {
        install(false);
    }

    /**
     * Adds the shutdown hook, once per JVM.
     *
     * @param always leave with {@code _exit} even when WebKit was not loaded (for the test of this class)
     */
    static synchronized void install(boolean always) {
        if (installed || !System.getProperty("os.name", "").startsWith("Linux")) {
            return;
        }
        Linker linker = Linker.nativeLinker();
        SymbolLookup library = linker.defaultLookup();
        MemorySegment exit = library.find("_exit").orElse(null);
        MemorySegment onExit = library.find("on_exit").orElse(null); // glibc only
        if (exit == null || onExit == null) {
            return;
        }
        // int on_exit(void (*function)(int status, void *arg), void *arg): _exit takes the status and ignores the rest
        MethodHandle register = linker.downcallHandle(onExit,
                FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.ADDRESS));
        // Registered at the end and not here: the C library calls the last one registered first, and WebKit
        // registers its destructors when it is loaded.
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            if (always || webKitLoaded()) {
                leaveDirectly(register, exit);
            }
        }, "webkit-exit-guard"));
        installed = true;
    }

    /** @return whether this JVM has the guard */
    static synchronized boolean isInstalled() {
        return installed;
    }

    private static void leaveDirectly(MethodHandle register, MemorySegment exit) {
        try {
            int result = (int) register.invokeExact(exit, MemorySegment.NULL);
            if (result != 0) {
                System.err.println("WebKitExitGuard: on_exit returned " + result);
            }
        } catch (Throwable t) {
            System.err.println("WebKitExitGuard: " + t);
        }
    }

    private static boolean webKitLoaded() {
        try (Stream<String> maps = Files.lines(Path.of("/proc/self/maps"))) {
            return maps.anyMatch(line -> line.endsWith(WEBKIT));
        } catch (IOException | java.io.UncheckedIOException e) {
            return false;
        }
    }
}
