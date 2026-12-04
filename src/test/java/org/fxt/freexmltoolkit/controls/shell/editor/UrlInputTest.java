package org.fxt.freexmltoolkit.controls.shell.editor;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** "Open from URL": telemetry 3.8.0 - a file: URL failed in the HTTP code with a ClassCastException. */
class UrlInputTest {

    @Test
    void webAddressesAreFetched() {
        assertEquals("https://example.org/a.xml", UrlInput.of(" https://example.org/a.xml ").web().toString());
        assertEquals("http://example.org/a.xml", UrlInput.of("http://example.org/a.xml").web().toString());
        assertEquals("https://example.org/a.xml", UrlInput.of("example.org/a.xml").web().toString(),
                "without a scheme: https");
    }

    @Test
    void fileUrlsAndPathsOpenTheLocalFile(@TempDir Path dir) throws Exception {
        Path file = Files.writeString(dir.resolve("a.xml"), "<a/>");
        assertEquals(file, UrlInput.of(file.toUri().toString()).file());
        assertEquals(file, UrlInput.of(file.toString()).file());
        assertNull(UrlInput.of(file.toUri().toString()).problem());
    }

    @Test
    void anythingElseIsTheUsersInputWithAMessage(@TempDir Path dir) {
        UrlInput missing = UrlInput.of(dir.resolve("none.xml").toUri().toString());
        assertNull(missing.file());
        assertTrue(missing.problem().contains("none.xml"), missing.problem());
        UrlInput ftp = UrlInput.of("ftp://example.org/a.xml");
        assertNull(ftp.web());
        assertTrue(ftp.problem().contains("ftp:"), ftp.problem());
        assertNotNull(UrlInput.of("").problem());
        assertNotNull(UrlInput.of("http://").problem());
        assertNotNull(UrlInput.of("not an address").problem());
    }
}
