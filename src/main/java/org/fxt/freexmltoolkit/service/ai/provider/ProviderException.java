package org.fxt.freexmltoolkit.service.ai.provider;

import java.util.OptionalInt;

/**
 * A provider request failed. The message is for the user: it never contains the key, and is not logged above DEBUG
 * because a server may echo the request in it.
 */
public final class ProviderException extends Exception {

    public enum Kind {
        AUTH, PERMISSION, NOT_FOUND, RATE_LIMIT, OVERLOADED, BAD_REQUEST, TOO_LARGE, SERVER, UNREACHABLE, TIMEOUT,
        CANCELLED, PROTOCOL;

        /** Whether a later retry may succeed. */
        public boolean retryable() {
            return this == RATE_LIMIT || this == OVERLOADED || this == SERVER || this == TIMEOUT || this == UNREACHABLE;
        }
    }

    private final Kind kind;
    private final int retryAfterSeconds;
    private final String requestId;
    private final int status;

    public ProviderException(Kind kind, String message) {
        this(kind, message, -1, -1, null, null);
    }

    public ProviderException(Kind kind, String message, int status, int retryAfterSeconds, String requestId,
                             Throwable cause) {
        super(message, cause);
        this.kind = kind;
        this.status = status;
        this.retryAfterSeconds = retryAfterSeconds;
        this.requestId = requestId;
    }

    public Kind kind() {
        return kind;
    }

    /** The HTTP status, or -1. */
    public int status() {
        return status;
    }

    public OptionalInt retryAfterSeconds() {
        return retryAfterSeconds < 0 ? OptionalInt.empty() : OptionalInt.of(retryAfterSeconds);
    }

    /** The provider's request id (for support), or {@code null}. */
    public String requestId() {
        return requestId;
    }

    /** The kind for an HTTP status. */
    public static Kind kindOf(int status) {
        return switch (status) {
            case 400, 409, 422 -> Kind.BAD_REQUEST;
            case 401 -> Kind.AUTH;
            case 407 -> Kind.UNREACHABLE; // the proxy, not the provider
            case 402, 403 -> Kind.PERMISSION;
            case 404 -> Kind.NOT_FOUND;
            case 408, 504 -> Kind.TIMEOUT;
            case 413 -> Kind.TOO_LARGE;
            case 429 -> Kind.RATE_LIMIT;
            case 503, 529 -> Kind.OVERLOADED;
            default -> status >= 500 ? Kind.SERVER : Kind.BAD_REQUEST;
        };
    }

    /** A sentence for the user per kind. */
    public static String describe(Kind kind) {
        return org.fxt.freexmltoolkit.i18n.I18n.t("ProviderException."
                + kind.name().toLowerCase(java.util.Locale.ROOT).replace('_', '-'));
    }

    /**
     * A failed connection to the provider: why (proxy sign-in, certificate, unknown server, timeout …) and what to do,
     * from {@link org.fxt.freexmltoolkit.service.NetworkErrors}; anything not recognised as a network failure is a
     * broken connection ({@link Kind#PROTOCOL}).
     */
    public static ProviderException network(Throwable e) {
        var network = org.fxt.freexmltoolkit.service.NetworkErrors.classify(e);
        Kind kind = switch (network) {
            case TIMEOUT -> Kind.TIMEOUT;
            case OTHER -> Kind.PROTOCOL;
            default -> Kind.UNREACHABLE;
        };
        String message = network == org.fxt.freexmltoolkit.service.NetworkErrors.Kind.OTHER
                ? org.fxt.freexmltoolkit.i18n.I18n.t("ProviderException.connection-broke", e.getClass().getSimpleName())
                : describe(kind) + " " + org.fxt.freexmltoolkit.service.NetworkErrors.describe(e);
        return new ProviderException(kind, message, -1, -1, null, e);
    }

    /** @return the message for an HTTP error {@code status} of the provider with its own error {@code detail} */
    public static String httpMessage(Kind kind, int status, String detail) {
        if (status == 407) {
            return describe(kind) + " " + org.fxt.freexmltoolkit.service.NetworkErrors.describe(
                    org.fxt.freexmltoolkit.service.NetworkErrors.Kind.PROXY_NEEDS_SIGN_IN);
        }
        return describe(kind) + " (HTTP " + status + ")" + (detail == null || detail.isEmpty() ? "" : ": " + detail);
    }
}
