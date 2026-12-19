package org.fxt.freexmltoolkit.controls.v2.xmleditor.view;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Predicate;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

import org.fxt.freexmltoolkit.i18n.I18n;

/**
 * One cell of a table's filter row: the text the user typed, parsed once into a test of a cell value.
 *
 * <table>
 *   <caption>Syntax</caption>
 *   <tr><td>{@code abc}</td><td>contains, case-insensitive</td></tr>
 *   <tr><td>{@code *abc*}, {@code a?c}</td><td>wildcards over the whole value</td></tr>
 *   <tr><td>{@code =abc}, {@code <>abc}, {@code !=abc}</td><td>equal / not equal (wildcards allowed)</td></tr>
 *   <tr><td>{@code > 10}, {@code >= 10}, {@code < 10}, {@code <= 10}</td><td>number, else date, else text</td></tr>
 *   <tr><td>{@code 10..20}</td><td>inclusive range</td></tr>
 *   <tr><td>{@code =}, {@code <>}</td><td>empty / not empty</td></tr>
 *   <tr><td>{@code a | b}</td><td>either condition</td></tr>
 *   <tr><td>{@code /regex/}</td><td>regular expression (found anywhere)</td></tr>
 *   <tr><td>{@code !…}</td><td>the opposite of the condition</td></tr>
 * </table>
 *
 * <p>Pure and immutable: built on the FX thread, tested from any thread (large tables filter in parallel).
 */
public final class ColumnFilter {

    private final String text;
    private final Predicate<String> test;
    private final String error;

    private ColumnFilter(String text, Predicate<String> test, String error) {
        this.text = text;
        this.test = test;
        this.error = error;
    }

    /** @return the filter for the typed text; a blank text matches everything */
    public static ColumnFilter parse(String text) {
        String source = text == null ? "" : text.strip();
        if (source.isEmpty()) {
            return new ColumnFilter("", value -> true, null);
        }
        try {
            List<Predicate<String>> alternatives = new ArrayList<>();
            for (String part : splitAlternatives(source)) {
                alternatives.add(condition(part.strip()));
            }
            Predicate<String> any = alternatives.size() == 1 ? alternatives.getFirst()
                    : value -> alternatives.stream().anyMatch(p -> p.test(value));
            return new ColumnFilter(source, any, null);
        } catch (IllegalArgumentException e) {
            // an input that cannot be read filters nothing: the cell shows the message instead
            return new ColumnFilter(source, value -> true, e.getMessage());
        }
    }

    /** @return the text as typed (stripped) */
    public String text() {
        return text;
    }

    /** @return whether the filter hides anything (a non-blank, valid text) */
    public boolean isActive() {
        return !text.isEmpty() && error == null;
    }

    /** @return why the text cannot be used, or {@code null} */
    public String error() {
        return error;
    }

    /** @return whether a cell with this value is kept */
    public boolean test(String value) {
        return test.test(value == null ? "" : value);
    }

    // ---- parsing ---------------------------------------------------------------------------------

    /** Splits at {@code |} outside a {@code /regex/} (a regex may contain {@code |} itself). */
    private static List<String> splitAlternatives(String source) {
        List<String> parts = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean inRegex = false;
        for (int i = 0; i < source.length(); i++) {
            char c = source.charAt(i);
            String before = current.toString().strip();
            if (c == '/' && (before.isEmpty() || before.equals("!") || inRegex)) {
                inRegex = !inRegex;
            }
            if (c == '|' && !inRegex) {
                parts.add(current.toString());
                current.setLength(0);
            } else {
                current.append(c);
            }
        }
        parts.add(current.toString());
        if (parts.stream().anyMatch(p -> p.isBlank())) {
            throw new IllegalArgumentException(I18n.t("ColumnFilter.empty-alternative"));
        }
        return parts;
    }

    private static Predicate<String> condition(String part) {
        if (part.startsWith("!") && !part.startsWith("!=")) {
            Predicate<String> inner = condition(part.substring(1).strip());
            return inner.negate();
        }
        if (part.length() >= 2 && part.startsWith("/") && part.endsWith("/")) {
            try {
                Pattern regex = Pattern.compile(part.substring(1, part.length() - 1), Pattern.CASE_INSENSITIVE);
                return value -> regex.matcher(value).find();
            } catch (PatternSyntaxException e) {
                throw new IllegalArgumentException(I18n.t("ColumnFilter.bad-regex", e.getDescription()), e);
            }
        }
        for (String op : new String[] {">=", "<=", "<>", "!=", ">", "<", "="}) {
            if (part.startsWith(op)) {
                return comparison(op, part.substring(op.length()).strip());
            }
        }
        int range = part.indexOf("..");
        if (range > 0 && range < part.length() - 2) {
            return range(part.substring(0, range).strip(), part.substring(range + 2).strip());
        }
        if (part.indexOf('*') >= 0 || part.indexOf('?') >= 0) {
            Pattern wildcard = wildcard(part);
            return value -> wildcard.matcher(value.strip()).matches();
        }
        String needle = part.toLowerCase(Locale.ROOT);
        return value -> value.toLowerCase(Locale.ROOT).contains(needle);
    }

    private static Predicate<String> comparison(String op, String operand) {
        switch (op) {
            case "=" -> {
                if (operand.isEmpty()) {
                    return String::isBlank;
                }
                return equality(operand);
            }
            case "<>", "!=" -> {
                if (operand.isEmpty()) {
                    return value -> !value.isBlank();
                }
                return equality(operand).negate();
            }
            default -> {
                if (operand.isEmpty()) {
                    throw new IllegalArgumentException(I18n.t("ColumnFilter.missing-operand", op));
                }
                Operand bound = Operand.of(operand);
                return value -> {
                    if (value.isBlank()) {
                        return false; // an empty cell is neither above nor below a value
                    }
                    Integer cmp = bound.compareTo(value);
                    if (cmp == null) {
                        return false; // "> 10" says nothing about a text cell
                    }
                    return switch (op) {
                        case ">" -> cmp > 0;
                        case ">=" -> cmp >= 0;
                        case "<" -> cmp < 0;
                        default -> cmp <= 0;
                    };
                };
            }
        }
    }

    /** Equal: wildcards over the whole value, else the same number / date / text (case-insensitive). */
    private static Predicate<String> equality(String operand) {
        if (operand.indexOf('*') >= 0 || operand.indexOf('?') >= 0) {
            Pattern wildcard = wildcard(operand);
            return value -> wildcard.matcher(value.strip()).matches();
        }
        Operand expected = Operand.of(operand);
        return value -> {
            Integer cmp = value.isBlank() ? null : expected.compareTo(value);
            return cmp != null && cmp == 0;
        };
    }

    private static Predicate<String> range(String from, String to) {
        Operand low = Operand.of(from);
        Operand high = Operand.of(to);
        return value -> {
            Integer above = value.isBlank() ? null : low.compareTo(value);
            Integer below = above == null ? null : high.compareTo(value);
            return below != null && above >= 0 && below <= 0;
        };
    }

    private static Pattern wildcard(String glob) {
        StringBuilder regex = new StringBuilder();
        StringBuilder literal = new StringBuilder();
        for (char c : glob.toCharArray()) {
            if (c == '*' || c == '?') {
                if (!literal.isEmpty()) {
                    regex.append(Pattern.quote(literal.toString()));
                    literal.setLength(0);
                }
                regex.append(c == '*' ? ".*" : ".");
            } else {
                literal.append(c);
            }
        }
        if (!literal.isEmpty()) {
            regex.append(Pattern.quote(literal.toString()));
        }
        return Pattern.compile(regex.toString(), Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
    }

    /**
     * A comparison operand, read once: a number, a date or a text. A cell compares as number when both
     * are numbers, as date when both are dates; a text operand compares as text (case-insensitive). A
     * number or date operand and a cell that is neither do not compare.
     */
    private record Operand(String text, BigDecimal number, LocalDate date) {

        static Operand of(String text) {
            return new Operand(text, ColumnFilter.number(text), GridColumnSort.parseDate(text));
        }

        /**
         * @return how the cell value compares to this operand ({@code > 0}: the value is greater), or
         *         {@code null} when they do not compare
         */
        Integer compareTo(String value) {
            String v = value.strip();
            if (number != null) {
                BigDecimal n = ColumnFilter.number(v);
                if (n != null) {
                    return n.compareTo(number);
                }
            }
            if (date != null) {
                LocalDate d = GridColumnSort.parseDate(v);
                if (d != null) {
                    return d.compareTo(date);
                }
            }
            return number != null || date != null ? null : v.compareToIgnoreCase(text);
        }
    }

    /**
     * @return the text as a number, or {@code null}: {@code 1234.5}, {@code -3}, {@code 1e3}, with
     *         grouping {@code 1,234.5} / {@code 1.234,5} / {@code 1 234,5} and a decimal comma {@code 10,5}
     */
    static BigDecimal number(String text) {
        String t = text.strip().replace(" ", "").replace(" ", "").replace("'", "");
        if (t.isEmpty() || t.length() > 60) {
            return null;
        }
        int comma = t.lastIndexOf(',');
        int dot = t.lastIndexOf('.');
        if (comma >= 0 && dot >= 0) {
            // the later one is the decimal separator, the other groups
            t = comma > dot ? t.replace(".", "").replace(',', '.') : t.replace(",", "");
        } else if (comma >= 0) {
            boolean grouping = t.indexOf(',') != comma || t.length() - comma - 1 == 3 && t.indexOf(',') > 0
                    && t.substring(0, t.indexOf(',')).replaceFirst("^[+-]", "").length() <= 3;
            t = grouping ? t.replace(",", "") : t.replace(',', '.');
        }
        if (!t.matches("[+-]?(\\d+(\\.\\d*)?|\\.\\d+)([eE][+-]?\\d+)?")) {
            return null;
        }
        try {
            return new BigDecimal(t.startsWith("+") ? t.substring(1) : t);
        } catch (NumberFormatException | ArithmeticException e) {
            return null;
        }
    }
}
