package org.fxt.freexmltoolkit.service;

import java.time.Duration;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;

/**
 * Remote schema locations that could not be fetched a moment ago. Opening a document whose
 * {@code xsi:schemaLocation} points at an unreachable server waited for the connection timeout (about
 * 7 s) on every open, again and again for the same file (telemetry: {@code schema_bind ref_kind=http});
 * an XSD with an unreachable {@code xs:import} cost the Windows connect timeout (21 s) on every
 * validation (telemetry 3.7.0). Within {@link #TTL} the same location is not asked again: the editor's
 * schema binding and {@link SchemaResourceCache#getOrDownload} consult it. A successful fetch forgets
 * the entry.
 */
public final class UnreachableSchemas {

    /** How long a failed remote location is not asked again. */
    public static final Duration TTL = Duration.ofMinutes(10);

    private static final Map<String, Long> FAILED_AT = new ConcurrentHashMap<>();
    /** Remote locations that failed or were skipped during the tracked run on this thread ({@link #track}). */
    private static final ThreadLocal<int[]> TRACKED = new ThreadLocal<>();
    private static volatile LongSupplier clock = System::nanoTime;

    private UnreachableSchemas() {
    }

    /** @return whether the location is fetched over the network (http, https, ftp) */
    public static boolean isRemote(String location) {
        if (location == null) {
            return false;
        }
        String lower = location.strip().toLowerCase(Locale.ROOT);
        return lower.startsWith("http://") || lower.startsWith("https://") || lower.startsWith("ftp://");
    }

    /** @return whether the remote location failed within {@link #TTL} */
    public static boolean recentlyFailed(String location) {
        if (!isRemote(location)) {
            return false;
        }
        Long at = FAILED_AT.get(location.strip());
        if (at == null) {
            return false;
        }
        if (clock.getAsLong() - at > TTL.toNanos()) {
            FAILED_AT.remove(location.strip(), at);
            return false;
        }
        count();
        return true;
    }

    /**
     * Runs {@code work} and counts the remote schema locations that could not be fetched meanwhile on this thread
     * (failed now, or skipped because they failed a moment ago) - the {@code remote_failed} of a {@code validate}
     * event: a slow validation is then explained (telemetry 3.8.0: 29 s, the connect timeout of an unreachable
     * import).
     *
     * @return the count; the work's result is handed to {@code result}
     */
    public static <T> int track(java.util.function.Supplier<T> work, java.util.function.Consumer<T> result) {
        int[] previous = TRACKED.get();
        int[] counter = new int[1];
        TRACKED.set(counter);
        try {
            result.accept(work.get());
        } finally {
            if (previous == null) {
                TRACKED.remove();
            } else {
                TRACKED.set(previous);
                previous[0] += counter[0];
            }
        }
        return counter[0];
    }

    private static void count() {
        int[] counter = TRACKED.get();
        if (counter != null) {
            counter[0]++;
        }
    }

    /** Records the outcome of a fetch of a remote location. */
    public static void record(String location, boolean reached) {
        if (!isRemote(location)) {
            return;
        }
        if (reached) {
            FAILED_AT.remove(location.strip());
        } else {
            FAILED_AT.put(location.strip(), clock.getAsLong());
            count();
        }
    }

    /** Forgets the failure of one location: the next attempt fetches it again (the user's "Try again"). */
    public static void forget(String location) {
        if (location != null) {
            FAILED_AT.remove(location.strip());
        }
    }

    /** Forgets every failure (tests). */
    public static void clear() {
        FAILED_AT.clear();
    }

    /** Test hook: the time source in nanoseconds; {@code null} restores the system clock. */
    public static void setClock(LongSupplier nanos) {
        clock = nanos != null ? nanos : System::nanoTime;
    }
}
