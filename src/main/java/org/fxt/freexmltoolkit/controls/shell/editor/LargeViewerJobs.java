package org.fxt.freexmltoolkit.controls.shell.editor;

import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import org.fxt.freexmltoolkit.service.telemetry.TelemetryEvent;
import org.fxt.freexmltoolkit.service.telemetry.UsageEvents;

/**
 * What one Large File Viewer did, for the usage statistics: every job under a fixed word with its duration and the
 * file's size - never a label, a path, an element name or a search text. Jobs that run all the time while the user
 * pages through the structure are only reported one by one when slow or failed; the summary at close counts them all.
 */
final class LargeViewerJobs {

    /** Paging jobs are reported one by one only from this duration on. */
    static final long SLOW_MS = 2_000;
    /** Jobs started by scrolling or expanding, many per minute. */
    private static final Set<String> PAGING = Set.of("children", "count_children", "structure_root", "locate");

    private final long opened = System.nanoTime();
    private final Map<String, Integer> counts = new TreeMap<>();
    private final Set<String> tabs = new TreeSet<>(Set.of("text"));
    private long slowestMs;
    private String slowest = "";
    private int failed;

    /** A job ended; called on the worker thread. {@code failure} is {@code null} unless the status is an error. */
    void finished(String action, TelemetryEvent.Status status, long startedNanos, long fileBytes, Throwable failure) {
        long ms = (System.nanoTime() - startedNanos) / 1_000_000;
        synchronized (this) {
            counts.merge(action, 1, Integer::sum);
            if (ms > slowestMs) {
                slowestMs = ms;
                slowest = action;
            }
            if (status == TelemetryEvent.Status.ERROR) {
                failed++;
            }
        }
        if (status != TelemetryEvent.Status.OK || ms >= SLOW_MS || !PAGING.contains(action)) {
            UsageEvents.largeViewerJob(action, status, ms, fileBytes, failure);
        }
    }

    /** A tab of the viewer was shown. */
    synchronized void tabShown(String tab) {
        tabs.add(tab);
    }

    /** The viewer closes: one summary of the whole stay. */
    void closed(long fileBytes, long rows) {
        Map<String, Integer> jobs;
        Set<String> shown;
        long ms;
        String action;
        int errors;
        synchronized (this) {
            jobs = new TreeMap<>(counts);
            shown = new TreeSet<>(tabs);
            ms = slowestMs;
            action = slowest;
            errors = failed;
        }
        UsageEvents.largeViewerSummary(fileBytes, rows, (System.nanoTime() - opened) / 1_000_000, jobs, shown, action,
                ms, errors);
    }
}
