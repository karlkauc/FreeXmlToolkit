package org.fxt.freexmltoolkit.service.xslt.blocks.expression;

import java.util.ArrayList;
import java.util.List;

/**
 * A condition as rows that are joined by one word: all of them or any of them has to hold. A row can be a group with the other
 * word. Immutable; rows that were not changed keep their text, as in {@link ValueExpression}.
 */
public final class ConditionExpression {

    /** What joins the rows. */
    public enum Word {
        ALL("and", 4), ANY("or", 3);

        final String operator;
        /** How strongly a row has to hold together to stand beside the operator without brackets. */
        final int least;

        Word(String operator, int least) {
            this.operator = operator;
            this.least = least;
        }
    }

    /** What a row asks. */
    public enum Operator {
        IS("="),
        /** {@code !=}: does not hold when there is no value. {@link #IS} negated does. */
        IS_NOT("!="),
        GREATER(">"), AT_LEAST(">="), LESS("<"), AT_MOST("<="),
        /** The right side is a list in brackets. */
        ONE_OF("="),
        CONTAINS("contains"), STARTS_WITH("starts-with"), ENDS_WITH("ends-with"), MATCHES("matches"),
        /** Nothing there, or there without content. */
        EMPTY(null),
        /** There, with content. */
        FILLED(null),
        EXISTS(null), MISSING(null),
        /** The left side is itself true or false. */
        HOLDS(null);

        final String written;

        Operator(String written) {
            this.written = written;
        }

        /** @return whether the row has a value on its right side */
        public boolean hasValue() {
            return written != null;
        }
    }

    /** A row. */
    public sealed interface Item {
    }

    /**
     * @param left    an expression, which {@link ValueExpression#read} can show as steps
     * @param right   an expression, or {@code null} without {@link Operator#hasValue}
     * @param negated whether the opposite has to hold
     */
    public record Test(String left, Operator operator, String right, boolean negated) implements Item {
        public Test {
            if (operator.hasValue() != (right != null)) {
                throw new IllegalArgumentException(operator + " with the value " + right);
            }
        }

        public Test(String left, Operator operator, String right) {
            this(left, operator, right, false);
        }
    }

    /** Rows in brackets. */
    public record Group(ConditionExpression rows) implements Item {
    }

    /** What the rows cannot show, unchanged. */
    public record Formula(String text) implements Item {
    }

    /** @param text how the row was written, or {@code null} when it is new or changed; groups know their own text */
    record Row(Item item, String text, int precedence) {
    }

    private final String lead;
    private final Word word;
    private final List<Row> rows;
    /** What stands between the rows; {@code null} where it is written anew. */
    private final List<String> gaps;
    private final String trail;

    ConditionExpression(String lead, Word word, List<Row> rows, List<String> gaps, String trail) {
        this.lead = lead;
        this.word = word;
        this.rows = List.copyOf(rows);
        this.gaps = new ArrayList<>(gaps);
        this.trail = trail;
    }

    /** Reads any text. What is no condition the rows can show is one {@link Formula}. */
    public static ConditionExpression read(String expression) {
        return ConditionReader.read(expression);
    }

    public static ConditionExpression of(Word word, Item first) {
        return new ConditionExpression("", word, List.of(fresh(first)), List.of(), "");
    }

    /** @return what joins the rows; {@link Word#ALL} for a single one */
    public Word word() {
        return word;
    }

    /** @return the rows; never empty */
    public List<Item> items() {
        return rows.stream().map(Row::item).toList();
    }

    /** @return whether a row, also one in a group, is shown as it is */
    public boolean hasFormula() {
        return rows.stream().map(Row::item).anyMatch(item -> switch (item) {
            case Formula _ -> true;
            case Group group -> group.rows().hasFormula();
            case Test test -> ValueExpression.read(test.left()).hasFormula() || test.operator() != Operator.ONE_OF
                    && test.right() != null && ValueExpression.read(test.right()).hasFormula();
        });
    }

    public String text() {
        StringBuilder text = new StringBuilder(lead);
        for (int i = 0; i < rows.size(); i++) {
            if (i > 0) {
                String gap = gaps.get(i - 1);
                text.append(gap == null ? " " + word.operator + " " : gap);
            }
            String row = written(rows.get(i));
            text.append(rows.size() > 1 && precedence(rows.get(i)) < word.least ? "(" + row + ")" : row);
        }
        return text.append(trail).toString();
    }

    public ConditionExpression withWord(Word other) {
        if (other == word) {
            return this;
        }
        List<String> written = new ArrayList<>(gaps);
        written.replaceAll(gap -> null);
        return new ConditionExpression(lead, other, rows, written, trail);
    }

    public ConditionExpression with(int index, Item item) {
        if (rows.get(index).item().equals(item)) {
            return this;
        }
        List<Row> changed = new ArrayList<>(rows);
        changed.set(index, fresh(item));
        return new ConditionExpression(lead, word, changed, gaps, trail);
    }

    /** @param index where the row stands then */
    public ConditionExpression insert(int index, Item item) {
        List<Row> changed = new ArrayList<>(rows);
        changed.add(index, fresh(item));
        List<String> between = new ArrayList<>(gaps);
        between.add(Math.min(index, gaps.size()), null);
        return new ConditionExpression(lead, word, changed, between, trail);
    }

    /** The last row cannot be removed. */
    public ConditionExpression remove(int index) {
        if (rows.size() == 1) {
            throw new IllegalStateException("a condition needs a row");
        }
        List<Row> changed = new ArrayList<>(rows);
        changed.remove(index);
        List<String> between = new ArrayList<>(gaps);
        between.remove(Math.min(index, between.size() - 1));
        return new ConditionExpression(lead, word, changed, between, trail);
    }

    private static Row fresh(Item item) {
        return new Row(item, null, 0);
    }

    private static String written(Row row) {
        return row.text() != null ? row.text() : row.item() instanceof Group group ? group.rows().text()
                : ConditionWriter.write(row.item()).text();
    }

    private static int precedence(Row row) {
        if (row.item() instanceof Group group) {
            return group.rows().precedence();
        }
        return row.text() != null ? row.precedence() : ConditionWriter.write(row.item()).precedence();
    }

    private int precedence() {
        return lead.contains("(") && trail.contains(")") ? Precedence.PRIMARY
                : rows.size() > 1 ? Precedence.of(word.operator) : precedence(rows.getFirst());
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof ConditionExpression condition && condition.text().equals(text());
    }

    @Override
    public int hashCode() {
        return text().hashCode();
    }

    @Override
    public String toString() {
        return text();
    }
}
