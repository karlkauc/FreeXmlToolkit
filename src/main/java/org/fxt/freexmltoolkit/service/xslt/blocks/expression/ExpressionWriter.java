package org.fxt.freexmltoolkit.service.xslt.blocks.expression;

import java.util.ArrayList;
import java.util.List;

import org.fxt.freexmltoolkit.service.xslt.blocks.expression.ExpressionStep.Calculate;
import org.fxt.freexmltoolkit.service.xslt.blocks.expression.ExpressionStep.Call;
import org.fxt.freexmltoolkit.service.xslt.blocks.expression.ExpressionStep.Change;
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
import org.fxt.freexmltoolkit.service.xslt.blocks.expression.ExpressionStep.Source;
import org.fxt.freexmltoolkit.service.xslt.blocks.expression.ExpressionStep.Text;
import org.fxt.freexmltoolkit.service.xslt.blocks.expression.ExpressionStep.Variable;
import org.fxt.freexmltoolkit.service.xslt.blocks.expression.ExpressionStep.Where;

/** Writes a step that is new or changed as XPath. */
final class ExpressionWriter {

    /** A piece of an expression and how strongly it holds together. */
    record Piece(String text, int precedence) {

        /** @return the text, in brackets where something stronger is expected */
        String as(int least) {
            return precedence >= least ? text : "(" + text + ")";
        }
    }

    private ExpressionWriter() {
    }

    /** @return the text as a literal */
    static String literal(String value) {
        return "'" + value.replace("'", "''") + "'";
    }

    static Piece source(Source source) {
        return switch (source) {
            case Variable variable -> new Piece("$" + variable.name(), Precedence.PRIMARY);
            case Text text -> new Piece(literal(text.value()), Precedence.PRIMARY);
            case ExpressionStep.Number number -> written(number.value());
            case Given given -> new Piece(given.function() + "()", Precedence.PRIMARY);
            case Field field -> written(field.path());
            case Formula formula -> written(formula.text());
        };
    }

    static Piece change(Change change, Piece input) {
        return switch (change) {
            case Call call -> {
                StringBuilder value = new StringBuilder();
                call.before().forEach(before -> value.append(argument(before)).append(", "));
                yield call(call.function(), value.append(input.as(Precedence.SINGLE)).toString(), call.after());
            }
            case Where where -> new Piece(input.as(Precedence.PATH) + "[" + where.condition() + "]", Precedence.PATH);
            case Pick pick -> new Piece((pick.ofAll() && !ExpressionReader.isOneStep(input.text()) ? input.as(Precedence.PRIMARY)
                    : input.as(Precedence.PATH)) + "[" + pick.place() + "]", Precedence.PATH);
            case FormatNumber format -> call("format-number", input.as(Precedence.SINGLE),
                    format.format() == null ? List.of(format.picture()) : List.of(format.picture(), format.format()));
            case FormatDate format -> call(format.function(), format.type() == null ? input.as(Precedence.SINGLE)
                    : format.type() + "(" + input.as(Precedence.SINGLE) + ")", format.arguments());
            case Calculate calculate -> {
                int strength = Precedence.of(calculate.operator());
                yield new Piece(input.as(strength) + " " + calculate.operator() + " "
                        + written(calculate.operand()).as(strength + 1), strength);
            }
            case Join join -> join(join, input);
            case LookUp lookUp -> new Piece("key(" + argument(lookUp.key()) + ", " + input.as(Precedence.SINGLE) + ")"
                    + lookUp.then(), lookUp.then().isEmpty() ? Precedence.PRIMARY : Precedence.PATH);
            case FirstOf first -> new Piece(call("", input.as(Precedence.SINGLE), first.others()).text() + "[1]",
                    Precedence.PATH);
            case ReplaceEmpty replace -> {
                // a number cannot be compared with '', and only a path is sure to give nodes
                String tested = input.precedence() == Precedence.PATH ? input.text()
                        : "string(" + input.as(Precedence.SINGLE) + ")";
                yield new Piece("if (" + tested + " != '') then " + input.as(Precedence.SINGLE) + " else "
                        + argument(replace.value()), Precedence.SINGLE);
            }
        };
    }

    private static Piece join(Join join, Piece input) {
        List<String> parts = new ArrayList<>();
        int least = join.concat() ? Precedence.SINGLE : Precedence.JOIN;
        join.before().forEach(part -> parts.add(written(part).as(least)));
        parts.add(input.as(least));
        join.after().forEach(part -> parts.add(written(part).as(least)));
        if (parts.size() == 1) {
            return input;
        }
        return join.concat() ? new Piece("concat(" + String.join(", ", parts) + ")", Precedence.PRIMARY)
                : new Piece(String.join(" || ", parts), Precedence.JOIN);
    }

    private static Piece call(String function, String input, List<String> arguments) {
        StringBuilder text = new StringBuilder(function).append('(').append(input);
        arguments.forEach(argument -> text.append(", ").append(argument(argument)));
        return new Piece(text.append(')').toString(), Precedence.PRIMARY);
    }

    private static String argument(String expression) {
        return written(expression).as(Precedence.SINGLE);
    }

    private static Piece written(String expression) {
        return new Piece(expression, ExpressionReader.precedence(expression));
    }
}
