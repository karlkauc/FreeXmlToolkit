package org.fxt.freexmltoolkit.service;

import java.lang.management.ManagementFactory;
import java.lang.management.MemoryPoolMXBean;
import java.lang.management.MemoryType;
import java.lang.management.MemoryUsage;

/**
 * Tells a long expansion that the heap is about to run out, so it can stop on its own instead of ending in an
 * {@link OutOfMemoryError} - which leaves JavaFX broken (its animation timer threw thousands of follow-up errors
 * and the session crashed, telemetry 3.6.0). Reads what the old generation still holds <em>after</em> the last
 * collection (garbage does not count), so a busy but healthy run is not stopped.
 */
public final class MemoryGuard {

    /** Share of the maximum heap the old generation may still hold after a collection. */
    public static final double DEFAULT_LIMIT = 0.8;

    private static final MemoryPoolMXBean OLD_GEN = oldGeneration();

    private MemoryGuard() {
    }

    /** @return whether the heap kept more than {@link #DEFAULT_LIMIT} of its maximum after the last collection */
    public static boolean nearlyFull() {
        return liveShare() > DEFAULT_LIMIT;
    }

    /** @return the share of the maximum heap live after the last collection (0 when unknown) */
    public static double liveShare() {
        long max = Runtime.getRuntime().maxMemory();
        if (OLD_GEN == null || max <= 0 || max == Long.MAX_VALUE) {
            return 0;
        }
        MemoryUsage afterGc = OLD_GEN.getCollectionUsage();
        return afterGc == null ? 0 : (double) afterGc.getUsed() / max;
    }

    private static MemoryPoolMXBean oldGeneration() {
        for (MemoryPoolMXBean pool : ManagementFactory.getMemoryPoolMXBeans()) {
            String name = pool.getName();
            if (pool.getType() == MemoryType.HEAP && pool.isCollectionUsageThresholdSupported()
                    && (name.contains("Old") || name.contains("Tenured"))) {
                return pool;
            }
        }
        return null;
    }
}
