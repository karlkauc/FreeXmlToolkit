package org.fxt.freexmltoolkit.service.largefile;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.fxt.freexmltoolkit.service.largefile.LargeXmlStatistics.PathStats;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Tests {@link LargeXmlStatistics}. */
@DisplayName("LargeXmlStatistics")
class LargeXmlStatisticsTest {

    @TempDir
    Path dir;

    @Test
    @DisplayName("on several threads (parts between checkpoints) the statistics equal those of one thread")
    void parallelEqualsSequential() throws Exception {
        StringBuilder xml = new StringBuilder("<?xml version=\"1.0\"?>\n<db xmlns=\"urn:d\">\n <groups>\n");
        for (int g = 1; g <= 400; g++) {
            xml.append("  <group n=\"").append(g).append("\" kind=\"k").append(g % 7).append("\">");
            for (int r = 0; r < g % 9; r++) {
                boolean swapped = g == 336 && r == 2;
                xml.append("<rec id=\"").append(g * 10 + r).append("\">")
                        .append(swapped ? "<c>z</c><a>1</a>" : "<a>" + (r * 1.5) + "</a><b>2026-01-0" + (r + 1) + "</b><c>t" + r % 3 + "</c>")
                        .append("</rec>");
            }
            xml.append("mixed ").append(g).append("</group>\n");
        }
        xml.append(" </groups>\n <big>");
        for (int i = 0; i < 3_000; i++) {
            xml.append("<x v=\"").append(i % 5).append("\"/>");
        }
        // y holds no tags and is longer than the interval: the next border is just before the x after it
        xml.append("<y>").append("long text ".repeat(400)).append("</y><x v=\"9\"/></big>\n</db>\n");
        Path file = dir.resolve("p.xml");
        Files.writeString(file, xml, StandardCharsets.UTF_8);
        var structure = new LargeXmlStructure(LargeFileIndex.build(file, null, null));
        LargeXmlCheckpoints checkpoints = structure.buildCheckpoints(1024, 1000, null, null);
        assertTrue(checkpoints.size() > 30, "many parts: " + checkpoints.size());
        for (boolean profile : new boolean[] {false, true}) {
            var one = LargeXmlStatistics.scan(structure, profile, null, null);
            structure.setCheckpoints(checkpoints);
            long[] last = {0};
            var many = LargeXmlStatistics.scan(structure, profile, 4, null, at -> last[0] = Math.max(last[0], at));
            structure.setCheckpoints(null);
            assertEquals(comparable(one), comparable(many), "profile " + profile);
            assertEquals(structure.index().size() - structure.index().bomLength(), last[0], "progress");
            Map<String, PathStats> paths = many.paths().stream()
                    .collect(Collectors.toMap(PathStats::path, Function.identity()));
            PathStats x = paths.get("/db/big/x");
            assertEquals(List.of(3_001L, 3_001L, 3_001L), List.of(x.count(), x.minPerParent(), x.maxPerParent()),
                    "one parent across many parts");
            assertFalse(paths.get("/db/big").ordered(), "x y x, with the border between y and x");
            assertFalse(paths.get("/db/groups/group/rec").ordered(), "group 336 has c before a");
            assertTrue(paths.get("/db/groups/group").ordered());
            assertEquals(List.of(0L, 8L), List.of(paths.get("/db/groups/group/rec").minPerParent(),
                    paths.get("/db/groups/group/rec").maxPerParent()));
            assertTrue(paths.get("/db/groups/group").hasText());
        }
    }

    /** The statistics with the estimated parts of profiles that are not exact left out. */
    private static List<String> comparable(LargeXmlStatistics.Result result) {
        List<String> lines = new java.util.ArrayList<>();
        lines.add(result.elements() + " " + result.attributes() + " " + result.maxDepth() + " " + result.droppedPaths());
        for (PathStats path : result.paths()) {
            lines.add(path.path() + " " + path.depth() + " " + path.count() + " " + path.minPerParent() + " "
                    + path.maxPerParent() + " " + path.attributes() + " " + path.hasText() + " " + path.sample() + " "
                    + path.ordered() + " " + profile(path.values()));
            path.attributeValues().forEach((name, values) -> lines.add("  @" + name + " " + profile(values)));
        }
        return lines;
    }

    private static String profile(LargeValueProfile.Profile profile) {
        if (profile == null) {
            return "-";
        }
        return profile.count() + " " + profile.empty() + " " + profile.minLength() + " " + profile.maxLength() + " "
                + profile.kinds() + " " + profile.min() + " " + profile.max() + " " + profile.distinctExact()
                + (profile.distinctExact() ? " " + profile.distinct() + " " + profile.top() : "");
    }

    @Test
    @DisplayName("counts, depth, per-parent occurrences, attributes, text and samples per path")
    void statistics() throws Exception {
        Path file = dir.resolve("s.xml");
        Files.writeString(file, """
                <?xml version="1.0"?>
                <!-- <ignored/> -->
                <orders xmlns="urn:o" v="1">
                  <order id="1" st="a"><item sku="A"/><item sku="B"/><note>first <![CDATA[note]]></note></order>
                  <order id="2"><item sku="C" qty="2"/></order>
                  <order id="3"/>
                </orders>
                """, StandardCharsets.UTF_8);
        var structure = new LargeXmlStructure(LargeFileIndex.build(file, null, null));
        var result = LargeXmlStatistics.scan(structure, null, null);
        assertEquals(8, result.elements());
        assertEquals(9, result.attributes(), "v, 3 ids, st, 3 skus, qty; xmlns is no attribute");
        assertEquals(3, result.maxDepth());
        assertEquals(0, result.droppedPaths());
        Map<String, PathStats> paths = result.paths().stream().collect(Collectors.toMap(PathStats::path, Function.identity()));
        assertEquals(List.of("/orders", "/orders/order", "/orders/order/item", "/orders/order/note"),
                result.paths().stream().map(PathStats::path).toList());
        PathStats item = paths.get("/orders/order/item");
        assertEquals(3, item.count());
        assertEquals(0, item.minPerParent(), "order 3 has no item");
        assertEquals(2, item.maxPerParent());
        assertEquals(List.of("sku", "qty"), item.attributes());
        assertFalse(item.hasText());
        PathStats order = paths.get("/orders/order");
        assertEquals(3, order.minPerParent());
        assertEquals(List.of("id", "st"), order.attributes());
        PathStats note = paths.get("/orders/order/note");
        assertTrue(note.hasText());
        assertEquals("first note", note.sample());
        assertEquals(3, note.depth());
    }
}
