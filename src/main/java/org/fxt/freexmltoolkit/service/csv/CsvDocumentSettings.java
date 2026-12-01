package org.fxt.freexmltoolkit.service.csv;

import java.nio.file.Path;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The delimiter and header choice the user made for a CSV file in this session (the Properties pane's
 * FILE section), when the detection got them wrong; the pane and the check while typing read them.
 */
public final class CsvDocumentSettings {

    private static final Map<String, Character> DELIMITERS = new ConcurrentHashMap<>();
    private static final Map<String, Boolean> HEADERS = new ConcurrentHashMap<>();

    private CsvDocumentSettings() {
    }

    private static String key(Path file) {
        return file == null ? "" : file.toAbsolutePath().normalize().toString();
    }

    /** @return whether a file is a CSV file by its name ({@code .csv}, {@code .tsv}) */
    public static boolean isCsv(Path file) {
        if (file == null || file.getFileName() == null) {
            return false;
        }
        String name = file.getFileName().toString().toLowerCase(Locale.ROOT);
        return name.endsWith(".csv") || name.endsWith(".tsv");
    }

    /** @return the chosen delimiter, a tab for a {@code .tsv} file, else {@code null} (detect it) */
    public static Character delimiter(Path file) {
        Character chosen = DELIMITERS.get(key(file));
        if (chosen != null) {
            return chosen;
        }
        return file != null && file.getFileName() != null
                && file.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".tsv") ? '\t' : null;
    }

    /** @return the chosen header setting, or {@code null} (detect it) */
    public static Boolean header(Path file) {
        return HEADERS.get(key(file));
    }

    public static void setDelimiter(Path file, char delimiter) {
        DELIMITERS.put(key(file), delimiter);
    }

    public static void setHeader(Path file, boolean header) {
        HEADERS.put(key(file), header);
    }

    /** @return the index of a CSV text with the file's settings */
    public static CsvIndex index(String text, Path file) {
        return CsvIndex.of(text, delimiter(file), header(file));
    }
}
