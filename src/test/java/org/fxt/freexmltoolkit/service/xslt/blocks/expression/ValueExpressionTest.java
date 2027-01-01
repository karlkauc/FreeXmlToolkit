package org.fxt.freexmltoolkit.service.xslt.blocks.expression;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.StringReader;
import java.util.List;

import javax.xml.transform.stream.StreamSource;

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
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import net.sf.saxon.s9api.Processor;
import net.sf.saxon.s9api.XPathCompiler;
import net.sf.saxon.s9api.XdmNode;

class ValueExpressionTest {

    private static List<ExpressionStep> steps(String expression) {
        ValueExpression read = ValueExpression.read(expression);
        assertEquals(expression, read.text());
        return read.steps();
    }

    @Test
    void theExampleOfTheDesign() {
        ValueExpression read = ValueExpression.read("format-number(TotalPercentage, '0,00', 'de') || ' %'");
        assertEquals(List.of(new Field("TotalPercentage"), new FormatNumber("'0,00'", "'de'"),
                new Join(List.of(), List.of("' %'"), false)), read.steps());
        assertEquals(List.of("TotalPercentage", "format-number(TotalPercentage, '0,00', 'de')",
                "format-number(TotalPercentage, '0,00', 'de') || ' %'"), read.results());
    }

    @Test
    void sources() {
        assertEquals(List.of(new Field("../Positions/Position[1]/@id")), steps("../Positions/Position[1]/@id"));
        assertEquals(List.of(new Field("$fund//Amount[@ccy = 'EUR']/text()")), steps("$fund//Amount[@ccy = 'EUR']/text()"));
        assertEquals(List.of(new Field("current-group()/Amount")), steps("current-group()/Amount"));
        assertEquals(List.of(new Field("/")), steps("/"));
        assertEquals(List.of(new Field("div/mod")), steps("div/mod"));
        assertEquals(List.of(new Variable("nav")), steps("$nav"));
        assertEquals(List.of(new Given("position")), steps("position()"));
        assertEquals(List.of(new Text("it's")), steps("'it''s'"));
        assertEquals(List.of(new ExpressionStep.Number("1.5e3")), steps("1.5e3"));
    }

    @Test
    void changes() {
        assertEquals(List.of(new Field("Position"), new Call("count", List.of())), steps("count(Position)"));
        assertEquals(List.of(new Field("NavDate"), new FormatDate("format-date", "xs:date", List.of("'[D01].[M01].[Y]'"))),
                steps("format-date(xs:date(NavDate), '[D01].[M01].[Y]')"));
        assertEquals(List.of(new Field("UniqueID"), new LookUp("'asset-by-id'", "/Name"),
                new Pick("1", false)),
                steps("key('asset-by-id', UniqueID)/Name[1]"));
        assertEquals(List.of(new Field("Name"), new ReplaceEmpty("'–'")), steps("if (Name != '') then Name else '–'"));
        assertEquals(List.of(new Field("Name"), new FirstOf(List.of("AssetDetails/*/Name", "'N/A'"))),
                steps("(Name, AssetDetails/*/Name, 'N/A')[1]"));
        assertEquals(List.of(new Variable("a"), new Calculate("-", "$b"), new Calculate("div", "$b"),
                new Calculate("*", "100")), steps("($a - $b) div $b * 100"));
        assertEquals(List.of(new Field("ISIN"), new Join(List.of("'('"), List.of("')'"), true)),
                steps("concat('(', ISIN, ')')"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "  ", "a b", "count(", "'open", "a = b", "a and b", "for $x in a return $x", "a | b", "-1", 
            "unknown(a)", "()", "(a, b)", "(: open", "a[", "a]", "if (a) then b else c", "count()", "a instance of xs:string",
            "$", "a !b", "#", "if (x) then", "position()/", "a//", "[1]", "::a", "@"})
    void whatIsNoChainIsAFormula(String expression) {
        assertEquals(List.of(new Formula(expression)), steps(expression));
    }

    @Test
    void functionsOfTheStylesheet() {
        assertEquals(List.of(new Field("@bw"), new Call("pk:fmt", List.of("()"))), steps("pk:fmt(@bw, ())"));
        assertEquals(List.of(new Variable("v"), new Call("pk:fact", List.of("'PK.000.01'"), List.of("'R000'"))),
                steps("pk:fact('PK.000.01', $v, 'R000')"));
        assertEquals(List.of(new Given("my:today")), steps("my:today()"));
        assertEquals("pk:fact('PK.000.01', $w, 'R000')",
                ValueExpression.read("pk:fact('PK.000.01', $v, 'R000')").withSource(new Variable("w")).text());
    }

    @Test
    void filtersAndPlaces() {
        assertEquals(List.of(new Variable("positions"), new Where("Share > 5"), new Call("count", List.of())),
                steps("count($positions[Share > 5])"));
        assertEquals(List.of(new Field("Fund/Position"), new Pick("1", false)), steps("Fund/Position[1]"));
        assertEquals(List.of(new Field("Fund/Position"), new Pick("1", true)), steps("(Fund/Position)[1]"));
        assertEquals(List.of(new Field("Position"), new Where("@x"), new Pick("last()", true)), steps("Position[@x][last()]"));
        assertEquals(List.of(new Formula("(a, b)"), new Pick("2", true)), steps("(a, b)[2]"));
        assertEquals(List.of(new Formula("/[a]")), steps("/[a]"));
        assertEquals(List.of(new Formula("a[]")), steps("a[]"));
    }

    @Test
    void theFirstOfAllGetsBracketsWhereItNeedsThem() {
        ValueExpression path = ValueExpression.of(new Field("Fund/Position"));
        assertEquals("(Fund/Position)[1]", path.insert(1, new Pick("1", true)).text());
        assertEquals("Fund/Position[1]", path.insert(1, new Pick("1", false)).text());
        assertEquals("(Fund/Position[Share > 5])[1]",
                path.insert(1, new Where("Share > 5")).insert(2, new Pick("1", true)).text());
        assertEquals("$p[1]", ValueExpression.of(new Variable("p")).insert(1, new Pick("1", true)).text());
        assertEquals("(Fund/Position)[1]", ValueExpression.read("$p[1]").withSource(new Field("Fund/Position")).text());
        assertEquals("(a | b)[c]", ValueExpression.read("a | b").insert(1, new Where("c")).text());
    }

    @Test
    void aFormulaCanBeTheSourceOfSteps() {
        assertEquals(List.of(new Formula("a | b"), new Call("count", List.of())), steps("count(a | b)"));
    }

    @Test
    void whiteSpaceCommentsAndBracketsStay() {
        String expression = " ( (: net :) Amount  *100 )\n div 3 ";
        ValueExpression read = ValueExpression.read(expression);
        assertEquals(expression, read.text());
        assertEquals(List.of(new Field("Amount"), new Calculate("*", "100"), new Calculate("div", "3")), read.steps());
        assertEquals(" ( (: net :) Amount  *100 )\n div 7 ".replace("\n div 7", " div 7"),
                read.with(2, new Calculate("div", "7")).text(), "only the changed step is written anew");
        assertSame(read, read.with(2, new Calculate("div", "3")));
    }

    @Test
    void bracketsAreSetWhereTheyAreNeeded() {
        ValueExpression sum = ValueExpression.read("a + b");
        assertEquals("(a + b) * 2", sum.insert(2, new Calculate("*", "2")).text());
        assertEquals("a + b - 2", sum.insert(2, new Calculate("-", "2")).text());
        assertEquals("a * 2 + b", sum.insert(1, new Calculate("*", "2")).text());
        assertEquals("(a || 'x') + b", sum.insert(1, new Join(List.of(), List.of("'x'"), false)).text());
        assertEquals("a + b || ' %'", sum.insert(2, new Join(List.of(), List.of("' %'"), false)).text());
        assertEquals("a - (b - c)", ValueExpression.read("a").insert(1, new Calculate("-", "b - c")).text());
        assertEquals("count((a, b))", ValueExpression.read("a, b").insert(1, new Call("count", List.of())).text());
        assertEquals("b * 100", ValueExpression.read("(a - b) * 100").remove(1).withSource(new Field("b")).text());
    }

    @Test
    void theRepeatedInputFollowsTheStepBeforeIt() {
        ValueExpression read = ValueExpression.read("if (Name != '') then Name else '–'");
        assertEquals("if (ISIN != '') then ISIN else '–'", read.withSource(new Field("ISIN")).text());
        assertEquals("if (string(count(Name)) != '') then count(Name) else '–'",
                read.insert(1, new Call("count", List.of())).text());
    }

    @Test
    void theFirstStepCannotBeRemoved() {
        assertThrows(IndexOutOfBoundsException.class, () -> ValueExpression.read("a + b").remove(0));
        assertThrows(IndexOutOfBoundsException.class, () -> ValueExpression.read("a").insert(3, new Calculate("+", "1")));
    }

    /** Built without reading anything, run by Saxon on untyped input, with and without a value. */
    @Test
    void whatIsWrittenRuns() throws Exception {
        ValueExpression percent = ValueExpression.of(new Field("Share")).insert(1, new ReplaceEmpty("0"))
                .insert(2, new Calculate("*", "100")).insert(3, new FormatNumber("'0.00'", null))
                .insert(4, new Join(List.of(), List.of("' %'"), false));
        assertEquals("format-number((if (Share != '') then Share else 0) * 100, '0.00') || ' %'", percent.text());
        assertEquals("12.50 %", run(percent.text(), "<p><Share>0.125</Share></p>"));
        assertEquals("0.00 %", run(percent.text(), "<p><Share/></p>"));
        assertEquals("0.00 %", run(percent.text(), "<p/>"));
        ValueExpression date = ValueExpression.of(new Field("Day"))
                .insert(1, new FormatDate("format-date", "xs:date", List.of("'[D01].[M01].[Y0001]'")))
                .insert(2, new Join(List.of(ExpressionWriter.literal("it's ")), List.of(), true));
        assertEquals("it's 31.12.2026", run(date.text(), "<p><Day>2026-12-31</Day></p>"));
        ValueExpression first = ValueExpression.of(new Field("Name")).insert(1, new FirstOf(List.of("Title", "'N/A'")));
        assertEquals("(Name, Title, 'N/A')[1]", first.text());
        assertEquals("t", run(first.text(), "<p><Title>t</Title></p>"));
        assertEquals("N/A", run(first.text(), "<p/>"));
        ValueExpression number = ValueExpression.of(new Field("Share")).insert(1, new Call("count", List.of()))
                .insert(2, new ReplaceEmpty("'none'"));
        assertEquals("1", run(number.text(), "<p><Share/></p>"));
    }

    private static String run(String expression, String xml) throws Exception {
        Processor processor = new Processor(false);
        XPathCompiler compiler = processor.newXPathCompiler();
        compiler.declareNamespace("xs", "http://www.w3.org/2001/XMLSchema");
        XdmNode document = processor.newDocumentBuilder().build(new StreamSource(new StringReader(xml)));
        return compiler.evaluateSingle(expression, document.children().iterator().next()).getStringValue();
    }
}
