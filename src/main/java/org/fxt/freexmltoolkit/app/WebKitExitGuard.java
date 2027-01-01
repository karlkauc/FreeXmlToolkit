package org.fxt.freexmltoolkit.app;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.foreign.ValueLayout;
import java.lang.invoke.MethodHandle;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;

/**
 * Keeps WebKit from aborting the process while it ends (Linux).
 *
 * <p>When a process ends, the C library runs the destructors of every loaded library. Those of JavaFX's
 * {@code libjfxwebkit.so} run while WebKit's own threads are still at work, and about one run in 200 one of
 * them calls {@code abort()}: exit value 134 and a crash report of the system, no {@code hs_err} file.
 * Measured with a program that only shows a WebView and exits; without a WebView it never happened.
 *
 * <p>So the last thing a JVM that loaded WebKit does is to ask the C library to leave with {@code _exit}.
 * That happens after Java's shutdown hooks have finished, keeps the exit value and skips only the
 * destructors. The native calls are set up in the hook, so a start costs nothing and a session without a
 * WebView never makes them.
 *
 * <p>Never throws. Does nothing on other systems and on a C library without {@code on_exit} (musl).
 */
public final class WebKitExitGuard {

    private static final String WEBKIT = "libjfxwebkit.so";
    private static boolean installed;

    private WebKitExitGuard() {
    }

    /** Adds the shutdown hook on Linux, once per JVM. */
    public static void install() {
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
        // on_exit is called at the end and not here: the C library calls the last one registered first, and
        // WebKit registers its destructors when it is loaded.
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            if (always || webKitLoaded()) {
                leaveDirectly();
            }
        }, "webkit-exit-guard"));
        installed = true;
    }

    /** @return whether this JVM has the guard */
    public static synchronized boolean isInstalled() {
        return installed;
    }

    private static void leaveDirectly() {
        try {
            Linker linker = Linker.nativeLinker();
            SymbolLookup library = linker.defaultLookup();
            MemorySegment exit = library.find("_exit").orElse(null);
            MemorySegment onExit = library.find("on_exit").orElse(null); // glibc only
            if (exit == null || onExit == null) {
                return;
            }
            // int on_exit(void (*function)(int status, void *arg), void *arg): _exit takes the status, ignores the rest
            MethodHandle register = linker.downcallHandle(onExit,
                    FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.ADDRESS));
            int result = (int) register.invokeExact(exit, MemorySegment.NULL);
            if (result != 0) {
                System.err.println("WebKitExitGuard: on_exit returned " + result);
            }
        } catch (Throwable t) {
            // the log may be closed already; the process then ends as it would without the guard
            System.err.println("WebKitExitGuard: " + t);
        }
    }

    private static boolean webKitLoaded() {
        try (Stream<String> maps = Files.lines(Path.of("/proc/self/maps"))) {
            return maps.anyMatch(line -> line.endsWith(WEBKIT));
        } catch (IOException | UncheckedIOException e) {
            return false;
        }
    }
}
