package org.fxt.freexmltoolkit.service.largefile;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Tests {@link LargeFileIndexCache} and {@link LargeFileIndex#open} with a cache. */
@DisplayName("LargeFileIndexCache")
class LargeFileIndexCacheTest {

    @TempDir
    Path dir;

    private Path sample(String name, int lines) throws Exception {
        StringBuilder text = new StringBuilder("<rows>\n");
        for (int i = 1; i <= lines; i++) {
            text.append("  <row n=\"").append(i).append("\">").append("x".repeat(i % 7000)).append("</row>\n");
        }
        text.append("</rows>\n");
        Path file = dir.resolve(name);
        Files.writeString(file, text, StandardCharsets.UTF_8);
        return file;
    }

    @Test
    @DisplayName("a cached index equals a built one and is read without the file being indexed")
    void cachedIndexEqualsBuilt() throws Exception {
        Path file = sample("rows.xml", 6000);
        LargeFileIndexCache cache = new LargeFileIndexCache(dir.resolve("cache"), 1 << 30);
        LargeFileIndexCache.Fingerprint print = LargeFileIndexCache.Fingerprint.of(file);
        try (LargeFileIndex first = LargeFileIndex.open(file, cache, print, null, null);
             LargeFileIndex second = LargeFileIndex.open(file, cache, print, null, null);
             LargeFileIndex built = LargeFileIndex.build(file, null, null)) {
            assertFalse(first.fromCache());
            assertTrue(second.fromCache());
            assertEquals(built.rowCount(), second.rowCount());
            assertEquals(built.lineCount(), second.lineCount());
            assertEquals(built.charset(), second.charset());
            for (long row = 0; row < built.rowCount(); row += 97) {
                assertEquals(built.row(row), second.row(row), "row " + row);
            }
            assertEquals(built.row(built.rowCount() - 1), second.row(built.rowCount() - 1));
            assertArrayEquals(built.toSection(), second.toSection());
        }
    }

    @Test
    @DisplayName("an entry is not used once the file's size, time or content changed")
    void changedFileMisses() throws Exception {
        Path file = sample("rows.xml", 200);
        LargeFileIndexCache cache = new LargeFileIndexCache(dir.resolve("cache"), 1 << 30);
        LargeFileIndexCache.Fingerprint print = LargeFileIndexCache.Fingerprint.of(file);
        cache.store(print, Map.of("x", new byte[] {1, 2, 3}));
        assertArrayEquals(new byte[] {1, 2, 3}, cache.load(print).orElseThrow().get("x"));

        // same size, same time, other first bytes
        byte[] bytes = Files.readAllBytes(file);
        FileTime time = Files.getLastModifiedTime(file);
        bytes[1] = 'R';
        Files.write(file, bytes);
        Files.setLastModifiedTime(file, time);
        assertTrue(cache.load(LargeFileIndexCache.Fingerprint.of(file)).isEmpty());

        Files.setLastModifiedTime(file, FileTime.fromMillis(time.toMillis() + 5000));
        assertTrue(cache.load(LargeFileIndexCache.Fingerprint.of(file)).isEmpty());
    }

    @Test
    @DisplayName("sections are merged; a damaged entry counts as missing; size limit trims old entries")
    void mergeDamageTrim() throws Exception {
        Path a = sample("a.xml", 50);
        Path b = sample("b.xml", 60);
        Path cacheDir = dir.resolve("cache");
        LargeFileIndexCache cache = new LargeFileIndexCache(cacheDir, 1 << 30);
        LargeFileIndexCache.Fingerprint printA = LargeFileIndexCache.Fingerprint.of(a);
        cache.store(printA, Map.of("one", new byte[] {1}));
        cache.store(printA, Map.of("two", new byte[] {2}));
        assertEquals(2, cache.load(printA).orElseThrow().size());

        try (var entries = Files.list(cacheDir)) {
            Path entry = entries.findFirst().orElseThrow();
            Files.write(entry, new byte[] {0, 1, 2});
        }
        assertTrue(cache.load(printA).isEmpty());

        LargeFileIndexCache small = new LargeFileIndexCache(cacheDir, 1500);
        small.store(printA, Map.of("data", new byte[1000]));
        try (var entries = Files.list(cacheDir)) {
            entries.forEach(entry -> entry.toFile().setLastModified(System.currentTimeMillis() - 60_000));
        }
        LargeFileIndexCache.Fingerprint printB = LargeFileIndexCache.Fingerprint.of(b);
        small.store(printB, Map.of("data", new byte[1000]));
        assertTrue(small.load(printA).isEmpty(), "the older entry was removed");
        assertTrue(small.load(printB).isPresent());
        assertTrue(small.usedBytes() <= 1500);

        small.clear();
        assertEquals(0, small.usedBytes());
    }

    @Test
    @DisplayName("a disabled cache stores nothing; small files are built without the cache")
    void disabledAndSmall() throws Exception {
        Path file = sample("rows.xml", 10);
        LargeFileIndexCache off = new LargeFileIndexCache(dir.resolve("off"), 0);
        off.store(LargeFileIndexCache.Fingerprint.of(file), Map.of("x", new byte[1]));
        assertFalse(Files.exists(dir.resolve("off")));

        LargeFileIndexCache on = new LargeFileIndexCache(dir.resolve("on"), 1 << 30);
        try (LargeFileIndex index = LargeFileIndex.open(file, on, null, null)) {
            assertFalse(index.fromCache());
        }
        assertFalse(Files.exists(dir.resolve("on")), "below the size threshold nothing is cached");
        assertEquals(2048, LargeFileIndexCache.maxMb(null));
        assertEquals(0, LargeFileIndexCache.maxMb("0"));
        assertEquals(2048, LargeFileIndexCache.maxMb("abc"));
    }
}
