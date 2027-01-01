package org.fxt.freexmltoolkit.service.xslt.blocks.expression;

import java.util.List;

/**
 * One step of a {@link ValueExpression}. The first step is a {@link Source}, every other one changes the value before it.
 * Arguments are XPath source ({@code '0,00'}, {@code $factor}), so nothing is lost that is no plain text.
 */
public sealed interface ExpressionStep {

    /** What a chain begins with. */
    sealed interface Source extends ExpressionStep {
    }

    /** What changes the value before it. */
    sealed interface Change extends ExpressionStep {
    }

    /** A path, perhaps with filters, as it is written. */
    record Field(String path) implements Source {
    }

    /** @param name without the dollar sign */
    record Variable(String name) implements Source {
    }

    /** A fixed text. */
    record Text(String value) implements Source {
    }

    /** A fixed number as it is written. */
    record Number(String value) implements Source {
    }

    /** A function without arguments, such as {@code position()}. */
    record Given(String function) implements Source {
    }

    /** Anything the steps cannot show, unchanged. */
    record Formula(String text) implements Source {
    }

    /**
     * A function that gets the value as its first argument.
     *
     * @param arguments the further ones
     */
    record Call(String function, List<String> arguments) implements Change {
        public Call {
            arguments = List.copyOf(arguments);
        }
    }

    /** @param format the name of a decimal format, or {@code null} for the default one */
    record FormatNumber(String picture, String format) implements Change {
    }

    /**
     * @param function  {@code format-date}, {@code format-dateTime} or {@code format-time}
     * @param type      the type the value is converted to first, such as {@code xs:date}, or {@code null}
     * @param arguments the picture, then language, calendar and place if given
     */
    record FormatDate(String function, String type, List<String> arguments) implements Change {
        public FormatDate {
            arguments = List.copyOf(arguments);
        }
    }

    /** @param operator {@code +}, {@code -}, {@code *}, {@code div}, {@code idiv} or {@code mod} */
    record Calculate(String operator, String operand) implements Change {
    }

    /**
     * What is put before and after the value.
     *
     * @param concat written with {@code concat()}, which XPath 1.0 and 2.0 know, and not with {@code ||}
     */
    record Join(List<String> before, List<String> after, boolean concat) implements Change {
        public Join {
            before = List.copyOf(before);
            after = List.copyOf(after);
        }
    }

    /**
     * The value is looked up with {@code key()}.
     *
     * @param key  the name of the key, as an expression
     * @param then what follows the call, such as {@code /Name}; may be empty
     */
    record LookUp(String key, String then) implements Change {
    }

    /**
     * {@code (X, other, 'N/A')[1]}: the value, or the first of the others that is there. An element without content is there.
     *
     * @param others at least one
     */
    record FirstOf(List<String> others) implements Change {
        public FirstOf {
            others = List.copyOf(others);
        }
    }

    /** @param value what stands for an empty value */
    record ReplaceEmpty(String value) implements Change {
    }
}
