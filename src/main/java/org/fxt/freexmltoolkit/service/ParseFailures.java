package org.fxt.freexmltoolkit.service;

import org.fxt.freexmltoolkit.i18n.I18n;

/**
 * Where and why a text does not parse, in the user's words: for JSON the line and column of the offending token
 * ({@link org.fxt.freexmltoolkit.service.json.JsonFormatter.FormatException} carries an offset), for XML the parser's
 * line, column and reason ({@link ErrorExplanations}), for other input the parser's own message.
 */
public final class ParseFailures {

    private ParseFailures() {
    }

    /**
     * @param text  the text that was parsed (to turn an offset into line and column)
     * @param cause the failure
     * @return one sentence for a notice
     */
    public static String describe(String text, Throwable cause) {
        for (Throwable t = cause; t != null; t = t.getCause() == t ? null : t.getCause()) {
            if (t instanceof org.fxt.freexmltoolkit.service.json.JsonFormatter.FormatException json) {
                int[] at = lineAndColumn(text, json.offset());
                return I18n.t("RewriteNotice.at", at[0], at[1], json.getMessage());
            }
        }
        ErrorExplanations.Explanation explanation = ErrorExplanations.explain(cause);
        if (explanation.kind() == ErrorExplanations.Kind.NOT_WELL_FORMED && explanation.detail() != null) {
            return explanation.what().replaceFirst("\\.$", "") + ": " + explanation.detail();
        }
        if (explanation.userInput() && cause != null && cause.getMessage() != null) {
            return cause.getMessage();
        }
        return explanation.what();
    }

    /** @return 1-based line and column of {@code offset} in {@code text} */
    public static int[] lineAndColumn(String text, int offset) {
        int end = Math.max(0, Math.min(offset, text == null ? 0 : text.length()));
        int line = 1;
        int lineStart = 0;
        for (int i = 0; i < end; i++) {
            if (text.charAt(i) == '\n') {
                line++;
                lineStart = i + 1;
            }
        }
        return new int[] {line, end - lineStart + 1};
    }
}
