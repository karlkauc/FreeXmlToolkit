package org.fxt.freexmltoolkit.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.net.ConnectException;
import java.net.NoRouteToHostException;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.net.UnknownHostException;
import java.net.http.HttpConnectTimeoutException;
import java.nio.channels.UnresolvedAddressException;

import javax.net.ssl.SSLHandshakeException;

import org.fxt.freexmltoolkit.service.NetworkErrors.Kind;
import org.junit.jupiter.api.Test;

/**
 * Every network failure the JDK reports becomes a reason and a remedy the user can act on; the raw message stays for
 * the technical details only. Tests run with {@code fxt.locale=en}.
 */
class NetworkErrorsTest {

    private static final String PKIX = "(certificate_unknown) PKIX path building failed: sun.security.provider.certpath."
            + "SunCertPathBuilderException: unable to find valid certification path to requested target";

    @Test
    void everyKindIsRecognisedByTypeOrMessage() {
        assertEquals(Kind.PROXY_SIGN_IN_REFUSED, NetworkErrors.classify(new IOException("Authentication failure")));
        assertEquals(Kind.PROXY_NEEDS_SIGN_IN, NetworkErrors.classify(new IOException(
                "Unable to tunnel through proxy. Proxy returns \"HTTP/1.1 407 Proxy Authentication Required\"")));
        assertEquals(Kind.PROXY_REFUSED, NetworkErrors.classify(new IOException(
                "Unable to tunnel through proxy. Proxy returns \"HTTP/1.1 403 Forbidden\"")));
        assertEquals(Kind.HOST_UNKNOWN, NetworkErrors.classify(new UnknownHostException("api.gleif.org")));
        assertEquals(Kind.HOST_UNKNOWN, NetworkErrors.classify(new UnresolvedAddressException()));
        assertEquals(Kind.CONNECTION_REFUSED, NetworkErrors.classify(new ConnectException("Connection refused")));
        assertEquals(Kind.TIMEOUT, NetworkErrors.classify(new ConnectException("Connection timed out")));
        assertEquals(Kind.NO_ROUTE, NetworkErrors.classify(new NoRouteToHostException("No route to host")));
        assertEquals(Kind.TIMEOUT, NetworkErrors.classify(new SocketTimeoutException("Read timed out")));
        assertEquals(Kind.TIMEOUT, NetworkErrors.classify(new HttpConnectTimeoutException("HTTP connect timed out")));
        assertEquals(Kind.CERTIFICATE_UNTRUSTED, NetworkErrors.classify(new SSLHandshakeException(PKIX)));
        assertEquals(Kind.CERTIFICATE_INVALID, NetworkErrors.classify(
                new SSLHandshakeException("No subject alternative DNS name matching example.org found.")));
        assertEquals(Kind.TLS_FAILED, NetworkErrors.classify(
                new SSLHandshakeException("Received fatal alert: protocol_version")));
        assertEquals(Kind.OTHER, NetworkErrors.classify(new FileNotFoundException("/tmp/x.xsd")));
        assertEquals(Kind.OTHER, NetworkErrors.classify(new IOException("offline")));
    }

    @Test
    void theCauseChainIsSearched() {
        var wrapped = new IOException("request failed", new RuntimeException(new IOException("Authentication failure")));
        assertEquals(Kind.PROXY_SIGN_IN_REFUSED, NetworkErrors.classify(wrapped));
        assertTrue(NetworkErrors.describe(wrapped).contains("refused the sign-in"));
    }

    @Test
    void reasonAndRemedyAreReadable() {
        var refused = new IOException("Authentication failure");
        assertEquals("the proxy refused the sign-in (NTLM / Kerberos).", NetworkErrors.reason(refused));
        assertTrue(NetworkErrors.remedy(refused).contains("Settings → Network & Security"));

        var host = new UnknownHostException("api.gleif.org");
        assertTrue(NetworkErrors.reason(host).contains("\"api.gleif.org\" could not be found"), NetworkErrors.reason(host));
        assertTrue(NetworkErrors.remedy(host).contains("Test Connection"));

        String tunnel = NetworkErrors.describe(new IOException(
                "Unable to tunnel through proxy. Proxy returns \"HTTP/1.1 403 Forbidden\""));
        assertTrue(tunnel.contains("(HTTP 403)") && tunnel.contains("IT department"), tunnel);

        String timeout = NetworkErrors.describe(new SocketTimeoutException("Read timed out"));
        assertTrue(timeout.contains("did not answer in time") && timeout.contains("timeouts"), timeout);

        String certificate = NetworkErrors.describe(new SSLHandshakeException(PKIX));
        assertTrue(certificate.contains("certificate is not trusted") && certificate.contains("inspects HTTPS"),
                certificate);
    }

    @Test
    void unknownFailuresKeepTheirMessageWithoutRemedy() {
        assertEquals("offline", NetworkErrors.describe(new IOException("offline")));
        assertEquals("IOException", NetworkErrors.describe(new IOException()), "never null, never empty");
        assertEquals("ESMA FIRDS could not be reached: offline",
                NetworkErrors.unreachable("ESMA FIRDS", new IOException("offline")));
        assertEquals("", NetworkErrors.remedy(new IOException("offline")));
    }

    @Test
    void httpStatusesSayWhatTheyMean() {
        assertTrue(NetworkErrors.httpStatus("GLEIF", 401).contains("sign-in is required (HTTP 401)"));
        assertTrue(NetworkErrors.httpStatus("GLEIF", 403).contains("refused access (HTTP 403)"));
        assertTrue(NetworkErrors.httpStatus("GLEIF", 404).contains("nothing at this address (HTTP 404)"));
        assertTrue(NetworkErrors.httpStatus("GLEIF", 407).contains("the proxy requires a sign-in (HTTP 407)"));
        assertTrue(NetworkErrors.httpStatus("GLEIF", 429).contains("too many requests"));
        assertTrue(NetworkErrors.httpStatus("ESMA FIRDS", 504).contains("no answer in time"));
        assertTrue(NetworkErrors.httpStatus("GLEIF", 500).contains("internal error (HTTP 500)"));
        assertEquals("GLEIF answered with HTTP 418.", NetworkErrors.httpStatus("GLEIF", 418));
        assertTrue(NetworkErrors.isGatewayError(503));
        assertFalse(NetworkErrors.isGatewayError(404));
    }

    @Test
    void aNetworkExceptionCarriesKindStatusAndAReadableMessage() {
        URI uri = URI.create("https://release-assets.githubusercontent.com/x.zip");
        NetworkException status = NetworkException.httpStatus(403, uri, null);
        assertEquals(Kind.HTTP_STATUS, status.kind());
        assertEquals(403, status.status());
        assertEquals("release-assets.githubusercontent.com refused access (HTTP 403).", status.getMessage());
        assertTrue(NetworkErrors.remedy(status).contains("IT department"));
        assertEquals(Kind.PROXY_NEEDS_SIGN_IN, NetworkException.httpStatus(407, uri, null).kind());

        IOException raw = new ConnectException("Connection refused");
        IOException wrapped = NetworkException.wrap(raw, uri);
        assertTrue(wrapped instanceof NetworkException);
        assertSame(raw, wrapped.getCause());
        assertTrue(wrapped.getMessage().contains("refused the connection"), wrapped.getMessage());

        IOException local = new FileNotFoundException("/tmp/missing.xsd");
        assertSame(local, NetworkException.wrap(local, uri), "not a network failure: unchanged");
        assertSame(wrapped, NetworkException.wrap(wrapped, uri), "never wrapped twice");
    }
}
