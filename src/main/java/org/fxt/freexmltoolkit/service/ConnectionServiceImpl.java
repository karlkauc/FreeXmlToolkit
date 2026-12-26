/*
 * FreeXMLToolkit - Universal Toolkit for XML
 * Copyright (c) Karl Kauc 2024.
 *
 *  Licensed under the Apache License, Version 2.0 (the "License");
 *  you may not use this file except in compliance with the License.
 *  You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 *  Unless required by applicable law or agreed to in writing, software
 *  distributed under the License is distributed on an "AS IS" BASIS,
 *  WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 *  See the License for the specific language governing permissions and
 *  limitations under the License.
 *
 */

package org.fxt.freexmltoolkit.service;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.Authenticator;
import java.net.HttpURLConnection;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.KeyManagementException;
import java.security.NoSuchAlgorithmException;
import java.security.cert.X509Certificate;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;

import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.fxt.freexmltoolkit.di.ServiceRegistry;
import org.fxt.freexmltoolkit.domain.ConnectionResult;

/**
 * Implementation of the ConnectionService interface.
 * Provides methods for executing HTTP requests and retrieving text content from URLs.
 * Uses native Java HttpsURLConnection for better corporate environment compatibility.
 */
public class ConnectionServiceImpl implements ConnectionService {

    private static final Logger logger = LogManager.getLogger(ConnectionServiceImpl.class);
    private static final ConnectionServiceImpl instance = new ConnectionServiceImpl();
    private final PropertiesService propertiesService = ServiceRegistry.get(PropertiesService.class);

    private ConnectionServiceImpl() {
    }

    /**
     * Returns the singleton instance of ConnectionServiceImpl.
     *
     * @return the singleton instance
     */
    public static ConnectionServiceImpl getInstance() {
        return instance;
    }

    /**
     * Retrieves the text content from the specified URL.
     *
     * @param uri the URI of the target URL
     * @return a String containing the text content of the URL
     */
    @Override
    public String getTextContentFromURL(URI uri) {
        HttpURLConnection connection = null;
        String host = uri.getHost() != null ? uri.getHost() : uri.toString();
        try {
            ConnectionAttempt attempt = openConnectionFollowingRedirects(uri, propertiesService.loadProperties());
            connection = attempt.connection();
            int status = attempt.responseCode();
            if (status >= 200 && status < 400) {
                return readResponse(connection);
            }
            // what the status means, not the start of the server's HTML error page
            NetworkException failure = NetworkException.httpStatus(status, attempt.finalUri(), null);
            throw new FetchFailedException(status, failure.getMessage(), failure);
        } catch (FetchFailedException e) {
            throw e;
        } catch (Exception e) {
            IOException io = e instanceof IOException x ? x : new IOException(e.getMessage(), e);
            IOException failure = NetworkException.wrap(io, uri);
            logger.warn("HTTP request failed for {}: {} ({})", uri, e.getClass().getSimpleName(), e.getMessage());
            throw new FetchFailedException(0, NetworkErrors.unreachable(host, failure), failure);
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    /**
     * Executes an HTTP request to the specified URL using saved properties.
     *
     * @param uri the URI of the target URL
     * @return a ConnectionResult object containing the details of the HTTP response
     */
    @Override
    public ConnectionResult executeHttpRequest(URI uri) {
        Properties properties = propertiesService.loadProperties();
        return testHttpRequest(uri, properties);
    }

    /**
     * Executes an HTTP request using a transient set of properties, for testing purposes.
     *
     * @param uri            the URI of the target URL
     * @param testProperties a Properties object containing the connection settings to test
     * @return a ConnectionResult object containing the details of the HTTP response
     */
    @Override
    public ConnectionResult testHttpRequest(URI uri, Properties testProperties) {
        long start = System.currentTimeMillis();
        HttpURLConnection connection = null;

        try {
            ConnectionAttempt attempt = openConnectionFollowingRedirects(uri, testProperties);
            connection = attempt.connection();

            // Read final response
            String responseBody = readResponse(connection);

            logger.debug("HTTP request completed: {} - Status: {}, Response length: {} (after {} redirects)",
                    attempt.finalUri(), attempt.responseCode(), responseBody.length(), attempt.redirectCount());

            return new ConnectionResult(
                    attempt.finalUri(),
                    attempt.responseCode(),
                    System.currentTimeMillis() - start,
                    getHeaders(connection),
                    responseBody
            );

        } catch (Exception e) {
            // Log as WARN instead of ERROR since connection failures are expected in some network environments
            // (e.g., blocked URLs, offline mode, proxy issues)
            logger.warn("HTTP request failed for {}: {} ({})", uri, e.getClass().getSimpleName(), e.getMessage());
            logger.debug("Full stack trace:", e);  // Full trace only in DEBUG mode
            return new ConnectionResult(
                    uri,
                    0,
                    System.currentTimeMillis() - start,
                    new String[0],
                    NetworkErrors.describe(e)
            );
        } finally {
            // Always disconnect to release resources immediately
            if (connection != null) {
                connection.disconnect();
                logger.debug("HTTP connection closed for: {}", uri);
            }
        }
    }

    /**
     * Fetches {@code uri} as raw bytes, reusing the exact same proxy/authentication/SSL/redirect
     * handling as {@link #testHttpRequest(URI, Properties)}. Used by {@link SchemaResourceCache}
     * so remote schema downloads go through the configured corporate-proxy settings instead of
     * bypassing them (which yields HTTP 407 behind an authenticating proxy).
     *
     * @param uri the URI of the target resource
     * @return the raw HTTP response
     * @throws IOException on a transport-level failure (DNS, connection refused, TLS, etc.)
     */
    @Override
    public BinaryResponse fetchBinary(URI uri) throws IOException {
        return fetchBinary(uri, propertiesService.loadProperties());
    }

    @Override
    public BinaryResponse fetchBinary(URI uri, java.time.Duration connectTimeout) throws IOException {
        Properties properties = new Properties();
        properties.putAll(propertiesService.loadProperties());
        int setting = ProxySettings.from(properties).connectTimeoutMs();
        long shorter = Math.min(setting, Math.max(1000, connectTimeout.toMillis()));
        properties.setProperty(ProxySettings.KEY_CONNECT_TIMEOUT, String.valueOf(Math.max(1, shorter / 1000)));
        return fetchBinary(uri, properties);
    }

    private BinaryResponse fetchBinary(URI uri, Properties properties) throws IOException {
        HttpURLConnection connection = null;

        try {
            ConnectionAttempt attempt = openConnectionFollowingRedirects(uri, properties);
            connection = attempt.connection();

            byte[] body = readResponseBytes(connection);

            logger.debug("Binary HTTP request completed: {} - Status: {}, Body length: {} (after {} redirects)",
                    attempt.finalUri(), attempt.responseCode(), body.length, attempt.redirectCount());

            return new BinaryResponse(attempt.finalUri(), attempt.responseCode(), getSingleValuedHeaders(connection), body);
        } catch (IOException e) {
            // a readable message (proxy sign-in, certificate, DNS …) with the original as cause
            throw NetworkException.wrap(e, uri);
        } catch (Exception e) {
            // Transport-level failures must surface as IOException (never swallowed into a status)
            throw NetworkException.wrap(new IOException(e.getMessage(), e), uri);
        } finally {
            if (connection != null) {
                connection.disconnect();
                logger.debug("Binary HTTP connection closed for: {}", uri);
            }
        }
    }

    /** Max response body kept from a POST (the telemetry API answers with tiny JSON documents). */
    private static final int MAX_POST_RESPONSE_BYTES = 64 * 1024;

    /** Redirects followed by the GET paths (including HTTP → HTTPS). */
    private static final int MAX_REDIRECTS = 5;

    /**
     * POSTs {@code jsonBody} through a connection from {@link #newConnection} (proxy, proxy
     * authentication, SSL as configured). Redirects are not followed for POST.
     */
    @Override
    public HttpPostResult postJson(URI uri, String jsonBody, Duration timeout) throws IOException {
        return post(uri, jsonBody, timeout, java.util.Map.of(), MAX_POST_RESPONSE_BYTES);
    }

    /** Larger answers of data APIs (OpenFIGI: about 80 KB per instrument with many listings). */
    private static final int MAX_DATA_POST_RESPONSE_BYTES = 32 * 1024 * 1024;

    @Override
    public HttpPostResult postJson(URI uri, String jsonBody, Duration timeout, java.util.Map<String, String> headers)
            throws IOException {
        return post(uri, jsonBody, timeout, headers == null ? java.util.Map.of() : headers, MAX_DATA_POST_RESPONSE_BYTES);
    }

    private HttpPostResult post(URI uri, String jsonBody, Duration timeout, java.util.Map<String, String> headers,
                                int maxResponseBytes) throws IOException {
        Properties properties = propertiesService.loadProperties();
        HttpURLConnection connection = null;
        int timeoutMs = (int) Math.max(1, Math.min(Integer.MAX_VALUE, timeout == null ? 10_000 : timeout.toMillis()));
        try {
            connection = newConnection(uri, properties);
            connection.setRequestMethod("POST");
            connection.setInstanceFollowRedirects(false);
            connection.setDoOutput(true);
            connection.setConnectTimeout(timeoutMs);
            connection.setReadTimeout(timeoutMs);
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            connection.setRequestProperty("Accept", "application/json");
            headers.forEach(connection::setRequestProperty);
            byte[] bytes = (jsonBody == null ? "" : jsonBody).getBytes(StandardCharsets.UTF_8);
            connection.setFixedLengthStreamingMode(bytes.length);
            try (OutputStream os = connection.getOutputStream()) {
                os.write(bytes);
            }
            int status = connection.getResponseCode();
            String body = readPostResponse(connection, status, maxResponseBytes);
            logger.debug("HTTP POST completed: {} - Status: {}", uri, status);
            return new HttpPostResult(status, body);
        } catch (IOException e) {
            throw NetworkException.wrap(e, uri);
        } catch (Exception e) {
            throw NetworkException.wrap(new IOException(e.getMessage(), e), uri);
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    /**
     * A connection to {@code uri} with the saved settings, not yet connected: for callers that stream
     * a download or set their own headers. They must not open connections any other way.
     */
    @Override
    public HttpURLConnection openConnection(URI uri) throws IOException {
        try {
            return newConnection(uri, propertiesService.loadProperties());
        } catch (IOException e) {
            throw e;
        } catch (Exception e) {
            throw new IOException(e.getMessage(), e);
        }
    }

    @Override
    public HttpURLConnection openVerifiedConnection(URI uri) throws IOException {
        try {
            return newConnection(uri, withCertificateValidation(propertiesService.loadProperties()));
        } catch (IOException e) {
            throw e;
        } catch (Exception e) {
            throw new IOException(e.getMessage(), e);
        }
    }

    @Override
    public ConnectionResult executeVerifiedHttpRequest(URI uri) {
        return testHttpRequest(uri, withCertificateValidation(propertiesService.loadProperties()));
    }

    /** @return a copy of {@code properties} with the certificate bypass switched off */
    static Properties withCertificateValidation(Properties properties) {
        Properties copy = new Properties();
        copy.putAll(properties);
        copy.setProperty("ssl.trustAllCerts", "false");
        return copy;
    }

    /** Answers of binary POSTs (time-stamp tokens are a few KB). */
    private static final int MAX_BINARY_POST_RESPONSE_BYTES = 1024 * 1024;

    @Override
    public BinaryResponse postBinary(URI uri, String contentType, String accept, byte[] body, Duration timeout)
            throws IOException {
        Properties properties = propertiesService.loadProperties();
        HttpURLConnection connection = null;
        int timeoutMs = (int) Math.max(1, Math.min(Integer.MAX_VALUE, timeout == null ? 10_000 : timeout.toMillis()));
        try {
            connection = newConnection(uri, properties);
            connection.setRequestMethod("POST");
            connection.setInstanceFollowRedirects(false);
            connection.setDoOutput(true);
            connection.setConnectTimeout(timeoutMs);
            connection.setReadTimeout(timeoutMs);
            connection.setRequestProperty("Content-Type", contentType);
            if (accept != null) {
                connection.setRequestProperty("Accept", accept);
            }
            byte[] bytes = body == null ? new byte[0] : body;
            connection.setFixedLengthStreamingMode(bytes.length);
            try (OutputStream os = connection.getOutputStream()) {
                os.write(bytes);
            }
            int status = connection.getResponseCode();
            java.util.Map<String, String> headers = new java.util.LinkedHashMap<>();
            connection.getHeaderFields().forEach((name, values) -> {
                if (name != null && values != null && !values.isEmpty()) {
                    headers.put(name, values.get(0));
                }
            });
            byte[] answer;
            try (InputStream in = status >= 400 ? connection.getErrorStream() : connection.getInputStream()) {
                answer = in == null ? new byte[0] : in.readNBytes(MAX_BINARY_POST_RESPONSE_BYTES);
            }
            logger.debug("HTTP POST (binary) completed: {} - Status: {}", uri, status);
            return new BinaryResponse(uri, status, headers, answer);
        } catch (IOException e) {
            throw NetworkException.wrap(e, uri);
        } catch (Exception e) {
            throw NetworkException.wrap(new IOException(e.getMessage(), e), uri);
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    private static String readPostResponse(HttpURLConnection connection, int status, int maxBytes) {
        try (InputStream in = status >= 400 ? connection.getErrorStream() : connection.getInputStream()) {
            if (in == null) {
                return "";
            }
            return new String(in.readNBytes(maxBytes), StandardCharsets.UTF_8);
        } catch (IOException e) {
            return "";
        }
    }

    /**
     * Result of {@link #openConnectionFollowingRedirects(URI, Properties)}: a connection
     * positioned after the final (non-redirect) response code has been read. The caller is
     * responsible for reading the body and disconnecting.
     *
     * @param connection    the final connection
     * @param finalUri      the URI actually connected to (after following any redirects)
     * @param responseCode  the final HTTP response code
     * @param redirectCount how many redirects were followed
     */
    private record ConnectionAttempt(HttpURLConnection connection, URI finalUri, int responseCode, int redirectCount) {}

    /**
     * Opens a GET to {@code uri} with the settings in {@code properties} and follows up to
     * {@link #MAX_REDIRECTS} redirects (including HTTP → HTTPS), each through {@link #newConnection}.
     *
     * @return the final connection, positioned after the response code has been read
     */
    private ConnectionAttempt openConnectionFollowingRedirects(URI uri, Properties properties) throws Exception {
        logger.debug("HTTP GET {}", uri);
        HttpURLConnection connection = newGet(uri, properties);
        int responseCode = connection.getResponseCode();
        URI finalUri = uri;
        int redirectCount = 0;
        while (responseCode >= 300 && responseCode < 400 && redirectCount < MAX_REDIRECTS) {
            String location = connection.getHeaderField("Location");
            if (location == null || location.isEmpty()) {
                logger.warn("Redirect response {} without Location header for: {}", responseCode, finalUri);
                break;
            }
            connection.disconnect();
            URI redirectUri = location.startsWith("http://") || location.startsWith("https://")
                    ? new URI(location) : finalUri.resolve(location);
            logger.debug("Following redirect {} → {} ({})", responseCode, redirectUri, redirectCount + 1);
            // A public server must not send the request on to an address of the internal network. A request that
            // was meant for an internal server in the first place may move on inside it.
            requireSafeRedirect(finalUri, redirectUri);
            connection = newGet(redirectUri, properties);
            responseCode = connection.getResponseCode();
            finalUri = redirectUri;
            redirectCount++;
        }
        return new ConnectionAttempt(connection, finalUri, responseCode, redirectCount);
    }

    private HttpURLConnection newGet(URI uri, Properties properties) throws Exception {
        HttpURLConnection connection = newConnection(uri, properties);
        connection.setRequestMethod("GET");
        connection.setInstanceFollowRedirects(false);
        connection.setRequestProperty("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8");
        return connection;
    }

    /** System property (set by the test task): a request on the FX thread fails instead of only being logged. */
    static final String FAIL_ON_FX_THREAD = "fxt.network.failOnFxThread";
    private static final java.util.concurrent.atomic.AtomicBoolean fxThreadReported =
            new java.util.concurrent.atomic.AtomicBoolean();

    /**
     * A request on the FX thread freezes the window until the server answers or the timeout is over. Tests fail on
     * it; for users it is logged once per session, with the stack that shows the caller.
     */
    private static void checkNotOnFxThread() {
        // by name: Platform.isFxApplicationThread() would load the toolkit on the command line
        if (!"JavaFX Application Thread".equals(Thread.currentThread().getName())) {
            return;
        }
        if (Boolean.getBoolean(FAIL_ON_FX_THREAD)) {
            // an Error: callers catch Exception and would hide it
            throw new AssertionError("Network access on the JavaFX Application Thread: run it on a worker");
        }
        if (fxThreadReported.compareAndSet(false, true)) {
            logger.warn("Network access on the FX thread", new IllegalStateException("network access on the FX thread"));
        }
    }

    /**
     * The one place where the application opens HTTP connections: proxy for this URL (mode,
     * exceptions), proxy authentication (credentials or Windows sign-on, set on this connection
     * only), timeouts, User-Agent and — when switched on — the per-connection certificate bypass.
     */
    HttpURLConnection newConnection(URI uri, Properties properties) throws Exception {
        checkNotOnFxThread();
        ProxySettings settings = ProxySettings.from(properties);
        Proxy proxy = proxyFor(settings, uri);
        URL url = uri.toURL();
        // Delegate to the ProxySelector (the system's with PAC/WPAD, wrapped by SettingsProxySelector) without a proxy
        java.net.URLConnection opened = proxy == null ? url.openConnection() : url.openConnection(proxy);
        if (!(opened instanceof HttpURLConnection connection)) {
            // a file:, ftp: or jar: URL (telemetry 3.8.0: ClassCastException from "Open from URL")
            throw new IllegalArgumentException("Only http and https addresses can be fetched: " + uri.getScheme()
                    + ":");
        }
        connection.setAuthenticator(ProxyAuthenticator.forSettings(settings));
        connection.setConnectTimeout(settings.connectTimeoutMs());
        connection.setReadTimeout(settings.readTimeoutMs());
        connection.setRequestProperty("User-Agent",
                "FreeXmlToolkit/" + org.fxt.freexmltoolkit.util.VersionUtil.getVersion());

        // SECURITY: the bypass applies ONLY to this connection, never to the JVM-global
        // HttpsURLConnection defaults (see applySslBypassToConnection).
        boolean trustAllCerts = Boolean.parseBoolean(properties.getProperty("ssl.trustAllCerts", "false"));
        if (trustAllCerts && connection instanceof HttpsURLConnection httpsConnection) {
            logger.warn("!!! SECURITY WARNING !!! SSL certificate validation is disabled for {}", uri);
            try {
                applySslBypassToConnection(httpsConnection);
            } catch (Exception sslEx) {
                logger.warn("Failed to apply SSL bypass, using default SSL settings: {}", sslEx.getMessage());
            }
        }
        return connection;
    }

    /**
     * Applies SSL bypass settings to a specific HTTPS connection.
     *
     * <p><b>Security:</b> the trust-all behaviour is intentionally scoped to the single supplied
     * connection. The JVM-global {@code HttpsURLConnection} defaults are never modified, so
     * disabling certificate validation here cannot leak into unrelated HTTPS connections (e.g.
     * auto-update downloads), which must always validate certificates.
     */
    private void applySslBypassToConnection(HttpsURLConnection httpsConnection) throws NoSuchAlgorithmException, KeyManagementException {
        // Create trust-all manager for this specific connection
        TrustManager[] trustAllCerts = new TrustManager[]{
                new X509TrustManager() {
                    @Override
                    public X509Certificate[] getAcceptedIssuers() {
                        return new X509Certificate[0];
                    }

                    @Override
                    public void checkClientTrusted(X509Certificate[] certs, String authType) {
                        // Trust all
                    }

                    @Override
                    public void checkServerTrusted(X509Certificate[] certs, String authType) {
                        // Trust all
                    }
                }
        };
        
        // Create SSL context for this connection
        SSLContext sc = SSLContext.getInstance("TLS");
        sc.init(null, trustAllCerts, new java.security.SecureRandom());
        
        // Apply to this specific connection
        httpsConnection.setSSLSocketFactory(sc.getSocketFactory());
        httpsConnection.setHostnameVerifier((hostname, session) -> true);
        
        logger.debug("SSL bypass applied to connection for: {}", httpsConnection.getURL());
    }

    @Override
    public Proxy resolveProxy() {
        return proxyFor(ProxySettings.from(propertiesService.loadProperties()), null);
    }

    /**
     * The proxy for {@code uri} (nullable: no URL known):
     * <ul>
     *   <li>{@link Proxy#NO_PROXY}: no proxy, a configured exception or a local address</li>
     *   <li>a proxy: the manual one, or the system proxy found by {@link SystemProxyDetector}</li>
     *   <li>{@code null}: system mode without a static proxy — the ProxySelector decides (PAC/WPAD)</li>
     * </ul>
     */
    static Proxy proxyFor(ProxySettings settings, URI uri) {
        if (uri != null && settings.bypasses(uri.getHost())) {
            return Proxy.NO_PROXY;
        }
        return switch (settings.mode()) {
            case NONE -> Proxy.NO_PROXY;
            case MANUAL -> {
                Proxy manual = settings.manualProxy();
                if (manual == null) {
                    logger.warn("Manual proxy selected without a valid host and port; connecting directly");
                    yield Proxy.NO_PROXY;
                }
                yield manual;
            }
            case SYSTEM -> {
                Optional<SystemProxyDetector.ProxyConfig> detected = SystemProxyDetector.detectSystemProxy();
                if (detected.isPresent()) {
                    SystemProxyDetector.ProxyConfig config = detected.get();
                    yield new Proxy(Proxy.Type.HTTP, InetSocketAddress.createUnresolved(config.host(), config.port()));
                }
                yield null;
            }
        };
    }

    /**
     * Applies the saved settings JVM-wide, for every connection the application does not open
     * itself (libraries, WebView): the {@link SettingsProxySelector} and the proxy
     * {@link Authenticator}. Called at startup and whenever the settings are saved.
     */
    public void applyGlobalSettings() {
        Properties properties = propertiesService.loadProperties();
        applyGlobalSettings(ProxySettings.from(properties));
        SystemTrust.install(SystemTrust.enabled(properties));
    }

    static void applyGlobalSettings(ProxySettings settings) {
        SettingsProxySelector.install(settings);
        Authenticator.setDefault(ProxyAuthenticator.forSettings(settings));
        // Web servers never get the signed-in Windows user: with "allHosts" any server a document names could ask for
        // an NTLM response. Proxies do not depend on this property (the JDK checks it for servers only).
        System.setProperty("jdk.http.ntlm.transparentAuth", "disabled");
        applyKerberosSignOn(settings.windowsSignOn(), isWindows());
    }

    /**
     * Kerberos (Negotiate) at a proxy with the signed-in Windows user: Java's own Kerberos needs a krb5
     * configuration and a ticket cache a Windows PC does not have, so the JDK's SSPI bridge is used
     * ({@code sun.security.jgss.native}), with the tickets of the logon session
     * ({@code javax.security.auth.useSubjectCredsOnly=false}). Without it the JDK falls back to NTLM, which
     * many proxies refuse. Values given on the command line win; read on first use (a change needs a restart).
     */
    static void applyKerberosSignOn(boolean windowsSignOn, boolean windows) {
        if (!windows || !windowsSignOn) {
            return;
        }
        if (System.getProperty("sun.security.jgss.native") == null) {
            System.setProperty("sun.security.jgss.native", "true");
        }
        if (System.getProperty("javax.security.auth.useSubjectCredsOnly") == null) {
            System.setProperty("javax.security.auth.useSubjectCredsOnly", "false");
        }
    }

    private static boolean isWindows() {
        return System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT).startsWith("windows");
    }

    @Override
    public Map<String, String> xprocProxies() {
        Proxy proxy = proxyFor(ProxySettings.from(propertiesService.loadProperties()), null);
        Map<String, String> proxies = new HashMap<>();
        if (proxy != null && proxy.type() == Proxy.Type.HTTP
                && proxy.address() instanceof InetSocketAddress address) {
            String target = "http://" + address.getHostString() + ":" + address.getPort();
            proxies.put("http", target);
            proxies.put("https", target);
        }
        return proxies;
    }

    /**
     * Reads the response from an HTTP connection
     */
    private String readResponse(HttpURLConnection connection) throws IOException {
        StringBuilder response = new StringBuilder();
        
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(
                        connection.getResponseCode() >= 400 ? 
                                connection.getErrorStream() : connection.getInputStream(),
                        StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                response.append(line).append("\n");
            }
        }
        
        return response.toString();
    }

    /**
     * Reads the raw response body bytes from an HTTP connection.
     *
     * <p>On an error status (&ge;400) the error stream is read on a best-effort basis: proxies
     * and servers don't always provide one, and the cache callers of {@link #fetchBinary} only
     * need the status code and headers in that case, so a missing/unreadable error body yields an
     * empty array rather than an exception.
     */
    private byte[] readResponseBytes(HttpURLConnection connection) throws IOException {
        if (connection.getResponseCode() >= 400) {
            try (InputStream errorStream = connection.getErrorStream()) {
                return errorStream != null ? errorStream.readAllBytes() : new byte[0];
            } catch (IOException e) {
                return new byte[0];
            }
        }
        try (InputStream is = connection.getInputStream()) {
            return is.readAllBytes();
        }
    }

    /**
     * Extracts headers from an HTTP connection
     */
    private String[] getHeaders(HttpURLConnection connection) {
        return connection.getHeaderFields().entrySet().stream()
                .filter(entry -> entry.getKey() != null)
                .map(entry -> entry.getKey() + ": " + String.join(", ", entry.getValue()))
                .toArray(String[]::new);
    }

    /**
     * Extracts the single-valued response headers used by {@link SchemaResourceCache}
     * (Content-Type, Last-Modified, ETag, Content-Length).
     */
    private Map<String, String> getSingleValuedHeaders(HttpURLConnection connection) {
        Map<String, String> headers = new HashMap<>();
        for (String key : new String[]{"Content-Type", "Last-Modified", "ETag", "Content-Length"}) {
            String value = connection.getHeaderField(key);
            if (value != null) {
                headers.put(key, value);
            }
        }
        return headers;
    }

    /** @throws IOException when {@code from} is a public address and {@code to} is not */
    static void requireSafeRedirect(URI from, URI to) throws IOException {
        if (org.fxt.freexmltoolkit.util.PathValidator.isUrlSafeToAccess(from.toString())
                && !org.fxt.freexmltoolkit.util.PathValidator.isUrlSafeToAccess(to.toString())) {
            throw new IOException("Refused: " + from.getHost() + " redirects to an address of the internal network");
        }
    }
}
