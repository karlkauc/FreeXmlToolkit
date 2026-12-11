package org.fxt.freexmltoolkit.controls.shell.editor;

import java.util.Locale;

/**
 * Decides whether a file is small enough to open in the text editor. The editor holds the
 * whole document in memory several times over (the file as a {@code String}, the RichTextFX
 * paragraph model, syntax-highlighting spans), so a file of a few hundred MB exhausts even a
 * large heap and freezes the UI long before. Telemetry showed exactly that: a 294 MB XML file
 * ended in {@code OutOfMemoryError}s and UI stalls of up to 19 s.
 */
public final class LargeFileGuard {

    /** From this size on, opening asks for confirmation first. */
    public static final long WARN_BYTES = 50L * 1024 * 1024;

    /**
     * From this size on, the question recommends the Large File Viewer: in the editor, opening, folding, Format and
     * Minify each blocked the window for 15-60 s (stress test, 150 MB).
     */
    public static final long RECOMMEND_VIEWER_BYTES = 150L * 1024 * 1024;

    /**
     * From this size on, choosing the editor is confirmed once more: opening blocked the window for about a minute
     * and a keystroke took up to 46 s (stress test, 500 MB).
     */
    public static final long CONFIRM_EDITOR_BYTES = 400L * 1024 * 1024;

    /**
     * Heap needed per byte of file (String, paragraph model, styles, folding, parsed model).
     * Telemetry: a 294 MB file did not fit into a 4 GB heap, so the real factor is above 14.
     */
    static final long HEAP_BYTES_PER_FILE_BYTE = 16;

    /** What to do with a file of a given size. */
    public enum Verdict {
        /** Open right away. */
        OK,
        /** Open only after the user confirmed (editing will be slow). */
        WARN,
        /** Do not open: it would not fit into the maximum heap. */
        REFUSE
    }

    private LargeFileGuard() {
    }

    /**
     * @param fileBytes the file size; negative when unknown (treated as {@link Verdict#OK})
     * @param maxHeap   the maximum heap ({@link Runtime#maxMemory()}); {@link Long#MAX_VALUE} when unbounded
     * @return the verdict
     */
    public static Verdict check(long fileBytes, long maxHeap) {
        if (fileBytes < 0) {
            return Verdict.OK;
        }
        if (maxHeap > 0 && maxHeap != Long.MAX_VALUE
                && fileBytes > maxHeap / HEAP_BYTES_PER_FILE_BYTE) {
            return Verdict.REFUSE;
        }
        return fileBytes >= WARN_BYTES ? Verdict.WARN : Verdict.OK;
    }

    /** @return whether the question for a file of this size recommends the Large File Viewer */
    public static boolean recommendsViewer(long fileBytes) {
        return fileBytes >= RECOMMEND_VIEWER_BYTES;
    }

    /** @return whether choosing the editor for a file of this size asks once more */
    public static boolean confirmsEditor(long fileBytes) {
        return fileBytes >= CONFIRM_EDITOR_BYTES;
    }

    /** @return the largest file that fits the given maximum heap, in bytes */
    public static long largestOpenable(long maxHeap) {
        return maxHeap / HEAP_BYTES_PER_FILE_BYTE;
    }

    /** @return the heap the editor needs for a file of this size, in bytes */
    public static long heapNeeded(long fileBytes) {
        return fileBytes * HEAP_BYTES_PER_FILE_BYTE;
    }

    /**
     * @param fileBytes  the file size
     * @param choicesMb  the memory limits the settings offer, ascending ({@code MemoryLimit.choicesMb})
     * @return the smallest offered limit (MB) the file fits into, or {@code -1} when none does
     */
    public static long memoryChoiceFor(long fileBytes, java.util.List<Long> choicesMb) {
        for (long mb : choicesMb) {
            if (fileBytes <= mb * 1024 * 1024 / HEAP_BYTES_PER_FILE_BYTE) {
                return mb;
            }
        }
        return -1;
    }

    /** @return a size such as {@code 294 MB} or {@code 1.5 GB} */
    public static String formatSize(long bytes) {
        double mb = bytes / (1024.0 * 1024.0);
        if (mb >= 1024) {
            return String.format(Locale.ROOT, "%.1f GB", mb / 1024.0);
        }
        return String.format(Locale.ROOT, "%.0f MB", mb);
    }
}
