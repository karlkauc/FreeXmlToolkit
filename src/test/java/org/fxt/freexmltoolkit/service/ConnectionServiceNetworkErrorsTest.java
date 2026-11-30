package org.fxt.freexmltoolkit.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Properties;

import org.fxt.freexmltoolkit.di.ServiceRegistry;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import com.sun.net.httpserver.HttpServer;

/**
 * The connection service reports failures in words: an HTTP error status says what it means (not the start of the
 * server's HTML page), a failed connection says why - with the original failure as the cause for the details.
 */
class ConnectionServiceNetworkErrorsTest {

    private static HttpServer server;
    private static ConnectionServiceImpl service;

    @BeforeAll
    static void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/missing", exchange -> respond(exchange, 404, "<html><body>Not Found</body></html>"));
        server.createContext("/broken", exchange -> respond(exchange, 500, "<html>boom</html>"));
        server.createContext("/ok", exchange -> respond(exchange, 200, "fine"));
        server.start();
        PropertiesService properties = mock(PropertiesService.class);
        Properties none = new Properties();
        none.setProperty("manualProxy", "false");
        none.setProperty("useSystemProxy", "false");
        when(properties.loadProperties()).thenReturn(none);
        ServiceRegistry.reset();
        ServiceRegistry.register(PropertiesService.class, properties);
        service = ConnectionServiceImpl.getInstance();
    }

    @AfterAll
    static void stop() {
        server.stop(0);
        ServiceRegistry.reset();
    }

    private static void respond(com.sun.net.httpserver.HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }

    private static URI at(String path) {
        return URI.create("http://127.0.0.1:" + server.getAddress().getPort() + path);
    }

    @Test
    void anErrorStatusSaysWhatItMeans() {
        var notFound = assertThrows(ConnectionService.FetchFailedException.class,
                () -> service.getTextContentFromURL(at("/missing")));
        assertEquals(404, notFound.status());
        assertEquals("127.0.0.1 has nothing at this address (HTTP 404).", notFound.getMessage());
        assertTrue(notFound.getCause() instanceof NetworkException network && network.status() == 404);

        var broken = assertThrows(ConnectionService.FetchFailedException.class,
                () -> service.getTextContentFromURL(at("/broken")));
        assertTrue(broken.getMessage().contains("internal error (HTTP 500)"), broken.getMessage());
        assertTrue(!broken.getMessage().contains("<html>"), "not the server's error page");

        assertEquals("fine", service.getTextContentFromURL(at("/ok")).strip());
    }

    @Test
    void aRefusedConnectionSaysWhyAndKeepsTheCause() throws IOException {
        int closedPort;
        try (ServerSocket socket = new ServerSocket(0)) {
            closedPort = socket.getLocalPort();
        }
        URI uri = URI.create("http://127.0.0.1:" + closedPort + "/x");

        IOException binary = assertThrows(IOException.class, () -> service.fetchBinary(uri));
        assertTrue(binary instanceof NetworkException, binary.toString());
        assertEquals(NetworkErrors.Kind.CONNECTION_REFUSED, ((NetworkException) binary).kind());
        assertTrue(binary.getMessage().contains("refused the connection"), binary.getMessage());
        assertTrue(binary.getCause() instanceof java.net.ConnectException, "the original stays the cause");

        var text = assertThrows(ConnectionService.FetchFailedException.class, () -> service.getTextContentFromURL(uri));
        assertEquals(0, text.status());
        assertTrue(text.getMessage().startsWith("127.0.0.1 could not be reached: the server refused the connection."),
                text.getMessage());
        assertEquals(NetworkErrors.Kind.CONNECTION_REFUSED, NetworkErrors.classify(text));
    }
}
