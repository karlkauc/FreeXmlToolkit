package org.fxt.freexmltoolkit.service.xslt.blocks.expression;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

import org.fxt.freexmltoolkit.service.xslt.blocks.expression.BundledExpressions.Found;
import org.fxt.freexmltoolkit.service.xslt.blocks.expression.ConditionExpression.Group;
import org.fxt.freexmltoolkit.service.xslt.blocks.expression.ExpressionStep.Change;
import org.fxt.freexmltoolkit.service.xslt.blocks.expression.ExpressionStep.Source;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** What the steps do with the expressions real stylesheets have. */
class BundledExpressionsTest {

    private static List<Found> all;

    @BeforeAll
    static void find() throws Exception {
        all = BundledExpressions.all();
        assertTrue(all.size() > 3_000, "only " + all.size());
    }

    @Test
    void everyExpressionIsWrittenBackAsItWas() {
        for (Found found : all) {
            assertEquals(found.text(), ValueExpression.read(found.text()).text(), () -> found.file().toString());
        }
    }

    /** Writes every step anew, without the text it was read from: reading must not have lost or moved anything. */
    @Test
    void theStepsAloneSayTheSame() {
        List<String> different = new ArrayList<>();
        for (Found found : all) {
            ValueExpression read = ValueExpression.read(found.text());
            String again = rebuilt(read).text();
            if (!plain(again).equals(plain(found.text())) || !ValueExpression.read(again).steps().equals(read.steps())) {
                different.add(found.text() + "\n     -> " + again);
            }
        }
        assertEquals(List.of(), different);
    }

    @Test
    void aStepAddedAndRemovedLeavesTheTextAsItWas() {
        for (Found found : all) {
            ValueExpression read = ValueExpression.read(found.text());
            for (int i = 1; i <= read.steps().size(); i++) {
                assertEquals(found.text(), read.insert(i, new ExpressionStep.Calculate("*", "2")).remove(i).text());
            }
        }
    }

    /** Conditions ({@code test}) get a form of their own. */
    @Test
    void mostValuesAreStepsWithoutAFormula() {
        List<Found> values = all.stream().filter(f -> !f.where().equals("test")).toList();
        List<String> formulas = values.stream().map(Found::text).filter(t -> ValueExpression.read(t).hasFormula()).toList();
        double share = 100.0 * (values.size() - formulas.size()) / values.size();
        System.out.printf("steps without a formula: %.1f %% of %d values%n", share, values.size());
        if (Boolean.getBoolean("fxt.expressions.list")) {
            formulas.stream().collect(Collectors.groupingBy(t -> t, Collectors.counting())).entrySet().stream()
                    .sorted((a, b) -> Long.compare(b.getValue(), a.getValue()))
                    .forEach(e -> System.out.println(e.getValue() + "  " + e.getKey().replaceAll("\\s+", " ")));
        }
        assertTrue(share >= 85, "only " + share);
    }

    @Test
    void everyConditionIsWrittenBackAsItWas() {
        for (String text : conditions()) {
            ConditionExpression read = ConditionExpression.read(text);
            assertEquals(text, read.text());
            assertEquals(text, read.insert(0, new ConditionExpression.Formula("x")).remove(0).text());
            assertEquals(text, read.insert(read.items().size(), new ConditionExpression.Formula("x"))
                    .remove(read.items().size()).text());
        }
    }

    @Test
    void theRowsAloneSayTheSame() {
        for (String text : conditions()) {
            ConditionExpression read = ConditionExpression.read(text);
            ConditionExpression again = ConditionExpression.read(rebuilt(read).text());
            assertEquals(read.word(), again.word(), text);
            assertEquals(described(read), described(again), text);
        }
    }

    private static ConditionExpression rebuilt(ConditionExpression read) {
        List<ConditionExpression.Item> items = read.items().stream().map(item -> item instanceof Group group
                ? new Group(rebuilt(group.rows())) : item).toList();
        ConditionExpression built = ConditionExpression.of(read.word(), items.getFirst());
        for (int i = 1; i < items.size(); i++) {
            built = built.insert(i, items.get(i));
        }
        return built;
    }

    private static String described(ConditionExpression read) {
        return read.items().stream().map(item -> item instanceof Group group
                ? group.rows().word() + described(group.rows()) : item.toString()).toList().toString();
    }

    @Test
    void mostConditionsAreRowsWithoutAFormula() {
        List<String> conditions = conditions();
        List<String> formulas = conditions.stream().filter(t -> ConditionExpression.read(t).hasFormula()).toList();
        double share = 100.0 * (conditions.size() - formulas.size()) / conditions.size();
        System.out.printf("rows without a formula: %.1f %% of %d conditions%n", share, conditions.size());
        if (Boolean.getBoolean("fxt.expressions.list")) {
            formulas.forEach(f -> System.out.println("C  " + f.replaceAll("\\s+", " ")));
        }
        assertTrue(share >= 80, "only " + share);
    }

    /** Every {@code test} and every filter of a path. */
    private static List<String> conditions() {
        List<String> conditions = new ArrayList<>();
        for (Found found : all) {
            if (found.where().equals("test")) {
                conditions.add(found.text());
            }
            ValueExpression.read(found.text()).steps().stream().filter(ExpressionStep.Where.class::isInstance)
                    .map(s -> ((ExpressionStep.Where) s).condition()).forEach(conditions::add);
        }
        return conditions;
    }

    private static ValueExpression rebuilt(ValueExpression read) {
        List<ExpressionStep> steps = read.steps();
        ValueExpression built = ValueExpression.of((Source) steps.getFirst());
        for (int i = 1; i < steps.size(); i++) {
            built = built.insert(i, (Change) steps.get(i));
        }
        return built;
    }

    /** Without white space, comments and brackets (some are not needed), with one kind of quote. */
    private static String plain(String expression) {
        List<ExpressionTokens.Token> tokens = ExpressionTokens.of(expression);
        if (tokens == null) {
            return expression;
        }
        return tokens.stream().filter(t -> !t.is("(") && !t.is(")")).map(t -> t.kind() == ExpressionTokens.Kind.STRING
                ? ExpressionWriter.literal(t.text().substring(1, t.text().length() - 1)) : t.text())
                .collect(Collectors.joining(" "));
    }
}
