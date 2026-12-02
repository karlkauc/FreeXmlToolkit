package org.fxt.freexmltoolkit.service;

import java.nio.charset.StandardCharsets;
import java.util.Locale;

/**
 * Remote schema locations as written in {@code schemaLocation} attributes are often not valid URIs: a
 * space or a {@code |} in a path ({@code http://example.com/my schemas/a.xsd}). {@code URI.create} then
 * fails, while Xerces quietly escapes such characters and fetches the location anyway. Normalising the
 * location once, the same way, lets the application download it through its own connection settings
 * (proxy, timeouts) and keys caches consistently (telemetry 3.7.0: {@code URISyntaxException} when an
 * XSD was opened, then 21 s per validation while Xerces fetched the import itself).
 */
public final class SchemaUrls {

    private static final String ALLOWED =
            "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-._~:/?#[]@!$&'()*+,;=";

    private SchemaUrls() {
    }

    /**
     * Percent-encodes characters that are not allowed in a URI in an http(s) location; a valid {@code %XX}
     * stays as it is, a stray {@code %} becomes {@code %25}. Other locations (files, relative paths) and
     * {@code null} are returned unchanged.
     *
     * @param location a schema location (nullable)
     * @return the location as a valid URI string, or the input when it is not an http(s) location
     */
    public static String normalize(String location) {
        if (location == null) {
            return null;
        }
        String trimmed = location.strip();
        String lower = trimmed.toLowerCase(Locale.ROOT);
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) {
            return location;
        }
        StringBuilder sb = null;
        for (int i = 0; i < trimmed.length(); i++) {
            char c = trimmed.charAt(i);
            boolean keep = ALLOWED.indexOf(c) >= 0
                    || (c == '%' && isHex(trimmed, i + 1) && isHex(trimmed, i + 2));
            if (keep) {
                if (sb != null) {
                    sb.append(c);
                }
                continue;
            }
            if (sb == null) {
                sb = new StringBuilder(trimmed.length() + 16).append(trimmed, 0, i);
            }
            int end = Character.isHighSurrogate(c) && i + 1 < trimmed.length() ? i + 2 : i + 1;
            for (byte b : trimmed.substring(i, end).getBytes(StandardCharsets.UTF_8)) {
                sb.append('%').append(String.format(Locale.ROOT, "%02X", b & 0xff));
            }
            i = end - 1;
        }
        return sb == null ? trimmed : sb.toString();
    }

    private static boolean isHex(String s, int i) {
        return i < s.length() && Character.digit(s.charAt(i), 16) >= 0;
    }
}
