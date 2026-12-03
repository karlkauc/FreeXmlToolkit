package org.fxt.freexmltoolkit.service.finance;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;

import org.fxt.freexmltoolkit.service.finance.mic.MicList;
import org.fxt.freexmltoolkit.service.progress.Progress;
import org.junit.jupiter.api.Test;

/** MICs in {@link IdentifierCheck}: against the ISO 10383 list, nothing of the document is sent. */
class IdentifierCheckMicTest {

    private static final String FUNDS = """
            <FundsXML4>
              <Asset><StockMarket>XLUX</StockMarket></Asset>
              <Asset><StockMarket>XXXY</StockMarket></Asset>
              <Asset><StockMarket>NORX</StockMarket></Asset>
              <Asset><StockMarket>XXXX</StockMarket></Asset>
              <Transaction><Exchange>XOFF</Exchange></Transaction>
            </FundsXML4>""";

    @Test
    void unknownIsAnErrorExpiredAWarningNoMarketNothing() {
        OnlineFakes.REQUESTS.clear();
        IdentifierCheck.Result result = IdentifierCheck.check(FUNDS, null, null, OnlineFakes.micList(), Progress.NONE);
        assertEquals(3, result.mics(), "XLUX, XXXY, NORX - not the no-market codes");
        assertEquals(List.of(IdentifierCheck.MIC_UNKNOWN_RULE, IdentifierCheck.MIC_EXPIRED_RULE),
                result.findings().stream().map(IdentifierCheck.Finding::rule).toList());
        IdentifierCheck.Finding unknown = result.findings().getFirst();
        assertEquals(IdentifierCheck.Severity.ERROR, unknown.severity());
        assertEquals("XXXY", unknown.id());
        assertEquals(3, unknown.line());
        assertEquals(IdentifierCheck.Severity.WARNING, result.findings().get(1).severity());
        assertTrue(result.micRecords().containsKey("XLUX"));
        assertTrue(result.failures().isEmpty());
        assertEquals(1, OnlineFakes.REQUESTS.size(), "only the list was fetched");
        assertFalse(OnlineFakes.REQUESTS.getFirst().contains("XXXY"), "no code of the document leaves the computer");
    }

    @Test
    void aListThatCannotBeDownloadedIsAFailureOfThatSourceOnly() throws Exception {
        MicList offline = new MicList(java.nio.file.Files.createTempDirectory("mic").resolve("list.csv"), uri -> {
            throw new java.io.IOException("offline");
        });
        IdentifierCheck.Result result = IdentifierCheck.check(FUNDS, null, null, offline, Progress.NONE);
        assertEquals(1, result.failures().size());
        assertEquals(IdentifierCheck.MIC_SOURCE, result.failures().getFirst().source());
        assertTrue(result.findings().isEmpty());
        assertEquals(3, result.unchecked());
    }

    @Test
    void notAskedNoMicPart() {
        IdentifierCheck.Result result = IdentifierCheck.check(FUNDS, null, null, null, Progress.NONE);
        assertEquals(0, result.mics());
        assertTrue(result.findings().isEmpty());
    }
}
