package org.fxt.freexmltoolkit.service.xslt.blocks.expression;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.fxt.freexmltoolkit.service.xslt.blocks.expression.ConditionExpression.Group;
import org.fxt.freexmltoolkit.service.xslt.blocks.expression.ConditionExpression.Operator;
import org.fxt.freexmltoolkit.service.xslt.blocks.expression.ConditionExpression.Test;
import org.fxt.freexmltoolkit.service.xslt.blocks.expression.ConditionExpression.Word;

/** What a row of a condition can ask, and the values of a row as a person types them. */
public final class ConditionCatalog {

    /** An operator, or its opposite. */
    public record Choice(Operator operator, boolean negated) {
    }

    /** What is offered; a row that was read can have another one. */
    public static final List<Choice> CHOICES = List.of(new Choice(Operator.IS, false), new Choice(Operator.IS, true),
            new Choice(Operator.GREATER, false), new Choice(Operator.AT_LEAST, false), new Choice(Operator.LESS, false),
            new Choice(Operator.AT_MOST, false), new Choice(Operator.ONE_OF, false), new Choice(Operator.ONE_OF, true),
            new Choice(Operator.CONTAINS, false), new Choice(Operator.CONTAINS, true), new Choice(Operator.STARTS_WITH, false),
            new Choice(Operator.ENDS_WITH, false), new Choice(Operator.MATCHES, false), new Choice(Operator.FILLED, false),
            new Choice(Operator.EMPTY, false), new Choice(Operator.EXISTS, false), new Choice(Operator.MISSING, false),
            new Choice(Operator.HOLDS, false), new Choice(Operator.HOLDS, true));

    private static final Pattern NUMBER = Pattern.compile("-?\\d+(\\.\\d+)?");
    private static final String LITERAL = "(?:'(?:[^']|'')*'|\"(?:[^\"]|\"\")*\")";
    private static final Pattern LIST = Pattern.compile("\\(\\s*" + LITERAL + "(?:\\s*,\\s*" + LITERAL + ")*\\s*\\)");
    private static final Pattern ITEM = Pattern.compile(LITERAL);

    private ConditionCatalog() {
    }

    /** @return a row to start with, which is already a valid condition */
    public static Test newRow() {
        return new Test(".", Operator.FILLED, null);
    }

    /** @return a group of two rows for a condition whose rows are joined by {@code around} */
    public static Group newGroup(Word around) {
        return new Group(ConditionExpression.of(around == Word.ALL ? Word.ANY : Word.ALL, newRow()).insert(1, newRow()));
    }

    /** @return the row with another operator; its value stays what the person typed */
    public static Test change(Test test, Choice choice) {
        if (!choice.operator().hasValue()) {
            return new Test(test.left(), choice.operator(), null, choice.negated());
        }
        String right = test.right() == null ? argument(choice.operator(), "")
                : typed(test.operator(), test.right()).map(t -> argument(choice.operator(), t)).orElse(test.right());
        return new Test(test.left(), choice.operator(), right, choice.negated());
    }

    /**
     * Writes what a person typed on the right side. A number is a number only where more and less are asked: as text, 10 would
     * be less than 9. Elsewhere it stays text, because comparing a number with a field that holds none is an error.
     */
    public static String argument(Operator operator, String typed) {
        return switch (operator) {
            case GREATER, AT_LEAST, LESS, AT_MOST -> {
                String number = StepCatalog.number(typed);
                yield NUMBER.matcher(number).matches() ? number : ExpressionWriter.literal(typed);
            }
            case ONE_OF -> {
                List<String> items = items(typed);
                yield items.isEmpty() ? "('')"
                        : items.stream().map(ExpressionWriter::literal).collect(Collectors.joining(", ", "(", ")"));
            }
            default -> ExpressionWriter.literal(typed);
        };
    }

    /** @return what a person would type for a right side; empty when it is an expression that has to be shown as it is */
    public static Optional<String> typed(Operator operator, String argument) {
        return switch (operator) {
            case GREATER, AT_LEAST, LESS, AT_MOST -> NUMBER.matcher(argument).matches() ? Optional.of(argument)
                    : ExpressionReader.literalValue(argument).filter(t -> !NUMBER.matcher(StepCatalog.number(t)).matches());
            case ONE_OF -> {
                if (!LIST.matcher(argument).matches()) {
                    yield Optional.empty();
                }
                Matcher matcher = ITEM.matcher(argument);
                List<String> items = matcher.results().map(r -> ExpressionReader.literalValue(r.group()).orElse("")).toList();
                String text = String.join(", ", items);
                yield items.equals(items(text)) || text.isEmpty() ? Optional.of(text) : Optional.empty();
            }
            default -> ExpressionReader.literalValue(argument);
        };
    }

    /** @return a typed list with one more item, or without it when it was there */
    public static String toggled(String typed, String item) {
        List<String> items = new java.util.ArrayList<>(items(typed));
        if (!items.remove(item)) {
            items.add(item);
        }
        return String.join(", ", items);
    }

    private static List<String> items(String typed) {
        return Arrays.stream(typed.split(",")).map(String::strip).filter(t -> !t.isEmpty()).toList();
    }

    /** @return an expression that gives {@code true} or nothing, so that the passes in which it holds can be counted */
    public static String probe(String condition) {
        return condition.isBlank() ? condition : "if (" + condition + ") then 'true' else ''";
    }
}
