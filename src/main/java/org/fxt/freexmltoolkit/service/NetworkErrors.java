package org.fxt.freexmltoolkit.service;

import java.net.ConnectException;
import java.net.NoRouteToHostException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.nio.channels.UnresolvedAddressException;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.net.ssl.SSLException;

import org.fxt.freexmltoolkit.i18n.I18n;

/**
 * The one place that turns a failed connection into words for the user: what happened ({@link #reason}) and what to
 * do about it ({@link #remedy}); {@link #describe} gives both. The JDK reports most failures with bare technical
 * messages - {@code "Authentication failure"} for a refused NTLM / Kerberos sign-in at the proxy, {@code "Unable to
 * tunnel through proxy. Proxy returns "HTTP/1.1 407 …""}, {@code "PKIX path building failed"}, an {@link
 * UnknownHostException} whose message is only the host name. {@link #classify} recognises them by exception type and
 * message anywhere in the cause chain; a {@link NetworkException} (thrown by {@link ConnectionServiceImpl}) carries its
 * kind already. Every text is in the i18n bundles; the raw message belongs in a dialog's technical details only.
 */
public final class NetworkErrors {

    /** What went wrong, as far as it matters for the user. */
    public enum Kind {
        /** The proxy refused the NTLM / Kerberos sign-in. */
        PROXY_SIGN_IN_REFUSED,
        /** The proxy asked for credentials it did not get (HTTP 407). */
        PROXY_NEEDS_SIGN_IN,
        /** The proxy refused to connect to the address (tunnel answered 403, 502, …). */
        PROXY_REFUSED,
        /** The server name could not be resolved. */
        HOST_UNKNOWN,
        /** The server (or the proxy) refused the connection. */
        CONNECTION_REFUSED,
        /** The network has no route to the server. */
        NO_ROUTE,
        /** No answer in time. */
        TIMEOUT,
        /** The certificate is not trusted (PKIX). */
        CERTIFICATE_UNTRUSTED,
        /** The certificate does not fit the address or has expired. */
        CERTIFICATE_INVALID,
        /** The TLS handshake failed for another reason. */
        TLS_FAILED,
        /** The server answered with an HTTP error status. */
        HTTP_STATUS,
        /** Not recognised as a network failure. */
        OTHER;

        /** @return whether trying again later may help */
        public boolean retryable() {
            return this == TIMEOUT || this == CONNECTION_REFUSED || this == NO_ROUTE || this == HOST_UNKNOWN;
        }
    }

    /** The JDK's message when the NTLM / Negotiate exchange with the proxy fails. */
    static final String JDK_AUTHENTICATION_FAILURE = "Authentication failure";

    private static final Pattern TUNNEL_STATUS = Pattern.compile("Unable to tunnel through proxy.*?HTTP/\\d(?:\\.\\d)? (\\d{3})");

    private NetworkErrors() {
    }

    /** @return the kind of {@code error}, looking through its causes (the outermost recognised one wins) */
    public static Kind classify(Throwable error) {
        for (Throwable t = error; t != null; t = t.getCause() == t ? null : t.getCause()) {
            Kind kind = kindOf(t);
            if (kind != Kind.OTHER) {
                return kind;
            }
        }
        return Kind.OTHER;
    }

    /** @return whether {@code error} is a recognised network failure */
    public static boolean isNetworkFailure(Throwable error) {
        return classify(error) != Kind.OTHER;
    }

    private static Kind kindOf(Throwable t) {
        if (t instanceof NetworkException network) {
            return network.kind();
        }
        String message = t.getMessage() == null ? "" : t.getMessage();
        if (JDK_AUTHENTICATION_FAILURE.equals(message.trim())) {
            return Kind.PROXY_SIGN_IN_REFUSED;
        }
        if (message.contains("Unable to tunnel through proxy")) {
            return message.contains("407") ? Kind.PROXY_NEEDS_SIGN_IN : Kind.PROXY_REFUSED;
        }
        if (message.contains("PKIX path building failed") || message.contains("unable to find valid certification path")) {
            return Kind.CERTIFICATE_UNTRUSTED;
        }
        if (t instanceof SocketTimeoutException || isHttpTimeout(t)) {
            return Kind.TIMEOUT;
        }
        if (t instanceof UnknownHostException || t instanceof UnresolvedAddressException) {
            return Kind.HOST_UNKNOWN;
        }
        if (t instanceof NoRouteToHostException) {
            return Kind.NO_ROUTE;
        }
        if (t instanceof ConnectException) {
            return message.toLowerCase(Locale.ROOT).contains("timed out") ? Kind.TIMEOUT : Kind.CONNECTION_REFUSED;
        }
        if (t instanceof SSLException || t instanceof java.security.cert.CertificateException) {
            String lower = message.toLowerCase(Locale.ROOT);
            if (lower.contains("no subject alternative") || lower.contains("no name matching")
                    || lower.contains("expired") || lower.contains("not yet valid")) {
                return Kind.CERTIFICATE_INVALID;
            }
            return t instanceof SSLException ? Kind.TLS_FAILED : Kind.OTHER;
        }
        return Kind.OTHER;
    }

    /**
     * @return whether {@code t} is a {@code java.net.http.HttpTimeoutException} (also its connect subclass), recognised
     *         by name: this class opens no connection and must not depend on the HTTP client package
     *         ({@code HttpCallsGuardTest})
     */
    private static boolean isHttpTimeout(Throwable t) {
        for (Class<?> c = t.getClass(); c != null; c = c.getSuperclass()) {
            if (c.getSimpleName().equals("HttpTimeoutException") && c.getPackageName().startsWith("java.net")) {
                return true;
            }
        }
        return false;
    }

    /** @return what happened, in a few words (lower-case start: it follows "… could not be reached: "); never null */
    public static String reason(Throwable error) {
        if (error == null) {
            return "";
        }
        NetworkException network = find(error, NetworkException.class);
        if (network != null && network.status() > 0) {
            return network.getMessage();
        }
        return switch (classify(error)) {
            case PROXY_SIGN_IN_REFUSED -> I18n.t("NetworkErrors.reason.proxy-sign-in-refused");
            case PROXY_NEEDS_SIGN_IN -> I18n.t("NetworkErrors.reason.proxy-needs-sign-in");
            case PROXY_REFUSED -> I18n.t("NetworkErrors.reason.proxy-refused", tunnelStatus(error));
            case HOST_UNKNOWN -> I18n.t("NetworkErrors.reason.host-unknown", hostOf(error));
            case CONNECTION_REFUSED -> I18n.t("NetworkErrors.reason.connection-refused");
            case NO_ROUTE -> I18n.t("NetworkErrors.reason.no-route");
            case TIMEOUT -> I18n.t("NetworkErrors.reason.timeout");
            case CERTIFICATE_UNTRUSTED -> I18n.t("NetworkErrors.reason.certificate-untrusted");
            case CERTIFICATE_INVALID -> I18n.t("NetworkErrors.reason.certificate-invalid");
            case TLS_FAILED -> I18n.t("NetworkErrors.reason.tls-failed");
            case HTTP_STATUS, OTHER -> rawMessage(error);
        };
    }

    /** @return what the user can do about {@code error} ("" when nothing useful can be said); never null */
    public static String remedy(Throwable error) {
        if (error == null) {
            return "";
        }
        NetworkException network = find(error, NetworkException.class);
        if (network != null && network.status() > 0) {
            return statusRemedy(network.status());
        }
        return switch (classify(error)) {
            case PROXY_SIGN_IN_REFUSED -> I18n.t("NetworkErrors.remedy.proxy-sign-in-refused");
            case PROXY_NEEDS_SIGN_IN -> I18n.t("NetworkErrors.remedy.proxy-needs-sign-in");
            case PROXY_REFUSED -> I18n.t("NetworkErrors.remedy.blocked");
            case HOST_UNKNOWN, CONNECTION_REFUSED, NO_ROUTE -> I18n.t("NetworkErrors.remedy.connection");
            case TIMEOUT -> I18n.t("NetworkErrors.remedy.timeout");
            case CERTIFICATE_UNTRUSTED -> I18n.t(SystemTrust.isInstalled() ? "NetworkErrors.remedy.certificate-untrusted"
                    : "NetworkErrors.remedy.certificate-untrusted-system-trust-off");
            case CERTIFICATE_INVALID -> I18n.t("NetworkErrors.remedy.certificate-invalid");
            case TLS_FAILED -> I18n.t("NetworkErrors.remedy.tls-failed");
            case HTTP_STATUS, OTHER -> "";
        };
    }

    /** @return reason and remedy of a {@code kind} that needs no details (proxy sign-in, timeout …); "" for others */
    public static String describe(Kind kind) {
        String key = switch (kind) {
            case PROXY_SIGN_IN_REFUSED -> "proxy-sign-in-refused";
            case PROXY_NEEDS_SIGN_IN -> "proxy-needs-sign-in";
            case TIMEOUT -> "timeout";
            case CERTIFICATE_INVALID -> "certificate-invalid";
            case TLS_FAILED -> "tls-failed";
            default -> null;
        };
        return key == null ? "" : I18n.t("NetworkErrors.reason." + key) + " " + I18n.t("NetworkErrors.remedy." + key);
    }

    /** @return {@link #reason} and {@link #remedy} in one text, for a status line or the command line (never null) */
    public static String describe(Throwable error) {
        String reason = reason(error);
        String remedy = remedy(error);
        return remedy.isEmpty() ? reason : reason + " " + remedy;
    }

    /** @return "{@code service} could not be reached: why" */
    public static String unreachable(String service, Throwable error) {
        return I18n.t("NetworkErrors.unreachable", service, describe(error));
    }

    /**
     * @return what an HTTP error status of {@code service} means for the user: refused sign-in (401), blocked (403),
     *         no such address (404), proxy sign-in (407), too many requests (429), gateway (502/503/504), server
     *         error (5xx), else "answered with HTTP n"
     */
    public static String httpStatus(String service, int status) {
        String code = String.valueOf(status);
        return switch (status) {
            case 401 -> I18n.t("NetworkErrors.http.401", service, code);
            case 403 -> I18n.t("NetworkErrors.http.403", service, code);
            case 404, 410 -> I18n.t("NetworkErrors.http.404", service, code);
            case 407 -> I18n.t("NetworkErrors.http.407", service, code);
            case 429 -> I18n.t("NetworkErrors.http.429", service, code);
            case 502, 503, 504 -> I18n.t("NetworkErrors.gateway", service, code);
            default -> status >= 500 ? I18n.t("NetworkErrors.http.5xx", service, code)
                    : I18n.t("NetworkErrors.http-status", service, code);
        };
    }

    /** @return the remedy for an HTTP error status ("" when there is none) */
    static String statusRemedy(int status) {
        return switch (status) {
            case 403 -> I18n.t("NetworkErrors.remedy.blocked");
            case 407 -> I18n.t("NetworkErrors.remedy.proxy-needs-sign-in");
            default -> "";
        };
    }

    /** @return whether {@code status} is a gateway error worth one more try (502/503/504) */
    public static boolean isGatewayError(int status) {
        return status == 502 || status == 503 || status == 504;
    }

    private static String rawMessage(Throwable error) {
        for (Throwable t = error; t != null; t = t.getCause() == t ? null : t.getCause()) {
            if (t.getMessage() != null && !t.getMessage().isBlank()) {
                return t.getMessage();
            }
        }
        return error.getClass().getSimpleName();
    }

    private static String tunnelStatus(Throwable error) {
        for (Throwable t = error; t != null; t = t.getCause() == t ? null : t.getCause()) {
            if (t.getMessage() != null) {
                Matcher m = TUNNEL_STATUS.matcher(t.getMessage());
                if (m.find()) {
                    return "HTTP " + m.group(1);
                }
            }
        }
        return "?";
    }

    private static String hostOf(Throwable error) {
        NetworkException network = find(error, NetworkException.class);
        if (network != null && network.host() != null) {
            return network.host();
        }
        UnknownHostException unknown = find(error, UnknownHostException.class);
        if (unknown != null && unknown.getMessage() != null) {
            // "host" or "host: Name or service not known"
            return unknown.getMessage().split(":")[0].trim();
        }
        return "?";
    }

    private static <T extends Throwable> T find(Throwable error, Class<T> type) {
        for (Throwable t = error; t != null; t = t.getCause() == t ? null : t.getCause()) {
            if (type.isInstance(t)) {
                return type.cast(t);
            }
        }
        return null;
    }
}
