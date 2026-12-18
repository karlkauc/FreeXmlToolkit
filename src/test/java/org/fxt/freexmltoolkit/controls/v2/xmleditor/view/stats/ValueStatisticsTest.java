package org.fxt.freexmltoolkit.controls.v2.xmleditor.view.stats;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;

/** The key figures of cell values: numbers exact, dates across zones, text, empty cells, mixed sets. */
class ValueStatisticsTest {

    @Test
    void numbersAreSummedExactly() {
        ValueStatistics.Result r = ValueStatistics.of(List.of("0.1", "0.2", " 0.3 "));

        assertEquals(ValueStatistics.Kind.NUMBER, r.kind());
        assertEquals(0, new BigDecimal("0.6").compareTo(r.sum()), "no binary rounding: " + r.sum());
        assertEquals(0, new BigDecimal("0.2").compareTo(r.average()));
        assertEquals(new BigDecimal("0.1"), r.min());
        assertEquals(new BigDecimal("0.3"), r.max());
        assertEquals(1, r.scale());
    }

    @Test
    void theMedianOfAnEvenSetIsTheMeanOfTheMiddleValues() {
        ValueStatistics.Result r = ValueStatistics.of(List.of("4", "1", "3", "10"));

        assertEquals(0, new BigDecimal("3.5").compareTo(r.median()));
        assertEquals(0, new BigDecimal("18").compareTo(r.sum()));
        assertEquals(new BigDecimal("1"), r.min());
        assertEquals(new BigDecimal("10"), r.max());
    }

    @Test
    void xmlNumberFormsAreRead() {
        ValueStatistics.Result r = ValueStatistics.of(List.of("+5", "-2.50", "1e2", ".5", "3."));

        assertEquals(ValueStatistics.Kind.NUMBER, r.kind());
        assertEquals(0, new BigDecimal("106").compareTo(r.sum()));
        assertEquals(2, r.scale(), "the most precise value: -2.50");
    }

    @Test
    void textAmongNumbersIsCountedButLeftOut() {
        ValueStatistics.Result r = ValueStatistics.of(List.of("10", "20", "n/a", "INF", "30"));

        assertEquals(ValueStatistics.Kind.NUMBER, r.kind());
        assertEquals(5, r.count());
        assertEquals(2, r.notMatching());
        assertEquals(3, r.matching());
        assertEquals(0, new BigDecimal("60").compareTo(r.sum()));
        assertEquals(0, new BigDecimal("20").compareTo(r.average()));
    }

    @Test
    void localeNumbersAreText() {
        ValueStatistics.Result r = ValueStatistics.of(List.of("1.234,56", "7,5"));

        assertEquals(ValueStatistics.Kind.TEXT, r.kind(), "XML's lexical forms only");
        assertEquals(2, r.distinct());
    }

    @Test
    void emptyCellsAreCountedApart() {
        ValueStatistics.Result r = ValueStatistics.of(Arrays.asList("5", "", null, "  ", "7"));

        assertEquals(2, r.count());
        assertEquals(3, r.empty());
        assertEquals(0, new BigDecimal("12").compareTo(r.sum()));
    }

    @Test
    void onlyEmptyCellsAreAnEmptySet() {
        ValueStatistics.Result r = ValueStatistics.of(Arrays.asList("", null));

        assertEquals(ValueStatistics.Kind.EMPTY, r.kind());
        assertEquals(0, r.count());
        assertEquals(2, r.empty());
    }

    @Test
    void datesGiveTheEarliestTheLatestAndTheSpanInDays() {
        ValueStatistics.Result r = ValueStatistics.of(List.of("2024-03-01", "2023-12-31", "2024-01-15"));

        assertEquals(ValueStatistics.Kind.DATE, r.kind());
        assertEquals("2023-12-31", r.earliest());
        assertEquals("2024-03-01", r.latest());
        assertTrue(r.dateOnly());
        assertEquals(61L * 86_400, r.spanSeconds(), "2023-12-31 → 2024-03-01 (leap year)");
        assertNull(r.sum());
    }

    @Test
    void dateTimesWithZonesAreComparedAsInstants() {
        // 10:00+02:00 is 08:00Z: earlier than 09:00Z
        ValueStatistics.Result r = ValueStatistics.of(List.of("2026-05-01T09:00:00Z", "2026-05-01T10:00:00+02:00",
                "2026-05-01T12:30:00"));

        assertEquals("2026-05-01T10:00:00+02:00", r.earliest());
        assertEquals("2026-05-01T12:30:00", r.latest());
        assertFalse(r.dateOnly());
        assertEquals(4L * 3600 + 30 * 60, r.spanSeconds());
    }

    @Test
    void datesWithZoneAndYearMonthsAreDates() {
        ValueStatistics.Result r = ValueStatistics.of(List.of("2026-03-14Z", "2026-02", "2026-03-20+01:00"));

        assertEquals(ValueStatistics.Kind.DATE, r.kind());
        assertEquals("2026-02", r.earliest());
        assertEquals("2026-03-20+01:00", r.latest());
        assertTrue(r.dateOnly());
    }

    @Test
    void textCountsDistinctValues() {
        ValueStatistics.Result r = ValueStatistics.of(List.of("EUR", "USD", "EUR", " EUR", "GBP"));

        assertEquals(ValueStatistics.Kind.TEXT, r.kind());
        assertEquals(5, r.count());
        assertEquals(3, r.distinct(), "trimmed values");
    }

    @Test
    void theMajorityDecidesTheKind() {
        assertEquals(ValueStatistics.Kind.DATE,
                ValueStatistics.of(List.of("2026-01-01", "2026-01-02", "17")).kind());
        assertEquals(ValueStatistics.Kind.TEXT,
                ValueStatistics.of(List.of("a", "b", "17")).kind());
    }

    @Test
    void aLargeColumnIsComputedQuickly() {
        List<String> values = new ArrayList<>();
        for (int i = 1; i <= 200_000; i++) {
            values.add(i + ".25");
        }
        long start = System.nanoTime();
        ValueStatistics.Result r = ValueStatistics.of(values);
        long ms = (System.nanoTime() - start) / 1_000_000;

        assertEquals(0, new BigDecimal("20000150000.00").compareTo(r.sum()));
        assertTrue(ms < 5_000, "took " + ms + " ms");
    }
}
