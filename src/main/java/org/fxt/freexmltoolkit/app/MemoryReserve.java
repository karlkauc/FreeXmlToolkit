package org.fxt.freexmltoolkit.app;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.fxt.freexmltoolkit.service.MemoryGuard;
import org.fxt.freexmltoolkit.service.telemetry.Telemetry;

/**
 * A few megabytes held back for the moment memory runs out. An {@link OutOfMemoryError} is reported, logged and
 * shown to the user - all of which allocate; with the heap exhausted they failed silently (telemetry 3.x: 13 out of
 * memory errors, none of them told to the user). The reserve is released first ({@link Telemetry#setOutOfMemoryHook}),
 * so the report and the notice have room, and taken again once the heap has recovered.
 */
public final class MemoryReserve {

    private static final Logger logger = LogManager.getLogger(MemoryReserve.class);

    /** Size of the reserve. */
    static final int SIZE = 8 * 1024 * 1024;
    /** How often the recovery check runs, and for how long. */
    static final Duration CHECK_EVERY = Duration.ofSeconds(30);
    static final int MAX_CHECKS = 20;

    private static volatile byte[] reserve;
    private static final AtomicInteger RELEASES = new AtomicInteger();
    private static volatile BooleanSupplier heapRecovered = () -> !MemoryGuard.nearlyFull();
    private static volatile Runnable onRelease = () -> { };

    private MemoryReserve() {
    }

    /**
     * Takes the reserve and makes it the out-of-memory hook of the telemetry.
     *
     * @param released also run when the reserve is released (the session marker notes the out-of-memory state)
     */
    public static void install(Runnable released) {
        onRelease = released == null ? () -> { } : released;
        take();
        Telemetry.setOutOfMemoryHook(MemoryReserve::release);
    }

    /** Releases the reserve (once per shortage) and starts watching for the heap to recover. Never throws. */
    public static void release() {
        if (reserve == null) {
            return;
        }
        reserve = null;
        RELEASES.incrementAndGet();
        try {
            onRelease.run();
        } catch (Throwable ignored) {
            // never disturb the error path
        }
        try {
            Thread.ofVirtual().name("memory-reserve").start(MemoryReserve::retakeWhenRecovered);
        } catch (Throwable ignored) {
            // without a thread the reserve stays released; the next start takes it again
        }
    }

    private static void retakeWhenRecovered() {
        for (int i = 0; i < MAX_CHECKS && reserve == null; i++) {
            try {
                Thread.sleep(CHECK_EVERY);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
            if (heapRecovered.getAsBoolean()) {
                take();
            }
        }
    }

    private static void take() {
        try {
            reserve = new byte[SIZE];
        } catch (OutOfMemoryError e) {
            logger.warn("No memory for the out-of-memory reserve");
        }
    }

    /** @return whether the reserve is held */
    public static boolean held() {
        return reserve != null;
    }

    /** @return how often the reserve was released in this session */
    public static int releases() {
        return RELEASES.get();
    }

    /** Test hook: when the heap counts as recovered. */
    static void setHeapRecovered(BooleanSupplier check) {
        heapRecovered = check;
    }

    /** Test hook: takes the reserve again at once. */
    static void retakeNow() {
        take();
    }
}
