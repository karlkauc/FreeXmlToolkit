package org.fxt.freexmltoolkit.service.excel;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

/**
 * POI survives a font system that does not work, except for the first {@link ExceptionInInitializerError}:
 * {@link StreamingWorkbooks} takes that one, and every exporter creates its workbook there.
 */
class StreamingWorkbooksTest {

    /** Fails like {@code sun.font.HBShaper} does when the native font library lacks a symbol. */
    private static final class BrokenFontSystem {
        private static final int WIDTH = measure();

        private static int measure() {
            throw new java.util.NoSuchElementException("symbol not found");
        }
    }

    @Test
    void theFirstFontFailureIsAbsorbedAndTheNextIsOnePoiTolerates() {
        assertDoesNotThrow(() -> StreamingWorkbooks.absorbFirstFontFailure(
                () -> assertEquals(0, BrokenFontSystem.WIDTH)));

        assertThrows(NoClassDefFoundError.class, () -> assertEquals(0, BrokenFontSystem.WIDTH));
    }

    @Test
    void createsAWorkbookWithSheets() throws IOException {
        try (var workbook = StreamingWorkbooks.create(10)) {
            workbook.createSheet("Data").createRow(0).createCell(0).setCellValue("x");
            assertEquals(1, workbook.getNumberOfSheets());
        }
    }

    @Test
    void everyStreamingWorkbookIsCreatedHere() throws IOException {
        try (Stream<Path> files = Files.walk(Path.of("src/main/java"))) {
            List<String> offenders = files.filter(f -> f.toString().endsWith(".java"))
                    .filter(f -> !f.endsWith("StreamingWorkbooks.java"))
                    .filter(f -> read(f).contains("new SXSSFWorkbook("))
                    .map(Path::toString).toList();
            assertTrue(offenders.isEmpty(), "Use StreamingWorkbooks.create:\n" + String.join("\n", offenders));
        }
    }

    private static String read(Path file) {
        try {
            return Files.readString(file);
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }
}
