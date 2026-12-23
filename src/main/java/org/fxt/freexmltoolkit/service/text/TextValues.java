package org.fxt.freexmltoolkit.service.text;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.fxt.freexmltoolkit.service.finance.FinancialIdentifiers;

/**
 * Values recognised in a plain text: web addresses, e-mail addresses, file paths, financial
 * identifiers (ISIN, LEI, IBAN, BIC - with their check digit checked), UUIDs, dates, numbers and
 * colour codes. {@link #at} gives the one at an offset, {@link #all} every one of a text.
 */
public final class TextValues {

    /**
     * A value.
     *
     * @param kind    {@code url}, {@code email}, {@code path}, {@code isin}, {@code lei}, {@code iban}, {@code bic},
     *                {@code uuid}, {@code date}, {@code number}, {@code color}
     * @param problem why it is not valid (a wrong check digit, a date that does not exist), or {@code null}
     */
    public record Value(String kind, String text, int start, int end, String problem) {
    }

    private record Rule(String kind, Pattern pattern) {
    }

    private static final List<Rule> RULES = List.of(
            new Rule("url", Pattern.compile("\\b(?:https?|ftp|file)://[^\\s<>\"')\\]]+")),
            new Rule("email", Pattern.compile("\\b[\\w.+-]+@[\\w-]+(?:\\.[\\w-]+)+\\b")),
            new Rule("path", Pattern.compile("(?<![\\w/])(?:[A-Za-z]:\\\\[^\\s<>\"|?*]+|~?/[\\w.-]+(?:/[\\w.-]+)+|\\.{1,2}/[\\w.-]+(?:/[\\w.-]+)*)")),
            new Rule("uuid", Pattern.compile("\\b[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}\\b")),
            new Rule("iban", Pattern.compile("\\b[A-Z]{2}\\d{2}(?: ?[A-Z0-9]{4}){3,7}(?: ?[A-Z0-9]{1,4})?\\b")),
            new Rule("lei", Pattern.compile("\\b[A-Z0-9]{18}\\d{2}\\b")),
            new Rule("isin", Pattern.compile("\\b[A-Z]{2}[A-Z0-9]{9}\\d\\b")),
            new Rule("date", Pattern.compile("\\b(?:\\d{4}-\\d{2}-\\d{2}(?:[T ]\\d{2}:\\d{2}(?::\\d{2}(?:\\.\\d+)?)?(?:Z|[+-]\\d{2}:?\\d{2})?)?|\\d{1,2}\\.\\d{1,2}\\.\\d{4})\\b")),
            new Rule("color", Pattern.compile("(?<![\\w&])#(?:[0-9a-fA-F]{6}|[0-9a-fA-F]{3})\\b")),
            new Rule("bic", Pattern.compile("\\b[A-Z]{4}[A-Z]{2}[A-Z0-9]{2}(?:[A-Z0-9]{3})?\\b")),
            new Rule("number", Pattern.compile("(?<![\\w.])[-+]?\\d{1,3}(?:[,.' ]\\d{3})*(?:[.,]\\d+)?(?![\\w])|(?<![\\w.])[-+]?\\d+(?:[.,]\\d+)?(?![\\w])")));

    /** ISO country codes plus the ISIN prefixes that are none (XS international, EU, QS, QT). */
    private static final java.util.Set<String> COUNTRIES = new java.util.HashSet<>(
            java.util.Set.of(java.util.Locale.getISOCountries()));

    static {
        COUNTRIES.addAll(List.of("XS", "EU", "QS", "QT"));
    }

    private TextValues() {
    }

    /** @return every value of a text, earlier rules first where values overlap */
    public static List<Value> all(String text) {
        List<Value> values = new ArrayList<>();
        boolean[] taken = new boolean[text.length() + 1];
        for (Rule rule : RULES) {
            Matcher m = rule.pattern().matcher(text);
            while (m.find()) {
                if (taken[m.start()] || taken[Math.max(m.start(), m.end() - 1)]) {
                    continue;
                }
                String value = m.group();
                if (rule.kind().equals("bic") && !looksLikeBic(value)) {
                    continue;
                }
                if (rule.kind().equals("isin") && !(COUNTRIES.contains(value.substring(0, 2))
                        && !value.substring(2, 11).matches(".*[A-Z]{4}.*"))) {
                    continue; // a word in capitals that ends with a digit
                }
                if (rule.kind().equals("lei") && value.chars().filter(Character::isLetter).count() < 2) {
                    continue;
                }
                values.add(new Value(rule.kind(), value, m.start(), m.end(), problem(rule.kind(), value)));
                for (int i = m.start(); i < m.end(); i++) {
                    taken[i] = true;
                }
            }
        }
        values.sort(java.util.Comparator.comparingInt(Value::start));
        return values;
    }

    /** @return the value at an offset, or {@code null} */
    public static Value at(String text, int offset) {
        int from = Math.max(0, text.lastIndexOf('\n', Math.max(0, offset - 1)) + 1);
        int to = text.indexOf('\n', offset);
        String line = text.substring(from, to < 0 ? text.length() : to);
        for (Value v : all(line)) {
            if (offset >= from + v.start() && offset <= from + v.end()) {
                return new Value(v.kind(), v.text(), from + v.start(), from + v.end(), v.problem());
            }
        }
        return null;
    }

    /** A BIC has a known country and is not a common word in capitals. */
    private static boolean looksLikeBic(String value) {
        return FinancialIdentifiers.checkBic(value) == null && value.chars().anyMatch(Character::isDigit);
    }

    private static String problem(String kind, String value) {
        return switch (kind) {
            case "isin" -> FinancialIdentifiers.checkIsin(value);
            case "lei" -> FinancialIdentifiers.checkLei(value);
            case "iban" -> FinancialIdentifiers.checkIban(value);
            case "date" -> dateProblem(value);
            default -> null;
        };
    }

    private static String dateProblem(String value) {
        try {
            if (value.matches("\\d{4}-\\d{2}-\\d{2}.*")) {
                java.time.LocalDate.parse(value.substring(0, 10), java.time.format.DateTimeFormatter.ofPattern("uuuu-MM-dd")
                        .withResolverStyle(java.time.format.ResolverStyle.STRICT));
            } else {
                java.time.LocalDate.parse(value, java.time.format.DateTimeFormatter.ofPattern("d.M.uuuu")
                        .withResolverStyle(java.time.format.ResolverStyle.STRICT));
            }
            return null;
        } catch (java.time.format.DateTimeParseException e) {
            return org.fxt.freexmltoolkit.i18n.I18n.t("TextLint.no-date", value);
        }
    }

    /**
     * @return the file a path value names (relative to {@code baseDir}, {@code ~} as the home folder),
     *         or {@code null}
     */
    public static Path file(String value, Path baseDir) {
        Path file = locate(value, baseDir);
        return file == null || org.fxt.freexmltoolkit.util.LocalUris.isLocalPath(file.toString()) ? file : null;
    }

    private static Path locate(String value, Path baseDir) {
        try {
            String v = value;
            if (v.startsWith("file://")) {
                return Path.of(java.net.URI.create(v));
            }
            if (v.startsWith("~/")) {
                return Path.of(System.getProperty("user.home")).resolve(v.substring(2));
            }
            if (v.matches("[A-Za-z]:\\\\.*")) {
                return java.io.File.separatorChar == '\\' ? Path.of(v) : null;
            }
            Path path = Path.of(v);
            return path.isAbsolute() ? path : baseDir == null ? null : baseDir.resolve(path).normalize();
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** @return whether a path value names a file that exists */
    public static boolean exists(String value, Path baseDir) {
        Path file = file(value, baseDir);
        return file != null && Files.exists(file);
    }
}
