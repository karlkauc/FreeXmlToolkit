package org.fxt.freexmltoolkit.controls.shell.editor;

/**
 * Documents with a line too long for the text editor.
 *
 * <p>JavaFX lays out a paragraph as one text flow and shapes the whole line each time it is laid
 * out: a minified document of 100,000 characters on one line blocked the window for 4.5 s per
 * layout pass, three times on opening (telemetry BB, 3.7.0 macOS; up to 34 s in 2.8.0), although
 * highlighting skips such lines already ({@code DenseLineGuard}). Such a document therefore opens in
 * the Tree view, with a bar offering to format it or to show the text anyway. Off with
 * {@code -Dfxt.longLineTree=false}.
 */
public final class LongLines {

    /** A line at least this long opens the document in the Tree view. */
    public static final int THRESHOLD = 50_000;

    /**
     * A line longer than this is never shown in the text editor, not even on request: JavaFX lays out and draws
     * the whole line for every change and every repaint (a 10 MB line: 47 s per page down, a 150 MB one hung).
     * Such a document can be formatted or opened in the Large File Viewer.
     */
    public static final int TEXT_VIEW_LIMIT = 2 * 1024 * 1024;

    /** @return whether a line of this length may be shown in the text editor at the user's request */
    public static boolean textViewAllowed(int longestLine) {
        return longestLine <= TEXT_VIEW_LIMIT;
    }

    private LongLines() {
    }

    /** @return the length of the longest line ({@code \n}, {@code \r\n} or {@code \r} end a line) */
    public static int longest(CharSequence text) {
        if (text == null) {
            return 0;
        }
        int longest = 0;
        int current = 0;
        for (int i = 0, n = text.length(); i < n; i++) {
            char c = text.charAt(i);
            if (c == '\n' || c == '\r') {
                longest = Math.max(longest, current);
                current = 0;
            } else {
                current++;
            }
        }
        return Math.max(longest, current);
    }

    /**
     * Whether an edit made a line too long for the text editor: the paragraphs {@code first..last} after the edit,
     * {@code inserted} characters put in where {@code removed} were. Only a line that <em>became</em> that long
     * counts (an 8 MB minified JSON pasted into a new document froze the window; telemetry BF, 3.7.0 Windows) —
     * typing in a long line the user chose to show as text does not.
     *
     * @param lengthOf       the length of a paragraph after the edit
     * @param removedLongest the longest line of the removed text when {@code removed} is at least {@link #THRESHOLD}
     *                       (a whole document replaced, e.g. undoing a format), else ignored
     * @return the length of the longest line the edit made too long, or 0
     */
    public static int madeTooLong(int first, int last, java.util.function.IntUnaryOperator lengthOf, int inserted,
                                  int removed, int removedLongest) {
        if (inserted <= 0 || "false".equalsIgnoreCase(System.getProperty("fxt.longLineTree"))) {
            return 0;
        }
        if (first == last) {
            int after = lengthOf.applyAsInt(first);
            // a small edit stays in its line; a large removal may have spanned lines, its own longest line counts
            int before = removed < THRESHOLD ? after - inserted + removed : removedLongest;
            return after >= THRESHOLD && before < THRESHOLD ? after : 0;
        }
        // several lines inserted: every line but the first was not there before
        int longest = 0;
        for (int i = first + 1; i <= last; i++) {
            longest = Math.max(longest, lengthOf.applyAsInt(i));
        }
        return longest >= THRESHOLD ? longest : 0;
    }

    /** @return whether a document whose longest line has this length opens in the Tree view */
    public static boolean opensInTree(int longestLine) {
        return longestLine >= THRESHOLD && !"false".equalsIgnoreCase(System.getProperty("fxt.longLineTree"));
    }
}
