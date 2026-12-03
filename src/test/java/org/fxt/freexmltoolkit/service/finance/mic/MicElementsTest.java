package org.fxt.freexmltoolkit.service.finance.mic;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;

/** {@link MicElements}: MICs are found by the element that holds them. */
class MicElementsTest {

    private static List<String> mics(String xml) {
        return MicElements.scan(xml).stream().map(MicElements.Found::mic).toList();
    }

    @Test
    void fundsXmlStockMarketAndExchange() {
        String xml = """
                <FundsXML4>
                  <Asset><StockMarket>XLUX</StockMarket><StockMarket>WBAH</StockMarket></Asset>
                  <Transaction><Exchange>XNYS</Exchange></Transaction>
                </FundsXML4>""";
        assertEquals(List.of("XLUX", "WBAH", "XNYS"), mics(xml));
        MicElements.Found first = MicElements.scan(xml).getFirst();
        assertEquals(2, first.line());
    }

    @Test
    void reportingFormats() {
        assertEquals(List.of("XETR", "XPAR", "XLON"),
                mics("<Doc><Tx><TradVn>XETR</TradVn></Tx><Ven><Id><MIC>XPAR</MIC></Id></Ven><TradgVn>XLON</TradgVn></Doc>"));
    }

    @Test
    void anAifmdMarketCodeOnlyWhenItsTypeIsMic() {
        String xml = """
                <AIF>
                  <MarketIdentification><MarketCodeType>MIC</MarketCodeType><MarketCode>XFRA</MarketCode></MarketIdentification>
                  <MarketIdentification><MarketCode>XAMS</MarketCode><MarketCodeType>MIC</MarketCodeType></MarketIdentification>
                  <MarketIdentification><MarketCodeType>OTH</MarketCodeType><MarketCode>ABCD</MarketCode></MarketIdentification>
                </AIF>""";
        assertEquals(List.of("XFRA", "XAMS"), mics(xml));
    }

    @Test
    void freeTextAndOtherElementsAreLeftAlone() {
        assertEquals(List.of(), mics("<A><StockMarket>Wiener Boerse</StockMarket><Name>XLUX</Name><Exchange>1.08</Exchange></A>"));
        assertEquals(List.of(), mics("not xml"));
    }

    @Test
    void aRealFundsXmlFileHasItsStockMarkets() throws Exception {
        List<String> found = mics(Files.readString(Path.of("src/test/resources/FundsXML_428.xml")));
        assertFalse(found.isEmpty());
        assertTrue(found.stream().allMatch(m -> m.matches("[A-Z0-9]{4}")), found.toString());
    }
}
