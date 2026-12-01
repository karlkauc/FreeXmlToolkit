package org.fxt.freexmltoolkit.service.text;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A log: the lines that start an entry (a time stamp at the start, ISO or {@code dd.MM.yyyy} or
 * syslog's {@code Mmm dd hh:mm:ss}) with their level (TRACE, DEBUG, INFO, WARN/WARNING, ERROR,
 * FATAL/SEVERE), counts per level, the first and last time stamp.
 */
public final class LogFile {

    /** An entry: its line, time stamp text, level (or {@code null}). */
    public record Entry(int line, String timestamp, String level) {
    }

    private static final Pattern TIME = Pattern.compile("^\\[?(\\d{4}-\\d{2}-\\d{2}[T ]\\d{2}:\\d{2}:\\d{2}(?:[.,]\\d+)?(?:Z|[+-]\\d{2}:?\\d{2})?"
            + "|\\d{2}\\.\\d{2}\\.\\d{4} \\d{2}:\\d{2}:\\d{2}(?:[.,]\\d+)?|[A-Z][a-z]{2} [ \\d]\\d \\d{2}:\\d{2}:\\d{2})\\]?");
    private static final Pattern LEVEL = Pattern.compile("\\b(TRACE|DEBUG|INFO|NOTICE|WARN(?:ING)?|ERROR|FATAL|SEVERE|CRITICAL)\\b");

    private final List<Entry> entries = new ArrayList<>();

    private LogFile() {
    }

    /** @return whether a file is a log by its name ({@code .log}, {@code .log.1}, {@code .out}) */
    public static boolean isLog(Path file) {
        if (file == null || file.getFileName() == null) {
            return false;
        }
        String name = file.getFileName().toString().toLowerCase(Locale.ROOT);
        return name.endsWith(".log") || name.matches(".*\\.log\\.\\d+") || name.endsWith(".out");
    }

    /** @return the entries of a log text */
    public static LogFile of(String text) {
        LogFile log = new LogFile();
        String[] lines = (text == null ? "" : text).split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            Matcher time = TIME.matcher(lines[i]);
            if (time.find()) {
                Matcher level = LEVEL.matcher(lines[i]);
                log.entries.add(new Entry(i + 1, time.group(1), level.find(time.end()) ? normalize(level.group(1)) : null));
            }
        }
        return log;
    }

    private static String normalize(String level) {
        return switch (level) {
            case "WARNING" -> "WARN";
            case "SEVERE", "CRITICAL" -> "FATAL";
            case "NOTICE" -> "INFO";
            default -> level;
        };
    }

    public List<Entry> entries() {
        return List.copyOf(entries);
    }

    /** @return the entry a line belongs to (the last one starting at or before it), or {@code null} */
    public Entry entryAt(int line) {
        Entry found = null;
        for (Entry e : entries) {
            if (e.line() > line) {
                break;
            }
            found = e;
        }
        return found;
    }

    /** @return the number of entries per level, most severe first */
    public Map<String, Integer> counts() {
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (String level : List.of("FATAL", "ERROR", "WARN", "INFO", "DEBUG", "TRACE")) {
            int n = (int) entries.stream().filter(e -> level.equals(e.level())).count();
            if (n > 0) {
                counts.put(level, n);
            }
        }
        return counts;
    }

    /** @return the next entry at or above the level after a line (wrapping to the first), or {@code null} */
    public Entry next(String level, int afterLine) {
        List<String> severe = level.equals("ERROR") ? List.of("ERROR", "FATAL") : List.of(level);
        Entry first = null;
        for (Entry e : entries) {
            if (severe.contains(e.level())) {
                if (first == null) {
                    first = e;
                }
                if (e.line() > afterLine) {
                    return e;
                }
            }
        }
        return first;
    }
}
