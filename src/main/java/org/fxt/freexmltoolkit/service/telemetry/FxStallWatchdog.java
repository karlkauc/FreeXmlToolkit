package org.fxt.freexmltoolkit.service.telemetry;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/**
 * Detects UI freezes: a daemon thread posts a ping to the JavaFX application thread every
 * {@value #PING_INTERVAL_MS} ms. When a ping is not answered within {@value #STALL_THRESHOLD_MS}
 * ms, the FX thread's stack is captured once; when the thread recovers, one {@code ui_stall}
 * event is recorded with the total blocked time, the stack signature (code locations only,
 * like error events) and the UI context ({@code meta.activity}, {@code meta.view_mode},
 * {@code doc_kind}) plus the active document's shape ({@code input_bytes} = characters,
 * {@code meta.lines}, {@code meta.max_line_len} as a size class) — long lines are the
 * classic cause of text-layout freezes.
 *
 * <p>At most {@value #MAX_REPORTS_PER_SESSION} stalls per session, and the same stack
 * signature only once.
 *
 * <p>A freeze that never ends (the user kills the app) would never reach {@code ui_stall}.
 * Therefore a block that lasts {@value #FREEZE_REPORT_MS} ms is reported <em>while it is still
 * ongoing</em> as one {@code ui_freeze} event (fresh stack, UI context, no document shape — that
 * one can only be measured on the blocked FX thread) and flushed right away; the queue is
 * persistent, so it is also sent at the next start. When the thread recovers, the regular
 * {@code ui_stall} follows, so a {@code ui_freeze} without a {@code ui_stall} of the same session
 * marks a freeze that never ended (usually followed by {@code prev_session_crashed}, see
 * {@link SessionMarker}). At most {@value #MAX_FREEZE_REPORTS_PER_SESSION} per session.
 *
 * <p>Each report also carries the garbage-collection time during the block ({@code meta.gc_ms}),
 * the heap usage at its end ({@code meta.heap_pct}) and {@code meta.cause=gc} when collections
 * took at least half of it: on a nearly full heap the FX thread stalls wherever it happens to
 * be, so without these the stack points at innocent code (telemetry: one GC-bound session
 * produced eight stalls with eight different CSS/highlighting stacks).
 *
 * <p>Not reported: a pause of the whole process (system sleep, App Nap - the watchdog's own
 * ticks are more than {@value #SUSPEND_GAP_MS} ms apart, so the block is measured from the
 * wake-up), and stacks without application work (see {@link #isNativeWait}).
 */
public final class FxStallWatchdog {

    static final long PING_INTERVAL_MS = 500;
    static final long STALL_THRESHOLD_MS = 2000;
    static final int MAX_REPORTS_PER_SESSION = 10;
    /** Block duration after which an ongoing freeze is reported before it ends. */
    static final long FREEZE_REPORT_MS = 10_000;
    static final int MAX_FREEZE_REPORTS_PER_SESSION = 3;
    /** A gap between two watchdog ticks above this means the process was suspended. */
    static final long SUSPEND_GAP_MS = 3 * PING_INTERVAL_MS;

    /** Receives a finished stall: duration and the FX stack captured while it was blocked. */
    interface StallSink {
        void stalled(long durationMs, StackTraceElement[] stack);

        /**
         * Prepares the reporting path off the FX thread (classes, reporter thread), so that the first
         * stall of a session does not pay for it on the FX thread. Default: nothing.
         */
        default void warmUp() {
        }

        /** Same as {@link #stalled(long, StackTraceElement[])} with the memory load during the block. */
        default void stalled(long durationMs, StackTraceElement[] stack, MemoryLoad load) {
            stalled(durationMs, stack);
        }

        /** The FX thread has been blocked for {@code blockedMs} so far and still is. */
        default void freezing(long blockedMs, StackTraceElement[] stack) {
        }

        /** Same as {@link #freezing(long, StackTraceElement[])} with the memory load so far. */
        default void freezing(long blockedMs, StackTraceElement[] stack, MemoryLoad load) {
            freezing(blockedMs, stack);
        }
    }

    /**
     * Memory load of a block.
     *
     * @param gcMs    garbage-collection time during the block in ms; negative when unknown
     * @param heapPct heap usage in percent of the maximum at the end of the block; negative when unknown
     */
    record MemoryLoad(long gcMs, int heapPct) {
        static final MemoryLoad UNKNOWN = new MemoryLoad(-1, -1);

        /** @return whether collections took at least half of a block of {@code durationMs} */
        boolean gcBound(long durationMs) {
            return gcMs >= 0 && durationMs > 0 && gcMs * 2 >= durationMs;
        }

        void addTo(TelemetryEvent.Builder b, long durationMs) {
            if (gcMs >= 0) {
                b.meta("gc_ms", gcMs);
            }
            if (heapPct >= 0) {
                b.meta("heap_pct", heapPct);
            }
            if (gcBound(durationMs)) {
                b.meta("cause", "gc");
            }
        }
    }

    /**
     * Total time the collectors spent so far, in ms. Concurrent cycles (G1 "Concurrent GC", ZGC
     * "Cycles") run beside the application and do not block the FX thread, so only the pausing
     * collectors count.
     */
    static long totalGcPauseMs() {
        long total = 0;
        for (var gc : java.lang.management.ManagementFactory.getGarbageCollectorMXBeans()) {
            String name = gc.getName();
            if (name.contains("Concurrent") || name.contains("Cycles")) {
                continue;
            }
            long t = gc.getCollectionTime();
            if (t > 0) {
                total += t;
            }
        }
        return total;
    }

    /** @return heap usage in percent of the maximum heap, or -1 when the maximum is undefined */
    static int heapUsedPercent() {
        var heap = java.lang.management.ManagementFactory.getMemoryMXBean().getHeapMemoryUsage();
        long max = heap.getMax() > 0 ? heap.getMax() : Runtime.getRuntime().maxMemory();
        return max <= 0 || max == Long.MAX_VALUE ? -1 : (int) Math.min(100, heap.getUsed() * 100 / max);
    }

    private static volatile FxStallWatchdog running;

    private final Consumer<Runnable> fxExecutor;
    private final Supplier<StackTraceElement[]> fxStack;
    private final LongSupplier nanoClock;
    private final LongSupplier gcClock;
    private final java.util.function.IntSupplier heapPercent;
    private final StallSink sink;

    private final Object lock = new Object();
    private boolean pingOutstanding;
    private long pingPostedAt;
    /** Start of the measured block: the ping's post time, or the end of a process suspension. */
    private long measuredFrom;
    /** {@link #gcClock} reading at {@link #measuredFrom}. */
    private long gcAtMeasuredFrom;
    private StackTraceElement[] capturedStack;
    /** Whether the outstanding ping was already checked for an ongoing freeze. */
    private boolean freezeChecked;
    /** Clock reading of the previous tick; 0 before the first one. */
    private long lastTickAt;
    private ScheduledExecutorService scheduler;

    FxStallWatchdog(Consumer<Runnable> fxExecutor, Supplier<StackTraceElement[]> fxStack,
                    LongSupplier nanoClock, StallSink sink) {
        this(fxExecutor, fxStack, nanoClock, FxStallWatchdog::totalGcPauseMs, FxStallWatchdog::heapUsedPercent, sink);
    }

    FxStallWatchdog(Consumer<Runnable> fxExecutor, Supplier<StackTraceElement[]> fxStack,
                    LongSupplier nanoClock, LongSupplier gcClock, java.util.function.IntSupplier heapPercent,
                    StallSink sink) {
        this.fxExecutor = fxExecutor;
        this.fxStack = fxStack;
        this.nanoClock = nanoClock;
        this.gcClock = gcClock;
        this.heapPercent = heapPercent;
        this.sink = sink;
    }

    /** @return the memory load since {@link #measuredFrom}; never throws */
    private MemoryLoad memoryLoadSince(long gcAtStart) {
        try {
            return new MemoryLoad(Math.max(0, gcClock.getAsLong() - gcAtStart), heapPercent.getAsInt());
        } catch (RuntimeException e) {
            return MemoryLoad.UNKNOWN;
        }
    }

    private long gcNow() {
        try {
            return gcClock.getAsLong();
        } catch (RuntimeException e) {
            return 0;
        }
    }

    /**
     * Starts the process-wide watchdog; must be called on the JavaFX application thread.
     * No-op when telemetry is inactive or it already runs.
     */
    public static synchronized void startForCurrentFxThread() {
        if (running != null || !Telemetry.get().isActive()) {
            return;
        }
        Thread fxThread = Thread.currentThread();
        FxStallWatchdog watchdog = new FxStallWatchdog(javafx.application.Platform::runLater,
                fxThread::getStackTrace, System::nanoTime, new TelemetrySink(TelemetrySink.backgroundReporter()));
        watchdog.start();
        running = watchdog;
    }

    /** Stops the process-wide watchdog (shutdown). */
    public static synchronized void stopRunning() {
        if (running != null) {
            running.stop();
            running = null;
        }
    }

    void start() {
        scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "FX-Stall-Watchdog");
            t.setDaemon(true);
            return t;
        });
        scheduler.execute(() -> {
            try {
                sink.warmUp();
            } catch (Throwable ignored) {
                // the watchdog must never die or disturb the app
            }
        });
        scheduler.scheduleWithFixedDelay(this::tickSafely, PING_INTERVAL_MS, PING_INTERVAL_MS,
                TimeUnit.MILLISECONDS);
    }

    void stop() {
        if (scheduler != null) {
            scheduler.shutdownNow();
        }
    }

    private void tickSafely() {
        try {
            UsageEvents.sampleHeap(); // heap_peak_mb of app_exit; cheap, piggybacks on the tick
            tick();
        } catch (Throwable ignored) {
            // the watchdog must never die or disturb the app
        }
    }

    /**
     * One watchdog step: post a ping, capture the stack of an overdue one, or report an
     * ongoing freeze once it lasts {@value #FREEZE_REPORT_MS} ms.
     */
    void tick() {
        long freezeMs = -1;
        StackTraceElement[] freezeStack = null;
        long freezeGcFrom = 0;
        synchronized (lock) {
            long now = nanoClock.getAsLong();
            long sinceLastTick = lastTickAt == 0 ? 0 : elapsedMs(lastTickAt, now);
            lastTickAt = now;
            if (pingOutstanding && sinceLastTick > SUSPEND_GAP_MS) {
                // The watchdog itself did not run: the whole process was suspended (system
                // sleep, App Nap). The pending ping measures that pause, not a blocked FX thread.
                measuredFrom = now;
                gcAtMeasuredFrom = gcNow();
                capturedStack = null;
                freezeChecked = false;
                return;
            }
            if (!pingOutstanding) {
                pingOutstanding = true;
                pingPostedAt = now;
                measuredFrom = now;
                gcAtMeasuredFrom = gcNow();
                freezeChecked = false;
                long postedAt = now;
                fxExecutor.accept(() -> pong(postedAt));
                return;
            }
            long elapsed = elapsedMs(measuredFrom, now);
            if (capturedStack == null && elapsed >= STALL_THRESHOLD_MS) {
                capturedStack = fxStack.get();
            } else if (!freezeChecked && elapsed >= FREEZE_REPORT_MS) {
                freezeChecked = true;
                // fresh stack: after 10 s it shows where the thread is stuck, not where it was at 2 s
                freezeStack = fxStack.get();
                freezeMs = elapsed;
                freezeGcFrom = gcAtMeasuredFrom;
            }
        }
        if (freezeStack != null) {
            // a session killed while frozen is reported with reason "frozen" (outside the lock: file I/O)
            noteState(SessionMarker.STATE_FROZEN);
        }
        if (freezeStack != null && !isNativeWait(freezeStack) && !isOwnReporting(freezeStack)) {
            // outside the lock: the sink enqueues and flushes
            sink.freezing(freezeMs, freezeStack, memoryLoadSince(freezeGcFrom));
        }
    }

    private static void noteState(String state) {
        try {
            Telemetry.get().noteSessionState(state);
        } catch (Throwable ignored) {
            // the watchdog must never die
        }
    }

    private void pong(long postedAt) {
        StackTraceElement[] stack;
        long durationMs;
        long gcFrom;
        synchronized (lock) {
            if (!pingOutstanding || postedAt != pingPostedAt) {
                return;
            }
            pingOutstanding = false;
            stack = capturedStack;
            capturedStack = null;
            durationMs = elapsedMs(measuredFrom, nanoClock.getAsLong());
            gcFrom = gcAtMeasuredFrom;
        }
        if (durationMs >= FREEZE_REPORT_MS) {
            noteState(""); // the freeze is over
        }
        if (stack != null && durationMs >= STALL_THRESHOLD_MS && !isNativeWait(stack) && !isWarmUp(stack)
                && !isOwnReporting(stack)) {
            sink.stalled(durationMs, stack, memoryLoadSince(gcFrom));
        }
    }

    /**
     * Whether the FX thread was in the watchdog's own code (reporting the stall before, in
     * {@code pong}): on a machine that is slow at that moment (after a system resume, under load)
     * loading the report classes or handing the report to its thread took seconds, and each of those
     * was reported as a stall of its own (telemetry 8b65ed508de81c2f, fc9d15fb85888840, c80516a28eca77bb,
     * fb4fbe2cc9845e55, 3f39c379d9f906c7). The application's work is not in such a stack.
     */
    static boolean isOwnReporting(StackTraceElement[] stack) {
        for (StackTraceElement frame : stack) {
            String cls = frame.getClassName();
            if (cls.equals(FxStallWatchdog.class.getName()) || cls.startsWith(FxStallWatchdog.class.getName() + "$")) {
                return true;
            }
        }
        return false;
    }

    /**
     * Whether the FX thread was warming up the editor off-screen ({@code EditorWarmUp}): a deliberate
     * pause shortly after start, while nobody waits, that takes the cost off the first file opened.
     */
    static boolean isWarmUp(StackTraceElement[] stack) {
        for (StackTraceElement frame : stack) {
            if ("org.fxt.freexmltoolkit.controls.shell.editor.EditorWarmUp".equals(frame.getClassName())) {
                return true;
            }
        }
        return false;
    }

    /**
     * Whether the FX thread sat in a native toolkit loop when the stack was captured: the
     * platform event loop itself (an OS modal loop such as dragging or resizing the window
     * keeps it from running posted work), a native file/folder dialog, a stack without any
     * Java frame, or the watchdog's own pong (the block was over when the stack was taken).
     * No application code is stuck there, so these are not stalls worth reporting.
     */
    static boolean isNativeWait(StackTraceElement[] stack) {
        if (stack == null) {
            return false;
        }
        if (stack.length == 0) {
            // no Java frame at all: the thread sits in native code (the macOS main thread in
            // its run loop) - nothing of the application to report
            return true;
        }
        StackTraceElement top = stack[0];
        String cls = top.getClassName();
        if (cls.equals(FxStallWatchdog.class.getName())) {
            // captured just as the FX thread ran the pong itself: the block was already over
            return true;
        }
        if (isLiveResizeRepaint(stack)) {
            return true;
        }
        String method = top.getMethodName();
        if (!cls.startsWith("com.sun.glass.ui.")) {
            return false;
        }
        return method.startsWith("_runLoop")
                || method.startsWith("_enterNestedEventLoop")
                || (cls.endsWith("CommonDialogs") && method.startsWith("_show"))
                // the window system maps a native window (GTK: a popup or context menu being shown)
                || (cls.endsWith("Window") && (method.equals("setVisibleImpl") || method.equals("_setVisible")));
    }

    /**
     * The FX thread waits for the render thread to paint a frame during a live window resize
     * (macOS: {@code View.notifyResize} → {@code PaintCollector.liveRepaintRenderJob}). The OS
     * drives that modal resize loop; no application frame is on the stack.
     */
    static boolean isLiveResizeRepaint(StackTraceElement[] stack) {
        boolean repaint = false;
        boolean resize = false;
        for (StackTraceElement frame : stack) {
            String cls = frame.getClassName();
            if (cls.startsWith("org.fxt.")) {
                return false;
            }
            if (cls.equals("com.sun.javafx.tk.quantum.PaintCollector")
                    && frame.getMethodName().contains("liveRepaintRenderJob")) {
                repaint = true;
            } else if (cls.equals("com.sun.glass.ui.View") && frame.getMethodName().equals("notifyResize")) {
                resize = true;
            }
        }
        return repaint && resize;
    }

    private static long elapsedMs(long fromNanos, long toNanos) {
        return (toNanos - fromNanos) / 1_000_000L;
    }

    /** Records stalls as {@code ui_stall} telemetry events (deduplicated, capped). */
    static final class TelemetrySink implements StallSink {
        private final Set<String> seenHashes = ConcurrentHashMap.newKeySet();
        private final AtomicInteger reports = new AtomicInteger();

        private final Set<String> seenFreezeHashes = ConcurrentHashMap.newKeySet();
        private final AtomicInteger freezeReports = new AtomicInteger();
        /** Runs the signature and the report of a finished stall; the stall itself ends on the FX thread. */
        private final java.util.concurrent.Executor reporter;

        /** Reports synchronously, on the calling thread. */
        TelemetrySink() {
            this(Runnable::run);
        }

        TelemetrySink(java.util.concurrent.Executor reporter) {
            this.reporter = reporter;
        }

        /**
         * A daemon thread for {@link #stalled}: it is called on the FX thread right after a stall, and
         * normalizing and hashing the stack there (regular expressions over every frame) showed up as a
         * stall of its own in the reports.
         */
        static java.util.concurrent.Executor backgroundReporter() {
            return Executors.newSingleThreadExecutor(r -> {
                Thread t = new Thread(r, "FX-Stall-Reporter");
                t.setDaemon(true);
                return t;
            });
        }

        @Override
        public void stalled(long durationMs, StackTraceElement[] stack) {
            stalled(durationMs, stack, MemoryLoad.UNKNOWN);
        }

        @Override
        public void stalled(long durationMs, StackTraceElement[] stack, MemoryLoad load) {
            if (reports.get() >= MAX_REPORTS_PER_SESSION) {
                return;
            }
            // UI context and document shape are read here, on the FX thread; the rest runs on the reporter
            Map<String, String> context = UsageEvents.uiContext();
            UsageEvents.DocShape shape = UsageEvents.activeDocShape();
            DocKind docKind = UsageEvents.activeDocKind();
            try {
                // a named task, not a lambda: a lambda's class is spun on the FX thread at its first use
                reporter.execute(new ReportTask(this, durationMs, stack, load, context, shape, docKind));
            } catch (java.util.concurrent.RejectedExecutionException ignored) {
                // shutting down: the stall goes unreported
            }
        }

        /** Starts the reporter thread and loads the classes of a report while nothing waits. */
        @Override
        public void warmUp() {
            reporter.execute(new ReportTask(null, 0, null, MemoryLoad.UNKNOWN, Map.of(), null, null));
            ErrorSignature.class.getName();
            UsageEvents.class.getName();
            java.util.concurrent.RejectedExecutionException.class.getName();
        }

        /** The report of one finished stall, run on the reporter thread; no sink = warm-up only. */
        private record ReportTask(TelemetrySink sink, long durationMs, StackTraceElement[] stack, MemoryLoad load,
                                  Map<String, String> context, UsageEvents.DocShape shape, DocKind docKind)
                implements Runnable {
            @Override
            public void run() {
                if (sink != null) {
                    sink.report(durationMs, stack, load, context, shape, docKind);
                }
            }
        }

        private void report(long durationMs, StackTraceElement[] stack, MemoryLoad load,
                            Map<String, String> context, UsageEvents.DocShape shape, DocKind docKind) {
            ErrorSignature sig = signature(stack);
            if (!seenHashes.add(sig.hash()) || reports.incrementAndGet() > MAX_REPORTS_PER_SESSION) {
                return;
            }
            Telemetry.get().track("ui_stall", TelemetryEvent.Category.ACTION, b -> {
                b.status(TelemetryEvent.Status.TIMEOUT).durationMs(durationMs)
                        .errorDetail(sig.detail()).errorHash(sig.hash());
                context.forEach(b::meta);
                load.addTo(b, durationMs);
                b.docKind(docKind);
                if (shape != null) {
                    b.inputBytes(shape.chars()).meta("lines", shape.lines())
                            .meta("max_line_len", UsageEvents.lineLengthBucket(shape.maxLineLen()));
                }
            });
        }

        /**
         * Runs on the watchdog thread while the FX thread is blocked: only reads volatile UI
         * context (the document shape would have to be measured on the FX thread).
         */
        @Override
        public void freezing(long blockedMs, StackTraceElement[] stack) {
            freezing(blockedMs, stack, MemoryLoad.UNKNOWN);
        }

        @Override
        public void freezing(long blockedMs, StackTraceElement[] stack, MemoryLoad load) {
            ErrorSignature sig = signature(stack);
            if (!seenFreezeHashes.add(sig.hash())
                    || freezeReports.incrementAndGet() > MAX_FREEZE_REPORTS_PER_SESSION) {
                return;
            }
            Map<String, String> context = UsageEvents.uiContext();
            TelemetryService telemetry = Telemetry.get();
            telemetry.track("ui_freeze", TelemetryEvent.Category.ACTION, b -> {
                b.status(TelemetryEvent.Status.TIMEOUT).durationMs(blockedMs)
                        .errorDetail(sig.detail()).errorHash(sig.hash());
                context.forEach(b::meta);
                load.addTo(b, blockedMs);
                b.docKind(UsageEvents.activeDocKind());
            });
            // the app may be killed any moment now — send it instead of waiting for the next flush
            telemetry.flushAsync();
        }

        private static ErrorSignature signature(StackTraceElement[] stack) {
            Throwable carrier = new Throwable();
            carrier.setStackTrace(stack == null ? new StackTraceElement[0] : stack);
            return ErrorSignature.of(carrier);
        }
    }
}
