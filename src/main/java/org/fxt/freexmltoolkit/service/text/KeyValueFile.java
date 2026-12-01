package org.fxt.freexmltoolkit.service.text;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * A key-value text: Java {@code .properties} ({@code key=value}, {@code key: value}, {@code \\uXXXX}
 * escapes, continued lines), {@code .ini} / {@code .conf} / {@code .cfg} with {@code [sections]},
 * and {@code .env} ({@code KEY=value}, {@code export}). Comments start with {@code #} (and {@code !}
 * in properties, {@code ;} in ini). Gives the entries with the ranges of key and value, the sections,
 * and the entries whose key appears twice in its section.
 */
public final class KeyValueFile {

    /** The kinds of file. */
    public enum Kind { PROPERTIES, INI, ENV }

    /**
     * An entry.
     *
     * @param value    the value as it reads ({@code é} resolved in properties, quotes removed in env)
     * @param raw      the value as written
     * @param section  its {@code [section]}, or {@code ""}
     */
    public record Entry(String section, String key, String value, String raw, int line, int keyStart, int keyEnd,
                        int valueStart, int valueEnd) {
    }

    /** A section: its name and line. */
    public record Section(String name, int line, int start) {
    }

    private final Kind kind;
    private final List<Entry> entries = new ArrayList<>();
    private final List<Section> sections = new ArrayList<>();

    private KeyValueFile(Kind kind) {
        this.kind = kind;
    }

    /** @return the kind of a file by its name, or {@code null} for another file */
    public static Kind kindOf(Path file) {
        if (file == null || file.getFileName() == null) {
            return null;
        }
        String name = file.getFileName().toString().toLowerCase(Locale.ROOT);
        if (name.endsWith(".properties")) {
            return Kind.PROPERTIES;
        }
        if (name.endsWith(".ini") || name.endsWith(".conf") || name.endsWith(".cfg") || name.endsWith(".cnf")) {
            return Kind.INI;
        }
        if (name.equals(".env") || name.endsWith(".env") || name.startsWith(".env.")) {
            return Kind.ENV;
        }
        return null;
    }

    /** @return the entries of a text of the kind */
    public static KeyValueFile of(String text, Kind kind) {
        KeyValueFile file = new KeyValueFile(kind);
        file.read(text == null ? "" : text);
        return file;
    }

    private void read(String text) {
        String section = "";
        int offset = 0;
        int lineNumber = 0;
        String[] lines = text.split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i];
            lineNumber = i + 1;
            int lineStart = offset;
            offset += line.length() + 1;
            String content = line.endsWith("\r") ? line.substring(0, line.length() - 1) : line;
            String trimmed = content.strip();
            if (trimmed.isEmpty() || trimmed.startsWith("#") || kind == Kind.PROPERTIES && trimmed.startsWith("!")
                    || kind == Kind.INI && trimmed.startsWith(";")) {
                continue;
            }
            if (kind == Kind.INI && trimmed.startsWith("[") && trimmed.endsWith("]")) {
                section = trimmed.substring(1, trimmed.length() - 1).strip();
                sections.add(new Section(section, lineNumber, lineStart));
                continue;
            }
            int lead = content.length() - content.stripLeading().length();
            int keyStart = lineStart + lead;
            if (kind == Kind.ENV && trimmed.startsWith("export ")) {
                keyStart += 7;
                lead += 7;
            }
            int sep = -1;
            for (int k = lead; k < content.length(); k++) {
                char c = content.charAt(k);
                if (kind == Kind.PROPERTIES && c == '\\') {
                    k++;
                    continue;
                }
                if (c == '=' || c == ':' && kind != Kind.ENV) {
                    sep = k;
                    break;
                }
                if (kind == Kind.PROPERTIES && Character.isWhitespace(c)) {
                    int next = k;
                    while (next < content.length() && Character.isWhitespace(content.charAt(next))) {
                        next++;
                    }
                    sep = next < content.length() && (content.charAt(next) == '=' || content.charAt(next) == ':') ? next : k;
                    break;
                }
            }
            String key = (sep < 0 ? content.substring(lead) : content.substring(lead, sep)).strip();
            int keyEnd = keyStart + key.length();
            int valueOffset = sep < 0 ? content.length() : sep + 1;
            while (valueOffset < content.length() && (content.charAt(valueOffset) == ' ' || content.charAt(valueOffset) == '\t')) {
                valueOffset++;
            }
            StringBuilder raw = new StringBuilder(content.substring(Math.min(valueOffset, content.length())));
            int valueStart = lineStart + valueOffset;
            int valueEnd = lineStart + content.length();
            // a properties value continues on the next line after a trailing backslash
            while (kind == Kind.PROPERTIES && endsWithOddBackslashes(raw) && i + 1 < lines.length) {
                i++;
                String next = lines[i].endsWith("\r") ? lines[i].substring(0, lines[i].length() - 1) : lines[i];
                offset += lines[i].length() + 1;
                raw.setLength(raw.length() - 1);
                raw.append(next.stripLeading());
                valueEnd = offset - 1 - (lines[i].endsWith("\r") ? 1 : 0);
            }
            String value = switch (kind) {
                case PROPERTIES -> unescape(raw.toString());
                case ENV -> unquote(raw.toString().strip());
                case INI -> unquote(raw.toString().strip());
            };
            entries.add(new Entry(section, key, value, raw.toString(), lineNumber, keyStart, keyEnd, valueStart, valueEnd));
        }
    }

    private static boolean endsWithOddBackslashes(CharSequence s) {
        int n = 0;
        for (int i = s.length() - 1; i >= 0 && s.charAt(i) == '\\'; i--) {
            n++;
        }
        return n % 2 == 1;
    }

    private static String unquote(String v) {
        if (v.length() >= 2 && (v.startsWith("\"") && v.endsWith("\"") || v.startsWith("'") && v.endsWith("'"))) {
            return v.substring(1, v.length() - 1);
        }
        return v;
    }

    /** @return a properties value with its escapes resolved ({@code é}, {@code \t}, {@code \=}) */
    public static String unescape(String raw) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (c != '\\' || i + 1 >= raw.length()) {
                out.append(c);
                continue;
            }
            char n = raw.charAt(++i);
            switch (n) {
                case 't' -> out.append('\t');
                case 'n' -> out.append('\n');
                case 'r' -> out.append('\r');
                case 'f' -> out.append('\f');
                case 'u' -> {
                    if (i + 4 < raw.length() + 0 && raw.substring(i + 1, Math.min(raw.length(), i + 5)).matches("[0-9a-fA-F]{4}")) {
                        out.append((char) Integer.parseInt(raw.substring(i + 1, i + 5), 16));
                        i += 4;
                    } else {
                        out.append('u');
                    }
                }
                default -> out.append(n);
            }
        }
        return out.toString();
    }

    /** @return a value written for the kind (properties: non-ASCII kept, {@code \} and leading spaces escaped) */
    public String encode(String value) {
        return switch (kind) {
            case PROPERTIES -> value.replace("\\", "\\\\").replace("\n", "\\n").replaceFirst("^ ", "\\\\ ");
            case ENV -> value.matches(".*[\\s#\"'].*") ? "\"" + value.replace("\"", "\\\"") + "\"" : value;
            case INI -> value;
        };
    }

    public Kind kind() {
        return kind;
    }

    public List<Entry> entries() {
        return List.copyOf(entries);
    }

    public List<Section> sections() {
        return List.copyOf(sections);
    }

    /** @return the entry on a line, or {@code null} */
    public Entry entryAt(int line) {
        Entry found = null;
        for (Entry e : entries) {
            if (e.line() <= line) {
                found = e.line() == line ? e : found;
            }
        }
        return found;
    }

    /** @return the entries whose key appears more than once in its section (all but the first) */
    public List<Entry> duplicates() {
        Map<String, Integer> seen = new HashMap<>();
        List<Entry> twice = new ArrayList<>();
        for (Entry e : entries) {
            if (seen.merge(e.section() + "\u0000" + e.key(), 1, Integer::sum) > 1) {
                twice.add(e);
            }
        }
        return twice;
    }

    /** @return the other entries with the same key and section */
    public List<Entry> sameKey(Entry entry) {
        return entries.stream().filter(e -> e != entry && e.key().equals(entry.key()) && e.section().equals(entry.section())).toList();
    }
}
