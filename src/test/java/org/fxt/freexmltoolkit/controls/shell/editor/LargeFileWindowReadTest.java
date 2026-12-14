package org.fxt.freexmltoolkit.controls.shell.editor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.io.BufferedWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.fxt.freexmltoolkit.service.largefile.LargeFileIndex;
import org.fxt.freexmltoolkit.service.largefile.LargeXmlStructure;
import org.fxt.freexmltoolkit.service.largefile.LargeXmlStructure.Node;
import org.fxt.freexmltoolkit.service.largefile.LargeXmlWindow;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Reading the window the Graphic tab shows, without the UI. */
class LargeFileWindowReadTest {

    @Test
    void aChildLargerThanAWindowShowsAPageOfItsOwnChildren(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("big.xml");
        String line = "    <line no=\"1\">" + "x".repeat(1000) + "</line>\n";
        long lines = LargeXmlWindow.MAX_WINDOW_BYTES / line.length() + 100;
        try (BufferedWriter out = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
            out.write("<feed>\n  <batch id=\"1\">\n");
            for (long i = 0; i < lines; i++) {
                out.write(line);
            }
            out.write("  </batch>\n  <batch id=\"2\"><line no=\"1\">small</line></batch>\n</feed>\n");
        }
        try (LargeFileIndex index = LargeFileIndex.build(file, null, null)) {
            LargeXmlStructure structure = new LargeXmlStructure(index);
            Node root = structure.root();
            LargeFileView.ShownWindow shown = LargeFileView.readWindow(structure,
                    new LargeFileView.WindowSpec(root, List.of(), root, null, LargeFileView.PAGE), () -> false, p -> { });
            assertEquals("batch", shown.spec().parent().name(), "the too-large batch is opened instead of refused");
            assertEquals(List.of(root), shown.spec().ancestors());
            assertFalse(shown.children().isEmpty());
            assertEquals("line", shown.children().getFirst().name());
        }
    }
}
