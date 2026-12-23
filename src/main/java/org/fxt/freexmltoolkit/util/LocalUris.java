package org.fxt.freexmltoolkit.util;

import java.net.URI;
import java.net.URISyntaxException;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The one answer to "does reading this URI stay on this machine?", shared by everything that evaluates references
 * from documents (Saxon, FOP, XProc). It is an allow-list: a scheme that is not known to be local is remote, so a
 * wrapper such as {@code jar:http://host/x.jar!/y} (Java downloads the archive) cannot slip through a list of
 * forbidden schemes.
 *
 * <p>Local are {@code file:} URIs without a host, {@code jar:} around a local URI, {@code data:},
 * {@code classpath:} and {@code urn:} (names, nothing Java could open). A {@code file:} URI that names a host is a
 * Windows share: opening it signs the user in at that host. It counts as local only for the hosts of files the user
 * opened ({@link #trustHostOf}), so documents on the company's file server can still refer to their neighbours.
 */
public final class LocalUris {

    private static final boolean WINDOWS = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).startsWith("windows");
    private static final Set<String> TRUSTED_HOSTS = ConcurrentHashMap.newKeySet();

    private LocalUris() {
    }

    /** Remembers the host of a network path the user chose; does nothing for any other path. */
    public static void trustHostOf(Path path) {
        if (path == null) {
            return;
        }
        String host = uncHost(path.toString());
        if (host != null && WINDOWS) {
            TRUSTED_HOSTS.add(host);
        }
    }

    /** @return whether a file path can be looked at without contacting another machine (or one the user trusts) */
    public static boolean isLocalPath(String path) {
        return isLocalPath(path, WINDOWS, TRUSTED_HOSTS);
    }

    static boolean isLocalPath(String path, boolean windows, Set<String> trustedHosts) {
        String host = windows ? uncHost(path) : null;
        return host == null || trustedHosts.contains(host);
    }

    /** @return whether {@code uri} (or a relative reference) can be read without contacting another machine */
    public static boolean isLocal(String uri) {
        if (uri == null) {
            return false;
        }
        String text = uri.strip();
        try {
            return isLocal(new URI(text));
        } catch (URISyntaxException e) {
            return isLocalUnparsed(text, WINDOWS);
        }
    }

    /** @return whether {@code uri} (or a relative reference) can be read without contacting another machine */
    public static boolean isLocal(URI uri) {
        return isLocal(uri, WINDOWS, TRUSTED_HOSTS);
    }

    static boolean isLocal(URI uri, boolean windows, Set<String> trustedHosts) {
        if (uri == null) {
            return false;
        }
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        return switch (scheme) {
            case "", "file" -> isLocalFile(uri, windows, trustedHosts);
            case "jar" -> isLocalArchive(uri, windows, trustedHosts);
            case "data", "classpath", "urn" -> true;
            default -> scheme.length() == 1; // a Windows drive letter: C:/data/x.xml
        };
    }

    private static boolean isLocalFile(URI uri, boolean windows, Set<String> trustedHosts) {
        String authority = uri.getRawAuthority();
        if (authority != null && !authority.isEmpty() && !authority.equalsIgnoreCase("localhost")) {
            return trustedHosts.contains(authority.toLowerCase(Locale.ROOT));
        }
        // file:////host/share and file:/%5C%5Chost/share are network paths on Windows as well
        String path = uri.isOpaque() ? uri.getSchemeSpecificPart() : uri.getPath();
        String host = windows ? uncHost(path) : null;
        return host == null || trustedHosts.contains(host);
    }

    private static boolean isLocalArchive(URI uri, boolean windows, Set<String> trustedHosts) {
        String inner = uri.getRawSchemeSpecificPart();
        int entry = inner.lastIndexOf("!/");
        try {
            URI archive = new URI(entry < 0 ? inner : inner.substring(0, entry));
            return archive.getScheme() != null && isLocal(archive, windows, trustedHosts);
        } catch (URISyntaxException e) {
            return false;
        }
    }

    /** A reference that is no valid URI (spaces, backslashes): local only as a plain path or a host-less file: URL. */
    static boolean isLocalUnparsed(String text, boolean windows) {
        String lower = text.toLowerCase(Locale.ROOT);
        if (lower.startsWith("file:")) {
            String path = lower.substring(5).replace('\\', '/');
            return !path.startsWith("//") || path.startsWith("///") && !(windows && path.startsWith("////"));
        }
        if (lower.matches("^[a-z][a-z0-9+.-]+:.*")) {
            return false;
        }
        return !lower.replace('\\', '/').startsWith("//");
    }

    /** @return the host of a path that starts with two slashes or backslashes, else {@code null} */
    private static String uncHost(String path) {
        if (path == null) {
            return null;
        }
        String slashes = path.replace('\\', '/');
        if (!slashes.startsWith("//")) {
            return null;
        }
        String rest = slashes.replaceFirst("^/+", "");
        int end = rest.indexOf('/');
        String host = end < 0 ? rest : rest.substring(0, end);
        return host.matches("[A-Za-z]:?") || host.isEmpty() ? null : host.toLowerCase(Locale.ROOT);
    }
}
