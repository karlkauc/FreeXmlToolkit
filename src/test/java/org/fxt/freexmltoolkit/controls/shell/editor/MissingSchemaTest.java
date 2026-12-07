package org.fxt.freexmltoolkit.controls.shell.editor;

import static org.junit.jupiter.api.Assertions.*;

import java.net.ConnectException;
import java.nio.file.Path;

import org.fxt.freexmltoolkit.service.XmlService.SchemaLoadReason;
import org.junit.jupiter.api.Test;

/** The words of a missing schema: its file name, why it failed, the line of the reference. */
class MissingSchemaTest {

    private static MissingSchema of(String location, String refKind, Path tried, SchemaLoadReason reason,
                                     Throwable cause) {
        return new MissingSchema(location, refKind, tried, reason, cause, 1, "", "root");
    }

    @Test
    void theFileNameOfAnyLocation() {
        assertEquals("a.xsd", of("https://example.org/s/a.xsd?v=2", "http", null, null, null).fileName());
        assertEquals("b.xsd", of("C:\\schemas\\b.xsd", "file", null, null, null).fileName());
        assertEquals("c.xsd", of("../x/c.xsd", "relative", null, null, null).fileName());
    }

    @Test
    void theReasonInWords() {
        assertTrue(of("a.xsd", "relative", Path.of("/tmp/a.xsd"), SchemaLoadReason.NOT_FOUND, null).why()
                .contains("/tmp/a.xsd"));
        String network = of("https://example.org/a.xsd", "http", null, SchemaLoadReason.DOWNLOAD_FAILED,
                new ConnectException("Connection refused")).why();
        assertFalse(network.isBlank());
        assertNotEquals(of("x", "http", null, SchemaLoadReason.BLOCKED, null).why(),
                of("x", "http", null, SchemaLoadReason.SKIPPED, null).why());
    }

    @Test
    void theLineOfTheReference() {
        assertEquals(2, MissingSchema.lineOf("<r\n xsi:noNamespaceSchemaLocation=\"a.xsd\"/>", "a.xsd"));
        assertEquals(-1, MissingSchema.lineOf("<r/>", "a.xsd"));
    }

    @Test
    void aProblemAtTheReference() {
        var problem = of("a.xsd", "relative", null, SchemaLoadReason.NOT_FOUND, null).toProblem();
        assertEquals(ProblemCategory.SCHEMA_NOT_FOUND, problem.category());
        assertEquals("warning", problem.severity());
        assertTrue(problem.message().contains("a.xsd"));
    }
}
