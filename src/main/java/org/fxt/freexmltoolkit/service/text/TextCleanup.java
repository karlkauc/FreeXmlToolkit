package org.fxt.freexmltoolkit.service.text;

/**
 * Cleanups of a plain text, each giving the whole new text (applied as one edit): line endings made
 * the same, white space at line ends removed, leading tabs ↔ spaces, invisible characters replaced
 * (no-break spaces by spaces, zero-width characters and stray byte order marks removed), a final
 * line break added.
 */
public final class TextCleanup {

    private TextCleanup() {
    }

    /** @param ending {@code "\n"} or {@code "\r\n"} */
    public static String lineEndings(String text, String ending) {
        return text.replace("\r\n", "\n").replace('\r', '\n').replace("\n", ending);
    }

    public static String trimTrailing(String text) {
        return text.replaceAll("(?m)[ \\t\\u00A0]+(?=\\r?$)", "");
    }

    /** Leading tabs as spaces ({@code width} per tab). */
    public static String tabsToSpaces(String text, int width) {
        StringBuilder out = new StringBuilder();
        for (String line : text.split("(?<=\n)", -1)) {
            int i = 0;
            StringBuilder lead = new StringBuilder();
            while (i < line.length() && (line.charAt(i) == '\t' || line.charAt(i) == ' ')) {
                lead.append(line.charAt(i) == '\t' ? " ".repeat(width - lead.length() % width) : " ");
                i++;
            }
            out.append(lead).append(line.substring(i));
        }
        return out.toString();
    }

    /** Leading spaces as tabs ({@code width} spaces per tab; a remainder stays spaces). */
    public static String spacesToTabs(String text, int width) {
        StringBuilder out = new StringBuilder();
        for (String line : text.split("(?<=\n)", -1)) {
            int i = 0;
            int columns = 0;
            while (i < line.length() && (line.charAt(i) == '\t' || line.charAt(i) == ' ')) {
                columns += line.charAt(i) == '\t' ? width - columns % width : 1;
                i++;
            }
            out.append("\t".repeat(columns / width)).append(" ".repeat(columns % width)).append(line.substring(i));
        }
        return out.toString();
    }

    public static String invisibles(String text) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < text.length(); ) {
            int cp = text.codePointAt(i);
            boolean leadingBom = cp == 0xFEFF && i == 0;
            if (cp == 0x00A0 || cp == 0x2007 || cp == 0x202F) {
                out.append(' ');
            } else if (cp == 0x2028 || cp == 0x2029) {
                out.append('\n');
            } else if (!TextIndex.invisible(cp) || leadingBom) {
                out.appendCodePoint(cp);
            }
            i += Character.charCount(cp);
        }
        return out.toString();
    }

    public static String finalLineBreak(String text, String ending) {
        return text.isEmpty() || text.endsWith("\n") || text.endsWith("\r") ? text : text + ending;
    }
}
