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
}
