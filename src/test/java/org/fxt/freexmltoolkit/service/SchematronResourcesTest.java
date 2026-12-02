package org.fxt.freexmltoolkit.service;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;

import org.fxt.freexmltoolkit.service.telemetry.QueryFailure;
import org.fxt.freexmltoolkit.service.telemetry.TelemetryEvent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Code lists a Schematron reads with {@code doc()} / {@code document()}. Telemetry 3.5.0: a 634 KB Schematron failed
 * every validation with {@code FODC0002}; the message named a path under the application's working directory, and a
 * code list given as a URL was silently read as an empty document (every value "unknown").
 */
class SchematronResourcesTest {

    private static final String CODES = "<codes><code>EUR</code></codes>";

    @TempDir
    Path dir;

    private Path schematron(String name, String codeList) throws Exception {
        Path sch = dir.resolve(name);
        Files.writeString(sch, "<sch:schema xmlns:sch='http://purl.oclc.org/dsdl/schematron' queryBinding='xslt2'>"
                + "<sch:pattern><sch:rule context='order'><sch:assert test='ccy = " + codeList + "//code'>"
                + "unknown currency</sch:assert></sch:rule></sch:pattern></sch:schema>");
        return sch;
    }

    private static int findings(Path sch, String currency) throws Exception {
        return new SchematronServiceImpl().validateXmlWithSvrl("<order><ccy>" + currency + "</ccy></order>",
                sch.toFile()).errors().size();
    }

    @Test
    void aCodeListNextToTheSchematronIsRead() throws Exception {
        Files.writeString(dir.resolve("codes.xml"), CODES);
        Files.createDirectories(dir.resolve("lists"));
        Files.writeString(dir.resolve("lists").resolve("codes.xml"), CODES);
        assertEquals(0, findings(schematron("rel.sch", "doc(\"codes.xml\")"), "EUR"));
        assertEquals(1, findings(schematron("rel.sch", "doc(\"codes.xml\")"), "USD"));
        assertEquals(0, findings(schematron("sub.sch", "doc(\"lists/codes.xml\")"), "EUR"));
        assertEquals(0, findings(schematron("document.sch", "document(\"codes.xml\")"), "EUR"));
    }

    @Test
    void aMissingCodeListIsLookedForNextToTheSchematron() throws Exception {
        Path sch = schematron("missing.sch", "doc(\"lists/currencies.xml\")");
        SchematronResourceException e = assertThrows(SchematronResourceException.class, () -> findings(sch, "EUR"));
        String expected = dir.resolve("lists").resolve("currencies.xml").toString();
        assertTrue(e.getMessage().contains(expected), e.getMessage());
        assertTrue(e.getMessage().contains("lists/currencies.xml") && e.getMessage().contains("missing.sch"),
                e.getMessage());
        assertEquals(TelemetryEvent.Status.INVALID_INPUT, QueryFailure.classify(e).status());
    }

    @Test
    void aCodeListUrlIsAnErrorNotAnEmptyDocument() throws Exception {
        // before: blocked, read as an empty document, and every currency was "unknown"
        Path sch = schematron("remote.sch", "doc(\"https://example.org/codes.xml\")");
        SchematronResourceException e = assertThrows(SchematronResourceException.class, () -> findings(sch, "EUR"));
        assertTrue(e.getMessage().contains("https://example.org/codes.xml"), e.getMessage());
        assertTrue(e.getMessage().contains("Schema Library"), e.getMessage());
        assertEquals(TelemetryEvent.Status.INVALID_INPUT, QueryFailure.classify(e).status());
        assertFalse(SchemaResourceCache.shared().isCached("https://example.org/codes.xml"), "nothing is downloaded");
    }
}
