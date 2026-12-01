package org.fxt.freexmltoolkit.service.text;

import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoField;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * A log read entry by entry. An entry starts with a line in one of the common formats - Log4j /
 * Logback / Spring Boot ({@code time [thread] LEVEL logger - message}), {@code java.util.logging}
 * (two lines), syslog, Apache / Nginx access logs (the level from the status), JSON lines, or any line
 * starting with a time stamp - and takes the lines up to the next one (a stack trace). Each entry
 * has its time stamp (also as a time), level, thread, logger, message, further fields, a Java
 * exception with its causes and frames, correlation ids and durations in its message.
 */
public final class LogFile {

    /** A stack frame: method, file and line ({@code -1} without one), its own line in the log. */
    public record Frame(String method, String file, int line, int logLine) {

        /** @return the class of the frame ({@code org.fxt.Service}) */
        public String className() {
            int dot = method.lastIndexOf('.');
            return dot < 0 ? method : method.substring(0, dot);
        }
    }

    /** An exception: type, message, its line in the log, its frames. */
    public record Failure(String type, String message, int logLine, List<Frame> frames) {
    }

    /**
     * An entry.
     *
     * @param line       its first line
     * @param endLine    its last line (continuation lines included)
     * @param time       the time stamp as a time, or {@code null}
     * @param fields     further fields (a JSON line's members, an access log's request and status)
     * @param failures   the exception and its causes (outermost first), empty without one
     * @param ids        correlation ids found in the entry ({@code req=ab12}, {@code traceId}, UUIDs)
     * @param durationMs the longest duration named in the message, or -1
     */
    public record Entry(int line, int endLine, String timestamp, LocalDateTime time, String level, String thread,
                        String logger, String message, Map<String, String> fields, List<Failure> failures, List<String> ids,
                        long durationMs) {

        /** @return the entry's line in the order level · logger (for a header) */
        public String title() {
            return (level == null ? "" : level) + (logger == null ? "" : (level == null ? "" : " · ") + logger);
        }
    }

    /** A message with its numbers, ids and quoted parts replaced - errors that differ only there are grouped. */
    public static String template(String message) {
        if (message == null) {
            return "";
        }
        return message.replaceAll("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}", "<id>")
                .replaceAll("([=:]\\s?)[\\w.-]*\\d[\\w.-]*", "$1<…>")
                .replaceAll("\"[^\"]*\"|'[^']*'", "\"…\"")
                .replaceAll("\\b\\d+(\\.\\d+)?\\b", "<n>")
                .strip();
    }

    private static final String TS = "(\\d{4}-\\d{2}-\\d{2}[T ]\\d{2}:\\d{2}:\\d{2}(?:[.,]\\d+)?(?:Z|[+-]\\d{2}:?\\d{2})?"
            + "|\\d{2}\\.\\d{2}\\.\\d{4} \\d{2}:\\d{2}:\\d{2}(?:[.,]\\d+)?|[A-Z][a-z]{2} [ \\d]\\d \\d{2}:\\d{2}:\\d{2})";
    private static final String LEVELS = "TRACE|DEBUG|INFO|NOTICE|WARN(?:ING)?|ERROR|FATAL|SEVERE|CRITICAL|FINE|FINER|FINEST|CONFIG";
    /** Log4j / Logback: time [thread] LEVEL logger - message. */
    private static final Pattern LOG4J = Pattern.compile("^\\[?" + TS + "\\]?\\s+\\[([^\\]]+)\\]\\s+(" + LEVELS
            + ")\\s+([\\w.$\\[\\]-]+)\\s*(?:-|:)\\s?(.*)$");
    /** Logback / other: time LEVEL [thread] logger - message. */
    private static final Pattern LEVEL_FIRST = Pattern.compile("^\\[?" + TS + "\\]?\\s+(" + LEVELS
            + ")\\s+\\[([^\\]]+)\\]\\s+([\\w.$\\[\\]-]+)\\s*(?:-|:)\\s?(.*)$");
    /** Spring Boot: time  LEVEL pid --- [ thread] logger : message. */
    private static final Pattern SPRING = Pattern.compile("^" + TS + "\\s+(" + LEVELS
            + ")\\s+\\d+\\s+---\\s+\\[\\s*([^\\]]*)\\]\\s+([\\w.$\\[\\]-]+)\\s*:\\s?(.*)$");
    /** java.util.logging, first line: date time logger method. */
    private static final Pattern JUL = Pattern.compile("^([A-Z][a-z]{2} \\d{1,2}, \\d{4} \\d{1,2}:\\d{2}:\\d{2} [AP]M) ([\\w.$]+) (\\S+)$");
    private static final Pattern JUL_LEVEL = Pattern.compile("^(" + LEVELS + "):\\s?(.*)$");
    /** syslog: Mmm dd hh:mm:ss host process[pid]: message. */
    private static final Pattern SYSLOG = Pattern.compile("^([A-Z][a-z]{2} [ \\d]\\d \\d{2}:\\d{2}:\\d{2}) (\\S+) ([\\w./-]+)(?:\\[\\d+\\])?: (.*)$");
    /** Apache / Nginx access log (common / combined). */
    private static final Pattern ACCESS = Pattern.compile("^(\\S+) \\S+ \\S+ \\[([^\\]]+)\\] \"([^\"]*)\" (\\d{3}) (\\S+)(.*)$");
    /** Any line starting with a time stamp. */
    private static final Pattern TIME = Pattern.compile("^\\[?" + TS + "\\]?");
    private static final Pattern LEVEL = Pattern.compile("\\b(" + LEVELS + ")\\b");
    private static final Pattern LEVEL_ANY_CASE = Pattern.compile("\\b(" + LEVELS + ")\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern EXCEPTION = Pattern.compile("^(?:Caused by: |Suppressed: |\\s*)?([a-zA-Z_$][\\w$]*(?:\\.[a-zA-Z_$][\\w$]*)+"
            + "(?:Exception|Error|Throwable|Fault)[\\w$]*)(?::\\s?(.*))?$");
    private static final Pattern FRAME = Pattern.compile("^\\s+at\\s+([\\w.$<>/]+)\\(([^:)]*)(?::(\\d+))?\\)");
    private static final Pattern ID = Pattern.compile("(?i)\\b(?:req(?:uest)?[_-]?id|req|trace[_-]?id|correlation[_-]?id|span[_-]?id|"
            + "x-request-id|session[_-]?id|txn|transaction[_-]?id)[\"']?\\s*[=:]\\s*\"?([\\w-]{3,})");
    private static final Pattern UUID = Pattern.compile("\\b[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}\\b");
    private static final Pattern DURATION = Pattern.compile("(?i)\\b(\\d+(?:[.,]\\d+)?)\\s?(ms|millis|milliseconds|s|sec|secs|seconds|min|minutes)\\b");

    private final List<Entry> entries = new ArrayList<>();
    private int unparsed;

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
        log.read((text == null ? "" : text).split("\r?\n", -1));
        return log;
    }

    private record Start(String timestamp, String level, String thread, String logger, String message, Map<String, String> fields,
                         int lines) {
    }

    private void read(String[] lines) {
        Start open = null;
        int openLine = 0;
        List<String> body = new ArrayList<>();
        int i = 0;
        while (i < lines.length) {
            Start start = start(lines, i);
            if (start != null) {
                if (open != null) {
                    add(open, openLine, i, body);
                }
                open = start;
                openLine = i + 1;
                body = new ArrayList<>();
                for (int k = 0; k < start.lines(); k++) {
                    body.add(lines[i + k]);
                }
                i += start.lines();
                continue;
            }
            if (open != null) {
                body.add(lines[i]);
            } else if (!lines[i].isBlank()) {
                unparsed++;
            }
            i++;
        }
        if (open != null) {
            int end = lines.length;
            while (end > openLine && lines[end - 1].isBlank()) {
                end--;
            }
            add(open, openLine, end, body);
        }
    }

    /** @return the entry starting on line {@code i}, or {@code null} */
    private static Start start(String[] lines, int i) {
        String line = lines[i];
        if (line.isBlank()) {
            return null;
        }
        Matcher m;
        if (line.startsWith("{") && line.endsWith("}")) {
            Start json = json(line);
            if (json != null) {
                return json;
            }
        }
        if ((m = LOG4J.matcher(line)).find()) {
            return new Start(m.group(1), normalize(m.group(3)), m.group(2), m.group(4), m.group(5), Map.of(), 1);
        }
        if ((m = LEVEL_FIRST.matcher(line)).find()) {
            return new Start(m.group(1), normalize(m.group(2)), m.group(3), m.group(4), m.group(5), Map.of(), 1);
        }
        if ((m = SPRING.matcher(line)).find()) {
            return new Start(m.group(1), normalize(m.group(2)), m.group(3).strip(), m.group(4), m.group(5), Map.of(), 1);
        }
        if ((m = JUL.matcher(line)).find() && i + 1 < lines.length) {
            Matcher level = JUL_LEVEL.matcher(lines[i + 1]);
            if (level.find()) {
                return new Start(m.group(1), normalize(level.group(1)), null, m.group(2), level.group(2),
                        Map.of("method", m.group(3)), 2);
            }
        }
        if ((m = ACCESS.matcher(line)).find()) {
            int status = Integer.parseInt(m.group(4));
            Map<String, String> fields = new LinkedHashMap<>();
            fields.put("client", m.group(1));
            fields.put("request", m.group(3));
            fields.put("status", m.group(4));
            fields.put("bytes", m.group(5));
            return new Start(m.group(2), status >= 500 ? "ERROR" : status >= 400 ? "WARN" : "INFO", null, null,
                    m.group(3) + " → " + status, fields, 1);
        }
        if ((m = SYSLOG.matcher(line)).find()) {
            Matcher level = LEVEL_ANY_CASE.matcher(m.group(4)); // syslog programs write "error:" in lower case
            return new Start(m.group(1), level.find() ? normalize(level.group(1).toUpperCase(Locale.ROOT)) : null, null,
                    m.group(3), m.group(4),
                    Map.of("host", m.group(2)), 1);
        }
        if ((m = TIME.matcher(line)).find()) {
            Matcher level = LEVEL.matcher(line);
            String lvl = level.find(m.end()) ? normalize(level.group(1)) : null;
            String message = line.substring(lvl == null ? m.end() : level.end()).replaceFirst("^[\\s:\\-\\]]+", "");
            return new Start(m.group(1), lvl, null, null, message, Map.of(), 1);
        }
        return null;
    }

    private static Start json(String line) {
        JsonObject object;
        try {
            JsonElement parsed = JsonParser.parseString(line);
            if (!parsed.isJsonObject()) {
                return null;
            }
            object = parsed.getAsJsonObject();
        } catch (RuntimeException e) {
            return null;
        }
        Map<String, String> fields = new LinkedHashMap<>();
        object.entrySet().forEach(e -> fields.put(e.getKey(), e.getValue().isJsonPrimitive() ? e.getValue().getAsString()
                : e.getValue().toString()));
        String ts = first(fields, "ts", "timestamp", "@timestamp", "time", "date", "t");
        String level = first(fields, "level", "severity", "lvl", "log.level", "levelname");
        String message = first(fields, "msg", "message", "@message", "text");
        if (ts == null && level == null && message == null) {
            return null;
        }
        String logger = first(fields, "logger", "logger_name", "loggerName", "name", "log.logger", "category");
        String thread = first(fields, "thread", "thread_name", "threadName");
        for (String used : List.of("ts", "timestamp", "@timestamp", "time", "date", "t", "level", "severity", "lvl", "log.level",
                "levelname", "msg", "message", "@message", "text", "logger", "logger_name", "loggerName", "name", "log.logger",
                "category", "thread", "thread_name", "threadName")) {
            fields.remove(used);
        }
        return new Start(ts, level == null ? null : normalize(level.toUpperCase(Locale.ROOT)), thread, logger, message, fields, 1);
    }

    private static String first(Map<String, String> fields, String... keys) {
        for (String key : keys) {
            if (fields.containsKey(key)) {
                return fields.get(key);
            }
        }
        return null;
    }

    private void add(Start start, int line, int nextLine, List<String> body) {
        int endLine = Math.max(line, nextLine);
        // trailing blank lines belong to no entry
        List<String> lines = new ArrayList<>(body);
        while (lines.size() > 1 && lines.get(lines.size() - 1).isBlank()) {
            lines.remove(lines.size() - 1);
            endLine--;
        }
        List<Failure> failures = failures(start.message(), lines, line);
        StringBuilder all = new StringBuilder(start.message() == null ? "" : start.message());
        start.fields().values().forEach(v -> all.append(' ').append(v));
        List<String> ids = new ArrayList<>();
        Matcher id = ID.matcher(all);
        while (id.find()) {
            if (!ids.contains(id.group(1))) {
                ids.add(id.group(1));
            }
        }
        for (var e : start.fields().entrySet()) {
            if (e.getKey().toLowerCase(Locale.ROOT).matches(".*(trace|request|correlation|span|session|txn)[_-]?id.*|req")
                    && !ids.contains(e.getValue())) {
                ids.add(e.getValue());
            }
        }
        Matcher uuid = UUID.matcher(all);
        while (uuid.find()) {
            if (!ids.contains(uuid.group())) {
                ids.add(uuid.group());
            }
        }
        entries.add(new Entry(line, endLine, start.timestamp(), parseTime(start.timestamp()), start.level(), start.thread(),
                start.logger(), start.message(), Map.copyOf(start.fields()), List.copyOf(failures), List.copyOf(ids),
                durationMs(start.message())));
    }

    /** The exception of an entry: the first exception line (the message or a following line), its causes, their frames. */
    private static List<Failure> failures(String message, List<String> lines, int firstLine) {
        List<Failure> failures = new ArrayList<>();
        String type = null;
        String text = null;
        int at = 0;
        List<Frame> frames = new ArrayList<>();
        for (int k = 1; k < lines.size(); k++) {
            String l = lines.get(k);
            Matcher frame = FRAME.matcher(l);
            if (frame.find()) {
                if (type == null) {
                    // frames without an exception line: the exception is in the message
                    Matcher inMessage = EXCEPTION.matcher(message == null ? "" : message.strip());
                    type = inMessage.find() ? inMessage.group(1) : "Exception";
                    text = inMessage.find(0) && inMessage.group(2) != null ? inMessage.group(2) : message;
                    at = firstLine;
                }
                frames.add(new Frame(frame.group(1), frame.group(2), frame.group(3) == null ? -1 : Integer.parseInt(frame.group(3)),
                        firstLine + k));
                continue;
            }
            Matcher exception = EXCEPTION.matcher(l);
            if (exception.find() && (l.startsWith("Caused by") || l.startsWith("Suppressed") || type == null)) {
                if (type != null) {
                    failures.add(new Failure(type, text, at, List.copyOf(frames)));
                }
                type = exception.group(1);
                text = exception.group(2);
                at = firstLine + k;
                frames = new ArrayList<>();
            }
        }
        if (type != null) {
            failures.add(new Failure(type, text, at, List.copyOf(frames)));
        }
        return failures;
    }

    private static long durationMs(String message) {
        if (message == null) {
            return -1;
        }
        long longest = -1;
        Matcher m = DURATION.matcher(message);
        while (m.find()) {
            double value = Double.parseDouble(m.group(1).replace(',', '.'));
            String unit = m.group(2).toLowerCase(Locale.ROOT);
            long ms = Math.round(unit.startsWith("m") && !unit.startsWith("mi") || unit.startsWith("millis") ? value
                    : unit.startsWith("min") ? value * 60_000 : value * 1000);
            longest = Math.max(longest, ms);
        }
        return longest;
    }

    private static final List<DateTimeFormatter> FORMATS = List.of(
            new DateTimeFormatterBuilder().appendPattern("yyyy-MM-dd[' ']['T']HH:mm:ss")
                    .optionalStart().appendFraction(ChronoField.NANO_OF_SECOND, 1, 9, true).optionalEnd()
                    .optionalStart().appendPattern(",SSS").optionalEnd().toFormatter(Locale.ROOT),
            DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm:ss[.SSS][,SSS]", Locale.ROOT),
            DateTimeFormatter.ofPattern("dd/MMM/yyyy:HH:mm:ss Z", Locale.ENGLISH),
            DateTimeFormatter.ofPattern("MMM d, yyyy h:mm:ss a", Locale.ENGLISH));

    /** @return a time stamp as a local time (the zone dropped), or {@code null} */
    static LocalDateTime parseTime(String timestamp) {
        if (timestamp == null) {
            return null;
        }
        String ts = timestamp.strip();
        try {
            return OffsetDateTime.parse(ts.replace(' ', 'T')).toLocalDateTime();
        } catch (DateTimeParseException e) {
            // other forms
        }
        try {
            return ZonedDateTime.parse(ts).toLocalDateTime();
        } catch (DateTimeParseException e) {
            // other forms
        }
        String plain = ts.replaceFirst("(Z|[+-]\\d{2}:?\\d{2})$", "");
        for (DateTimeFormatter format : FORMATS) {
            try {
                return format == FORMATS.get(2) ? ZonedDateTime.parse(ts, format).toLocalDateTime()
                        : LocalDateTime.parse(format == FORMATS.get(0) ? plain : ts, format);
            } catch (DateTimeParseException e) {
                // the next form
            }
        }
        try {
            // syslog: no year
            return LocalDateTime.parse(java.time.Year.now() + " " + ts.replaceAll("\\s+", " "),
                    DateTimeFormatter.ofPattern("yyyy MMM d HH:mm:ss", Locale.ENGLISH));
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    private static String normalize(String level) {
        return switch (level) {
            case "WARNING" -> "WARN";
            case "SEVERE", "CRITICAL" -> "FATAL";
            case "NOTICE", "CONFIG" -> "INFO";
            case "FINE" -> "DEBUG";
            case "FINER", "FINEST" -> "TRACE";
            default -> level;
        };
    }

    // ----- results -----------------------------------------------------------------------------

    public List<Entry> entries() {
        return List.copyOf(entries);
    }

    /** @return the number of non-blank lines before the first entry (not read as a log line) */
    public int unparsed() {
        return unparsed;
    }

    /** @return the entry a line belongs to, or {@code null} */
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

    /** @return the next entry at the level (ERROR includes FATAL) after a line, wrapping to the first, or {@code null} */
    public Entry next(String level, int afterLine) {
        List<String> levels = level.equals("ERROR") ? List.of("ERROR", "FATAL") : List.of(level);
        Entry first = null;
        for (Entry e : entries) {
            if (levels.contains(e.level())) {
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

    /** @return the previous entry at the level before a line, wrapping to the last, or {@code null} */
    public Entry previous(String level, int beforeLine) {
        List<String> levels = level.equals("ERROR") ? List.of("ERROR", "FATAL") : List.of(level);
        Entry last = null;
        Entry found = null;
        for (Entry e : entries) {
            if (levels.contains(e.level())) {
                last = e;
                if (e.line() < beforeLine) {
                    found = e;
                }
            }
        }
        return found != null ? found : last;
    }

    /** @return the entries carrying the id */
    public List<Entry> withId(String id) {
        return entries.stream().filter(e -> e.ids().contains(id)).toList();
    }

    /** @return the entries of the thread */
    public List<Entry> withThread(String thread) {
        return entries.stream().filter(e -> thread.equals(e.thread())).toList();
    }

    /** @return the time between an entry and the one before it with a time, or {@code null} */
    public Duration sincePrevious(Entry entry) {
        Entry before = null;
        for (Entry e : entries) {
            if (e == entry) {
                break;
            }
            if (e.time() != null) {
                before = e;
            }
        }
        return before == null || entry.time() == null ? null : Duration.between(before.time(), entry.time());
    }

    /** @return the time between the first entry with a time and an entry, or {@code null} */
    public Duration sinceStart(Entry entry) {
        LocalDateTime first = entries.stream().map(Entry::time).filter(java.util.Objects::nonNull).findFirst().orElse(null);
        return first == null || entry.time() == null ? null : Duration.between(first, entry.time());
    }

    /** @return the longest pause between two entries: {before, after}, or {@code null} */
    public Entry[] longestPause() {
        Entry before = null;
        Entry[] best = null;
        Duration longest = Duration.ZERO;
        for (Entry e : entries) {
            if (e.time() == null) {
                continue;
            }
            if (before != null) {
                Duration d = Duration.between(before.time(), e.time());
                if (d.compareTo(longest) > 0) {
                    longest = d;
                    best = new Entry[]{before, e};
                }
            }
            before = e;
        }
        return best;
    }

    /** @return the values of a property (logger, thread) with how often each occurs, most frequent first */
    public List<Map.Entry<String, Integer>> top(java.util.function.Function<Entry, String> property, int limit) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (Entry e : entries) {
            String value = property.apply(e);
            if (value != null && !value.isBlank()) {
                counts.merge(value, 1, Integer::sum);
            }
        }
        return counts.entrySet().stream().sorted(Map.Entry.<String, Integer>comparingByValue().reversed()).limit(limit).toList();
    }

    /**
     * @return the error messages grouped by their {@link #template}: template → the entries, the
     *         most frequent first
     */
    public List<Map.Entry<String, List<Entry>>> errorGroups(int limit) {
        Map<String, List<Entry>> groups = new LinkedHashMap<>();
        for (Entry e : entries) {
            if ("ERROR".equals(e.level()) || "FATAL".equals(e.level())) {
                String key = template(e.message()) + (e.failures().isEmpty() ? "" : " [" + e.failures().get(e.failures().size() - 1).type() + "]");
                groups.computeIfAbsent(key, k -> new ArrayList<>()).add(e);
            }
        }
        return groups.entrySet().stream().sorted(Comparator.comparing((Map.Entry<String, List<Entry>> g) -> g.getValue().size())
                .reversed()).limit(limit).toList();
    }

    /** @return a duration as {@code 1.5 s}, {@code 320 ms}, {@code 2 min 3 s}, {@code 1 h 2 min} */
    public static String format(Duration d) {
        long ms = Math.abs(d.toMillis());
        String sign = d.isNegative() ? "-" : "";
        if (ms < 1000) {
            return sign + ms + " ms";
        }
        if (ms < 60_000) {
            return sign + String.format(Locale.ROOT, "%.1f s", ms / 1000.0);
        }
        if (ms < 3_600_000) {
            return sign + (ms / 60_000) + " min " + (ms % 60_000) / 1000 + " s";
        }
        return sign + (ms / 3_600_000) + " h " + (ms % 3_600_000) / 60_000 + " min";
    }
}
