package org.fxt.freexmltoolkit.service.largefile;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.regex.Pattern;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Tests the parallel search, counting, range search and "next hit" of {@link LargeFileIndex}. */
@DisplayName("LargeFileIndex search")
class LargeFileSearchTest {

    @TempDir
    Path dir;

    private LargeFileIndex index() throws Exception {
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < 700_000; i++) {
            text.append("<r n=\"").append(i).append("\">").append(i % 1000 == 7 ? "needle" : "hay").append("</r>\n");
        }
        Path file = dir.resolve("big.xml");
        Files.writeString(file, text, StandardCharsets.UTF_8);
        return LargeFileIndex.build(file, null, null);
    }

    @Test
    @DisplayName("several threads find the same hits in file order as one; batches arrive in order")
    void parallelEqualsSequential() throws Exception {
        try (LargeFileIndex index = index()) {
            Pattern needle = Pattern.compile("needle");
            LargeFileIndex.SearchResult one = index.search(needle,
                    new LargeFileIndex.SearchOptions(10_000, true, 0, Long.MAX_VALUE, 1), null, null, null);
            List<LargeFileIndex.Hit> streamed = Collections.synchronizedList(new ArrayList<>());
            LargeFileIndex.SearchResult four = index.search(needle,
                    new LargeFileIndex.SearchOptions(10_000, true, 0, Long.MAX_VALUE, 4), streamed::addAll, null, null);
            assertEquals(700, one.total());
            assertTrue(one.complete());
            assertEquals(one.hits(), four.hits());
            assertEquals(one.hits(), streamed, "batches in file order");
            assertEquals(7, four.hits().getFirst().row());

            // a limit stops early (not complete); counting goes on
            LargeFileIndex.SearchResult first = index.search(needle,
                    new LargeFileIndex.SearchOptions(5, false, 0, Long.MAX_VALUE, 4), null, null, null);
            assertEquals(one.hits().subList(0, 5), first.hits());
            assertFalse(first.complete());
            LargeFileIndex.SearchResult counted = index.search(needle,
                    new LargeFileIndex.SearchOptions(0, true, 0, Long.MAX_VALUE, 3), null, null, null);
            assertTrue(counted.hits().isEmpty());
            assertEquals(700, counted.total());
        }
    }

    @Test
    @DisplayName("a byte range limits the search; nextHit goes forward and backward past any list")
    void rangeAndNext() throws Exception {
        try (LargeFileIndex index = index()) {
            Pattern needle = Pattern.compile("needle");
            long from = index.offsetOfRow(100_000);
            long to = index.offsetOfRow(200_000);
            LargeFileIndex.SearchResult inRange = index.search(needle,
                    new LargeFileIndex.SearchOptions(1000, true, from, to, 4), null, null, null);
            assertEquals(100, inRange.total(), "rows overlapping the range");
            assertEquals(100_007, inRange.hits().getFirst().row());
            assertEquals(199_007, inRange.hits().getLast().row());

            assertEquals(7, index.nextHit(needle, -1, true, null, null).row());
            assertEquals(1007, index.nextHit(needle, 7, true, null, null).row());
            assertEquals(698_007, index.nextHit(needle, 699_007, false, null, null).row());
            assertEquals(699_007, index.nextHit(needle, 699_006, true, null, null).row());
            assertNull(index.nextHit(needle, 699_007, true, null, null));
            assertNull(index.nextHit(needle, 7, false, null, null));
        }
    }
}
