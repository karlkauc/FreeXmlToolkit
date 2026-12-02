package org.fxt.freexmltoolkit.controls.shell.editor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** {@link LongLines}: the longest line and when a document opens in the Tree view. */
class LongLinesTest {

    @AfterEach
    void reset() {
        System.clearProperty("fxt.longLineTree");
    }

    @Test
    void theLongestLineCountsEveryLineEnding() {
        assertEquals(0, LongLines.longest(""));
        assertEquals(0, LongLines.longest(null));
        assertEquals(5, LongLines.longest("abc\nabcde\r\nab"));
        assertEquals(4, LongLines.longest("ab\rabcd"));
        assertEquals(6, LongLines.longest("x\nabcdef"));
    }

    @Test
    void aLineAtTheThresholdOpensTheTreeUnlessSwitchedOff() {
        assertFalse(LongLines.opensInTree(LongLines.THRESHOLD - 1));
        assertTrue(LongLines.opensInTree(LongLines.THRESHOLD));
        System.setProperty("fxt.longLineTree", "false");
        assertFalse(LongLines.opensInTree(LongLines.THRESHOLD));
    }

    private static final int T = LongLines.THRESHOLD;

    @Test
    void anEditCountsOnlyWhenItMakesALineTooLong() {
        // a paste of a minified document into one line (telemetry BF)
        assertEquals(T + 10, LongLines.madeTooLong(0, 0, i -> T + 10, T + 10, 0, 0));
        // typing in a line that was already that long (the user chose Show as Text)
        assertEquals(0, LongLines.madeTooLong(0, 0, i -> T + 10, 1, 0, 0));
        // a short line stays short
        assertEquals(0, LongLines.madeTooLong(0, 0, i -> 200, 150, 0, 0));
        // several lines pasted, the second one long
        assertEquals(T * 2, LongLines.madeTooLong(3, 5, i -> i == 4 ? T * 2 : 80, T * 2 + 200, 0, 0));
        // several lines pasted, only the first (existing) line long: not new
        assertEquals(0, LongLines.madeTooLong(3, 4, i -> i == 3 ? T * 2 : 80, 300, 0, 0));
    }

    @Test
    void replacingTheWholeDocumentLooksAtTheRemovedLines() {
        // undoing a format: the formatted text (short lines) goes, the one long line comes back
        assertEquals(T * 3, LongLines.madeTooLong(0, 0, i -> T * 3, T * 3, T * 4, 120));
        // reloading the same minified text: it was long before
        assertEquals(0, LongLines.madeTooLong(0, 0, i -> T * 3, T * 3, T * 3, T * 3));
    }

    @Test
    void theGuardCanBeSwitchedOff() {
        System.setProperty("fxt.longLineTree", "false");
        assertEquals(0, LongLines.madeTooLong(0, 0, i -> T + 10, T + 10, 0, 0));
    }
}
