package org.fxt.freexmltoolkit.service.xslt.blocks.expression;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.fxt.freexmltoolkit.service.XsltTransformationEngine.OutputFormat;
import org.fxt.freexmltoolkit.service.xslt.blocks.XsltBlock;
import org.fxt.freexmltoolkit.service.xslt.blocks.XsltBlockParser;
import org.fxt.freexmltoolkit.service.xslt.blocks.XsltBlockTree;
import org.fxt.freexmltoolkit.service.xslt.blocks.expression.ExpressionStep.Call;
import org.fxt.freexmltoolkit.service.xslt.blocks.expression.ExpressionStep.Field;
import org.fxt.freexmltoolkit.service.xslt.blocks.expression.StepCatalog.Offer;
import org.fxt.freexmltoolkit.service.xslt.blocks.values.ExampleValueRunner;
import org.fxt.freexmltoolkit.service.xslt.blocks.values.StepValues;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** Every step that is offered works as it is added, without anything typed. */
class StepCatalogTest {

    private static final String XSLT = """
            <xsl:stylesheet xmlns:xsl="http://www.w3.org/1999/XSL/Transform" xmlns:xs="http://www.w3.org/2001/XMLSchema"
                            xmlns:my="urn:my" version="%s">
              <xsl:key name="by-id" match="Asset" use="Id"/>
              <xsl:param name="unit" select="'EUR'"/>
              <xsl:template match="/">
                <xsl:variable name="outside" select="1"/>
                <xsl:for-each select="r/Position">
                  <xsl:variable name="near" select="2"/>
                  <td><xsl:value-of select="Share"/></td>
                  <xsl:variable name="later" select="3"/>
                </xsl:for-each>
              </xsl:template>
              <xsl:variable name="unit-2" select="4"/>
              <xsl:function name="my:name"><xsl:param name="id"/><xsl:param name="language"/>
                <xsl:sequence select="$id"/></xsl:function>
            </xsl:stylesheet>
            """;
    private static final String XML = "<r><Position><Share>0.125</Share><Day>2026-12-31</Day><Time>2026-12-31T08:30:00</Time>"
            + "<Id>a</Id></Position><Asset><Id>a</Id><Name>Bond</Name></Asset></r>";

    private static XsltBlockTree tree(String version) {
        return XsltBlockParser.parse(XSLT.formatted(version));
    }

    private static XsltBlock value(XsltBlockTree tree) {
        return tree.blockAt(tree.text().indexOf("<xsl:value-of")).orElseThrow();
    }

    @Test
    void onlyWhatIsVisibleIsOffered() {
        XsltBlockTree tree = tree("3.0");
        ExpressionScope scope = ExpressionScope.of(tree, value(tree));
        assertEquals(List.of("near", "outside", "unit-2", "unit"), scope.variables());
        assertEquals(List.of("by-id"), scope.keys());
        assertEquals(List.of(new ExpressionScope.Function("my:name", List.of("id", "language"))), scope.functions());
        assertEquals("xs", scope.schemaPrefix());
        assertTrue(ExpressionScope.of(tree("1.0"), value(tree("1.0"))).version1());
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            COUNT         | Share | 1
            SUM           | Share | 0.125
            AVERAGE       | Share | 0.125
            SMALLEST      | Share | 0.125
            LARGEST       | Share | 0.125
            FIRST         | Share | 0.125
            FORMAT_NUMBER | Share | 0,12
            JOIN          | Share | '0.125 '
            REPLACE_EMPTY | Share | 0.125
            REPLACE_EMPTY | Other | –
            CALCULATE     | Share | 12.5
            FORMAT_DATE   | Day   | 31.12.2026
            FORMAT_DATE   | Time  | 31.12.2026 08:30
            LOOK_UP       | Id    | aBond
            FIRST_OF      | Other | –
            UPPER_CASE    | Id    | A
            LOWER_CASE    | Id    | a
            TRIM          | Id    | a
            PART_OF_TEXT  | Day   | 2026-12-31
            REPLACE       | Id    | a
            """)
    void everyStepWorksAsItIsAdded(Offer offer, String field, String expected) {
        for (String version : List.of("3.0", "1.0")) {
            XsltBlockTree tree = tree(version);
            XsltBlock block = value(tree);
            ExpressionScope scope = ExpressionScope.of(tree, block);
            DecimalFormats formats = DecimalFormats.of(tree);
            String example = field.equals("Time") ? "2026-12-31T08:30:00" : "2026-12-31";
            ValueExpression value = ValueExpression.of(new Field(field))
                    .insert(1, StepCatalog.create(offer, scope, example, formats, true));
            DecimalFormats.Format german = formats.with(',', '.');
            if (offer == Offer.FORMAT_NUMBER) {
                tree = XsltBlockParser.parse(formats.declare(org.fxt.freexmltoolkit.service.xslt.blocks.XsltBlockEdits
                        .setAttribute(tree, block, "select", field), List.of(german)).plan().applyTo(tree.text()));
                block = value(tree);
            }
            StepValues values = ExampleValueRunner.runSteps(new ExampleValueRunner.Request(tree, null, XML, null, Map.of(),
                    OutputFormat.XML), block, value.results(), () -> false);
            assertEquals("", values.mistake() + values.message(), version + " " + value);
            assertEquals(2, values.usable(), version + " " + value);
            StepValues.StepValue result = values.rows().getFirst().values().getLast();
            assertEquals(null, result.error(), version + " " + value);
            assertEquals(expected, result.text(), version + " " + value);
            assertEquals(value.steps(), ValueExpression.read(value.text()).steps(), "it is read again as the same step");
        }
    }

    @Test
    void aStepThatMakesNoSenseSaysWhy() {
        XsltBlockTree tree = tree("3.0");
        ExpressionScope scope = ExpressionScope.of(tree, value(tree));
        assertEquals(Optional.empty(), StepCatalog.blocked(Offer.REPLACE_EMPTY, scope, 1));
        assertEquals(Optional.of("several"), StepCatalog.blocked(Offer.REPLACE_EMPTY, scope, 2));
        assertEquals(Optional.empty(), StepCatalog.blocked(Offer.LOOK_UP, scope, 1));
        ExpressionScope empty = new ExpressionScope(List.of(), List.of(), List.of(), null, false);
        assertEquals(Optional.of("no-key"), StepCatalog.blocked(Offer.LOOK_UP, empty, 1));
    }

    @Test
    void anyFunctionGetsTheValueFirst() {
        assertEquals(new Call("tokenize", List.of()), StepCatalog.call("tokenize"));
        assertEquals(new Call("starts-with", List.of("''")), StepCatalog.call("starts-with"));
        assertEquals(3, StepCatalog.mostArguments("substring"));
        assertEquals(-1, StepCatalog.fewestArguments("current-date"));
        assertEquals(new Call("my:name", List.of("''")),
                StepCatalog.call(new ExpressionScope.Function("my:name", List.of("id", "language"))));
    }

    @Test
    void aNumberMayBeTypedWithAComma() {
        assertEquals("1.5", StepCatalog.number(" 1,5 "));
        assertEquals("$a", StepCatalog.number("$a"));
        assertEquals("1, 2", StepCatalog.number("1, 2"));
    }
}
