package org.fxt.freexmltoolkit.service;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;

import org.fxt.freexmltoolkit.service.XmlService.SchemaLoadReason;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Why a schema location was not loaded (the bar of a missing schema says it). */
class SchemaLoadResultTest {

    @BeforeAll
    static void services() {
        org.fxt.freexmltoolkit.di.ServiceRegistry.initialize();
    }

    private static XmlServiceImpl service() {
        return new XmlServiceImpl();
    }

    @Test
    void aLocalFileThatIsMissingOrNoSchema(@TempDir Path dir) throws Exception {
        assertEquals(SchemaLoadReason.NOT_FOUND,
                service().loadSchemaFromLocationResult(dir.resolve("none.xsd").toUri().toString()).reason());
        Path broken = Files.writeString(dir.resolve("broken.xsd"), "<notASchema/>");
        assertEquals(SchemaLoadReason.INVALID_SCHEMA,
                service().loadSchemaFromLocationResult(broken.toUri().toString()).reason());
        Path ok = Files.writeString(dir.resolve("ok.xsd"),
                "<xs:schema xmlns:xs=\"http://www.w3.org/2001/XMLSchema\"/>");
        assertTrue(service().loadSchemaFromLocationResult(ok.toUri().toString()).loaded());
    }

    @Test
    void aRelativeLocationThatDidNotResolve() {
        assertEquals(SchemaLoadReason.NOT_FOUND, service().loadSchemaFromLocationResult("missing.xsd").reason());
    }

    @Test
    void aLoopbackAddressIsNotFetched() {
        assertEquals(SchemaLoadReason.BLOCKED,
                service().loadSchemaFromLocationResult("http://127.0.0.1:9/never-" + System.nanoTime() + ".xsd")
                        .reason());
    }
}
