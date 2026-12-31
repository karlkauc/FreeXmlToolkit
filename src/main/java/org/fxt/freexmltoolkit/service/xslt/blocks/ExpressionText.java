package org.fxt.freexmltoolkit.service.xslt.blocks;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.IntPredicate;

/**
 * Reads the outline of an XPath expression from its text: what stands outside brackets and string literals. It is enough to
 * label an expression, and works while the expression is still being typed.
 */
final class ExpressionText {

    private static final int LONG_PATH = 34;
    private static final int LONG_EXPRESSION = 44;

    private ExpressionText() {
    }

    /** A call {@code format-number(value, 'picture')}. */
    record Format(String value, String picture) {
    }

    /** A comparison {@code subject = 'literal'}. */
    record Comparison(String subject, String literal) {
    }

    /** @return the expression on one line; a long path loses its first steps, anything else its end */
    static String shorten(String expression) {
        String line = expression.strip().replaceAll("\\s+", " ");
        if (line.length() > LONG_PATH && topLevel(line, c -> " ,|=<>+!".indexOf(c) >= 0).isEmpty()) {
            List<Integer> slashes = topLevel(line, c -> c == '/');
            for (int slash : slashes) {
                if (slash > 0 && (line.length() - slash < LONG_PATH || slash == slashes.getLast())) {
                    line = "…" + line.substring(slash);
                    break;
                }
            }
        }
        return line.length() <= LONG_EXPRESSION ? line : line.substring(0, LONG_EXPRESSION - 1).stripTrailing() + "…";
    }

    static Optional<Format> format(String expression) {
        String call = expression.strip();
        if (!call.startsWith("format-number(") || !call.endsWith(")")) {
            return Optional.empty();
        }
        String arguments = call.substring("format-number(".length(), call.length() - 1);
        List<Integer> commas = topLevel(arguments, c -> c == ',');
        if (commas.isEmpty() || !balanced(arguments)) {
            return Optional.empty();
        }
        int end = commas.size() > 1 ? commas.get(1) : arguments.length();
        String value = arguments.substring(0, commas.getFirst()).strip();
        return literal(arguments.substring(commas.getFirst() + 1, end)).map(picture -> new Format(value, picture));
    }

    static Optional<Comparison> comparison(String expression) {
        String test = expression.strip();
        List<Integer> operators = topLevel(test, c -> "=<>!|,+".indexOf(c) >= 0);
        int start;
        int end;
        if (operators.size() == 1 && test.charAt(operators.getFirst()) == '=') {
            start = operators.getFirst();
            end = start + 1;
        } else if (operators.isEmpty() && test.contains(" eq ")) {
            start = test.lastIndexOf(" eq ");
            end = start + 4;
        } else {
            return Optional.empty();
        }
        String subject = test.substring(0, start).strip();
        if (subject.isEmpty() || !balanced(subject) || !topLevel(subject, c -> c == ' ').isEmpty()) {
            return Optional.empty(); // "a and b = 1", "a * b = 1"
        }
        String right = test.substring(end).strip();
        return literal(right).or(() -> right.matches("-?\\d+(\\.\\d+)?") ? Optional.of(right) : Optional.empty())
                .map(value -> new Comparison(subject, value));
    }

    /** @return the content when the text is exactly one string literal */
    private static Optional<String> literal(String text) {
        String literal = text.strip();
        if (literal.length() < 2 || literal.charAt(0) != '\'' && literal.charAt(0) != '"') {
            return Optional.empty();
        }
        String quote = literal.substring(0, 1);
        String content = literal.substring(1, literal.length() - 1);
        boolean whole = literal.endsWith(quote) && !content.replace(quote + quote, "").contains(quote);
        return whole ? Optional.of(content.replace(quote + quote, quote)) : Optional.empty();
    }

    /** @return the offsets of the wanted characters outside brackets and string literals */
    private static List<Integer> topLevel(String expression, IntPredicate wanted) {
        List<Integer> found = new ArrayList<>();
        int depth = 0;
        for (int i = 0; i < expression.length(); i++) {
            char c = expression.charAt(i);
            if (c == '\'' || c == '"') {
                int close = expression.indexOf(c, i + 1);
                i = close < 0 ? expression.length() : close;
            } else if ("([{".indexOf(c) >= 0) {
                depth++;
            } else if (")]}".indexOf(c) >= 0) {
                depth--;
            } else if (depth == 0 && wanted.test(c)) {
                found.add(i);
            }
        }
        return found;
    }

    /** @return whether no bracket closes before it opens and none stays open */
    private static boolean balanced(String expression) {
        int depth = 0;
        for (int i = 0; i < expression.length() && depth >= 0; i++) {
            char c = expression.charAt(i);
            if (c == '\'' || c == '"') {
                int close = expression.indexOf(c, i + 1);
                if (close < 0) {
                    return false;
                }
                i = close;
            } else if ("([{".indexOf(c) >= 0) {
                depth++;
            } else if (")]}".indexOf(c) >= 0) {
                depth--;
            }
        }
        return depth == 0;
    }
}
