package org.fxt.freexmltoolkit.service.xslt.blocks.expression;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Optional;

import org.fxt.freexmltoolkit.debugger.ExpressionCheck;
import org.fxt.freexmltoolkit.service.xslt.blocks.expression.ConditionCatalog.Choice;
import org.fxt.freexmltoolkit.service.xslt.blocks.expression.ConditionExpression.Group;
import org.fxt.freexmltoolkit.service.xslt.blocks.expression.ConditionExpression.Operator;
import org.fxt.freexmltoolkit.service.xslt.blocks.expression.ConditionExpression.Word;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class ConditionCatalogTest {

    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '`', value = {"IS | 5 | '5'", "IS | O'Neill | 'O''Neill'", "GREATER | 5 | 5",
            "GREATER | 1,5 | 1.5", "LESS | -2 | -2", "AT_LEAST | 2026-01-01 | '2026-01-01'", "ONE_OF | EUR,USD | ('EUR', 'USD')",
            "ONE_OF | `` | ('')", "CONTAINS | a, b | 'a, b'"})
    void whatIsTypedBecomesAnArgument(Operator operator, String typed, String argument) {
        assertEquals(argument, ConditionCatalog.argument(operator, typed));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '`', value = {"IS | '5' | 5", "IS | 5 | -", "IS | $max | -", "GREATER | 5 | 5",
            "GREATER | '5' | -", "GREATER | '2026-01-01' | 2026-01-01", "ONE_OF | ('EUR', 'USD') | EUR, USD",
            "ONE_OF | ('a,b', 'c') | -", "ONE_OF | (1, 2) | -", "ONE_OF | ('EUR', $x) | -"})
    void anArgumentIsShownAsTypedOnlyWhenNothingIsLost(Operator operator, String argument, String typed) {
        assertEquals(typed.equals("-") ? Optional.empty() : Optional.of(typed), ConditionCatalog.typed(operator, argument));
    }

    @Test
    void theValueStaysWhenTheOperatorChanges() {
        var is = new ConditionExpression.Test("Share", Operator.IS, "'5'");
        var greater = ConditionCatalog.change(is, new Choice(Operator.GREATER, false));
        assertEquals("5", greater.right());
        assertEquals("('5')", ConditionCatalog.change(greater, new Choice(Operator.ONE_OF, false)).right());
        assertNull(ConditionCatalog.change(is, new Choice(Operator.EMPTY, false)).right());
        assertEquals("$max", ConditionCatalog.change(new ConditionExpression.Test("Share", Operator.IS, "$max"),
                new Choice(Operator.AT_MOST, false)).right());
    }

    @Test
    void everyChoiceIsWrittenAsAValidConditionAndReadAgain() {
        for (Choice choice : ConditionCatalog.CHOICES) {
            var test = ConditionCatalog.change(new ConditionExpression.Test("Share", Operator.ONE_OF, "('a', 'b')"), choice);
            String text = ConditionExpression.of(Word.ALL, test).text();
            assertNull(ExpressionCheck.checkXPath(text), text);
            assertNull(ExpressionCheck.checkXPath(ConditionCatalog.probe(text)), text);
            if (choice.operator() != Operator.HOLDS) { // of a path that is "exists"
                assertEquals(List.of(test), ConditionExpression.read(text).items(), text);
            }
        }
    }

    @Test
    void aNewGroupUsesTheOtherWord() {
        Group group = ConditionCatalog.newGroup(Word.ALL);
        assertEquals(Word.ANY, group.rows().word());
        assertEquals("Share > 5 and (. != '' or . != '')", ConditionExpression.read("Share > 5").insert(1, group).text());
    }

    @Test
    void aListGetsAndLosesItems() {
        assertEquals("EUR, USD", ConditionCatalog.toggled("EUR", "USD"));
        assertEquals("USD", ConditionCatalog.toggled("EUR, USD", "EUR"));
        assertEquals("EUR", ConditionCatalog.toggled("", "EUR"));
    }

    @Test
    void onlyPathsAndVariablesCanBeFiltered() {
        assertTrue(StepCatalog.canBeFiltered("r/Position"));
        assertTrue(StepCatalog.canBeFiltered("$positions"));
        assertFalse(StepCatalog.canBeFiltered("a + 1"));
        assertFalse(StepCatalog.canBeFiltered("upper-case(a)"));
    }
}
