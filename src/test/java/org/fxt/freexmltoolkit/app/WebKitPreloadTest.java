package org.fxt.freexmltoolkit.app;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;

/**
 * The WebKit library is mapped in the background on macOS (telemetry BA: a first HTML preview froze
 * the window for 29 s in the {@code dlopen}), and the JVM can still load it afterwards.
 */
class WebKitPreloadTest {

    @AfterEach
    void reset() {
        System.clearProperty(WebKitPreload.PROPERTY);
        WebKitPreload.resetForTest();
    }

    @Test
    void theLibraryIsTheDylibOnMacOnly() {
        Path home = Path.of("/opt/jdk");
        assertEquals(home.resolve("lib").resolve("libjfxwebkit.dylib"), WebKitPreload.libraryFor(home, "Mac OS X"));
        assertNull(WebKitPreload.libraryFor(home, "Windows 11"));
        assertNull(WebKitPreload.libraryFor(home, "Linux"));
        assertNull(WebKitPreload.libraryFor(null, "Mac OS X"));
    }

    @Test
    void itCanBeSwitchedOff() {
        System.setProperty(WebKitPreload.PROPERTY, "false");
        WebKitPreload.Result result = WebKitPreload.preload();
        assertFalse(result.loaded());
        assertTrue(result.skipped().contains(WebKitPreload.PROPERTY), result.skipped());
    }

    @Test
    void nothingIsLoadedOffMac() {
        if (System.getProperty("os.name", "").toLowerCase().startsWith("mac")) {
            return;
        }
        WebKitPreload.Result result = WebKitPreload.preload();
        assertFalse(result.loaded());
        assertEquals("not macOS", result.skipped());
    }

    @Test
    @EnabledOnOs(OS.MAC)
    void onMacTheLibraryIsMappedOnceAndTheJvmStillLoadsIt() throws Exception {
        WebKitPreload.Result first = WebKitPreload.preload();
        assertTrue(first.loaded(), String.valueOf(first.skipped()));
        assertSame(first, WebKitPreload.preload(), "a second call is a no-op");
        assertTrue(WebKitPreload.mapped(), "the handle is kept, so the library is never closed");

        // JNI_OnLoad still runs when the JVM loads the library after the foreign dlopen
        Class.forName("com.sun.glass.utils.NativeLibLoader")
                .getMethod("loadLibrary", String.class).invoke(null, "jfxwebkit");
    }
}
