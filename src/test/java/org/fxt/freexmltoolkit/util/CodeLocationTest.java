package org.fxt.freexmltoolkit.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;

/**
 * Classes from the startup cache have a code source without a location (every packaged start with
 * {@code fxt.aot}: the external log4j2.xml was not found, the updater took the working directory for
 * the installation folder); the class file's resource URL still names the JAR.
 */
class CodeLocationTest {

    @Test
    void aJarIsTakenFromTheClassFilesUrl() throws Exception {
        Path jar = CodeLocation.fromResource(
                URI.create("jar:file:/opt/freexmltoolkit/lib/app/FreeXmlToolkit.jar!/org/fxt/freexmltoolkit/FxtGui.class")
                        .toURL(), "org.fxt.freexmltoolkit.FxtGui");
        assertEquals(Path.of("/opt/freexmltoolkit/lib/app/FreeXmlToolkit.jar"), jar);
    }

    @Test
    void aClassesFolderIsTheClassFilesPackageRoot() throws Exception {
        Path jar = CodeLocation.fromResource(
                URI.create("file:/work/build/classes/java/main/org/fxt/freexmltoolkit/FxtGui.class").toURL(),
                "org.fxt.freexmltoolkit.FxtGui");
        assertEquals(Path.of("/work/build/classes/java/main"), jar);
    }

    @Test
    void spacesInThePathAreDecoded() throws Exception {
        Path jar = CodeLocation.fromResource(
                URI.create("jar:file:/C:/Program%20Files/FreeXmlToolkit/app/FreeXmlToolkit.jar!/a/B.class").toURL(),
                "a.B");
        assertEquals("FreeXmlToolkit.jar", jar.getFileName().toString());
        assertEquals("Program Files", jar.getParent().getParent().getParent().getFileName().toString());
    }

    @Test
    void unknownLocationsGiveNull() throws Exception {
        assertNull(CodeLocation.fromResource(null, "a.B"));
        assertNull(CodeLocation.fromResource(URI.create("http://example.org/a/B.class").toURL(), "a.B"));
    }

    @Test
    void thisClassIsFound() {
        Path location = CodeLocation.of(CodeLocationTest.class);
        assertNotNull(location);
        assertEquals(true, Files.exists(location));
    }
}
