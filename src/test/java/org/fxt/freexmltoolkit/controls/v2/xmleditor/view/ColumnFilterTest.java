package org.fxt.freexmltoolkit.controls.v2.xmleditor.view;

import static org.junit.jupiter.api.Assertions.*;

import java.math.BigDecimal;
import java.util.List;

import org.junit.jupiter.api.Test;

/** The filter-row syntax of grid tables: one cell's text against cell values. */
class ColumnFilterTest {

    private static List<String> kept(String filter, String... values) {
        ColumnFilter f = ColumnFilter.parse(filter);
        return java.util.Arrays.stream(values).filter(f::test).toList();
    }

    @Test
    void plainTextIsContainsIgnoringCase() {
        assertEquals(List.of("xAbCx", "abc"), kept("abc", "xAbCx", "abc", "ab", ""));
    }

    @Test
    void wildcardsMatchTheWholeValue() {
        assertEquals(List.of("abc", "abcdef"), kept("abc*", "abc", "abcdef", "xabc"));
        assertEquals(List.of("xabcx", "abc"), kept("*ABC*", "xabcx", "abc", "ab"));
        assertEquals(List.of("abc", "axc"), kept("a?c", "abc", "axc", "abbc"));
        assertEquals(List.of("a.c"), kept("a.c*", "a.c", "abc"), "a dot is no regex wildcard");
    }

    @Test
    void equalAndNotEqual() {
        assertEquals(List.of("EUR"), kept("=eur", "EUR", "EURO", ""));
        assertEquals(List.of("EURO", "USD"), kept("<>eur", "EUR", "EURO", "USD"));
        assertEquals(List.of("USD"), kept("!=*eu*", "EUR", "USD"));
        assertEquals(List.of("10.0"), kept("=10", "10.0", "100"), "numbers compare as numbers");
    }

    @Test
    void emptyAndNotEmpty() {
        assertEquals(List.of("", "  "), kept("=", "", "  ", "a"));
        assertEquals(List.of("a"), kept("<>", "", "  ", "a"));
    }

    @Test
    void numbersCompareNumerically() {
        assertEquals(List.of("11", "100", "10.5"), kept("> 10", "9", "10", "11", "100", "10.5", "", "abc"));
        assertEquals(List.of("9", "10"), kept("<=10", "9", "10", "11"));
        assertEquals(List.of("1,500.25", "2.000,5"), kept(">= 1000", "1,500.25", "2.000,5", "999"));
        assertEquals(new BigDecimal("10.5"), ColumnFilter.number("10,5"));
        assertEquals(new BigDecimal("1234"), ColumnFilter.number("1,234"));
        assertEquals(new BigDecimal("1234.5"), ColumnFilter.number("1 234,5"));
        assertNull(ColumnFilter.number("01.02.2026"));
    }

    @Test
    void datesCompareChronologicallyInEveryFormat() {
        assertEquals(List.of("2026-03-14", "15.03.2026"),
                kept(">= 01.03.2026", "2026-03-14", "15.03.2026", "2026-02-28", ""));
        assertEquals(List.of("2026-02-28T10:00:00"), kept("< 2026-03-01", "2026-02-28T10:00:00", "2026-03-01"));
        assertEquals(List.of("b", "c"), kept("> a", "a", "b", "c"), "a text operand compares as text");
    }

    @Test
    void rangesAreInclusive() {
        assertEquals(List.of("10", "15", "20"), kept("10..20", "9", "10", "15", "20", "21"));
        assertEquals(List.of("2026-01-31"), kept("2026-01-01..2026-01-31", "2026-01-31", "2026-02-01"));
    }

    @Test
    void alternativesAndNegation() {
        assertEquals(List.of("EUR", "CHF"), kept("EUR | CHF", "EUR", "USD", "CHF"));
        assertEquals(List.of("USD"), kept("!EUR", "EUR", "USD"));
        assertEquals(List.of("5", "50"), kept("< 10 | > 40", "5", "20", "50"));
        assertEquals(List.of("USD"), kept("!*u*r*", "EUR", "USD"));
    }

    @Test
    void regularExpressions() {
        assertEquals(List.of("AT0001", "DE0002"), kept("/^(AT|DE)\\d+$/", "AT0001", "DE0002", "FR0003"));
        assertEquals(List.of("FR0003"), kept("!/^(at|de)/", "AT0001", "DE0002", "FR0003"));
    }

    @Test
    void anInvalidInputFiltersNothingAndSaysWhy() {
        for (String bad : List.of("/[/", "> ", "a ||b")) {
            ColumnFilter f = ColumnFilter.parse(bad);
            assertNotNull(f.error(), bad);
            assertFalse(f.isActive(), bad);
            assertTrue(f.test("anything"), bad);
        }
        ColumnFilter blank = ColumnFilter.parse("   ");
        assertNull(blank.error());
        assertFalse(blank.isActive());
        assertTrue(ColumnFilter.parse("x").isActive());
    }
}
