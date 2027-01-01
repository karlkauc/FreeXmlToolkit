package org.fxt.freexmltoolkit.service.xslt.blocks.expression;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Set;

/** Splits an XPath expression into tokens with their places. White space and comments stand between tokens. */
final class ExpressionTokens {

    enum Kind { NAME, VARIABLE, STRING, NUMBER, OPERATOR, SYMBOL }

    /** @param match for a bracket the index of the other one, else -1 */
    record Token(Kind kind, String text, int start, int end, int match) {
        boolean is(String symbol) {
            return kind != Kind.STRING && text.equals(symbol);
        }
    }

    private static final List<String> SYMBOLS = List.of("||", "!=", "<=", ">=", "<<", ">>", "=>", "//", "::", "..", ":=");
    /** After these an operand begins, so a name or a star is none of the operators. */
    private static final Set<String> BEFORE_OPERAND = Set.of("(", "[", "{", ",", "/", "//", "::", "@", ":=", "?");
    private static final Set<String> OPERATOR_SYMBOLS = Set.of("||", "!=", "<=", ">=", "<<", ">>", "=>", "=", "<", ">", "+",
            "-", "|", "!");

    private ExpressionTokens() {
    }

    /** @return the tokens, or {@code null} when a literal, a comment or a bracket does not close or a character is unknown */
    static List<Token> of(String text) {
        List<Token> tokens = new ArrayList<>();
        Deque<Integer> open = new ArrayDeque<>();
        int at = 0;
        while (at < text.length()) {
            char c = text.charAt(at);
            if (Character.isWhitespace(c)) {
                at++;
                continue;
            }
            if (text.startsWith("(:", at)) {
                at = commentEnd(text, at);
                if (at < 0) {
                    return null;
                }
                continue;
            }
            int start = at;
            boolean operand = tokens.isEmpty() || beginsOperand(tokens.getLast());
            Kind kind;
            if (c == '"' || c == '\'') {
                at = stringEnd(text, at);
                kind = Kind.STRING;
            } else if (Character.isDigit(c) || c == '.' && at + 1 < text.length() && Character.isDigit(text.charAt(at + 1))) {
                at = numberEnd(text, at);
                kind = Kind.NUMBER;
            } else if (c == '$') {
                at = nameEnd(text, at + 1);
                kind = Kind.VARIABLE;
                at = at == start + 1 ? -1 : at;
            } else if (isNameStart(c)) {
                at = nameEnd(text, at);
                // "a div b", but also an element with the name div
                kind = operand ? Kind.NAME : Kind.OPERATOR;
            } else {
                String symbol = SYMBOLS.stream().filter(s -> text.startsWith(s, start)).findFirst().orElse(String.valueOf(c));
                if (symbol.length() == 1 && "()[]{},/@=<>+-|!*.?#:".indexOf(c) < 0) {
                    return null;
                }
                at += symbol.length();
                kind = OPERATOR_SYMBOLS.contains(symbol) || symbol.equals("*") && !operand ? Kind.OPERATOR : Kind.SYMBOL;
            }
            if (at < 0) {
                return null;
            }
            String value = text.substring(start, at);
            int match = -1;
            if (kind == Kind.SYMBOL && "([{".contains(value)) {
                open.push(tokens.size());
            } else if (kind == Kind.SYMBOL && ")]}".contains(value)) {
                if (open.isEmpty()) {
                    return null;
                }
                match = open.pop();
                Token opening = tokens.get(match);
                if ("([{".indexOf(opening.text()) != ")]}".indexOf(value)) {
                    return null;
                }
                tokens.set(match, new Token(opening.kind(), opening.text(), opening.start(), opening.end(), tokens.size()));
            }
            tokens.add(new Token(kind, value, start, at, match));
        }
        return open.isEmpty() ? tokens : null;
    }

    private static boolean beginsOperand(Token before) {
        return before.kind() == Kind.OPERATOR || before.kind() == Kind.SYMBOL && BEFORE_OPERAND.contains(before.text());
    }

    private static int commentEnd(String text, int start) {
        int depth = 0;
        for (int i = start; i + 1 < text.length(); i++) {
            if (text.startsWith("(:", i)) {
                depth++;
                i++;
            } else if (text.startsWith(":)", i)) {
                i++;
                if (--depth == 0) {
                    return i + 1;
                }
            }
        }
        return -1;
    }

    /** A doubled quote stands for one inside the literal. */
    private static int stringEnd(String text, int start) {
        char quote = text.charAt(start);
        int close = text.indexOf(quote, start + 1);
        while (close >= 0 && close + 1 < text.length() && text.charAt(close + 1) == quote) {
            close = text.indexOf(quote, close + 2);
        }
        return close < 0 ? -1 : close + 1;
    }

    private static int numberEnd(String text, int start) {
        int at = start;
        while (at < text.length() && (Character.isDigit(text.charAt(at)) || text.charAt(at) == '.')) {
            at++;
        }
        if (at < text.length() && (text.charAt(at) == 'e' || text.charAt(at) == 'E')) {
            int digits = at + 1;
            if (digits < text.length() && "+-".indexOf(text.charAt(digits)) >= 0) {
                digits++;
            }
            if (digits < text.length() && Character.isDigit(text.charAt(digits))) {
                at = digits;
                while (at < text.length() && Character.isDigit(text.charAt(at))) {
                    at++;
                }
            }
        }
        return at;
    }

    /** A name, perhaps with a prefix or {@code p:*}; the colons of an axis are not part of it. */
    private static int nameEnd(String text, int start) {
        int at = start;
        while (at < text.length()) {
            char c = text.charAt(at);
            if (c == ':' && at > start && at + 1 < text.length() && text.indexOf(':', start) == at) {
                char next = text.charAt(at + 1);
                if (next == '*') {
                    return at + 2;
                }
                if (isNameStart(next)) {
                    at++;
                    continue;
                }
                return at;
            }
            if (!Character.isLetterOrDigit(c) && "_-.·".indexOf(c) < 0) {
                return at;
            }
            at++;
        }
        return at;
    }

    private static boolean isNameStart(char c) {
        return Character.isLetter(c) || c == '_';
    }
}
