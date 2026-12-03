package org.fxt.freexmltoolkit.app;

import static org.junit.jupiter.api.Assertions.*;

import java.util.HashMap;
import java.util.Map;

import org.fxt.freexmltoolkit.service.PropertiesService;
import org.junit.jupiter.api.Test;

/**
 * {@link RenderingFallback}: one render-pipeline error no longer keeps a machine on software rendering for good
 * (telemetry 3.7.0, an Apple-silicon Mac after a single canvas error).
 */
class RenderingFallbackTest {

    private final Map<String, String> stored = new HashMap<>();
    private final PropertiesService props = (PropertiesService) java.lang.reflect.Proxy.newProxyInstance(
            PropertiesService.class.getClassLoader(), new Class<?>[] {PropertiesService.class}, (proxy, method, args) -> {
                if (method.getName().equals("set") && args.length == 2) {
                    stored.put((String) args[0], (String) args[1]);
                    return null;
                }
                if (method.getName().equals("get") && args.length == 1) {
                    return stored.get((String) args[0]);
                }
                return null;
            });

    @Test
    void hardwareRenderingIsTriedAgainAfterSomeStarts() {
        assertFalse(RenderingFallback.fellBack(props, "InternalError"));
        assertEquals("sw", stored.get(RenderingFallback.ORDER_KEY));
        for (int i = 1; i < RenderingFallback.RETRY_AFTER_STARTS; i++) {
            assertFalse(RenderingFallback.onStart(props), "start " + i + " still uses software rendering");
            assertEquals("sw", stored.get(RenderingFallback.ORDER_KEY));
        }
        assertTrue(RenderingFallback.onStart(props));
        assertEquals("", stored.get(RenderingFallback.ORDER_KEY), "the detection runs again");
        assertEquals("", stored.get(RenderingFallback.KEY));
        assertFalse(RenderingFallback.onStart(props), "no fallback in force any more");
    }

    @Test
    void aSecondErrorKeepsSoftwareRenderingForGood() {
        RenderingFallback.fellBack(props, "first");
        for (int i = 0; i < RenderingFallback.RETRY_AFTER_STARTS; i++) {
            RenderingFallback.onStart(props);
        }
        assertTrue(RenderingFallback.fellBack(props, "second"), "hardware failed again");
        for (int i = 0; i < 3 * RenderingFallback.RETRY_AFTER_STARTS; i++) {
            assertFalse(RenderingFallback.onStart(props));
        }
        assertEquals("sw", stored.get(RenderingFallback.ORDER_KEY));
    }

    @Test
    void withoutAFallbackNothingChanges() {
        assertFalse(RenderingFallback.onStart(props));
        assertTrue(stored.isEmpty());
    }
}
