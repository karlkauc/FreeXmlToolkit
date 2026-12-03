package org.fxt.freexmltoolkit.cli;

import static org.junit.jupiter.api.Assertions.*;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;

import org.fxt.freexmltoolkit.service.finance.OnlineFakes;
import org.fxt.freexmltoolkit.service.finance.mic.MicList;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** {@code fxt-cli mic} and {@code validate --mic} on an excerpt of the ISO 10383 list. */
class MicCommandTest {

    @TempDir
    Path dir;
    private String out;
    private String err;

    @BeforeEach
    void fakeList() {
        MicList.setShared(OnlineFakes.micList());
    }

    @AfterEach
    void realList() {
        MicList.setShared(null);
    }

    private int run(String... args) {
        StringWriter o = new StringWriter();
        StringWriter e = new StringWriter();
        int code = FxtCli.newCommandLine(new PrintWriter(o, true), new PrintWriter(e, true)).execute(args);
        out = o.toString();
        err = e.toString();
        return code;
    }

    @Test
    void looksMicsUp() {
        assertEquals(ExitCodes.OK, run("mic", "XLUX", "WBAH", "XXXX"), err);
        assertTrue(out.contains("LUXEMBOURG STOCK EXCHANGE"), out);
        assertTrue(out.contains("segment of XWBO"), out);
        assertTrue(out.contains("XXXX: NO MARKET"), out);
        assertEquals(ExitCodes.FAILED, run("mic", "XXXY"));
        assertTrue(out.contains("not in the ISO 10383 list"), out);
        assertEquals(ExitCodes.FAILED, run("mic", "NORX", "-f", "json"));
        assertTrue(out.contains("\"severity\": \"warning\""), out);
        assertEquals(ExitCodes.FAILED, run("mic", "xl"));
        assertEquals(ExitCodes.USAGE, run("mic"));
    }

    @Test
    void readsTheMicsOfAFileAndValidatesWithThem() throws Exception {
        Path xml = dir.resolve("fund.xml");
        Files.writeString(xml, "<FundsXML4>\n<StockMarket>XLUX</StockMarket>\n<StockMarket>XXXY</StockMarket>\n</FundsXML4>");
        assertEquals(ExitCodes.FAILED, run("mic", "--file", xml.toString()));
        assertTrue(out.contains("XXXY: not in the list"), out);
        assertEquals(ExitCodes.OK, run("validate", xml.toString()), out + err);
        assertEquals(ExitCodes.FAILED, run("validate", xml.toString(), "--mic"));
        assertTrue(out.contains("[MIC] MIC XXXY is not in the ISO 10383 list"), out);
    }
}
