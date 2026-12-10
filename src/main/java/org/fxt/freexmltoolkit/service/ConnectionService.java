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

import java.io.IOException;
import java.net.Proxy;
import java.net.URI;
import java.time.Duration;
import java.util.Map;

import org.fxt.freexmltoolkit.domain.ConnectionResult;

/**
 * The ConnectionService interface provides methods for executing HTTP requests and retrieving text content from URLs.
 */
public interface ConnectionService {

    /**
     * Resolves the current proxy from application settings.
     *
     * <p>Return value semantics:
     * <ul>
     *   <li>{@code non-null Proxy} (not NO_PROXY): Use this explicit proxy</li>
     *   <li>{@code Proxy.NO_PROXY}: User explicitly chose no proxy — bypass all</li>
     *   <li>{@code null}: Delegate to Java's ProxySelector (PAC/WPAD support)</li>
     * </ul>
     *
     * @return a Proxy instance, {@link Proxy#NO_PROXY}, or null to delegate to ProxySelector
     */
    Proxy resolveProxy();

    /**
     * Executes an HTTP request to the specified URL.
     *
     * @param url the URI of the target URL
     * @return a ConnectionResult object containing the details of the HTTP response
     */
    ConnectionResult executeHttpRequest(URI url);

    /**
     * Retrieves the text content from the specified URL.
     *
     * @param uri the URI of the target URL
     * @return a String containing the text content of the URL
     * @throws FetchFailedException when the server answered with an error status or no answer arrived
     */
    String getTextContentFromURL(URI uri);

    /**
     * A URL could not be fetched: the server answered with an error status ({@link #status()} &ge; 400),
     * or no answer arrived ({@link #status()} {@code 0}: DNS, proxy, TLS, timeout). The URL or the network
     * is at fault, not the application - callers show it without reporting an error.
     */
    final class FetchFailedException extends RuntimeException {
        private static final long serialVersionUID = 1L;
        private final int status;

        public FetchFailedException(int status, String message) {
            super(message);
            this.status = status;
        }

        /** @param cause the failure behind it (a {@link NetworkException} for the remedy and details) */
        public FetchFailedException(int status, String message, Throwable cause) {
            super(message, cause);
            this.status = status;
        }

        /** @return the HTTP status, {@code 0} when no answer arrived */
        public int status() {
            return status;
        }
    }

    /**
     * Executes an HTTP request using a transient set of properties, for testing purposes.
     *
     * @param url the URI of the target URL
     * @param testProperties a Properties object containing the connection settings to test
     * @return a ConnectionResult object containing the details of the HTTP response
     */
    ConnectionResult testHttpRequest(URI url, java.util.Properties testProperties);

    /**
     * Raw HTTP GET result (bytes, not decoded text).
     *
     * @param finalUri the URI actually fetched (after following any redirects)
     * @param status   the HTTP status code
     * @param headers  single-valued response headers (e.g. Content-Type, Last-Modified, ETag, Content-Length)
     * @param body     the raw response body bytes
     */
    record BinaryResponse(URI finalUri, int status, Map<String, String> headers, byte[] body) {}

    /**
     * Fetches {@code uri} as raw bytes with the configured proxy/authentication/SSL settings.
     *
     * <p>Unlike {@link #executeHttpRequest(URI)}, transport failures (DNS, connection refused,
     * TLS errors, etc.) are propagated as {@link IOException} rather than folded into a status
     * code, so callers can surface the root cause.
     *
     * @param uri the URI of the target resource
     * @return the raw HTTP response
     * @throws IOException on a transport-level failure
     */
    default BinaryResponse fetchBinary(URI uri) throws IOException {
        throw new UnsupportedOperationException("fetchBinary not supported");
    }

    /**
     * As {@link #fetchBinary(URI)}, waiting at most {@code connectTimeout} for the connection (never longer than the
     * setting): for downloads in the middle of other work, such as a schema import during validation.
     */
    default BinaryResponse fetchBinary(URI uri, java.time.Duration connectTimeout) throws IOException {
        return fetchBinary(uri);
    }

    /**
     * Result of {@link #postJson(URI, String, Duration)}.
     *
     * @param status the HTTP status code
     * @param body   the response body (UTF-8, possibly empty; error bodies are read best-effort)
     */
    record HttpPostResult(int status, String body) {}

    /**
     * POSTs a JSON document ({@code Content-Type: application/json; charset=utf-8}) with the
     * configured proxy/proxy-authentication/SSL settings — the same resolution as the GET
     * paths, so it works behind authenticating corporate proxies. Redirects are
     * <b>not</b> followed. The {@code User-Agent} is {@code FreeXmlToolkit/<version>}.
     *
     * @param uri      the target URI
     * @param jsonBody the request body
     * @param timeout  connect and read timeout
     * @return the status code and response body (any status, including 4xx/5xx)
     * @throws IOException on a transport-level failure (DNS, connection refused, TLS, timeout)
     */
    default HttpPostResult postJson(URI uri, String jsonBody, Duration timeout) throws IOException {
        throw new UnsupportedOperationException("postJson not supported");
    }

    /**
     * Like {@link #postJson(URI, String, Duration)} with extra request headers (e.g. an API key) and room for larger
     * answers (data APIs).
     *
     * @param headers extra headers; never logged
     */
    default HttpPostResult postJson(URI uri, String jsonBody, Duration timeout, java.util.Map<String, String> headers)
            throws IOException {
        throw new UnsupportedOperationException("postJson not supported");
    }

    /**
     * POSTs raw bytes (e.g. an RFC 3161 time-stamp query) with the configured proxy/proxy-authentication/SSL settings,
     * like {@link #postJson(URI, String, Duration)}. Redirects are not followed.
     *
     * @param contentType the request's {@code Content-Type}; also sent as {@code Accept} for the matching reply type
     *                    when {@code accept} is null
     * @param accept      the {@code Accept} header, or {@code null}
     * @return status, headers and body (at most 1 MB)
     * @throws IOException on a transport-level failure
     */
    default BinaryResponse postBinary(URI uri, String contentType, String accept, byte[] body, Duration timeout)
            throws IOException {
        throw new UnsupportedOperationException("postBinary not supported");
    }

    /**
     * A connection to {@code uri} configured like every other one of this service (proxy for the URL,
     * proxy authentication, timeouts, User-Agent, certificate settings) but not yet connected: for
     * callers that set their own method and headers or stream a large download. Code that needs an
     * HTTP connection gets it here and never opens one itself.
     *
     * @param uri the target
     * @return the unconnected connection
     * @throws IOException if the URL cannot be opened
     */
    default java.net.HttpURLConnection openConnection(URI uri) throws IOException {
        throw new UnsupportedOperationException("openConnection not supported");
    }

    /**
     * {@link #openConnection(URI)} that always validates the server certificate, also when
     * "Trust all certificates" ({@code ssl.trustAllCerts}) is on: for application updates, whose
     * integrity rests on TLS (the download and the digest it is checked against).
     *
     * @param uri the target
     * @return the unconnected connection
     * @throws IOException if the URL cannot be opened
     */
    default java.net.HttpURLConnection openVerifiedConnection(URI uri) throws IOException {
        return openConnection(uri);
    }

    /**
     * {@link #executeHttpRequest(URI)} that always validates the server certificate (see
     * {@link #openVerifiedConnection(URI)}).
     */
    default ConnectionResult executeVerifiedHttpRequest(URI uri) {
        return executeHttpRequest(uri);
    }

    /**
     * The proxies for XML Calabash's {@code p:http-request} (which uses its own HTTP client): scheme
     * ({@code http}, {@code https}) to proxy URI, empty when connecting directly or when the system
     * decides per URL (PAC).
     *
     * @return the proxy map for {@code XmlCalabashBuilder.getProxies()}
     */
    default Map<String, String> xprocProxies() {
        return Map.of();
    }
}
