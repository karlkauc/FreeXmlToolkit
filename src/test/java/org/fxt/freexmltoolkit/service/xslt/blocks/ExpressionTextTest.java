package org.fxt.freexmltoolkit.service.xslt.blocks;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Optional;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class ExpressionTextTest {

    @ParameterizedTest
    @CsvSource(delimiter = '#', quoteCharacter = '`', value = {
            "Positions/Position # Positions/Position",
            "FundDynamicData/Portfolios/Portfolio # …/Portfolios/Portfolio",
            "(TotalValue/Amount[@ccy=$fundCurrency], TotalValue/Amount)[1]/@ccy # …/@ccy",
            "SingleFund/ShareClasses/ShareClass # SingleFund/ShareClasses/ShareClass",
            "Equity | Bond | ShareClass | Warrant | Certificate | Option # Equity | Bond | ShareClass | Warrant | Cert…",
            "`a  or\n   b` # a or b",
            "/ # /",
    })
    void shortens(String expression, String label) {
        assertEquals(label, ExpressionText.shorten(expression));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '#', quoteCharacter = '`', value = {
            "format-number(TotalPercentage, '0.00') # TotalPercentage # 0.00",
            "format-number((A, B)[1], '0,00', 'de') # (A, B)[1] # 0,00",
            "format-number(f('a,b'), \"0\") # f('a,b') # 0",
    })
    void readsAFormat(String expression, String value, String picture) {
        assertEquals(Optional.of(new ExpressionText.Format(value, picture)), ExpressionText.format(expression));
    }

    @ParameterizedTest
    @ValueSource(strings = {"format-number(A, $picture)", "format-number(A, '0') + format-number(B, '0')", "format-number(A)",
            "format-number(A, '0'", "count(A)", ""})
    void leavesOtherExpressions(String expression) {
        assertEquals(Optional.empty(), ExpressionText.format(expression));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '#', quoteCharacter = '`', value = {
            "$asset/AssetType = 'BO' # $asset/AssetType # BO",
            "Type eq \"it's\" # Type # it's",
            "@n=3 # @n # 3",
            "A[b = 1] = 'x' # A[b = 1] # x",
    })
    void readsAComparison(String expression, String subject, String literal) {
        assertEquals(Optional.of(new ExpressionText.Comparison(subject, literal)), ExpressionText.comparison(expression));
    }

    @ParameterizedTest
    @ValueSource(strings = {"A = 'x' or B = 'y'", "A and B = 'x'", "A != 'x'", "A >= 1", "A = B", "A = ('x', 'y')", "A", "= 'x'",
            "A = 'x' and B", ""})
    void noComparisonWithALiteral(String expression) {
        assertEquals(Optional.empty(), ExpressionText.comparison(expression));
    }
}
