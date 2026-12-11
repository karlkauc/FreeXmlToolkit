package org.fxt.freexmltoolkit.service.xmledit;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Map;

import org.fxt.freexmltoolkit.service.xmledit.XPathMatchLocator.XPathQuery;
import org.junit.jupiter.api.Test;

/** Query results as hits: nodes located, atomic values and constructed nodes listed without a place. */
class XPathMatchLocatorItemsTest {

    private static final String XML = """
            <Positions>
              <Position id="a"><Name>A</Name><TotalPercentage>40</TotalPercentage></Position>
              <Position id="b"><Name>B</Name><TotalPercentage>20</TotalPercentage></Position>
              <Position id="c"><Name>C</Name><TotalPercentage>35</TotalPercentage></Position>
            </Positions>
            """;

    @Test
    void nodesAreLocatedWithTheirPath() throws Exception {
        var items = XPathMatchLocator.locateItems(XML, new XPathQuery("/Positions/Position[TotalPercentage > 30]", Map.of()));
        assertEquals(2, items.size());
        assertTrue(items.stream().allMatch(XPathMatchLocator.ResultItem::isLocated));
        var second = items.get(1).match();
        assertEquals(3, second.path().get(1).position(), "the third Position");
        assertEquals(4, second.line());
    }

    @Test
    void atomicValuesAreItemsWithoutAPlaceAndNoError() throws Exception {
        var items = XPathMatchLocator.locateItems(XML, new XPathQuery("sum(//TotalPercentage)", Map.of()));
        assertEquals(1, items.size());
        assertFalse(items.getFirst().isLocated());
        assertEquals("95", items.getFirst().value());

        var mixed = XPathMatchLocator.locateItems(XML, new XPathQuery("(//@id, count(//Position))", Map.of()));
        assertEquals(4, mixed.size());
        assertEquals(3, mixed.stream().filter(XPathMatchLocator.ResultItem::isLocated).count());
        assertEquals("id", mixed.getFirst().match().attrName());
    }

    @Test
    void xqueryLocatesDocumentNodesButNotConstructedOnes() throws Exception {
        var items = XPathMatchLocator.locateXQueryItems(XML,
                "for $p in //Position[TotalPercentage > 30] return ($p/Name, <hit>{string($p/@id)}</hit>)", Map.of());
        assertEquals(4, items.size());
        assertTrue(items.get(0).isLocated() && items.get(2).isLocated(), "the Name elements");
        assertFalse(items.get(1).isLocated(), "a constructed element");
        assertEquals("a", items.get(1).value());
    }

    @Test
    void tenThousandHitsInALargeDocumentAreLocatedQuickly() throws Exception {
        // every hit used to scan the whole text again (and count its preceding siblings): a 10 MB
        // document with 38k orders kept the query running for minutes
        StringBuilder xml = new StringBuilder("<orders>\n");
        for (int i = 0; i < 12_000; i++) {
            xml.append("  <order id=\"").append(i).append("\"><customer><name>C").append(i)
                    .append("</name></customer><amount>").append(i).append("</amount></order>\n");
        }
        String text = xml.append("</orders>\n").toString();
        long start = System.nanoTime();
        var items = XPathMatchLocator.locateItems(text, new XPathQuery("//order/customer", Map.of()));
        long ms = (System.nanoTime() - start) / 1_000_000;
        assertEquals(XPathMatchLocator.MAX_ITEMS, items.size());
        assertTrue(items.stream().allMatch(XPathMatchLocator.ResultItem::isLocated));
        var last = items.getLast().match();
        assertEquals(XPathMatchLocator.MAX_ITEMS, last.path().get(1).position(), "the 10,000th order");
        assertTrue(last.matchedText().startsWith("<customer><name>C9999<"), last.matchedText());
        assertTrue(ms < 5_000, "locating took " + ms + " ms");
    }
}
