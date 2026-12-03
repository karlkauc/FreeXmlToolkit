package org.fxt.freexmltoolkit.controls.v2.view;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import javafx.application.Platform;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * Keeps drawing on a {@code Canvas} on the FX thread. A {@code GraphicsContext} call from another thread races with
 * the render thread reading the canvas's command buffer, which then fails with
 * {@code InternalError: Unrecognized PGCanvas token} in {@code NGCanvas.renderStream} - seen twice on macOS right
 * after switching an XSD to the Graphic view (telemetry 3.4.0, 3.7.0), the window then fell back to software
 * rendering. A call from another thread is reported once per view and session (with its stack, so the caller can be
 * found) and redone on the FX thread.
 */
public final class CanvasThreadGuard {

    private static final Logger logger = LogManager.getLogger(CanvasThreadGuard.class);
    private static final Set<String> REPORTED = ConcurrentHashMap.newKeySet();

    private CanvasThreadGuard() {
    }

    /**
     * @param view  a fixed name of the view (telemetry {@code where} = {@code render.offthread.<view>})
     * @param redo  draws again; run on the FX thread when this call is not on it
     * @return {@code true} when the caller must not draw now (not on the FX thread - redone later)
     */
    public static boolean offFxThread(String view, Runnable redo) {
        if (Platform.isFxApplicationThread()) {
            return false;
        }
        if (REPORTED.add(view)) {
            IllegalStateException e = new IllegalStateException("Canvas of " + view + " drawn off the FX thread ("
                    + Thread.currentThread().getName() + ")");
            logger.warn(e.getMessage(), e);
            org.fxt.freexmltoolkit.service.telemetry.Telemetry.reportError(e, "render.offthread." + view);
        }
        Platform.runLater(redo);
        return true;
    }

    /** Test hook: report again. */
    static void reset() {
        REPORTED.clear();
    }
}
