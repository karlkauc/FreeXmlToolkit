package org.fxt.freexmltoolkit.service;

import java.io.IOException;
import java.net.URI;

/**
 * A failed connection with a message the user can read ({@link NetworkErrors#describe}) and the original failure as
 * its cause (for the technical details and the stack signature of an error report). Thrown by {@link
 * ConnectionServiceImpl}, so every {@code e.getMessage()} further up says what happened and what to do.
 */
public final class NetworkException extends IOException {

    private final NetworkErrors.Kind kind;
    private final int status;
    private final String host;

    private NetworkException(String message, Throwable cause, NetworkErrors.Kind kind, int status, String host) {
        super(message, cause);
        this.kind = kind;
        this.status = status;
        this.host = host;
    }

    /**
     * @param cause a failure {@link NetworkErrors#classify} recognises
     * @param uri   the address that was asked, may be null
     * @return the failure with a readable message
     */
    public static NetworkException of(Throwable cause, URI uri) {
        return new NetworkException(NetworkErrors.describe(cause), cause, NetworkErrors.classify(cause), 0, hostOf(uri));
    }

    /**
     * @param status the HTTP error status the server answered with
     * @param uri    the address that was asked, may be null
     * @param cause  the underlying exception, may be null
     * @return the answer as a failure: "{host} answered with HTTP n" with what the status means
     */
    public static NetworkException httpStatus(int status, URI uri, Throwable cause) {
        String host = hostOf(uri);
        NetworkErrors.Kind kind = status == 407 ? NetworkErrors.Kind.PROXY_NEEDS_SIGN_IN : NetworkErrors.Kind.HTTP_STATUS;
        return new NetworkException(NetworkErrors.httpStatus(host == null ? "?" : host, status), cause, kind, status, host);
    }

    /**
     * Wraps {@code e} when it is a recognised network failure; anything else (a local file, a protocol error the
     * caller handles) is returned unchanged.
     */
    public static IOException wrap(IOException e, URI uri) {
        if (e instanceof NetworkException || !NetworkErrors.isNetworkFailure(e)) {
            return e;
        }
        return of(e, uri);
    }

    /** @return what went wrong */
    public NetworkErrors.Kind kind() {
        return kind;
    }

    /** @return the HTTP status the server answered with, 0 when it did not answer */
    public int status() {
        return status;
    }

    /** @return the host that was asked, or null */
    public String host() {
        return host;
    }

    private static String hostOf(URI uri) {
        return uri == null ? null : uri.getHost();
    }
}
