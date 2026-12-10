package org.fxt.freexmltoolkit.app;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.fxt.freexmltoolkit.service.PropertiesService;

/**
 * The automatic switch to software rendering after a render-pipeline error, and its way back. One error used to keep
 * a machine on software rendering for good (telemetry 3.7.0: an Apple-silicon Mac after a single canvas error);
 * now hardware rendering is tried again after {@value #RETRY_AFTER_STARTS} starts. A second error after such a retry
 * keeps software rendering for good - the hardware path really fails on that machine.
 */
public final class RenderingFallback {

    private static final Logger logger = LogManager.getLogger(RenderingFallback.class);

    /** Setting: why AUTO rendering fell back to software (date and message); empty = no fallback. */
    public static final String KEY = "rendering.autoFallback";
    /** Setting: starts with software rendering since the fallback. */
    public static final String STARTS_KEY = "rendering.autoFallback.starts";
    /** Setting: how often AUTO rendering fell back to software. */
    public static final String COUNT_KEY = "rendering.autoFallback.count";
    /** The cached result of the automatic detection (the fallback writes {@code sw} there). */
    public static final String ORDER_KEY = "rendering.autoDetected.order";

    /** Starts with software rendering before hardware rendering is tried again. */
    public static final int RETRY_AFTER_STARTS = 5;
    /** From this many fallbacks on, software rendering stays. */
    public static final int PERMANENT_AFTER = 2;

    private RenderingFallback() {
    }

    /**
     * Records a fallback: the next starts use software rendering.
     *
     * @param reason the error (date and message are stored)
     * @return whether software rendering now stays for good ({@link #PERMANENT_AFTER} fallbacks)
     */
    public static boolean fellBack(PropertiesService props, String reason) {
        int count = count(props) + 1;
        props.set(ORDER_KEY, "sw");
        props.set(KEY, java.time.LocalDate.now() + " " + reason);
        props.set(STARTS_KEY, "0");
        props.set(COUNT_KEY, String.valueOf(count));
        return count >= PERMANENT_AFTER;
    }

    /**
     * Called at a start in AUTO mode, before the cached pipeline is read: counts the start while a fallback is in
     * force, and after {@link #RETRY_AFTER_STARTS} of them forgets the fallback and the cached detection, so the
     * detection runs again (hardware rendering). Nothing changes after {@link #PERMANENT_AFTER} fallbacks.
     *
     * @return {@code true} when hardware rendering is tried again with this start
     */
    public static boolean onStart(PropertiesService props) {
        String reason = props.get(KEY);
        if (reason == null || reason.isBlank() || count(props) >= PERMANENT_AFTER) {
            return false;
        }
        int starts = number(props.get(STARTS_KEY)) + 1;
        if (starts < RETRY_AFTER_STARTS) {
            props.set(STARTS_KEY, String.valueOf(starts));
            return false;
        }
        props.set(KEY, "");
        props.set(STARTS_KEY, "0");
        props.set(ORDER_KEY, "");
        logger.info("Rendering: trying hardware rendering again after {} starts with software rendering ({})",
                starts, reason);
        return true;
    }

    /**
     * Version of the automatic detection, part of the cached signature: a result cached by an older detection is
     * not reused (3.9.1 had cached the adapter heuristic's software rendering on Windows machines that run
     * Direct3D well). Raise it when {@code RenderingPipelineDetector} decides differently.
     */
    public static final String DETECTION_VERSION = "2";
    /** The machine signature the cached detection belongs to. */
    public static final String SIGNATURE_KEY = "rendering.autoDetected.signature";

    /**
     * The {@code prism.order} for AUTO rendering: software while a fallback after a render error is in force
     * (counted by {@link #onStart}), else the cached detection for this machine, else a new detection (cached).
     *
     * @param machine the machine signature ({@code os.name|os.arch})
     * @param detect  the detection (run only when nothing usable is cached)
     */
    public static String resolveAuto(PropertiesService props, String machine,
                                     java.util.function.Supplier<String> detect) {
        onStart(props);
        String reason = props.get(KEY);
        if (reason != null && !reason.isBlank()) {
            return "sw"; // a render error: software rendering, whatever was detected
        }
        String signature = machine + "|detection=" + DETECTION_VERSION;
        String cached = props.get(ORDER_KEY);
        if (signature.equals(props.get(SIGNATURE_KEY)) && cached != null && !cached.isBlank()) {
            logger.info("Rendering auto-detect: using cached prism.order={} for signature '{}'", cached, signature);
            return cached;
        }
        String detected = detect.get();
        props.set(SIGNATURE_KEY, signature);
        props.set(ORDER_KEY, detected);
        return detected;
    }

    /** @return how often AUTO rendering fell back to software */
    public static int count(PropertiesService props) {
        return number(props.get(COUNT_KEY));
    }

    private static int number(String value) {
        try {
            return value == null || value.isBlank() ? 0 : Integer.parseInt(value.strip());
        } catch (NumberFormatException e) {
            return 0;
        }
    }
}
