package org.fxt.freexmltoolkit.service.largefile;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.fxt.freexmltoolkit.service.largefile.LargeXmlStructure.Cursor;
import org.fxt.freexmltoolkit.service.largefile.LargeXmlStructure.Node;
import org.fxt.freexmltoolkit.service.largefile.LargeXmlStructure.PageIndex;
import org.fxt.freexmltoolkit.service.largefile.LargeXmlStructure.Step;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Tests {@link LargeXmlCheckpoints}: every answer found from a checkpoint equals the one found by
 * reading from the start of the file.
 */
@DisplayName("LargeXmlCheckpoints")
class LargeXmlCheckpointsTest {

    private static final int PAGE = 10;
    private static final long INTERVAL = 2048;

    @TempDir
    Path dir;

    /** Root with 600 records of two names, some nested deeply, one with many children of its own. */
    private Path sample() throws Exception {
        StringBuilder xml = new StringBuilder("<?xml version=\"1.0\"?>\n<!-- head -->\n<data xmlns=\"urn:d\">\n");
        for (int i = 1; i <= 600; i++) {
            String name = i % 3 == 0 ? "note" : "record";
            xml.append("  <").append(name).append(" id=\"").append(i).append("\">");
            if (i == 300) {
                xml.append("<lines>");
                for (int k = 1; k <= 250; k++) {
                    xml.append("<line n=\"").append(k).append("\"><v>").append(k).append("</v></line>");
                }
                xml.append("</lines>");
            } else {
                xml.append("<a><b><c>").append("text ".repeat(i % 5)).append("</c></b></a><empty/>");
            }
            xml.append("</").append(name).append(">\n");
        }
        xml.append("</data>\n");
        Path file = dir.resolve("data.xml");
        Files.writeString(file, xml, StandardCharsets.UTF_8);
        return file;
    }

    @Test
    @DisplayName("listing children skips a large child whose end the checkpoints know; paths resolve without reading it")
    void largeChildrenAreSkipped() throws Exception {
        StringBuilder xml = new StringBuilder("<?xml version=\"1.0\"?>\n<shop>\n <head a=\"1\"/>\n <orders kind=\"all\">\n");
        for (int i = 1; i <= 30_000; i++) {
            xml.append("  <order id=\"").append(i).append("\"><amount>").append(i).append("</amount></order>\n");
        }
        xml.append(" </orders>\n <tail>t</tail>\n</shop>\n");
        Path file = dir.resolve("shop.xml");
        Files.writeString(file, xml, StandardCharsets.UTF_8);
        try (LargeFileIndex index = LargeFileIndex.build(file, null, null)) {
            LargeXmlStructure plain = new LargeXmlStructure(index);
            LargeXmlStructure fast = new LargeXmlStructure(index);
            LargeXmlCheckpoints checkpoints = fast.buildCheckpoints(64 * 1024, PAGE, null, null);
            LargeXmlCheckpoints stored = LargeXmlCheckpoints.fromSection(checkpoints.toSection());
            fast.setCheckpoints(stored);
            Node root = plain.root();
            long[] furthest = {0};
            List<Node> expected = plain.children(root, root.start(), null, 10, null, null).children();
            List<Node> listed = fast.children(root, root.start(), null, 10, null,
                    at -> furthest[0] = Math.max(furthest[0], at)).children();
            assertEquals(3, listed.size());
            for (int i = 0; i < 3; i++) {
                Node e = expected.get(i);
                Node l = listed.get(i);
                assertEquals(List.of(e.name(), e.start(), e.end(), e.position(), e.index(), e.xpath(), e.hasChildren()),
                        List.of(l.name(), l.start(), l.end(), l.position(), l.index(), l.xpath(), l.hasChildren()));
            }
            assertEquals(expected.get(1).fields().get("@kind"), listed.get(1).fields().get("@kind"));
            assertEquals("all", listed.get(1).fields().get("@kind"));
            assertTrue(stored.end(listed.get(1).start()) > 0, "the end of <orders> is stored");
            assertTrue(furthest[0] < 200_000, "the 1.4-MB <orders> was not read: " + furthest[0]);

            // a page that ends at the skipped child goes on after it
            var page = fast.children(root, root.start(), null, 2, null, null);
            assertEquals(2, page.children().size());
            assertEquals("tail", fast.children(root, page.next(), page.positions(), 5, null, null)
                    .children().getFirst().name());

            List<Step> steps = fast.resolve("/shop/orders/order[29000]/amount", PAGE, null, null);
            assertEquals(plain.resolve("/shop/orders/order[29000]/amount", PAGE, null, null), steps);
        }
    }

    @Test
    @DisplayName("pathAt from a checkpoint equals pathAt from the start, for offsets all over the file")
    void pathAtMatches() throws Exception {
        Path file = sample();
        try (LargeFileIndex index = LargeFileIndex.build(file, null, null)) {
            LargeXmlStructure plain = new LargeXmlStructure(index);
            LargeXmlStructure fast = new LargeXmlStructure(index);
            LargeXmlCheckpoints checkpoints = fast.buildCheckpoints(INTERVAL, PAGE, null, null);
            assertTrue(checkpoints.size() > 10, "several checkpoints: " + checkpoints.size());
            fast.setCheckpoints(checkpoints);
            for (long offset = 0; offset < index.size(); offset += 173) {
                List<Step> expected = plain.pathAt(offset, PAGE, null, null);
                assertEquals(expected, fast.pathAt(offset, PAGE, null, null), "offset " + offset);
            }
        }
    }

    @Test
    @DisplayName("totals, page cursors and paths resolved with checkpoints equal those counted from the start")
    void pagesAndPathsMatch() throws Exception {
        Path file = sample();
        try (LargeFileIndex index = LargeFileIndex.build(file, null, null)) {
            LargeXmlStructure plain = new LargeXmlStructure(index);
            LargeXmlStructure fast = new LargeXmlStructure(index);
            fast.setCheckpoints(fast.buildCheckpoints(INTERVAL, PAGE, null, null));
            Node root = plain.root();

            PageIndex exact = plain.pageIndex(root, PAGE, null, null);
            PageIndex sparse = fast.pageIndex(root, PAGE, null, null);
            assertFalse(sparse.exact(), "the root spans checkpoints: no counting");
            assertEquals(600, sparse.total());
            assertEquals(exact.total(), sparse.total());
            for (long child = 0; child < 600; child += 7) {
                Cursor expected = exact.pageOf(child);
                Cursor found = fast.seekPage(root, sparse, child, null, null);
                assertEquals(expected.index(), found.index(), "child " + child);
                assertEquals(expected.offset(), found.offset(), "child " + child);
                assertEquals(expected.positions(), found.positions(), "child " + child);
            }

            // the long record 300 spans checkpoints too
            List<Step> steps = plain.resolve("/data/note[100]/lines", PAGE, null, null);
            Node longRecord = root;
            for (Step step : steps.subList(1, steps.size())) {
                longRecord = plain.childAt(longRecord, step);
            }
            assertNotNull(longRecord);
            assertEquals(250, fast.pageIndex(longRecord, PAGE, null, null).total());

            for (String path : List.of("/data/record[1]", "/data/note[100]/lines/line[249]", "/data/*[577]",
                    "/data/record[399]/a/b/c", "data/note[200]")) {
                assertEquals(plain.resolve(path, PAGE, null, null), fast.resolve(path, PAGE, null, null), path);
            }
        }
    }

    @Test
    @DisplayName("the cache section round-trips; open() stores and reuses it")
    void cacheRoundTrip() throws Exception {
        Path file = sample();
        try (LargeFileIndex index = LargeFileIndex.build(file, null, null)) {
            LargeXmlStructure structure = new LargeXmlStructure(index);
            LargeXmlCheckpoints built = structure.buildCheckpoints(INTERVAL, PAGE, null, null);
            LargeXmlCheckpoints read = LargeXmlCheckpoints.fromSection(built.toSection());
            assertEquals(built.size(), read.size());
            Node root = structure.root();
            assertEquals(built.total(root.start()), read.total(root.start()));
            assertEquals(built.anchors(root.start(), root.contentStart()), read.anchors(root.start(), root.contentStart()));

            LargeFileIndexCache cache = new LargeFileIndexCache(dir.resolve("cache"), 1 << 30);
            LargeXmlCheckpoints first = LargeXmlCheckpoints.open(structure, cache, INTERVAL, PAGE, null, null);
            long[] progressCalls = {0};
            LargeXmlCheckpoints second = LargeXmlCheckpoints.open(structure, cache, INTERVAL, PAGE, null,
                    read2 -> progressCalls[0]++);
            assertEquals(first.size(), second.size());
            assertEquals(0, progressCalls[0], "the second open reads the cache, not the file");
            Map<String, byte[]> sections = cache.load(LargeFileIndexCache.Fingerprint.of(file)).orElseThrow();
            assertTrue(sections.containsKey(LargeXmlCheckpoints.SECTION));
        }
    }
}
