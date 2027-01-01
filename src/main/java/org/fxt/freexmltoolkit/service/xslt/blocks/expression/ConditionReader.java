package org.fxt.freexmltoolkit.service.xslt.blocks.expression;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.fxt.freexmltoolkit.service.xslt.blocks.expression.ConditionExpression.Formula;
import org.fxt.freexmltoolkit.service.xslt.blocks.expression.ConditionExpression.Group;
import org.fxt.freexmltoolkit.service.xslt.blocks.expression.ConditionExpression.Item;
import org.fxt.freexmltoolkit.service.xslt.blocks.expression.ConditionExpression.Operator;
import org.fxt.freexmltoolkit.service.xslt.blocks.expression.ConditionExpression.Row;
import org.fxt.freexmltoolkit.service.xslt.blocks.expression.ConditionExpression.Test;
import org.fxt.freexmltoolkit.service.xslt.blocks.expression.ConditionExpression.Word;
import org.fxt.freexmltoolkit.service.xslt.blocks.expression.ExpressionTokens.Kind;

/** Reads a condition into rows and one level of groups. */
final class ConditionReader {

    private static final Map<String, Operator> COMPARISONS = Map.ofEntries(Map.entry("=", Operator.IS),
            Map.entry("eq", Operator.IS), Map.entry("!=", Operator.IS_NOT), Map.entry("ne", Operator.IS_NOT),
            Map.entry(">", Operator.GREATER), Map.entry("gt", Operator.GREATER), Map.entry(">=", Operator.AT_LEAST),
            Map.entry("ge", Operator.AT_LEAST), Map.entry("<", Operator.LESS), Map.entry("lt", Operator.LESS),
            Map.entry("<=", Operator.AT_MOST), Map.entry("le", Operator.AT_MOST));
    private static final Map<String, Operator> CALLS = Map.of("contains", Operator.CONTAINS, "starts-with",
            Operator.STARTS_WITH, "ends-with", Operator.ENDS_WITH, "matches", Operator.MATCHES);

    private final ExpressionReader in;

    private ConditionReader(ExpressionReader in) {
        this.in = in;
    }

    static ConditionExpression read(String text) {
        ExpressionReader in = ExpressionReader.of(text);
        if (in == null) {
            return new ConditionExpression("", Word.ALL, List.of(new Row(new Formula(text), text, Precedence.SEQUENCE)),
                    List.of(), "");
        }
        return new ConditionReader(in).rows(0, in.size(), 0, text.length(), true);
    }

    /**
     * @param start  where the text begins, before the first token
     * @param groups whether rows can be groups
     */
    private ConditionExpression rows(int from, int to, int start, int end, boolean groups) {
        int first = from;
        int last = to;
        while (in.isBracketed(first, last)) {
            first++;
            last--;
        }
        Word word = Word.ALL;
        List<int[]> parts = List.of(new int[] {first, last});
        int operator = in.isClause(first) ? -1 : in.weakest(first, last);
        if (operator >= 0 && (in.token(operator).is("and") || in.token(operator).is("or"))) {
            List<int[]> found = in.parts(first, last, in.token(operator).text());
            if (found != null) {
                parts = found;
                word = in.token(operator).is("or") ? Word.ANY : Word.ALL;
            }
        }
        List<Row> rows = new ArrayList<>();
        List<String> gaps = new ArrayList<>();
        for (int[] part : parts) {
            if (!rows.isEmpty()) {
                gaps.add(in.text(in.token(part[0] - 2).end(), in.token(part[0]).start()));
            }
            rows.add(row(part[0], part[1], groups && parts.size() > 1));
        }
        return new ConditionExpression(in.text(start, in.token(first).start()), word, rows, gaps,
                in.text(in.token(last - 1).end(), end));
    }

    private Row row(int from, int to, boolean groups) {
        int first = from;
        int last = to;
        while (in.isBracketed(first, last)) {
            first++;
            last--;
        }
        int operator = in.isClause(first) ? -1 : in.weakest(first, last);
        String text = in.between(from, to);
        if (groups && operator >= 0 && (in.token(operator).is("and") || in.token(operator).is("or"))) {
            return new Row(new Group(rows(from, to, in.token(from).start(), in.token(to - 1).end(), false)), null, 0);
        }
        Item item = test(first, last);
        return new Row(item == null ? new Formula(text) : item, text, in.precedence(from, to));
    }

    /** @return {@code null} when the tokens are nothing a row can show */
    private Test test(int from, int to) {
        if (in.isClause(from)) {
            return null;
        }
        int operator = in.weakest(from, to);
        if (operator >= 0) {
            Operator comparison = COMPARISONS.get(in.token(operator).text());
            return comparison == null || operator == from || operator == to - 1 ? null
                    : compare(from, operator, to, comparison);
        }
        if (in.isCall(from, to)) {
            return call(from, to);
        }
        boolean nodes = in.isPath(from, to) && !in.between(from, to).equals(".");
        Operator asks = nodes && in.precedence(from, to) == Precedence.PATH ? Operator.EXISTS : Operator.HOLDS;
        return in.token(from).kind() == Kind.STRING || in.token(from).kind() == Kind.NUMBER ? null
                : new Test(in.between(from, to), asks, null);
    }

    private Test compare(int from, int operator, int to, Operator comparison) {
        String left = in.between(from, operator);
        String right = in.between(operator + 1, to);
        boolean nothing = right.equals("''") || right.equals("\"\"");
        if (nothing && comparison == Operator.IS_NOT) {
            return new Test(asText(from, operator), Operator.FILLED, null);
        }
        if (nothing && comparison == Operator.IS && in.isCall(from, operator)) {
            return new Test(asText(from, operator), Operator.EMPTY, null); // of a path only with not(): "= ''" needs an element
        }
        return new Test(left, comparison == Operator.IS && in.isLiteralList(operator + 1, to) ? Operator.ONE_OF : comparison,
                right);
    }

    /** @return what the writer puts into {@code string()}: a value that is no path */
    private String asText(int from, int to) {
        if (in.token(from).is("string") && in.isCall(from, to) && to - from > 3) {
            String value = in.between(from + 2, to - 1);
            if (!ConditionWriter.isText(value) && ExpressionReader.precedence(value) != Precedence.PATH) {
                return value;
            }
        }
        return in.between(from, to);
    }

    private Test call(int from, int to) {
        String function = in.token(from).text();
        List<int[]> arguments = to - from == 3 ? List.of() : in.parts(from + 2, to - 1, ",");
        if (arguments == null) {
            return null;
        }
        if (arguments.size() == 2 && CALLS.containsKey(function)) {
            return new Test(in.between(arguments.get(0)[0], arguments.get(0)[1]), CALLS.get(function),
                    in.between(arguments.get(1)[0], arguments.get(1)[1]));
        }
        if (arguments.size() == 1) {
            int[] argument = arguments.getFirst();
            String inner = in.between(argument[0], argument[1]);
            switch (function) {
                case "exists" -> {
                    return new Test(inner, Operator.EXISTS, null);
                }
                case "empty" -> {
                    return new Test(inner, Operator.MISSING, null);
                }
                case "not" -> {
                    return opposite(test(argument[0], argument[1]));
                }
                default -> {
                    // another function that gives true or false
                }
            }
        }
        return new Test(in.between(from, to), Operator.HOLDS, null);
    }

    private static Test opposite(Test test) {
        if (test == null || test.negated()) {
            return null;
        }
        return switch (test.operator()) {
            case EXISTS -> new Test(test.left(), Operator.MISSING, null);
            case MISSING -> new Test(test.left(), Operator.EXISTS, null);
            case EMPTY -> new Test(test.left(), Operator.FILLED, null);
            case FILLED -> new Test(test.left(), Operator.EMPTY, null);
            default -> new Test(test.left(), test.operator(), test.right(), true);
        };
    }
}
