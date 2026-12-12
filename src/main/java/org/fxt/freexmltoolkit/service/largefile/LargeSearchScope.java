package org.fxt.freexmltoolkit.service.largefile;

/**
 * Where in the XML a search match may lie. A row is classified on its own (rows are read one at a time):
 * it is taken to start in text, or inside a tag when a {@code >} comes before its first {@code <} - true
 * for the usual one-tag-per-line layouts; inside a long multi-line comment or a value that spans lines the
 * guess can be wrong.
 */
public enum LargeSearchScope {
    /** anywhere in the row */
    ANYWHERE,
    /** element and attribute names */
    NAMES,
    /** attribute values (without the quotes) */
    ATTRIBUTE_VALUES,
    /** the text of elements, CDATA included */
    TEXT;

    static final byte OTHER = 0;
    static final byte NAME = 1;
    static final byte VALUE = 2;
    static final byte CONTENT = 3;

    /** @return whether a match at {@code [start, end)} of a row with these {@link #classify classes} counts */
    public boolean accepts(byte[] classes, int start, int end) {
        if (this == ANYWHERE) {
            return true;
        }
        byte wanted = switch (this) {
            case NAMES -> NAME;
            case ATTRIBUTE_VALUES -> VALUE;
            default -> CONTENT;
        };
        int last = Math.max(start, end - 1);
        for (int i = start; i <= last && i < classes.length; i++) {
            if (classes[i] != wanted) {
                return false;
            }
        }
        return start < classes.length;
    }

    /** @return for each character of the row, what it is part of */
    public static byte[] classify(String row) {
        int n = row.length();
        byte[] classes = new byte[n];
        int firstOpen = row.indexOf('<');
        int firstClose = row.indexOf('>');
        boolean inTag = firstClose >= 0 && (firstOpen < 0 || firstClose < firstOpen);
        int i = 0;
        // state inside a tag: 0 = between attributes / attribute name, quote char = in a value
        char quote = 0;
        while (i < n) {
            char c = row.charAt(i);
            if (!inTag) {
                if (c == '<') {
                    if (row.startsWith("<!--", i)) {
                        int close = row.indexOf("-->", i + 4);
                        int stop = close < 0 ? n : close + 3;
                        i = stop;                       // OTHER
                        continue;
                    }
                    if (row.startsWith("<![CDATA[", i)) {
                        int close = row.indexOf("]]>", i + 9);
                        int stop = close < 0 ? n : close;
                        for (int k = i + 9; k < stop; k++) {
                            classes[k] = CONTENT;
                        }
                        i = close < 0 ? n : close + 3;
                        continue;
                    }
                    if (row.startsWith("<?", i) || row.startsWith("<!", i)) {
                        int close = row.indexOf('>', i);
                        i = close < 0 ? n : close + 1;
                        continue;
                    }
                    inTag = true;
                    quote = 0;
                    i++;
                    if (i < n && row.charAt(i) == '/') {
                        i++;
                    }
                    continue;
                }
                classes[i] = CONTENT;
                i++;
                continue;
            }
            // inside a tag
            if (quote != 0) {
                if (c == quote) {
                    quote = 0;
                } else {
                    classes[i] = VALUE;
                }
                i++;
                continue;
            }
            if (c == '>') {
                inTag = false;
            } else if (c == '"' || c == '\'') {
                quote = c;
            } else if (!Character.isWhitespace(c) && c != '=' && c != '/') {
                classes[i] = NAME;      // the element name, or an attribute name
            }
            i++;
        }
        return classes;
    }
}
