package org.fxt.freexmltoolkit.service;

import static org.junit.jupiter.api.Assertions.*;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.xml.sax.SAXParseException;

import com.sun.net.httpserver.HttpServer;

/**
 * An {@code xs:import} whose remote location the application does not serve (blocked, unreachable,
 * download failed) must not be fetched by Xerces itself: Xerces opens the URL without a timeout, so an
 * unreachable host cost the operating system's connect timeout on every validation (telemetry 3.7.0:
 * 21 s per validation on Windows), and a blocked internal host was fetched despite the SSRF check.
 */
class ValidationRemoteImportTest {

    private static final String IMPORTED = "<xs:schema xmlns:xs='http://www.w3.org/2001/XMLSchema'"
            + " targetNamespace='urn:other'><xs:element name='x'/></xs:schema>";

    @TempDir
    Path dir;

    private HttpServer server;
    private final AtomicInteger requests = new AtomicInteger();

    @BeforeEach
    void startServer() throws Exception {
        UnreachableSchemas.clear();
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            requests.incrementAndGet();
            byte[] body = IMPORTED.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
        UnreachableSchemas.clear();
    }

    @Test
    void aBlockedImportIsNotFetchedByXercesAndValidationGoesOn() throws Exception {
        // loopback is refused by the SSRF check; before, Xerces then fetched it itself
        String location = "http://127.0.0.1:" + server.getAddress().getPort() + "/my schemas/other.xsd";
        Path xsd = schema(location);

        long start = System.nanoTime();
        List<SAXParseException> problems = new XercesXmlValidationService()
                .validateText("<order><id>x</id></order>", xsd.toFile());
        long millis = (System.nanoTime() - start) / 1_000_000;

        assertEquals(0, requests.get(), "Xerces must not open the URL on its own");
        assertTrue(millis < 5_000, "no waiting for the network: " + millis + " ms");
        assertSchemaLoadedAndDocumentChecked(problems);
    }

    @Test
    void behavesLikeAnImportThatCannotBeFound() throws Exception {
        String remote = "http://127.0.0.1:" + server.getAddress().getPort() + "/other.xsd";
        List<String> viaRemote = messages(new XercesXmlValidationService()
                .validateText("<order><id>x</id></order>", schema(remote).toFile()));
        List<String> viaMissingFile = messages(new XercesXmlValidationService()
                .validateText("<order><id>x</id></order>", schema("missing/other.xsd").toFile()));

        // the instance error is reported the same way; nothing turns into a schema failure
        assertEquals(viaMissingFile.stream().filter(m -> m.contains("'x'")).count(),
                viaRemote.stream().filter(m -> m.contains("'x'")).count(), viaRemote + " vs " + viaMissingFile);
        assertSchemaLoadedAndDocumentChecked(new XercesXmlValidationService()
                .validateText("<order><id>x</id></order>", schema(remote).toFile()));
    }

    /** The schema compiled (no fallback to a well-formedness check) and the instance error was found. */
    private static void assertSchemaLoadedAndDocumentChecked(List<SAXParseException> problems) {
        List<String> messages = messages(problems);
        assertTrue(messages.stream().noneMatch(m -> m.startsWith("Schema validation error")
                        || m.startsWith("Could not read schema file")), messages.toString());
        assertTrue(messages.stream().anyMatch(m -> m.contains("'x'") && m.contains("integer")), messages.toString());
    }

    private static List<String> messages(List<SAXParseException> problems) {
        return problems.stream().map(p -> String.valueOf(p.getMessage())).toList();
    }

    /** An XSD that imports {@code location} without using it, so it compiles either way. */
    private Path schema(String location) throws Exception {
        Path xsd = dir.resolve("order-" + Math.abs(location.hashCode()) + ".xsd");
        Files.writeString(xsd, "<xs:schema xmlns:xs='http://www.w3.org/2001/XMLSchema'>"
                + "<xs:import namespace='urn:other' schemaLocation='" + location + "'/>"
                + "<xs:element name='order'><xs:complexType><xs:sequence>"
                + "<xs:element name='id' type='xs:integer'/></xs:sequence></xs:complexType></xs:element>"
                + "</xs:schema>");
        return xsd;
    }
}
