package org.fxt.freexmltoolkit.plugins.findatex;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * A FinDatEx template file read from CSV text: either one instrument per row under a header row of
 * field codes, or transposed (one field per row, its code in the first column, one instrument per
 * column). The separator ({@code ;}, {@code ,}, {@code |} or tab) is detected from the header, or taken
 * from Excel's {@code sep=} line. The header row may follow title rows (it is looked for in the first
 * {@value #HEADER_SEARCH_ROWS} rows), and its columns may be named by the field code, the field number or
 * a loosely spelled code ({@link FinDatExTemplates.Template#matchHeader}).
 */
public final class FinDatExFile {

    /** The header row is looked for in this many rows. */
    static final int HEADER_SEARCH_ROWS = 50;

    /**
     * A value with its place in the text.
     *
     * @param line   1-based line where it starts
     * @param column 1-based character column where it starts in that line (an opening quote included), 0 when
     *               unknown (a cell of a workbook, a missing cell)
     */
    public record Cell(String value, int line, int column) {

        /** A value without a known column. */
        public Cell(String value, int line) {
            this(value, line, 0);
        }
    }

    /** An instrument (one row, or one column of a transposed file). */
    public record Record(int number, List<Cell> cells) {
    }

    private final FinDatExTemplates.Template template;
    private final List<String> headings;
    private final List<String> codes;
    private final List<Record> records;
    private final boolean transposed;
    private final char separator;
    private final int headerLine;
    private final Map<String, Integer> columnOfCode = new HashMap<>();
    private final Map<String, Integer> columnOfNum = new HashMap<>();

    private FinDatExFile(FinDatExTemplates.Template template, List<String> headings, List<Record> records,
                         boolean transposed, char separator, int headerLine) {
        this.template = template;
        this.headings = headings;
        this.records = records;
        this.transposed = transposed;
        this.separator = separator;
        this.headerLine = headerLine;
        List<String> named = new ArrayList<>(headings.size());
        for (int i = 0; i < headings.size(); i++) {
            FinDatExTemplates.Field field = template.matchHeader(headings.get(i)).orElse(null);
            named.add(field == null ? headings.get(i) : field.code);
            if (field != null) {
                columnOfCode.putIfAbsent(field.code, i);
                if (field.num != null) {
                    columnOfNum.putIfAbsent(field.num, i);
                }
            }
        }
        this.codes = List.copyOf(named);
    }

    /** @return the file, or empty when the text is no FinDatEx template file */
    public static Optional<FinDatExFile> parse(String text) {
        return parse(text, null);
    }

    /**
     * @param wanted the template the file is said to be (its columns may then be named by bare field numbers),
     *               or {@code null} to recognise it by its version field
     * @return the file, or empty when the text is no FinDatEx template file
     */
    public static Optional<FinDatExFile> parse(String text, FinDatExTemplates.Template wanted) {
        if (text == null || text.isBlank()) {
            return Optional.empty();
        }
        String start = text.length() > 200_000 ? text.substring(0, 200_000) : text;
        // Versions of one template share the version field: first the candidates, the version comes from the values
        List<FinDatExTemplates.Template> candidates = wanted == null ? candidates(start) : List.of(wanted);
        if (candidates.isEmpty()) {
            return Optional.empty();
        }
        FinDatExTemplates.Template template = candidates.getLast();
        String firstLine = text.lines().filter(l -> !l.isBlank()).findFirst().orElse("");
        Character declared = declaredSeparator(firstLine);
        String headerText = declared != null ? "" : start.lines()
                .filter(l -> l.contains(template.versionField())).findFirst().orElse(firstLine);
        char separator = declared != null ? declared : detectSeparator(headerText);
        List<List<Cell>> rows = rows(text, separator);
        if (declared != null && !rows.isEmpty()) {
            rows.removeFirst();
        }
        if (rows.isEmpty()) {
            return Optional.empty();
        }
        return ofRows(rows, candidates, wanted != null, separator);
    }

    /**
     * @param rows       the cells of a sheet or a separated text, row by row
     * @param candidates the versions of the template the rows are of (the version comes from the values)
     * @param numbers    whether bare field numbers count as column names (the template was given, not recognised)
     * @return the file, or empty when the rows hold nothing
     */
    static Optional<FinDatExFile> ofRows(List<List<Cell>> rows, List<FinDatExTemplates.Template> candidates,
                                         boolean numbers, char separator) {
        if (rows.isEmpty() || candidates.isEmpty()) {
            return Optional.empty();
        }
        FinDatExTemplates.Template template = candidates.getLast();
        // A header row names several fields; a transposed file has one field code per row, in column 0
        int header = headerRow(rows, template, numbers);
        List<String> headings = new ArrayList<>();
        List<Record> records = new ArrayList<>();
        int headerLine = 1;
        if (header >= 0) {
            rows.get(header).forEach(c -> headings.add(c.value().strip()));
            headerLine = rows.get(header).isEmpty() ? 1 : rows.get(header).getFirst().line();
            for (int r = header + 1; r < rows.size(); r++) {
                List<Cell> row = rows.get(r);
                if (row.stream().allMatch(c -> c.value().isBlank())) {
                    continue;
                }
                records.add(new Record(records.size() + 1, row));
            }
        } else {
            // Transposed: column 0 holds the codes, columns 1… the instruments
            int width = rows.stream().mapToInt(List::size).max().orElse(0);
            List<List<Cell>> columns = new ArrayList<>();
            for (int c = 1; c < width; c++) {
                columns.add(new ArrayList<>());
            }
            for (List<Cell> row : rows) {
                headings.add(row.isEmpty() ? "" : row.getFirst().value().strip());
                for (int c = 1; c < width; c++) {
                    Cell cell = c < row.size() ? row.get(c) : new Cell("", row.isEmpty() ? 0 : row.getFirst().line());
                    columns.get(c - 1).add(cell);
                }
            }
            for (List<Cell> column : columns) {
                if (column.stream().anyMatch(c -> !c.value().isBlank())) {
                    records.add(new Record(records.size() + 1, column));
                }
            }
        }
        FinDatExFile file = new FinDatExFile(template, List.copyOf(headings), List.copyOf(records), header < 0,
                separator, headerLine);
        if (candidates.size() > 1 && !records.isEmpty()) {
            String version = file.cell(records.getFirst(), template.versionField()).value();
            FinDatExTemplates.Template named = FinDatExTemplates.forVersion(candidates, version);
            if (named != template) {
                file = new FinDatExFile(named, file.headings, file.records, file.transposed, separator, headerLine);
            }
        }
        return Optional.of(file);
    }

    /**
     * Reads a template file from disk: an Excel workbook ({@code .xlsx}, {@code .xls}, {@code .xlsm}) or separated
     * text (UTF-8, UTF-16 with a byte order mark, else Windows-1252).
     *
     * @param wanted the template the file is said to be, or {@code null} to recognise it
     * @return the file, or empty when it is no FinDatEx template file
     */
    public static Optional<FinDatExFile> read(java.nio.file.Path path, FinDatExTemplates.Template wanted)
            throws java.io.IOException {
        if (FinDatExWorkbook.isWorkbook(path)) {
            return FinDatExWorkbook.read(path, wanted);
        }
        return parse(decode(java.nio.file.Files.readAllBytes(path)), wanted);
    }

    /** @return the text of a file's bytes: by its byte order mark, as UTF-8 when that is valid, else Windows-1252 */
    static String decode(byte[] bytes) {
        java.nio.charset.Charset utf16 = bytes.length >= 2 && (bytes[0] & 0xFF) == 0xFF && (bytes[1] & 0xFF) == 0xFE
                ? java.nio.charset.StandardCharsets.UTF_16LE
                : bytes.length >= 2 && (bytes[0] & 0xFF) == 0xFE && (bytes[1] & 0xFF) == 0xFF
                        ? java.nio.charset.StandardCharsets.UTF_16BE : null;
        if (utf16 != null) {
            return new String(bytes, 2, bytes.length - 2, utf16);
        }
        int from = bytes.length >= 3 && (bytes[0] & 0xFF) == 0xEF && (bytes[1] & 0xFF) == 0xBB && (bytes[2] & 0xFF) == 0xBF
                ? 3 : 0;
        try {
            return java.nio.charset.StandardCharsets.UTF_8.newDecoder()
                    .decode(java.nio.ByteBuffer.wrap(bytes, from, bytes.length - from)).toString();
        } catch (java.nio.charset.CharacterCodingException e) {
            return new String(bytes, java.nio.charset.Charset.forName("windows-1252"));
        }
    }

    /** @return the template ({@code TPT}) a text's start names by its version field, or empty: cheap, no parsing */
    public static Optional<String> templateOf(String start) {
        List<FinDatExTemplates.Template> candidates = start == null ? List.of() : candidates(start);
        return candidates.isEmpty() ? Optional.empty() : Optional.of(candidates.getFirst().template);
    }

    /** @return the versions of the template whose version field the text names (spelled exactly or loosely) */
    static List<FinDatExTemplates.Template> candidates(String start) {
        for (FinDatExTemplates.Template t : FinDatExTemplates.all()) {
            if (start.contains(t.versionField())) {
                return FinDatExTemplates.byVersionField(t.versionField());
            }
        }
        // the cells of the first rows, each compared whole: all text squeezed into one string matched any text
        // that happens to contain the letters ("<xsl:stylesheet version" holds "eetversion", so every XSLT was EET)
        java.util.Set<String> cells = start.lines().limit(HEADER_SEARCH_ROWS)
                .flatMap(line -> java.util.Arrays.stream(line.split("[;,\t|]")))
                .map(FinDatExTemplates::loose)
                .filter(cell -> !cell.isEmpty())
                .collect(java.util.stream.Collectors.toSet());
        for (FinDatExTemplates.Template t : FinDatExTemplates.all()) {
            // "00010 EET Version", "10_eet_version": the name without its number is enough
            String name = FinDatExTemplates.loose(t.versionField().replaceFirst("^\\d+_", ""));
            if (name.length() > 8 && cells.stream().anyMatch(cell -> cell.endsWith(name)
                    && cell.substring(0, cell.length() - name.length()).chars().allMatch(Character::isDigit))) {
                return FinDatExTemplates.byVersionField(t.versionField());
            }
        }
        return List.of();
    }

    /**
     * @return the index of the header row (the first of the first rows naming several fields), or {@code -1}
     *         for a transposed file
     */
    private static int headerRow(List<List<Cell>> rows, FinDatExTemplates.Template template, boolean numbers) {
        for (int r = 0; r < rows.size() && r < HEADER_SEARCH_ROWS; r++) {
            long known = rows.get(r).stream().map(c -> c.value().strip())
                    .filter(v -> numbers || v.chars().anyMatch(Character::isLetter))
                    .filter(v -> template.matchHeader(v).isPresent()).count();
            if (known >= (r == 0 ? 2 : 3)) {
                return r;
            }
        }
        return -1;
    }

    /** @return the separator of Excel's {@code sep=;} line, or {@code null} */
    static Character declaredSeparator(String line) {
        String l = line.strip();
        return l.length() == 5 && l.regionMatches(true, 0, "sep=", 0, 4) ? Character.valueOf(l.charAt(4)) : null;
    }

    static char detectSeparator(String line) {
        char best = ';';
        long most = -1;
        for (char candidate : new char[] {';', '|', '\t', ','}) {
            long count = line.chars().filter(c -> c == candidate).count();
            if (count > most) {
                most = count;
                best = candidate;
            }
        }
        return best;
    }

    /** RFC 4180 style: quoted values may hold separators, line breaks and doubled quotes. */
    static List<List<Cell>> rows(String text, char separator) {
        List<List<Cell>> rows = new ArrayList<>();
        List<Cell> row = new ArrayList<>();
        StringBuilder value = new StringBuilder();
        boolean quoted = false;
        int line = 1;
        int valueLine = 1;
        int lineStart = 0; // offset where the current line starts
        int valueColumn = 1; // column where the current value starts
        boolean fresh = true; // nothing read for the current value yet
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (quoted) {
                if (c == '"') {
                    if (i + 1 < text.length() && text.charAt(i + 1) == '"') {
                        value.append('"');
                        i++;
                    } else {
                        quoted = false;
                    }
                } else {
                    if (c == '\n') {
                        line++;
                        lineStart = i + 1;
                    }
                    value.append(c);
                }
            } else if (c == '"' && fresh) {
                quoted = true;
                fresh = false;
            } else if (c == separator) {
                row.add(new Cell(value.toString(), valueLine, valueColumn));
                value.setLength(0);
                fresh = true;
                valueLine = line;
                valueColumn = i + 1 - lineStart + 1;
            } else if (c == '\n' || c == '\r') {
                if (c == '\r' && i + 1 < text.length() && text.charAt(i + 1) == '\n') {
                    i++;
                }
                row.add(new Cell(value.toString(), valueLine, valueColumn));
                if (!(row.size() == 1 && row.getFirst().value().isEmpty())) {
                    rows.add(row);
                }
                row = new ArrayList<>();
                value.setLength(0);
                fresh = true;
                line++;
                valueLine = line;
                lineStart = i + 1;
                valueColumn = 1;
            } else {
                if (fresh) {
                    valueLine = line;
                }
                value.append(c);
                fresh = false;
            }
        }
        if (!value.isEmpty() || !row.isEmpty()) {
            row.add(new Cell(value.toString(), valueLine, valueColumn));
            rows.add(row);
        }
        return rows;
    }

    public FinDatExTemplates.Template template() {
        return template;
    }

    /** @return the columns in file order: the field's code where the heading names a field, else the heading */
    public List<String> codes() {
        return codes;
    }

    /** @return the column headings as written in the file */
    public List<String> headings() {
        return headings;
    }

    public List<Record> records() {
        return records;
    }

    public boolean transposed() {
        return transposed;
    }

    public char separator() {
        return separator;
    }

    /** @return the line of the header row (1 for a transposed file) */
    public int headerLine() {
        return transposed ? 1 : headerLine;
    }

    /** @return whether the file has a column for the field */
    public boolean hasColumn(FinDatExTemplates.Field field) {
        return columnOfCode.containsKey(field.code);
    }

    /** @return a record's value of a field ({@code ""} when the field or value is missing) */
    public Cell cell(Record record, String code) {
        return cellAt(record, columnOfCode.get(code));
    }

    /** @return a record's value of the field with a number ({@code 12}), stripped; {@code ""} when missing */
    public String value(Record record, String num) {
        return cellAt(record, columnOfNum.get(num)).value().strip();
    }

    /** @return the cell of the field with a number, for its line */
    public Cell cellOfNum(Record record, String num) {
        return cellAt(record, columnOfNum.get(num));
    }

    private static Cell cellAt(Record record, Integer index) {
        if (index == null || index >= record.cells().size()) {
            return new Cell("", record.cells().isEmpty() ? 0 : record.cells().getFirst().line());
        }
        return record.cells().get(index);
    }
}
