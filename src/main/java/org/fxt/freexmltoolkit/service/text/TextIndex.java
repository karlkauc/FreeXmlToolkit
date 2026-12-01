package org.fxt.freexmltoolkit.service.text;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Facts of a plain text: its lines, the character and word at an offset (with the character's
 * Unicode name and category), the line endings (and whether they are mixed), the indentation
 * (tabs, spaces, both), the longest line, words and characters, a final line break, trailing white
 * space, and the characters one cannot see (no-break and zero-width spaces, control characters, a
 * byte order mark inside the text).
 */
public final class TextIndex {

    /** A character one cannot see or that looks like another. */
    public record Invisible(int offset, int line, int column, int codePoint) {
    }

    private final String text;
    private final int[] lineStarts;
    private int lf;
    private int crlf;
    private int cr;
    private int tabIndented;
    private int spaceIndented;
    private int trailingSpaceLines;
    private int longestLine;
    private int longestLineNumber;
    private final List<Invisible> invisibles = new ArrayList<>();

    private TextIndex(String text) {
        this.text = text;
        List<Integer> starts = new ArrayList<>();
        starts.add(0);
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '\r') {
                if (i + 1 < text.length() && text.charAt(i + 1) == '\n') {
                    crlf++;
                    i++;
                } else {
                    cr++;
                }
                starts.add(i + 1);
            } else if (c == '\n') {
                lf++;
                starts.add(i + 1);
            }
        }
        lineStarts = starts.stream().mapToInt(Integer::intValue).toArray();
        for (int line = 1; line <= lineStarts.length; line++) {
            String content = line(line);
            if (content.length() > longestLine) {
                longestLine = content.length();
                longestLineNumber = line;
            }
            if (content.startsWith("\t")) {
                tabIndented++;
            } else if (content.startsWith("  ") && !content.isBlank()) {
                spaceIndented++;
            }
            if (!content.isEmpty() && Character.isWhitespace(content.charAt(content.length() - 1))) {
                trailingSpaceLines++;
            }
        }
        for (int i = 0; i < text.length(); ) {
            int cp = text.codePointAt(i);
            if (invisible(cp) && !(cp == 0xFEFF && i == 0)) {
                int line = lineOf(i);
                invisibles.add(new Invisible(i, line, i - lineStarts[line - 1] + 1, cp));
            }
            i += Character.charCount(cp);
        }
    }

    /** @return the index of a text */
    public static TextIndex of(String text) {
        return new TextIndex(text == null ? "" : text);
    }

    /** @return whether a code point is invisible or easily mistaken (not tab and line breaks) */
    public static boolean invisible(int cp) {
        return cp == 0x00A0 || cp == 0x2007 || cp == 0x202F || cp == 0x200B || cp == 0x200C || cp == 0x200D || cp == 0x2060
                || cp == 0xFEFF || cp == 0x00AD || cp == 0x2028 || cp == 0x2029
                || Character.getType(cp) == Character.CONTROL && cp != '\t' && cp != '\n' && cp != '\r';
    }

    public String text() {
        return text;
    }

    /** @return the number of lines */
    public int lines() {
        return lineStarts.length;
    }

    /** @return the 1-based line of an offset */
    public int lineOf(int offset) {
        int i = java.util.Arrays.binarySearch(lineStarts, Math.max(0, Math.min(offset, text.length())));
        return i >= 0 ? i + 1 : -i - 1;
    }

    /** @return the 1-based column of an offset */
    public int columnOf(int offset) {
        return Math.max(0, offset) - lineStarts[lineOf(offset) - 1] + 1;
    }

    /** @return the offset where a line starts */
    public int lineStart(int line) {
        return lineStarts[Math.max(1, Math.min(line, lineStarts.length)) - 1];
    }

    /** @return the text of a line (without its line break) */
    public String line(int line) {
        int start = lineStart(line);
        int end = line < lineStarts.length ? lineStarts[line] : text.length();
        String content = text.substring(start, end);
        return content.replaceAll("\\r?\\n$|\\r$", "");
    }

    /** @return the code point at an offset, or -1 at the end */
    public int codePointAt(int offset) {
        return offset >= 0 && offset < text.length() ? text.codePointAt(offset) : -1;
    }

    /** @return the Unicode name of a code point ({@code NO-BREAK SPACE}), or {@code null} */
    public static String nameOf(int cp) {
        if (cp < 0) {
            return null;
        }
        String name = Character.getName(cp);
        return name == null ? null : name;
    }

    /** @return the general category of a code point as a key: uppercase, lowercase, letter, digit, space, control, format, punctuation, math, currency, symbol, other */
    public static String categoryOf(int cp) {
        return switch (Character.getType(cp)) {
            case Character.UPPERCASE_LETTER -> "uppercase";
            case Character.LOWERCASE_LETTER -> "lowercase";
            case Character.DECIMAL_DIGIT_NUMBER -> "digit";
            case Character.SPACE_SEPARATOR -> "space";
            case Character.CONTROL -> "control";
            case Character.FORMAT -> "format";
            case Character.CONNECTOR_PUNCTUATION, Character.DASH_PUNCTUATION, Character.START_PUNCTUATION,
                    Character.END_PUNCTUATION, Character.INITIAL_QUOTE_PUNCTUATION, Character.FINAL_QUOTE_PUNCTUATION,
                    Character.OTHER_PUNCTUATION -> "punctuation";
            case Character.MATH_SYMBOL -> "math";
            case Character.CURRENCY_SYMBOL -> "currency";
            case Character.OTHER_SYMBOL, Character.MODIFIER_SYMBOL -> "symbol";
            default -> Character.isLetter(cp) ? "letter" : "other";
        };
    }

    /** @return {@code U+00A0} */
    public static String codeOf(int cp) {
        return String.format(Locale.ROOT, "U+%04X", cp);
    }

    /** @return {start, end} of the word (letters, digits, {@code _ - .}) at an offset, or {@code null} */
    public int[] wordAt(int offset) {
        int start = Math.min(Math.max(0, offset), text.length());
        int end = start;
        while (start > 0 && wordChar(text.charAt(start - 1))) {
            start--;
        }
        while (end < text.length() && wordChar(text.charAt(end))) {
            end++;
        }
        while (end > start && text.charAt(end - 1) == '.') {
            end--;
        }
        return end > start ? new int[]{start, end} : null;
    }

    private static boolean wordChar(char c) {
        return Character.isLetterOrDigit(c) || c == '_' || c == '-' || c == '.';
    }

    /** @return the number of words */
    public static int words(String text) {
        String trimmed = text.strip();
        return trimmed.isEmpty() ? 0 : trimmed.split("\\s+").length;
    }

    public int words() {
        return words(text);
    }

    /** @return {@code LF}, {@code CRLF}, {@code CR}, {@code mixed} or {@code none} */
    public String lineEndings() {
        int kinds = (lf > 0 ? 1 : 0) + (crlf > 0 ? 1 : 0) + (cr > 0 ? 1 : 0);
        if (kinds > 1) {
            return "mixed";
        }
        return crlf > 0 ? "CRLF" : cr > 0 ? "CR" : lf > 0 ? "LF" : "none";
    }

    /** @return the counts of {LF, CRLF, CR} line breaks */
    public int[] lineEndingCounts() {
        return new int[]{lf, crlf, cr};
    }

    /** @return {@code tabs}, {@code spaces}, {@code mixed} or {@code none} */
    public String indentation() {
        return tabIndented > 0 && spaceIndented > 0 ? "mixed" : tabIndented > 0 ? "tabs" : spaceIndented > 0 ? "spaces" : "none";
    }

    public int tabIndentedLines() {
        return tabIndented;
    }

    public int spaceIndentedLines() {
        return spaceIndented;
    }

    public int trailingSpaceLines() {
        return trailingSpaceLines;
    }

    public int longestLine() {
        return longestLine;
    }

    public int longestLineNumber() {
        return longestLineNumber;
    }

    /** @return whether the text ends with a line break (an empty text does not) */
    public boolean finalLineBreak() {
        return text.endsWith("\n") || text.endsWith("\r");
    }

    public List<Invisible> invisibles() {
        return List.copyOf(invisibles);
    }
}
