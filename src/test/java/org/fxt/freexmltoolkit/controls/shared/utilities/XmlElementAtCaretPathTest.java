package org.fxt.freexmltoolkit.controls.shared.utilities;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;

import org.junit.jupiter.api.Test;

/** {@link XmlElementAtCaret#pathAt}: the element under the caret, by offset. */
class XmlElementAtCaretPathTest {

    private static final String XML = "<r>\n  <a><b/><c>x</c></a>\n  <d/>\n</r>";

    @Test
    void theInnermostElementUnderTheCaret() {
        assertEquals(List.of(0), XmlElementAtCaret.pathAt(XML, XML.indexOf("<a>") + 1));
        assertEquals(List.of(0, 1), XmlElementAtCaret.pathAt(XML, XML.indexOf("x")));
        assertEquals(List.of(0, 0), XmlElementAtCaret.pathAt(XML, XML.indexOf("<b/>") + 2));
        assertEquals(List.of(0), XmlElementAtCaret.pathAt(XML, XML.indexOf("</a>") + 1), "in the end tag");
        assertEquals(List.of(), XmlElementAtCaret.pathAt(XML, XML.indexOf("</r>")));
    }

    @Test
    void leadingWhitespaceCountsAsTheElementOfThatLine() {
        int lineStart = XML.indexOf("  <d/>");
        assertEquals(List.of(1), XmlElementAtCaret.pathAt(XML, lineStart));
    }

    @Test
    void outsideTheRootThereIsNoElement() {
        assertNull(XmlElementAtCaret.pathAt("<?xml version=\"1.0\"?>\n<r/>", 3));
        assertNull(XmlElementAtCaret.pathAt("", 0));
    }
}
