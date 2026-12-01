package org.fxt.freexmltoolkit.service.csv;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * A CSV text read leniently after RFC 4180, with the position of every field: the delimiter is
 * detected ({@code ;} {@code ,} tab {@code |}, the one that splits the first lines most evenly)
 * unless given, fields may be quoted ({@code "a;b"}, {@code ""} for a quote, line breaks inside),
 * and a first row of names is taken as the header. A quote that is never closed and a quote inside
 * an unquoted field are recorded as problems; the rest of the text is still read.
 */
public final class CsvIndex {

    /**
     * A field.
     *
     * @param start  offset of its first character (an opening quote included)
     * @param end    offset after its last character (a closing quote included)
     * @param value  its value (quotes removed, {@code ""} as one quote)
     * @param quoted whether it is written in quotes
     * @param line   1-based line where it starts
     * @param column 1-based character column where it starts
     */
    public record Field(int start, int end, String value, boolean quoted, int line, int column) {
    }

    /** A row: its fields, its 1-based line, and its number among the rows (1 = the first row of the file). */
    public record Row(int number, int line, int start, int end, List<Field> fields) {
    }

    /** A problem of the text itself: an unclosed quote, a quote inside an unquoted field. */
    public record Problem(int line, int column, String code, String detail) {
    }

    /** Where an offset is: a row (index into {@link #rows()}) and a 0-based field index. */
    public record Position(int row, int field) {
    }

    /** Candidate delimiters, most common first. */
    public static final List<Character> DELIMITERS = List.of(';', ',', '\t', '|');

    private final String text;
    private final char delimiter;
    private final boolean header;
    private final boolean bom;
    private final String lineEnding;
    private final List<Row> rows = new ArrayList<>();
    private final List<Problem> problems = new ArrayList<>();
    private final int[] lineStarts;

    private CsvIndex(String text, Character delimiter, Boolean header) {
        this.bom = text.startsWith("﻿");
        this.text = text;
        List<Integer> starts = new ArrayList<>();
        starts.add(0);
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) == '\n') {
                starts.add(i + 1);
            }
        }
        lineStarts = starts.stream().mapToInt(Integer::intValue).toArray();
        this.lineEnding = text.contains("\r\n") ? "CRLF" : text.contains("\n") ? "LF" : text.contains("\r") ? "CR" : "LF";
        this.delimiter = delimiter != null ? delimiter : detect(text);
        parse();
        this.header = header != null ? header : detectHeader();
    }

    /** @return the index of a CSV text with detected delimiter and header */
    public static CsvIndex of(String text) {
        return of(text, null, null);
    }

    /**
     * @param delimiter the delimiter, or {@code null} to detect it
     * @param header    whether the first row holds the column names, or {@code null} to detect it
     */
    public static CsvIndex of(String text, Character delimiter, Boolean header) {
        return new CsvIndex(text == null ? "" : text, delimiter, header);
    }

    // ----- reading -----------------------------------------------------------------------------

    /** The delimiter that splits the first (up to 20) lines into the same number of fields most often. */
    static char detect(String text) {
        char best = ';';
        double bestScore = -1;
        String[] lines = text.split("\r?\n", 21);
        for (char candidate : DELIMITERS) {
            List<Integer> counts = new ArrayList<>();
            for (int i = 0; i < Math.min(lines.length, 20); i++) {
                if (!lines[i].isBlank()) {
                    counts.add(countOutsideQuotes(lines[i], candidate));
                }
            }
            if (counts.isEmpty() || counts.get(0) == 0) {
                continue;
            }
            int first = counts.get(0);
            long same = counts.stream().filter(c -> c == first).count();
            double score = same * 10.0 / counts.size() + Math.min(first, 10) * 0.1;
            if (score > bestScore) {
                bestScore = score;
                best = candidate;
            }
        }
        return best;
    }

    private static int countOutsideQuotes(String line, char delimiter) {
        int count = 0;
        boolean quoted = false;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (c == '"') {
                quoted = !quoted;
            } else if (c == delimiter && !quoted) {
                count++;
            }
        }
        return count;
    }

    private void parse() {
        int n = text.length();
        int i = bom ? 1 : 0;
        int number = 0;
        while (i < n) {
            int rowStart = i;
            // a blank line is no row
            int lineEnd = text.indexOf('\n', i);
            if (lineEnd < 0) {
                lineEnd = n;
            }
            if (text.substring(i, lineEnd).isBlank() && !text.substring(i, lineEnd).contains(String.valueOf(delimiter))) {
                i = lineEnd + 1;
                continue;
            }
            List<Field> fields = new ArrayList<>();
            boolean rowDone = false;
            while (!rowDone) {
                int fieldStart = i;
                StringBuilder value = new StringBuilder();
                boolean quoted = false;
                if (i < n && text.charAt(i) == '"') {
                    quoted = true;
                    i++;
                    boolean closed = false;
                    while (i < n) {
                        char c = text.charAt(i);
                        if (c == '"') {
                            if (i + 1 < n && text.charAt(i + 1) == '"') {
                                value.append('"');
                                i += 2;
                                continue;
                            }
                            i++;
                            closed = true;
                            break;
                        }
                        value.append(c);
                        i++;
                    }
                    if (!closed) {
                        problems.add(new Problem(lineOf(fieldStart), columnOf(fieldStart), "unclosed-quote", null));
                    }
                    // text after the closing quote up to the delimiter belongs to the field (lenient)
                    while (i < n && text.charAt(i) != delimiter && text.charAt(i) != '\n' && text.charAt(i) != '\r') {
                        value.append(text.charAt(i));
                        i++;
                    }
                } else {
                    while (i < n && text.charAt(i) != delimiter && text.charAt(i) != '\n' && text.charAt(i) != '\r') {
                        if (text.charAt(i) == '"') {
                            problems.add(new Problem(lineOf(i), columnOf(i), "stray-quote", null));
                        }
                        value.append(text.charAt(i));
                        i++;
                    }
                }
                fields.add(new Field(fieldStart, i, value.toString(), quoted, lineOf(fieldStart), columnOf(fieldStart)));
                if (i < n && text.charAt(i) == delimiter) {
                    i++;
                    if (i >= n) {
                        fields.add(new Field(i, i, "", false, lineOf(Math.max(0, i - 1)), columnOf(Math.max(0, i - 1)) + 1));
                        rowDone = true;
                    }
                } else {
                    int rowEnd = i;
                    if (i < n && text.charAt(i) == '\r') {
                        i++;
                    }
                    if (i < n && text.charAt(i) == '\n') {
                        i++;
                    }
                    rows.add(new Row(++number, lineOf(rowStart), rowStart, rowEnd, List.copyOf(fields)));
                    rowDone = true;
                    fields = null;
                }
            }
            if (fields != null && !fields.isEmpty()) {
                rows.add(new Row(++number, lineOf(rowStart), rowStart, i, List.copyOf(fields)));
            }
        }
    }

    /** A first row of distinct, non-empty names none of which reads as a number or date is a header. */
    private boolean detectHeader() {
        if (rows.isEmpty()) {
            return false;
        }
        Set<String> seen = new HashSet<>();
        for (Field f : rows.get(0).fields()) {
            String v = f.value().strip();
            if (v.isEmpty() || !seen.add(v) || CsvValueType.of(v) != CsvValueType.TEXT && CsvValueType.of(v) != CsvValueType.BOOLEAN) {
                return rows.size() == 1 && !v.isEmpty() && CsvValueType.of(v) == CsvValueType.TEXT;
            }
        }
        return true;
    }

    // ----- results -----------------------------------------------------------------------------

    public String text() {
        return text;
    }

    public char delimiter() {
        return delimiter;
    }

    public boolean hasHeader() {
        return header;
    }

    public boolean bom() {
        return bom;
    }

    /** @return {@code LF}, {@code CRLF} or {@code CR} */
    public String lineEnding() {
        return lineEnding;
    }

    /** @return all rows, the header (when there is one) first */
    public List<Row> rows() {
        return List.copyOf(rows);
    }

    /** @return the data rows (without the header) */
    public List<Row> records() {
        return header && !rows.isEmpty() ? List.copyOf(rows.subList(1, rows.size())) : List.copyOf(rows);
    }

    /** @return the column names: the header's values, else "Column 1" … for the widest row */
    public List<String> columnNames() {
        if (header && !rows.isEmpty()) {
            return rows.get(0).fields().stream().map(f -> f.value().strip()).toList();
        }
        int width = rows.stream().mapToInt(r -> r.fields().size()).max().orElse(0);
        List<String> names = new ArrayList<>();
        for (int i = 0; i < width; i++) {
            names.add("");
        }
        return names;
    }

    /** @return the number of columns (the header's, else the most common row width) */
    public int columnCount() {
        if (header && !rows.isEmpty()) {
            return rows.get(0).fields().size();
        }
        java.util.Map<Integer, Integer> widths = new java.util.HashMap<>();
        rows.forEach(r -> widths.merge(r.fields().size(), 1, Integer::sum));
        return widths.entrySet().stream().max(java.util.Map.Entry.comparingByValue()).map(java.util.Map.Entry::getKey).orElse(0);
    }

    public List<Problem> problems() {
        return List.copyOf(problems);
    }

    /** @return the values of a column in the data rows (rows without the field are left out) */
    public List<String> column(int index) {
        List<String> values = new ArrayList<>();
        for (Row row : records()) {
            if (index < row.fields().size()) {
                values.add(row.fields().get(index).value());
            }
        }
        return values;
    }

    /** @return the row and field at an offset, or {@code null} outside any row */
    public Position at(int offset) {
        for (int r = 0; r < rows.size(); r++) {
            Row row = rows.get(r);
            if (offset < row.start()) {
                return null;
            }
            if (offset <= row.end()) {
                List<Field> fields = row.fields();
                for (int f = fields.size() - 1; f >= 0; f--) {
                    if (offset >= fields.get(f).start()) {
                        return new Position(r, f);
                    }
                }
                return new Position(r, 0);
            }
        }
        return null;
    }

    /** @return the 1-based line of an offset */
    public int lineOf(int offset) {
        int i = java.util.Arrays.binarySearch(lineStarts, Math.max(0, offset));
        return i >= 0 ? i + 1 : -i - 1;
    }

    /** @return the 1-based column of an offset */
    public int columnOf(int offset) {
        return offset - lineStarts[lineOf(offset) - 1] + 1;
    }

    /** @return the spreadsheet name of a column ({@code A}, …, {@code Z}, {@code AA}) */
    public static String columnLetter(int index) {
        StringBuilder out = new StringBuilder();
        int n = index + 1;
        while (n > 0) {
            int rem = (n - 1) % 26;
            out.insert(0, (char) ('A' + rem));
            n = (n - 1) / 26;
        }
        return out.toString();
    }

    /**
     * @return the field as it must be written: in quotes when it holds the delimiter, a quote, a line
     *         break or white space at an end (quotes doubled), else as it is
     */
    public static String encode(String value, char delimiter) {
        boolean quote = value.indexOf(delimiter) >= 0 || value.contains("\"") || value.contains("\n") || value.contains("\r")
                || !value.strip().equals(value);
        return quote ? "\"" + value.replace("\"", "\"\"") + "\"" : value;
    }

    /** @return a name for a delimiter ({@code ;}, {@code ,}, {@code Tab}, {@code |}) */
    public static String delimiterName(char delimiter) {
        return delimiter == '\t' ? "Tab" : String.valueOf(delimiter);
    }
}
