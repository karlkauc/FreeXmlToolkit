package org.fxt.freexmltoolkit.service.xslt.blocks.expression;

import org.fxt.freexmltoolkit.service.xslt.blocks.expression.ConditionExpression.Formula;
import org.fxt.freexmltoolkit.service.xslt.blocks.expression.ConditionExpression.Group;
import org.fxt.freexmltoolkit.service.xslt.blocks.expression.ConditionExpression.Item;
import org.fxt.freexmltoolkit.service.xslt.blocks.expression.ConditionExpression.Test;
import org.fxt.freexmltoolkit.service.xslt.blocks.expression.ExpressionWriter.Piece;

/** Writes a row that is new or changed as XPath. */
final class ConditionWriter {

    private ConditionWriter() {
    }

    static Piece write(Item item) {
        return switch (item) {
            case Formula formula -> new Piece(formula.text(), ExpressionReader.precedence(formula.text()));
            case Group group -> new Piece("(" + group.rows().text() + ")", Precedence.PRIMARY);
            case Test test -> {
                Piece holds = holds(test);
                yield test.negated() ? call("not", holds.text()) : holds;
            }
        };
    }

    private static Piece holds(Test test) {
        Piece left = new Piece(test.left(), ExpressionReader.precedence(test.left()));
        boolean nodes = left.precedence() == Precedence.PATH;
        return switch (test.operator()) {
            case IS, IS_NOT, GREATER, AT_LEAST, LESS, AT_MOST, ONE_OF -> compare(left, test.operator().written, test.right());
            case CONTAINS, STARTS_WITH, ENDS_WITH, MATCHES -> call(test.operator().written, left.as(Precedence.SINGLE) + ", "
                    + new Piece(test.right(), ExpressionReader.precedence(test.right())).as(Precedence.SINGLE));
            case EMPTY -> nodes ? call("not", left.text() + " != ''") : compare(string(left), "=", "''");
            case FILLED -> compare(nodes ? left : string(left), "!=", "''");
            case EXISTS -> nodes ? left : call("exists", left.as(Precedence.SINGLE));
            case MISSING -> call(nodes ? "not" : "empty", left.as(Precedence.SINGLE));
            case HOLDS -> left;
        };
    }

    /** A number cannot be compared with a text. */
    private static Piece string(Piece value) {
        return isText(value.text()) ? value : call("string", value.as(Precedence.SINGLE));
    }

    static boolean isText(String value) {
        return value.startsWith("string(") || value.startsWith("normalize-space(");
    }

    private static Piece compare(Piece left, String operator, String right) {
        return new Piece(left.as(Precedence.JOIN) + " " + operator + " "
                + new Piece(right, ExpressionReader.precedence(right)).as(Precedence.JOIN), Precedence.COMPARISON);
    }

    private static Piece call(String function, String arguments) {
        return new Piece(function + "(" + arguments + ")", Precedence.PRIMARY);
    }
}
