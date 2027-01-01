package org.fxt.freexmltoolkit.service.xslt.blocks.expression;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.StringReader;
import java.util.List;

import javax.xml.transform.stream.StreamSource;

import org.fxt.freexmltoolkit.service.xslt.blocks.expression.ConditionExpression.Formula;
import org.fxt.freexmltoolkit.service.xslt.blocks.expression.ConditionExpression.Group;
import org.fxt.freexmltoolkit.service.xslt.blocks.expression.ConditionExpression.Item;
import org.fxt.freexmltoolkit.service.xslt.blocks.expression.ConditionExpression.Operator;
import org.fxt.freexmltoolkit.service.xslt.blocks.expression.ConditionExpression.Word;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import net.sf.saxon.s9api.Processor;
import net.sf.saxon.s9api.XdmNode;

class ConditionExpressionTest {

    private static ConditionExpression.Test row(String left, Operator operator, String right) {
        return new ConditionExpression.Test(left, operator, right);
    }

    private static Item only(String expression) {
        ConditionExpression read = ConditionExpression.read(expression);
        assertEquals(expression, read.text());
        assertEquals(1, read.items().size());
        return read.items().getFirst();
    }

    @ParameterizedTest
    @CsvSource(delimiter = ';', quoteCharacter = '#', value = {
        "@type = 'EQ'; IS; @type; 'EQ'", "@type eq 'EQ'; IS; @type; 'EQ'", "a != 'b'; IS_NOT; a; 'b'",
        "Share >= 5; AT_LEAST; Share; 5", "count(a) gt 0; GREATER; count(a); 0", "a = ('x', 'y'); ONE_OF; a; ('x', 'y')",
        "contains(Name, 'AG'); CONTAINS; Name; 'AG'", "position() mod 2 = 0; IS; position() mod 2; 0",
        "a != ''; FILLED; a;", "not(a != ''); EMPTY; a;", "a = ''; IS; a; ''", "normalize-space(a) = ''; EMPTY; normalize-space(a);",
        "Fund/Name; EXISTS; Fund/Name;", "exists($x); EXISTS; $x;", "not(a); MISSING; a;", "empty($x); MISSING; $x;",
        "$flag; HOLDS; $flag;", "my:ok(.); HOLDS; my:ok(.);", "(a = 1); IS; a; 1"})
    void tests(String expression, Operator operator, String left, String right) {
        assertEquals(row(left, operator, right), only(expression));
    }

    @Test
    void theOpposite() {
        assertEquals(new ConditionExpression.Test("a", Operator.IS, "'b'", true), only("not(a = 'b')"));
        assertEquals(new ConditionExpression.Test("$flag", Operator.HOLDS, null, true), only("not($flag)"));
        assertEquals("not(a = 'b')", ConditionExpression.of(Word.ALL,
                new ConditionExpression.Test("a", Operator.IS, "'b'", true)).text());
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "a =", "some $x in a satisfies $x = 1", "if (a) then b else c", "'x'", "(a", "a b", "a | b",
            "not(a and b)", "a, b"})
    void whatNoRowCanShowIsAFormula(String expression) {
        ConditionExpression read = ConditionExpression.read(expression);
        assertEquals(expression, read.text());
        assertTrue(read.hasFormula(), read.items().toString());
    }

    @Test
    void rowsAndGroups() {
        ConditionExpression read = ConditionExpression.read(" a = 1  and\n (b = 2 or c) and not(d)");
        assertEquals(Word.ALL, read.word());
        assertEquals(List.of(row("a", Operator.IS, "1"), new Group(ConditionExpression.read("(b = 2 or c)")),
                row("d", Operator.MISSING, null)), read.items());
        assertFalse(read.hasFormula());
        assertEquals(" a = 1  and\n (b = 2 or c) and e > 3", read.with(2, row("e", Operator.GREATER, "3")).text());
        assertEquals(" a = 1  and\n not(d)", read.remove(1).text());
        assertEquals(" a = 1 or (b = 2 or c) or not(d)", read.withWord(Word.ANY).text());
        assertTrue(ConditionExpression.read("a or (b and (c or d))").hasFormula(), "one level of groups");
    }

    @Test
    void anElementCanHaveTheNameOfAnOperator() {
        assertEquals(List.of(row("or", Operator.EXISTS, null), row("and", Operator.EXISTS, null)),
                ConditionExpression.read("or or and").items());
    }

    @Test
    void groupsGetBracketsWhenTheWordNeedsThem() {
        ConditionExpression read = ConditionExpression.read("a and b or c");
        assertEquals(Word.ANY, read.word());
        assertEquals("(a and b) and c", read.withWord(Word.ALL).text());
        Group group = new Group(ConditionExpression.read("x or y"));
        assertEquals("a and (x or y)", ConditionExpression.read("a").insert(1, group).text());
        assertEquals("x or y", ConditionExpression.of(Word.ALL, group).text());
        assertEquals("a = 1 or (x, y)", ConditionExpression.read("a = 1").withWord(Word.ANY).insert(1, new Formula("x, y")).text());
    }

    @Test
    void theLastRowStays() {
        assertThrows(IllegalStateException.class, () -> ConditionExpression.read("a").remove(0));
    }

    /** What the words promise, run by Saxon on untyped input. */
    @ParameterizedTest
    @CsvSource(delimiter = ';', quoteCharacter = '#', value = {
        // operator; left; right; <v>7</v>; <v/>; nothing
        "IS; v; 7; true; error; false", "IS; v; '7'; true; false; false", "AT_LEAST; v; '5'; true; false; false",
        "ONE_OF; v; ('7','8'); true; false; false", "CONTAINS; v; '7'; true; false; false",
        "EMPTY; v; ; false; true; true", "FILLED; v; ; true; false; false", "EXISTS; v; ; true; true; false",
        "MISSING; v; ; false; false; true", "EMPTY; count(v); ; false; false; false", "FILLED; string(v); ; true; false; false",
        "EMPTY; string(v); ; false; true; true", "EXISTS; count(v); ; true; true; true"})
    void whatIsWrittenHoldsWhenItSays(Operator operator, String left, String right, String full, String blank, String missing)
            throws Exception {
        String condition = ConditionExpression.of(Word.ALL, row(left, operator, right)).text();
        assertEquals(full, run(condition, "<p><v>7</v></p>"), condition);
        assertEquals(blank, run(condition, "<p><v/></p>"), condition);
        assertEquals(missing, run(condition, "<p/>"), condition);
        assertEquals(row(left, operator, right), ConditionExpression.read(condition).items().getFirst(), condition);
    }

    private static String run(String condition, String xml) throws Exception {
        Processor processor = new Processor(false);
        XdmNode document = processor.newDocumentBuilder().build(new StreamSource(new StringReader(xml)));
        try {
            return processor.newXPathCompiler().evaluateSingle("boolean(" + condition + ")",
                    document.children().iterator().next()).getStringValue();
        } catch (net.sf.saxon.s9api.SaxonApiException e) {
            return "error";
        }
    }
}
