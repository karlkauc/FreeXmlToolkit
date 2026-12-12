package org.fxt.freexmltoolkit.service.largefile;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Tests {@link LargeStatisticsCache}. */
@DisplayName("LargeStatisticsCache")
class LargeStatisticsCacheTest {

    @TempDir
    Path dir;

    @Test
    @DisplayName("statistics come back equal for the unchanged file; profiled ones serve both kinds; a change drops them")
    void roundTripAndInvalidation() throws Exception {
        StringBuilder xml = new StringBuilder("<?xml version=\"1.0\"?>\n<db xmlns:x=\"urn:x\">\n");
        for (int i = 1; i <= 2_000; i++) {
            xml.append(" <row id=\"").append(i).append("\" x:kind=\"").append(i % 3 == 0 ? "a" : "bé")
                    .append("\"><n>").append(i * 0.5).append("</n><d>2026-01-0").append(i % 9 + 1)
                    .append("</d><t>").append("long ".repeat(i % 7)).append("</t><e/></row>\n");
        }
        xml.append("</db>\n");
        Path file = dir.resolve("db.xml");
        Files.writeString(file, xml, StandardCharsets.UTF_8);
        LargeFileIndexCache cache = new LargeFileIndexCache(dir.resolve("cache"), 100L << 20);
        try (LargeFileIndex index = LargeFileIndex.build(file, null, null)) {
            LargeXmlStructure structure = new LargeXmlStructure(index);
            LargeXmlStatistics.Result plain = LargeXmlStatistics.scan(structure, false, null, null);
            LargeXmlStatistics.Result profiled = LargeXmlStatistics.scan(structure, true, null, null);

            assertTrue(LargeStatisticsCache.loadAnySize(file, cache, false).isEmpty());
            LargeStatisticsCache.storeAnySize(file, cache, plain, false);
            assertEquals(plain, LargeStatisticsCache.loadAnySize(file, cache, false).orElseThrow());
            assertTrue(LargeStatisticsCache.loadAnySize(file, cache, true).isEmpty(), "no profiles stored");

            LargeStatisticsCache.storeAnySize(file, cache, profiled, true);
            assertEquals(profiled, LargeStatisticsCache.loadAnySize(file, cache, true).orElseThrow());
            assertEquals(profiled, LargeStatisticsCache.loadAnySize(file, cache, false).orElseThrow());

            // a small file is not kept by the public methods
            LargeStatisticsCache.store(file, cache, plain, false);
            assertTrue(LargeStatisticsCache.load(file, cache, false).isEmpty());
        }
        Files.writeString(file, xml.toString().replace("<db ", "<db a=\"1\" "), StandardCharsets.UTF_8);
        assertFalse(LargeStatisticsCache.loadAnySize(file, cache, false).isPresent(), "changed file");
    }
}
