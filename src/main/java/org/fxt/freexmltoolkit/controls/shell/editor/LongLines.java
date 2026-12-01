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

    /** @return whether a document whose longest line has this length opens in the Tree view */
    public static boolean opensInTree(int longestLine) {
        return longestLine >= THRESHOLD && !"false".equalsIgnoreCase(System.getProperty("fxt.longLineTree"));
    }
}
