package org.fxt.freexmltoolkit.service.xslt.blocks;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.fxt.freexmltoolkit.service.xslt.blocks.XsltBlockEdits.Place;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** The place a drop on a row means, and the neighbours a move steps over. */
class XsltBlockDropTest {

    private static final String TEXT = """
            <xsl:stylesheet xmlns:xsl="http://www.w3.org/1999/XSL/Transform" version="3.0">
              <xsl:template match="/">
                <h1>a</h1>
                <!-- Part -->
                <ul>
                  <li/>
                  <hr/>
                </ul>
                <xsl:choose>
                  <xsl:when test="a"><b/><i/></xsl:when>
                  <xsl:when test="b"><b/><i/></xsl:when>
                  <xsl:otherwise><b/><i/></xsl:otherwise>
                </xsl:choose>
              </xsl:template>
            </xsl:stylesheet>
            """;

    private final XsltBlockViewState state = new XsltBlockViewState();

    @BeforeEach
    void show() {
        state.show(XsltBlockParser.parse(TEXT));
    }

    @Test
    void theUpperPartIsBeforeAndTheLowerPartBehind() {
        int li = row("li");
        assertEquals("li BEFORE", at(li, 0.1));
        assertEquals("li INTO", at(li, 0.5));
        assertEquals("li AFTER", at(li, 0.9));
    }

    @Test
    void theLowerEdgeOfAnOpenRowIsBeforeItsFirstBlock() {
        int ul = row("ul");
        assertEquals("li BEFORE", at(ul, 0.95));
        state.setFolded(state.rows().get(ul), true);
        assertEquals("ul AFTER", at(ul, 0.95));
    }

    @Test
    void aHeadingStaysWithItsBlock() {
        XsltBlock ul = state.rows().get(row("ul")).block();
        assertTrue(state.headingOf(ul).isPresent());
        assertEquals("#comment BEFORE", at(row("ul"), 0.1));
        assertEquals("ul", state.neighbor(state.rows().get(0).block(), true).orElseThrow().name());
        assertEquals("h1", state.neighbor(ul, false).orElseThrow().name());
    }

    @Test
    void aChoiceHasNoRowOfItsOwn() {
        int first = row("If");
        assertEquals("xsl:choose BEFORE", at(first, 0.1));
        assertEquals("xsl:when BEFORE", place(XsltBlockDrop.at(state, first, 0.1, true)));
        int last = row("Otherwise");
        state.setFolded(state.rows().get(last), true);
        assertEquals("xsl:choose AFTER", at(last, 0.9));
    }

    @Test
    void belowTheRowsIsTheEndOfTheTemplate() {
        XsltBlockDrop drop = XsltBlockDrop.at(state, state.rows().size(), 0, false);
        assertEquals("xsl:template INTO", place(drop));
        assertEquals(state.rows().size() - 1, drop.row());
    }

    @Test
    void severalBlocksAreCopiedWithoutTheIndentationAroundThem() {
        XsltBlock ul = state.rows().get(row("ul")).block();
        assertEquals("<h1>a</h1>\n<ul>\n  <li/>\n  <hr/>\n</ul>",
                XsltBlockEdits.source(state.tree(), List.of(ul, state.rows().get(0).block())));
    }

    private int row(String label) {
        for (int i = 0; i < state.rows().size(); i++) {
            if (state.rows().get(i).label().equals(label)) {
                return i;
            }
        }
        throw new AssertionError(label + " in " + state.rows().stream().map(BlockRow::label).toList());
    }

    private String at(int row, double fraction) {
        return place(XsltBlockDrop.at(state, row, fraction, false));
    }

    private static String place(XsltBlockDrop drop) {
        Place place = drop.place();
        return (drop.target().kind() == BlockKind.COMMENT ? "#comment" : drop.target().name()) + " " + place;
    }
}
