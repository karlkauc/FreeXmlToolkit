package org.fxt.freexmltoolkit.service;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The HTML documentation never deletes files it did not write (GitHub issue #61: generating into
 * the desktop emptied it).
 */
class DocumentationOutputFolderTest {

    @Test
    void statesOfAFolder(@TempDir Path dir) throws Exception {
        assertEquals(DocumentationOutputFolder.State.EMPTY, DocumentationOutputFolder.stateOf(dir.resolve("missing")));
        assertEquals(DocumentationOutputFolder.State.EMPTY, DocumentationOutputFolder.stateOf(dir));
        Files.writeString(dir.resolve("letter.docx"), "mine");
        assertEquals(DocumentationOutputFolder.State.FOREIGN, DocumentationOutputFolder.stateOf(dir));

        Path old = Files.createDirectories(dir.resolve("old-site/assets"));
        Files.writeString(old.resolve("freexmltoolkit-docs.css"), "");
        Files.writeString(old.getParent().resolve("index.html"), "");
        assertEquals(DocumentationOutputFolder.State.DOCUMENTATION, DocumentationOutputFolder.stateOf(old.getParent()),
                "a documentation of an older version (no manifest)");
    }

    @Test
    void aRunDeletesOnlyWhatTheRunBeforeWrote(@TempDir Path dir) throws Exception {
        Files.writeString(dir.resolve("letter.docx"), "mine");
        Files.createDirectories(dir.resolve("photos"));
        Files.writeString(dir.resolve("photos/a.jpg"), "mine");

        // first run into a folder with the user's files (they chose "write here")
        var run = DocumentationOutputFolder.prepare(dir);
        Files.createDirectories(dir.resolve("details"));
        Files.writeString(dir.resolve("index.html"), "doc");
        Files.writeString(dir.resolve("details/old-element.html"), "doc");
        DocumentationOutputFolder.finish(run);
        String manifest = Files.readString(dir.resolve(DocumentationOutputFolder.MANIFEST));
        assertTrue(manifest.contains("details/old-element.html") && manifest.contains("index.html"), manifest);
        assertFalse(manifest.contains("letter.docx") || manifest.contains("photos"), manifest);
        assertEquals(DocumentationOutputFolder.State.DOCUMENTATION, DocumentationOutputFolder.stateOf(dir));

        // second run: the element is gone - its page goes, the user's files stay
        run = DocumentationOutputFolder.prepare(dir);
        assertFalse(Files.exists(dir.resolve("details/old-element.html")));
        assertFalse(Files.exists(dir.resolve("details")), "a folder the run emptied goes too");
        assertTrue(Files.exists(dir.resolve("letter.docx")));
        assertTrue(Files.exists(dir.resolve("photos/a.jpg")));
        Files.writeString(dir.resolve("index.html"), "doc 2");
        DocumentationOutputFolder.finish(run);
        assertTrue(Files.readString(dir.resolve(DocumentationOutputFolder.MANIFEST)).contains("index.html"));
    }

    @Test
    void aManifestNeverReachesOutsideTheFolder(@TempDir Path dir) throws Exception {
        Path site = Files.createDirectories(dir.resolve("site"));
        Files.writeString(dir.resolve("outside.txt"), "keep");
        Files.writeString(site.resolve(DocumentationOutputFolder.MANIFEST),
                "# header\n../outside.txt\n" + dir.resolve("outside.txt").toAbsolutePath() + "\n.\n\n");
        DocumentationOutputFolder.prepare(site);
        assertTrue(Files.exists(dir.resolve("outside.txt")));
        assertNull(DocumentationOutputFolder.ownFile(site.toAbsolutePath(), "../outside.txt"));
    }

    @Test
    void aSubfolderNextToOtherFiles(@TempDir Path dir) throws Exception {
        assertEquals(dir.resolve("order-documentation"), DocumentationOutputFolder.subfolderFor(dir, "order.xsd"));
        Files.createDirectories(dir.resolve("order-documentation"));
        Files.writeString(dir.resolve("order-documentation/x.txt"), "mine");
        assertEquals(dir.resolve("order-documentation-2"), DocumentationOutputFolder.subfolderFor(dir, "order.xsd"));
    }
}
