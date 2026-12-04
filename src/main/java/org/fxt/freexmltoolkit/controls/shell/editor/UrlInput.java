package org.fxt.freexmltoolkit.controls.shell.editor;

import java.net.URI;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.Locale;
import java.util.regex.Pattern;

import org.fxt.freexmltoolkit.i18n.I18n;

/**
 * What the user typed into "Open from URL": a web address to fetch, a local file to open (a {@code file:} URL or a
 * plain path), or input that is neither. Telemetry 3.8.0: a {@code file:} URL reached the HTTP connection code and
 * failed there with a {@code ClassCastException}, reported as an application error.
 *
 * @param web     the http(s) address to fetch, or null
 * @param file    the local file to open, or null
 * @param problem why the input cannot be opened (the user's input, shown as such), or null
 */
record UrlInput(URI web, Path file, String problem) {

    private static final Pattern WINDOWS_PATH = Pattern.compile("^[A-Za-z]:[\\\\/].*");

    /** @return how to open {@code text} (never null) */
    static UrlInput of(String text) {
        String input = text == null ? "" : text.strip();
        if (input.isEmpty()) {
            return problem(I18n.t("UrlInput.empty"));
        }
        if (WINDOWS_PATH.matcher(input).matches() || input.startsWith("\\\\") || input.startsWith("/")
                || input.startsWith("~")) {
            return local(input.startsWith("~") ? System.getProperty("user.home") + input.substring(1) : input);
        }
        URI uri;
        try {
            uri = URI.create(input);
        } catch (IllegalArgumentException e) {
            return problem(I18n.t("UrlInput.malformed", input));
        }
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        return switch (scheme) {
            case "http", "https" -> uri.getHost() == null || uri.getHost().isBlank()
                    ? problem(I18n.t("UrlInput.malformed", input)) : new UrlInput(uri, null, null);
            case "file" -> {
                try {
                    yield existing(Path.of(uri));
                } catch (IllegalArgumentException | java.nio.file.FileSystemNotFoundException e) {
                    yield problem(I18n.t("UrlInput.malformed", input));
                }
            }
            case "" -> input.contains(".") && !input.contains(" ")
                    ? of("https://" + input) // "example.org/data.xml"
                    : problem(I18n.t("UrlInput.malformed", input));
            default -> problem(I18n.t("UrlInput.unsupported", scheme));
        };
    }

    private static UrlInput local(String path) {
        try {
            return existing(Path.of(path));
        } catch (InvalidPathException e) {
            return problem(I18n.t("UrlInput.malformed", path));
        }
    }

    private static UrlInput existing(Path file) {
        return Files.isRegularFile(file) ? new UrlInput(null, file, null)
                : problem(I18n.t("UrlInput.no-file", file.toString()));
    }

    private static UrlInput problem(String message) {
        return new UrlInput(null, null, message);
    }
}
