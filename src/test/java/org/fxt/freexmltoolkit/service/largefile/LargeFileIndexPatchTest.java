package org.fxt.freexmltoolkit.service.largefile;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Random;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Tests {@link LargeFileIndex#patched}: the followed index equals one built from scratch. */
@DisplayName("LargeFileIndex.patched")
class LargeFileIndexPatchTest {

    @TempDir
    Path dir;

    private static String sample(Random random, int lines) {
        StringBuilder text = new StringBuilder();
        for (int i = 1; i <= lines; i++) {
            int kind = random.nextInt(40);
            if (kind == 0) {
                text.append("<long>").append("ü".repeat(3000 + random.nextInt(6000))).append("</long>\n");
            } else if (kind == 1) {
                text.append('\n');
            } else {
                text.append("  <row n=\"").append(i).append("\">").append("x".repeat(random.nextInt(80))).append("</row>\n");
            }
        }
        return text.toString();
    }

    private static void assertSame(LargeFileIndex expected, LargeFileIndex actual) throws Exception {
        assertEquals(expected.size(), actual.size(), "size");
        assertEquals(expected.rowCount(), actual.rowCount(), "rows");
        assertEquals(expected.lineCount(), actual.lineCount(), "lines");
        List<LargeFileIndex.Row> all = expected.rows(0, (int) expected.rowCount());
        List<LargeFileIndex.Row> followed = actual.rows(0, (int) actual.rowCount());
        assertEquals(all.size(), followed.size());
        for (int i = 0; i < all.size(); i++) {
            assertEquals(all.get(i), followed.get(i), "row " + i);
        }
        for (long line = 1; line <= expected.lineCount(); line += 37) {
            assertEquals(expected.rowOfLine(line), actual.rowOfLine(line), "line " + line);
        }
        for (long offset = 0; offset < expected.size(); offset += 997) {
            assertEquals(expected.rowOfOffset(offset), actual.rowOfOffset(offset), "offset " + offset);
        }
    }

    @Test
    @DisplayName("replacements that add, remove or keep bytes, rows and lines - also twice in a row")
    void followsPatches() throws Exception {
        Random random = new Random(7);
        for (int round = 0; round < 12; round++) {
            Path file = dir.resolve("f" + round + ".xml");
            String text = sample(random, 4000 + random.nextInt(3000));
            Files.writeString(file, text, StandardCharsets.UTF_8);
            LargeFileIndex index = LargeFileIndex.build(file, null, null);
            for (int step = 0; step < 2; step++) {
                byte[] bytes = Files.readAllBytes(file);
                int start = random.nextInt(bytes.length - 10);
                int end = Math.min(bytes.length, start + random.nextInt(20_000));
                String replacement = switch (random.nextInt(4)) {
                    case 0 -> "";
                    case 1 -> "<new/>\n".repeat(random.nextInt(3000));
                    case 2 -> " ".repeat(end - start);              // same length (padded in place)
                    default -> "ä".repeat(random.nextInt(9000));    // one long line
                };
                byte[] replacementBytes = replacement.getBytes(StandardCharsets.UTF_8);
                LargeFilePatcher.apply(file, Files.size(file), Files.getLastModifiedTime(file).toMillis(),
                        List.of(new LargeFilePatcher.Patch(start, end, replacementBytes)), false, null, null);
                LargeFileIndex followed = index.patched(start, end, replacementBytes.length, null);
                assertNotNull(followed, "round " + round + " step " + step);
                try (LargeFileIndex built = LargeFileIndex.build(file, null, null)) {
                    assertSame(built, followed);
                }
                index.close();
                index = followed;
            }
            index.close();
        }
    }

    @Test
    @DisplayName("a change in a file on one line is not followed (its rows would all move)")
    void oneLineIsNotFollowed() throws Exception {
        long distance = LargeFileIndex.rejoinDistance;
        LargeFileIndex.rejoinDistance = 10_000;
        try {
            Path file = dir.resolve("one.xml");
            Files.writeString(file, "<a>" + "x".repeat(100_000) + "</a>", StandardCharsets.UTF_8);
            try (LargeFileIndex index = LargeFileIndex.build(file, null, null)) {
                LargeFilePatcher.apply(file, Files.size(file), Files.getLastModifiedTime(file).toMillis(),
                        List.of(new LargeFilePatcher.Patch(5, 10, new byte[] {'y'})), false, null, null);
                assertNull(index.patched(5, 10, 1, null));
            }
        } finally {
            LargeFileIndex.rejoinDistance = distance;
        }
    }
}
