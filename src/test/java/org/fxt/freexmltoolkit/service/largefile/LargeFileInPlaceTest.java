package org.fxt.freexmltoolkit.service.largefile;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.fxt.freexmltoolkit.service.largefile.LargeXmlStructure.Node;
import org.fxt.freexmltoolkit.service.largefile.LargeXmlStructure.Step;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Writing a window in place: padding only where spaces are insignificant, the journal that restores an
 * interrupted write, and checkpoints that follow a change.
 */
@DisplayName("Large file: writing in place")
class LargeFileInPlaceTest {

    @TempDir
    Path dir;

    private Path file(String name, String xml) throws IOException {
        Path file = dir.resolve(name);
        Files.writeString(file, xml, StandardCharsets.UTF_8);
        return file;
    }

    private static List<Node> children(LargeXmlStructure structure, Node parent) throws IOException {
        return structure.children(parent, parent.start(), null, 100, null, null).children();
    }

    @Test
    @DisplayName("a shorter edit is padded with spaces after the window and written without a copy")
    void paddedAndWrittenInPlace() throws Exception {
        String xml = "<orders>\n  <order id=\"1\" note=\"a long note\"/>\n  <order id=\"2\"/>\n  <order id=\"3\"/>\n</orders>\n";
        Path file = file("o.xml", xml);
        LargeFileJournal journal = new LargeFileJournal(dir.resolve("journal"));
        try (LargeFileIndex index = LargeFileIndex.build(file, null, null)) {
            LargeXmlStructure structure = new LargeXmlStructure(index);
            Node root = structure.root();
            List<Node> orders = children(structure, root);
            LargeXmlWindow window = LargeXmlWindow.ofChildren(structure, root, List.of(), orders.subList(0, 2));
            String edited = "<orders><order id=\"1\"/>\n<order id=\"2\" st=\"x\"/></orders>";
            LargeFilePatcher.Patch patch = window.inPlacePatchFor(edited);
            assertNotNull(patch);
            assertEquals(orders.get(1).end() - orders.get(0).start(), patch.bytes().length, "same length");
            assertTrue(window.keepsTopLevelNames(edited));
            assertFalse(window.keepsTopLevelNames("<orders><order id=\"1\"/></orders>"));
            assertFalse(window.keepsTopLevelNames("<orders><order id=\"1\"/><item/></orders>"));

            LargeFilePatcher.Result result = LargeFilePatcher.applyInPlace(file, window.fileSize(), window.fileModified(),
                    patch, journal);
            assertEquals(xml.length(), result.size());
            String written = Files.readString(file);
            assertTrue(written.startsWith("<orders>\n  <order id=\"1\"/>\n  <order id=\"2\" st=\"x\"/>  "), written);
            assertTrue(written.endsWith("\n  <order id=\"3\"/>\n</orders>\n"), written);
            assertTrue(journal.pending(file).isEmpty(), "the journal record is gone after the write");
            // still well-formed with the same elements
            try (LargeFileIndex again = LargeFileIndex.build(file, null, null)) {
                LargeXmlStructure reread = new LargeXmlStructure(again);
                assertEquals(3, children(reread, reread.root()).size());
            }
        }
    }

    @Test
    @DisplayName("no in-place patch for a longer edit, mixed content or xml:space=preserve")
    void refusals() throws Exception {
        Path mixed = file("m.xml", "<p>Hello <b>x</b> world</p>");
        try (LargeFileIndex index = LargeFileIndex.build(mixed, null, null)) {
            LargeXmlStructure structure = new LargeXmlStructure(index);
            Node root = structure.root();
            LargeXmlWindow window = LargeXmlWindow.ofChildren(structure, root, List.of(), children(structure, root));
            assertNull(window.inPlacePatchFor("<p><b>y</b></p>"), "text next to the elements: spaces would change it");
        }
        Path preserve = file("s.xml", "<r xml:space=\"preserve\">\n  <a>12345</a>\n</r>");
        try (LargeFileIndex index = LargeFileIndex.build(preserve, null, null)) {
            LargeXmlStructure structure = new LargeXmlStructure(index);
            Node root = structure.root();
            LargeXmlWindow window = LargeXmlWindow.ofChildren(structure, root, List.of(), children(structure, root));
            assertNull(window.inPlacePatchFor("<r xml:space=\"preserve\"><a>1</a></r>"));
        }
        Path plain = file("p.xml", "<r>\n  <a>1</a>\n</r>");
        try (LargeFileIndex index = LargeFileIndex.build(plain, null, null)) {
            LargeXmlStructure structure = new LargeXmlStructure(index);
            Node root = structure.root();
            LargeXmlWindow window = LargeXmlWindow.ofChildren(structure, root, List.of(), children(structure, root));
            assertNull(window.inPlacePatchFor("<r><a>1234567</a></r>"), "longer than the window");
            assertNotNull(window.inPlacePatchFor("<r><a>2</a></r>"));
        }
    }

    @Test
    @DisplayName("an interrupted write leaves a journal record that restores the earlier bytes")
    void journalRestores() throws Exception {
        String xml = "<r>\n  <a>original</a>\n</r>\n";
        Path file = file("j.xml", xml);
        LargeFileJournal journal = new LargeFileJournal(dir.resolve("journal"));
        int at = xml.indexOf("original");
        // what applyInPlace does before writing, then a "crash" after half of the new bytes
        journal.begin(file, at, xml.length(), "original".getBytes(StandardCharsets.UTF_8));
        byte[] bytes = Files.readAllBytes(file);
        System.arraycopy("chan".getBytes(StandardCharsets.UTF_8), 0, bytes, at, 4);
        Files.write(file, bytes);
        LargeFileJournal.Pending pending = journal.pending(file).orElseThrow();
        assertEquals(at, pending.offset());
        assertEquals(8, pending.length());
        pending.restore(file);
        assertEquals(xml, Files.readString(file));
        assertTrue(journal.pending(file).isEmpty());

        // a record for a file whose size changed since is not restored
        journal.begin(file, at, xml.length(), "original".getBytes(StandardCharsets.UTF_8));
        Files.writeString(file, xml + "more");
        LargeFileJournal.Pending stale = journal.pending(file).orElseThrow();
        assertThrows(IOException.class, () -> stale.restore(file));
        stale.discard();
        assertTrue(journal.pending(file).isEmpty());

        // applyInPlace refuses a file changed since the window was read
        assertThrows(IOException.class, () -> LargeFilePatcher.applyInPlace(file, 1, 0,
                new LargeFilePatcher.Patch(0, 1, new byte[] {'x'}), journal));
    }

    @Test
    @DisplayName("checkpoints moved after an edit with the same top-level elements equal new ones")
    void checkpointsFollow() throws Exception {
        StringBuilder xml = new StringBuilder("<data>\n");
        for (int i = 1; i <= 400; i++) {
            xml.append("  <rec id=\"").append(i).append("\"><v>").append("value ".repeat(i % 4)).append("</v></rec>\n");
        }
        xml.append("</data>\n");
        Path file = file("c.xml", xml.toString());
        int page = 10;
        long interval = 1024;
        LargeXmlCheckpoints moved;
        long[] window = new long[2];
        try (LargeFileIndex index = LargeFileIndex.build(file, null, null)) {
            LargeXmlStructure structure = new LargeXmlStructure(index);
            LargeXmlCheckpoints before = structure.buildCheckpoints(interval, page, null, null);
            Node root = structure.root();
            List<Node> recs = structure.children(root, root.start(), null, 400, null, null).children();
            LargeXmlWindow w = LargeXmlWindow.ofChildren(structure, root, List.of(), recs.subList(100, 110));
            StringBuilder edited = new StringBuilder("<data>");
            for (int i = 101; i <= 110; i++) {
                edited.append("<rec id=\"").append(i).append("\" changed=\"yes\"><v>longer value here</v></rec>\n");
            }
            edited.append("</data>");
            assertTrue(w.keepsTopLevelNames(edited.toString()));
            LargeFilePatcher.Patch patch = w.patchFor(edited.toString());
            window[0] = patch.start();
            window[1] = patch.end();
            LargeFilePatcher.apply(file, w.fileSize(), w.fileModified(), List.of(patch), false, null, null);
            moved = before.patched(patch.start(), patch.end(), patch.bytes().length - (patch.end() - patch.start()));
        }
        try (LargeFileIndex index = LargeFileIndex.build(file, null, null)) {
            LargeXmlStructure plain = new LargeXmlStructure(index);
            LargeXmlStructure fast = new LargeXmlStructure(index);
            fast.setCheckpoints(moved);
            assertTrue(moved.size() > 5);
            for (long offset = 0; offset < index.size(); offset += 61) {
                List<Step> expected = plain.pathAt(offset, page, null, null);
                assertEquals(expected, fast.pathAt(offset, page, null, null), "offset " + offset);
            }
            Node root = plain.root();
            assertEquals(400, fast.pageIndex(root, page, null, null).total());
            assertEquals(plain.buildCheckpoints(interval, page, null, null).end(root.start()), moved.end(root.start()),
                    "the end of the element around the change moved with it");
            assertTrue(moved.end(root.start()) > 0);
            for (String path : List.of("/data/rec[399]", "/data/rec[105]/v", "/data/*[250]")) {
                assertEquals(plain.resolve(path, page, null, null), fast.resolve(path, page, null, null), path);
            }
        }
    }
}
