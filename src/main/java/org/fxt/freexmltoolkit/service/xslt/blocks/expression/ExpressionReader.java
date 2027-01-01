package org.fxt.freexmltoolkit.service.xslt.blocks.expression;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.IntStream;

import org.fxt.freexmltoolkit.service.standards.FunctionCatalog;
import org.fxt.freexmltoolkit.service.standards.XPathVersion;
import org.fxt.freexmltoolkit.service.xslt.blocks.expression.ExpressionStep.Calculate;
import org.fxt.freexmltoolkit.service.xslt.blocks.expression.ExpressionStep.Call;
import org.fxt.freexmltoolkit.service.xslt.blocks.expression.ExpressionStep.Field;
import org.fxt.freexmltoolkit.service.xslt.blocks.expression.ExpressionStep.FirstOf;
import org.fxt.freexmltoolkit.service.xslt.blocks.expression.ExpressionStep.FormatDate;
import org.fxt.freexmltoolkit.service.xslt.blocks.expression.ExpressionStep.FormatNumber;
import org.fxt.freexmltoolkit.service.xslt.blocks.expression.ExpressionStep.Formula;
import org.fxt.freexmltoolkit.service.xslt.blocks.expression.ExpressionStep.Given;
import org.fxt.freexmltoolkit.service.xslt.blocks.expression.ExpressionStep.Join;
import org.fxt.freexmltoolkit.service.xslt.blocks.expression.ExpressionStep.LookUp;
import org.fxt.freexmltoolkit.service.xslt.blocks.expression.ExpressionStep.Pick;
import org.fxt.freexmltoolkit.service.xslt.blocks.expression.ExpressionStep.ReplaceEmpty;
import org.fxt.freexmltoolkit.service.xslt.blocks.expression.ExpressionStep.Text;
import org.fxt.freexmltoolkit.service.xslt.blocks.expression.ExpressionStep.Variable;
import org.fxt.freexmltoolkit.service.xslt.blocks.expression.ExpressionStep.Where;
import org.fxt.freexmltoolkit.service.xslt.blocks.expression.ExpressionTokens.Kind;
import org.fxt.freexmltoolkit.service.xslt.blocks.expression.ExpressionTokens.Token;
import org.fxt.freexmltoolkit.service.xslt.blocks.expression.ValueExpression.Link;
import org.fxt.freexmltoolkit.service.xslt.blocks.expression.ValueExpression.Written;

/**
 * Reads an expression from the outside in: the last step is what stands outermost. What it does not know becomes a
 * {@link Formula}, never an error.
 */
final class ExpressionReader {

    private static final Set<String> CLAUSES = Set.of("for", "let", "some", "every");
    private static final Set<String> DATE_FORMATS = Set.of("format-date", "format-dateTime", "format-time");
    private static final Set<String> KIND_TESTS = Set.of("text", "node", "comment", "processing-instruction", "element",
            "attribute", "document-node", "schema-element", "schema-attribute", "namespace-node");
    /** Functions of XSLT, which the catalogue of XPath does not have. */
    private static final Set<String> XSLT_FUNCTIONS = Set.of("format-number", "current", "generate-id", "current-group",
            "current-grouping-key", "document", "system-property", "unparsed-text", "regex-group", "unparsed-entity-uri",
            "function-available", "element-available", "copy-of", "snapshot", "accumulator-before", "accumulator-after",
            "current-output-uri", "key");

    private final String text;
    private final List<Token> tokens;

    private ExpressionReader(String text, List<Token> tokens) {
        this.text = text;
        this.tokens = tokens;
    }

    /** @return a reader of the tokens, or {@code null} when there are none or they make no sense */
    static ExpressionReader of(String text) {
        List<Token> tokens = ExpressionTokens.of(text);
        return tokens == null || tokens.isEmpty() ? null : new ExpressionReader(text, tokens);
    }

    int size() {
        return tokens.size();
    }

    Token token(int index) {
        return tokens.get(index);
    }

    String text(int start, int end) {
        return text.substring(start, end);
    }

    /** @return whether an expression is a variable or one step from the context, so that {@code [1]} means one of all */
    static boolean isOneStep(String expression) {
        ExpressionReader in = of(expression);
        return in != null && in.isOneStep(0, in.size());
    }

    /** @return the text of an expression that is one literal and nothing else */
    static Optional<String> literalValue(String expression) {
        return read(expression).steps() instanceof List<ExpressionStep> steps && steps.size() == 1
                && steps.getFirst() instanceof Text text ? Optional.of(text.value()) : Optional.empty();
    }

    static ValueExpression read(String text) {
        List<Token> tokens = ExpressionTokens.of(text);
        if (tokens == null || tokens.isEmpty()) {
            return new ValueExpression("", List.of(new Link(new Formula(text), new Written(text, "", "", Precedence.SEQUENCE))),
                    "");
        }
        int start = tokens.getFirst().start();
        int end = tokens.getLast().end();
        return new ValueExpression(text.substring(0, start), new ExpressionReader(text, tokens).chain(0, tokens.size()),
                text.substring(end));
    }

    /** @return how strongly an expression holds together; the least for one that cannot be read */
    static int precedence(String expression) {
        List<Token> tokens = ExpressionTokens.of(expression);
        return tokens == null || tokens.isEmpty() ? Precedence.SEQUENCE
                : new ExpressionReader(expression, tokens).precedence(0, tokens.size());
    }

    /** @return how strongly the input of a step has to hold together where it stands */
    static int expected(ExpressionStep step) {
        return switch (step) {
            case Calculate calculate -> Precedence.of(calculate.operator());
            case Join join when !join.concat() -> Precedence.JOIN;
            case Where _ -> Precedence.PATH;
            default -> Precedence.SINGLE;
        };
    }

    int precedence(int from, int to) {
        if (isClause(from)) {
            return Precedence.SINGLE;
        }
        int least = weakest(from, to);
        if (least >= 0) {
            return tokens.get(least).is(",") ? Precedence.SEQUENCE : Precedence.of(tokens.get(least).text());
        }
        if (tokens.get(from).is("(") && tokens.get(from).match() == to - 1 || to - from == 1
                && Set.of(Kind.VARIABLE, Kind.STRING, Kind.NUMBER).contains(tokens.get(from).kind()) || isCall(from, to)) {
            return Precedence.PRIMARY;
        }
        return isPath(from, to) ? Precedence.PATH : Precedence.OTHER;
    }

    boolean isClause(int at) {
        Token token = tokens.get(at);
        return token.kind() == Kind.NAME && at + 1 < tokens.size() && (token.text().equals("if") && tokens.get(at + 1).is("(")
                || CLAUSES.contains(token.text()) && tokens.get(at + 1).kind() == Kind.VARIABLE);
    }

    /** @return the last of the weakest operators outside brackets, or -1. A sign before an operand counts as one, too. */
    int weakest(int from, int to) {
        int found = -1;
        int strength = Integer.MAX_VALUE;
        for (int i = from; i < to; i++) {
            Token token = tokens.get(i);
            if (token.kind() == Kind.OPERATOR || token.is(",")) {
                int own = token.is(",") ? Precedence.SEQUENCE : isSign(i, from) ? Precedence.OTHER
                        : Precedence.of(token.text());
                if (own <= strength) {
                    found = i;
                    strength = own;
                }
            }
            if (token.match() > i) {
                i = token.match();
            }
        }
        return found;
    }

    private boolean isSign(int at, int from) {
        return !tokens.get(at).is(",")
                && (at == from || tokens.get(at - 1).kind() == Kind.OPERATOR || tokens.get(at - 1).is(","));
    }

    /** Reads the tokens from {@code from} up to, not with, {@code to}. */
    private List<Link> chain(int from, int to) {
        Token first = tokens.get(from);
        if (first.is("(") && first.match() == to - 1 && to - from > 2) {
            return inBrackets(from, to);
        }
        List<Link> links = null;
        if (first.is("if") && isClause(from)) {
            links = replaceEmpty(from, to);
        } else if (!isClause(from)) {
            int operator = weakest(from, to);
            if (operator >= 0) {
                links = operation(from, to, operator);
            } else if (isCall(from, to)) {
                links = call(from, to);
            } else {
                links = first.is("(") ? firstOf(from, to) : null;
                links = links != null ? links : filter(from, to);
                links = links != null ? links : lookUp(from, to, from + 1);
            }
        }
        return links != null ? links : List.of(new Link(source(from, to),
                new Written(between(from, to), "", "", precedence(from, to))));
    }

    /** The brackets belong to the last step in them. */
    private List<Link> inBrackets(int from, int to) {
        List<Link> links = new ArrayList<>(chain(from + 1, to - 1));
        if (links.getFirst().step() instanceof Formula && links.size() == 1) {
            return List.of(new Link(new Formula(between(from, to)), new Written(between(from, to), "", "", Precedence.PRIMARY)));
        }
        Link last = links.removeLast();
        Written in = last.written();
        String open = text.substring(tokens.get(from).start(), tokens.get(from + 1).start());
        String close = text.substring(tokens.get(to - 2).end(), tokens.get(to - 1).end());
        links.add(new Link(last.step(), links.isEmpty()
                ? new Written(open + in.before() + close, "", "", Precedence.PRIMARY)
                : new Written(open + in.before(), in.input(), in.after() + close, Precedence.PRIMARY)));
        return links;
    }

    private ExpressionStep source(int from, int to) {
        Token first = tokens.get(from);
        String written = between(from, to);
        if (to - from == 1) {
            switch (first.kind()) {
                case VARIABLE -> {
                    return new Variable(written.substring(1));
                }
                case NUMBER -> {
                    return new ExpressionStep.Number(written);
                }
                case STRING -> {
                    String quote = written.substring(0, 1);
                    return new Text(written.substring(1, written.length() - 1).replace(quote + quote, quote));
                }
                default -> {
                    // a path of one step
                }
            }
        }
        if (isCall(from, to) && to - from == 3 && isKnown(first.text(), 0)) {
            return new Given(first.text());
        }
        return weakest(from, to) < 0 && isPath(from, to) ? new Field(written) : new Formula(written);
    }

    private List<Link> operation(int from, int to, int operator) {
        String name = tokens.get(operator).text();
        if (operator == from || operator == to - 1 || isSign(operator, from)) {
            return null;
        }
        return switch (Precedence.of(name)) {
            case Precedence.SUM, Precedence.PRODUCT -> after(chain(from, operator), from, operator, from, to,
                    new Calculate(name, between(operator + 1, to)), Precedence.of(name));
            case Precedence.JOIN -> {
                List<int[]> parts = parts(from, to, "||");
                yield parts == null ? null : join(parts, from, to, false);
            }
            default -> null;
        };
    }

    /** The value is the first part that is no fixed text. */
    private List<Link> join(List<int[]> parts, int from, int to, boolean concat) {
        int value = IntStream.range(0, parts.size()).filter(i -> !isString(parts.get(i))).findFirst().orElse(0);
        int[] input = parts.get(value);
        Join join = new Join(parts.subList(0, value).stream().map(p -> between(p[0], p[1])).toList(),
                parts.subList(value + 1, parts.size()).stream().map(p -> between(p[0], p[1])).toList(), concat);
        return after(chain(input[0], input[1]), input[0], input[1], from, to, join,
                concat ? Precedence.PRIMARY : Precedence.JOIN);
    }

    private boolean isString(int[] part) {
        return part[1] - part[0] == 1 && tokens.get(part[0]).kind() == Kind.STRING;
    }

    /** A call and nothing else. */
    boolean isCall(int from, int to) {
        return to - from >= 3 && tokens.get(from).kind() == Kind.NAME && tokens.get(from + 1).is("(")
                && tokens.get(from + 1).match() == to - 1 && !KIND_TESTS.contains(tokens.get(from).text());
    }

    private List<Link> call(int from, int to) {
        String function = tokens.get(from).text();
        if (to - from == 3) {
            return null;
        }
        List<int[]> arguments = parts(from + 2, to - 1, ",");
        if (arguments == null || !isKnown(function, arguments.size())) {
            return null;
        }
        String name = local(function);
        if (name.equals("key")) {
            return lookUp(from, to, from + 1);
        }
        if (name.equals("concat")) {
            return join(arguments, from, to, true);
        }
        // the first argument of a function of the stylesheet is often a fixed name
        int value = name.equals(function) || function.startsWith("fn:") || isSchemaType(function) ? 0
                : IntStream.range(0, arguments.size()).filter(i -> !isString(arguments.get(i))).findFirst().orElse(0);
        int[] input = arguments.get(value);
        List<String> further = arguments.stream().skip(value + 1).map(a -> between(a[0], a[1])).toList();
        ExpressionStep step = new Call(function,
                arguments.stream().limit(value).map(a -> between(a[0], a[1])).toList(), further);
        if (function.equals("format-number") && !further.isEmpty()) {
            step = new FormatNumber(further.getFirst(), further.size() > 1 ? further.get(1) : null);
        } else if (DATE_FORMATS.contains(function) && !further.isEmpty()) {
            String type = convertedTo(input, name.substring("format-".length()));
            step = new FormatDate(function, type, further);
            if (type != null) {
                input = new int[] {input[0] + 2, input[1] - 1};
            }
        }
        return after(chain(input[0], input[1]), input[0], input[1], from, to, step, Precedence.PRIMARY);
    }

    /** @return {@code xs:date} when the argument is a call of it with one argument */
    private String convertedTo(int[] argument, String type) {
        if (!isCall(argument[0], argument[1]) || argument[1] - argument[0] == 3) {
            return null;
        }
        String function = tokens.get(argument[0]).text();
        List<int[]> arguments = parts(argument[0] + 2, argument[1] - 1, ",");
        return isSchemaType(function) && local(function).equals(type) && arguments != null && arguments.size() == 1
                ? function : null;
    }

    /** {@code key('name', value)} with a path or a filter behind it. @param open the bracket of the call */
    private List<Link> lookUp(int from, int to, int open) {
        if (open >= to || !tokens.get(from).is("key") || !tokens.get(open).is("(")) {
            return null;
        }
        int close = tokens.get(open).match();
        List<int[]> arguments = parts(open + 1, close, ",");
        if (arguments == null || arguments.size() != 2 || close + 1 < to && !isPathTail(close + 1, to)) {
            return null;
        }
        int[] input = arguments.get(1);
        String then = text.substring(tokens.get(close).end(), tokens.get(to - 1).end());
        return after(chain(input[0], input[1]), input[0], input[1], from, to,
                new LookUp(between(arguments.getFirst()[0], arguments.getFirst()[1]), then),
                then.isEmpty() ? Precedence.PRIMARY : Precedence.PATH);
    }

    /** {@code (X, other, …)[1]}. */
    private List<Link> firstOf(int from, int to) {
        int close = tokens.get(from).match();
        if (close != to - 4 || !tokens.get(to - 3).is("[") || !tokens.get(to - 2).is("1")) {
            return null;
        }
        List<int[]> parts = parts(from + 1, close, ",");
        if (parts == null || parts.size() < 2) {
            return null;
        }
        int[] input = parts.getFirst();
        return after(chain(input[0], input[1]), input[0], input[1], from, to,
                new FirstOf(parts.stream().skip(1).map(p -> between(p[0], p[1])).toList()), Precedence.PATH);
    }

    /** A condition or a place in square brackets behind a path, a call or something in brackets. */
    private List<Link> filter(int from, int to) {
        int open = tokens.get(to - 1).is("]") ? tokens.get(to - 1).match() : -1;
        if (open <= from || open == to - 2 || tokens.get(open - 1).is("/") || tokens.get(open - 1).is("//")) {
            return null;
        }
        List<Link> links = chain(from, open);
        if (links.size() == 1 && links.getFirst().step() instanceof Formula && !isBracketed(from, open)) {
            return null;
        }
        boolean place = to - open == 3 && tokens.get(open + 1).text().matches("\\d+")
                || between(open + 1, to - 1).equals("last()");
        ExpressionStep step = place
                ? new Pick(between(open + 1, to - 1), isOneStep(from, open) || !isPath(from, open) && !isLookUpPath(from, open))
                : new Where(between(open + 1, to - 1));
        return after(links, from, open, from, to, step, Precedence.PATH);
    }

    private boolean isLookUpPath(int from, int to) {
        return tokens.get(from).is("key") && !isCall(from, to);
    }

    private boolean isOneStep(int from, int to) {
        int base = to;
        while (base - 1 > from && tokens.get(base - 1).is("]")) {
            base = tokens.get(base - 1).match();
        }
        return base - from == 1 && (tokens.get(from).kind() == Kind.VARIABLE || tokens.get(from).kind() == Kind.NAME
                || tokens.get(from).is("*") || tokens.get(from).is("."));
    }

    boolean isBracketed(int from, int to) {
        return to - from > 2 && tokens.get(from).is("(") && tokens.get(from).match() == to - 1;
    }

    /** @return whether the tokens are a list of literals in brackets */
    boolean isLiteralList(int from, int to) {
        List<int[]> parts = isBracketed(from, to) ? parts(from + 1, to - 1, ",") : null;
        return parts != null && parts.stream().allMatch(p -> p[1] - p[0] == 1
                && (isString(p) || tokens.get(p[0]).kind() == Kind.NUMBER));
    }

    /** {@code if (X != '') then X else …}. */
    private List<Link> replaceEmpty(int from, int to) {
        int close = tokens.get(from + 1).match();
        int then = close + 1;
        if (then >= to || !tokens.get(then).is("then")) {
            return null;
        }
        int otherwise = -1;
        int depth = 0;
        for (int i = then + 1; i < to && otherwise < 0; i++) {
            Token token = tokens.get(i);
            if (token.match() > i) {
                i = token.match();
            } else if (token.is("if") && isClause(i)) {
                depth++;
            } else if (token.is("else") && token.kind() == Kind.OPERATOR && depth-- == 0) {
                otherwise = i;
            }
        }
        if (otherwise < 0 || otherwise == then + 1 || otherwise == to - 1 || close == from + 2) {
            return null;
        }
        String value = between(then + 1, otherwise);
        String test = between(from + 2, close).replaceAll("\\s+", " ");
        String same = value.replaceAll("\\s+", " ");
        if (!Set.of(same + " != ''", same + " != \"\"", "string(" + same + ") != ''", "normalize-space(" + same + ") != ''",
                "normalize-space(" + same + ")", "string(" + same + ")").contains(test)) {
            return null;
        }
        return after(chain(then + 1, otherwise), then + 1, otherwise, from, to,
                new ReplaceEmpty(between(otherwise + 1, to)), Precedence.SINGLE);
    }

    /** Adds a step that stands around its input. */
    private List<Link> after(List<Link> input, int inputFrom, int inputTo, int from, int to, ExpressionStep step,
            int precedence) {
        List<Link> links = new ArrayList<>(input);
        links.add(new Link(step, new Written(
                text.substring(tokens.get(from).start(), tokens.get(inputFrom).start()), between(inputFrom, inputTo),
                text.substring(tokens.get(inputTo - 1).end(), tokens.get(to - 1).end()), precedence)));
        return links;
    }

    String between(int from, int to) {
        return text.substring(tokens.get(from).start(), tokens.get(to - 1).end());
    }

    /** @return the parts between the separators outside brackets, or {@code null} when one of them is empty */
    List<int[]> parts(int from, int to, String separator) {
        List<int[]> parts = new ArrayList<>();
        int start = from;
        for (int i = from; i < to; i++) {
            Token token = tokens.get(i);
            if (token.match() > i) {
                i = token.match();
            } else if (token.is(separator) && token.kind() != Kind.NAME) {
                if (i == start) {
                    return null;
                }
                parts.add(new int[] {start, i});
                start = i + 1;
            }
        }
        if (start >= to) {
            return null;
        }
        parts.add(new int[] {start, to});
        return parts;
    }

    /** A path whose start is known: the context, the root, a variable or a function without arguments. */
    boolean isPath(int from, int to) {
        int at = from;
        Token first = tokens.get(at);
        if (first.is("/") && to - from == 1) {
            return true;
        }
        if (first.is("/") || first.is("//")) {
            return isSteps(at + 1, to);
        }
        if (first.kind() == Kind.VARIABLE) {
            return isPathTail(at + 1, to);
        }
        if (at + 2 < to && first.kind() == Kind.NAME && tokens.get(at + 1).is("(") && tokens.get(at + 1).match() == at + 2
                && isKnown(first.text(), 0) && !KIND_TESTS.contains(first.text())) {
            return at + 3 < to && isPathTail(at + 3, to);
        }
        return isSteps(at, to);
    }

    /** Filters, then perhaps a slash and further steps. */
    private boolean isPathTail(int from, int to) {
        int at = filters(from, to);
        return at == to || at > 0 && (tokens.get(at).is("/") || tokens.get(at).is("//")) && isSteps(at + 1, to);
    }

    private int filters(int from, int to) {
        int at = from;
        while (at < to && tokens.get(at).is("[")) {
            int close = tokens.get(at).match();
            if (close == at + 1) {
                return -1;
            }
            at = close + 1;
        }
        return at;
    }

    private boolean isSteps(int from, int to) {
        int at = step(from, to);
        return at > 0 && isPathTail(at, to);
    }

    /** @return the place behind one step without its filters, or -1 */
    private int step(int from, int to) {
        if (from >= to) {
            return -1;
        }
        int at = from;
        if (tokens.get(at).is(".") || tokens.get(at).is("..")) {
            return at + 1;
        }
        if (tokens.get(at).is("@")) {
            at++;
        } else if (at + 1 < to && tokens.get(at).kind() == Kind.NAME && tokens.get(at + 1).is("::")) {
            at += 2;
        }
        if (at >= to) {
            return -1;
        }
        if (tokens.get(at).is("*") && tokens.get(at).kind() == Kind.SYMBOL) {
            return at + 1;
        }
        if (tokens.get(at).kind() != Kind.NAME) {
            return -1;
        }
        if (at + 1 < to && tokens.get(at + 1).is("(")) {
            return KIND_TESTS.contains(tokens.get(at).text()) ? tokens.get(at + 1).match() + 1 : -1;
        }
        return at + 1;
    }

    private static boolean isKnown(String function, int arguments) {
        if (isSchemaType(function)) {
            return arguments == 1;
        }
        if (function.contains(":") && !function.startsWith("fn:")) {
            return true; // of the stylesheet
        }
        String name = local(function);
        return (XSLT_FUNCTIONS.contains(name) || FunctionCatalog.exists(XPathVersion.V3_1, name, arguments));
    }

    private static boolean isSchemaType(String function) {
        return function.startsWith("xs:") || function.startsWith("xsd:");
    }

    private static String local(String function) {
        return function.substring(function.indexOf(':') + 1);
    }
}
