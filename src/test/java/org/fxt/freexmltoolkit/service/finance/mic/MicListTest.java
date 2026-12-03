package org.fxt.freexmltoolkit.service.finance.mic;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** {@link MicList}: the ISO 10383 list, downloaded once and checked on this computer. */
class MicListTest {

    /** An excerpt of the real list (15 codes, two of them expired). */
    static String sample() throws IOException {
        return Files.readString(Path.of("src/test/resources/mic/ISO10383_MIC.csv"), StandardCharsets.UTF_8);
    }

    @TempDir
    Path dir;

    @Test
    void parsesTheOfficialColumns() throws Exception {
        Map<String, MicRecord> list = MicList.parse(sample());
        assertEquals(15, list.size());
        MicRecord lux = list.get("XLUX");
        assertEquals("LUXEMBOURG STOCK EXCHANGE", lux.name());
        assertEquals("LU", lux.country());
        assertFalse(lux.segment());
        assertNull(lux.problem());
        MicRecord wbah = list.get("WBAH");
        assertTrue(wbah.segment());
        assertEquals("XWBO", wbah.operatingMic());
        MicRecord expired = list.get("NORX");
        assertTrue(expired.expired());
        assertEquals(MicRecord.Severity.WARNING, expired.problem().severity());
        assertTrue(expired.problem().message().contains("expired"), expired.problem().message());
    }

    @Test
    void readsQuotedFieldsWithCommasQuotesAndLineBreaks() {
        var rows = MicList.Csv.rows("\"A\",\"B\"\r\n\"x, y\",\"say \"\"hi\"\"\nthere\"\r\nplain,2\n");
        assertEquals(List.of(List.of("A", "B"), List.of("x, y", "say \"hi\"\nthere"), List.of("plain", "2")), rows);
    }

    @Test
    void refusesWhatIsNotTheList() {
        assertThrows(IOException.class, () -> MicList.parse("<html>maintenance</html>"));
        assertThrows(IOException.class, () -> MicList.parse(""));
    }

    @Test
    void downloadsOnceAndAnswersFromTheFile() throws Exception {
        AtomicInteger fetches = new AtomicInteger();
        String csv = sample();
        MicList list = new MicList(dir.resolve("mic.csv"), uri -> {
            fetches.incrementAndGet();
            return csv.getBytes(StandardCharsets.UTF_8);
        });
        assertTrue(list.lastUpdated().isEmpty());
        Map<String, MicRecord> found = list.lookup(Set.of("XLUX", "XXXY"), Duration.ofDays(7));
        assertEquals(Set.of("XLUX"), found.keySet(), "XXXY is not in the list");
        list.lookup(Set.of("XNYS"), Duration.ofDays(7));
        assertEquals(1, fetches.get(), "the second lookup reads the file");
        assertTrue(list.lastUpdated().isPresent());
    }

    @Test
    void aBadAnswerKeepsTheListOnDisk() throws Exception {
        String csv = sample();
        Path file = dir.resolve("mic.csv");
        new MicList(file, uri -> csv.getBytes(StandardCharsets.UTF_8)).refresh();
        MicList broken = new MicList(file, uri -> "<html>error</html>".getBytes(StandardCharsets.UTF_8));
        assertThrows(IOException.class, broken::refresh);
        assertEquals(15, broken.records().size(), "the old list stays");
    }

    @Test
    void withoutAListAFailedDownloadIsAnError() {
        MicList offline = new MicList(dir.resolve("mic.csv"), uri -> {
            throw new IOException("offline");
        });
        assertThrows(IOException.class, () -> offline.lookup(Set.of("XLUX"), Duration.ofDays(7)));
    }

    @Test
    void anOldListIsStale() throws Exception {
        Path file = dir.resolve("mic.csv");
        String csv = sample();
        MicList list = new MicList(file, uri -> csv.getBytes(StandardCharsets.UTF_8));
        list.refresh();
        assertFalse(list.isStale(Duration.ofDays(7)));
        Files.setLastModifiedTime(file, FileTime.from(Instant.now().minus(Duration.ofDays(8))));
        assertTrue(list.isStale(Duration.ofDays(7)));
    }

    @Test
    void noMarketCodesAreNeverAFinding() {
        assertTrue(MicRecord.isNoMarket("XXXX"));
        assertTrue(MicRecord.isNoMarket("XOFF"));
        assertFalse(MicRecord.isNoMarket("XLUX"));
        assertEquals(MicRecord.Severity.ERROR, MicRecord.unknown("XXXY").severity());
    }
}
