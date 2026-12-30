package org.fxt.freexmltoolkit.service;

import java.io.File;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

import javax.xml.transform.Source;
import javax.xml.transform.TransformerException;
import javax.xml.transform.URIResolver;
import javax.xml.transform.stream.StreamSource;

import org.fxt.freexmltoolkit.i18n.I18n;

/**
 * What {@code doc()} and {@code document()} in a Schematron may read (typically code lists). ph-schematron's own
 * resolver blocked a URL and handed Saxon an <em>empty</em> document without an error, so rules checking against
 * a code list fired on every value; and a missing local file was reported under the application's working
 * directory instead of the Schematron's folder (telemetry 3.5.0: {@code FODC0002} on every validation with a
 * 634 KB Schematron).
 *
 * <p>Local references resolve relative to the Schematron and must exist. A URL is served only from a local file
 * the Schema Library or a catalog maps it to; anything else fails with a message that says what to do. Both
 * failures are {@link Problem}s, reported as {@link SchematronResourceException} (the user's input).
 */
final class SchematronResources {

    /**
     * The last problem the resolver raised on this thread: Saxon turns it into an {@code FODC0002} that keeps only
     * its message, not the exception, so {@link #exception} matches it by message.
     */
    private static final ThreadLocal<Problem> LAST = new ThreadLocal<>();

    private SchematronResources() {
    }

    private static Problem raise(Problem problem) {
        LAST.set(problem);
        return problem;
    }

    /** Why a referenced resource was not read. */
    enum Kind { MISSING, REMOTE }

    /** Thrown inside the transformation; {@link #exception(Throwable, File)} turns it into the user's message. */
    static final class Problem extends TransformerException {
        private static final long serialVersionUID = 1L;
        final Kind kind;
        final String reference;
        final String location;

        Problem(Kind kind, String reference, String location) {
            super("Schematron resource not available (" + kind + "): " + reference);
            this.kind = kind;
            this.reference = reference;
            this.location = location;
        }
    }

    /**
     * @param schematron the Schematron file; relative references without a usable base resolve against its folder
     * @return the resolver for its compilation and its runs
     */
    static URIResolver resolver(File schematron) {
        URI folder = schematron.getAbsoluteFile().getParentFile().toURI();
        return (href, base) -> resolve(href, base, folder);
    }

    /** @return whether {@code href} is the file {@code part}, resolved like {@link #resolver} does */
    static boolean pointsTo(String href, String base, File schematron, File part) {
        try {
            URI baseUri = base == null || base.isBlank() ? schematron.getAbsoluteFile().toURI() : URI.create(base.strip());
            URI target = baseUri.resolve(URI.create(SchemaUrls.normalize(href.strip())));
            return "file".equalsIgnoreCase(target.getScheme())
                    && Path.of(new URI("file", null, target.getPath(), null)).normalize()
                            .equals(part.toPath().toAbsolutePath().normalize());
        } catch (IllegalArgumentException | java.net.URISyntaxException | java.nio.file.FileSystemNotFoundException e) {
            return false;
        }
    }

    private static Source resolve(String href, String base, URI folder) throws TransformerException {
        if (href == null || href.isBlank()) {
            return null; // the document itself
        }
        URI target;
        try {
            URI ref = URI.create(SchemaUrls.normalize(href.strip()));
            URI baseUri = base == null || base.isBlank() ? folder : URI.create(base.strip());
            if (!ref.isAbsolute() && baseUri.getScheme() != null && !"file".equalsIgnoreCase(baseUri.getScheme())) {
                return null; // relative to a bundled resource (jar:, classpath): the default resolution
            }
            target = ref.isAbsolute() ? ref : baseUri.resolve(ref);
        } catch (IllegalArgumentException e) {
            return null; // not a URI we can reason about: the default resolution reports it
        }
        String scheme = target.getScheme() == null ? "" : target.getScheme().toLowerCase(Locale.ROOT);
        switch (scheme) {
            case "http", "https", "ftp" -> {
                Path mapped = mapped(target.toString(), base);
                if (mapped != null) {
                    return source(mapped);
                }
                throw raise(new Problem(Kind.REMOTE, href.strip(), target.toString()));
            }
            case "file" -> {
                Path file;
                try {
                    file = Path.of(target);
                } catch (RuntimeException e) {
                    return null;
                }
                if (Files.isRegularFile(file)) {
                    return source(file);
                }
                throw raise(new Problem(Kind.MISSING, href.strip(), file.toString()));
            }
            default -> {
                return null; // jar:, classpath: and the like: the default resolution
            }
        }
    }

    /** A URL the Schema Library or a catalog maps to a local file (cached copies count, no download). */
    private static Path mapped(String url, String base) {
        try {
            SchemaLibraryService library = SchemaLibraryServiceImpl.shared();
            return SchemaLibraryLookup.localFileFor(library, null, url, base, false).orElse(null);
        } catch (RuntimeException e) {
            return null;
        }
    }

    /**
     * The file as a source; a part of the Schematron (an included file, a library) with the adjustments of
     * {@link SchematronSource#adjusted(String)}, under its own URI so its references resolve as before.
     */
    private static Source source(Path file) {
        if (isSchematronPart(file)) {
            try {
                String text = SchematronSource.adjustedText(file.toFile());
                return new StreamSource(new java.io.StringReader(text), file.toUri().toString());
            } catch (java.io.IOException | RuntimeException e) {
                // read as it is: the compiler reports what is wrong with it
            }
        }
        return new StreamSource(file.toFile());
    }

    /** A file in the ISO Schematron namespace (by its first 4 KB), not a code list or other data. */
    private static boolean isSchematronPart(Path file) {
        try (java.io.InputStream in = Files.newInputStream(file)) {
            byte[] head = in.readNBytes(4096);
            return new String(head, java.nio.charset.StandardCharsets.ISO_8859_1)
                    .contains(SchematronServiceImpl.ISO_SCHEMATRON_NS);
        } catch (java.io.IOException e) {
            return false;
        }
    }

    /**
     * @return the user's message for a {@link Problem} anywhere in {@code failure}'s causes, or {@code null}
     */
    static SchematronResourceException exception(Throwable failure, File schematron) {
        Problem last = LAST.get();
        LAST.remove();
        for (Throwable t = failure; t != null && t != t.getCause(); t = t.getCause()) {
            Problem p = problemIn(t);
            if (p == null && last != null && t.getMessage() != null && t.getMessage().contains(last.getMessage())) {
                p = last;
            }
            if (p != null) {
                String name = schematron.getName();
                return new SchematronResourceException(p.kind == Kind.REMOTE
                        ? I18n.t("SchematronResources.remote", name, p.location)
                        : I18n.t("SchematronResources.missing", name, p.reference, p.location));
            }
        }
        return null;
    }

    /** Forgets a problem raised by an earlier run on this thread (before a new run). */
    static void reset() {
        LAST.remove();
    }

    private static Problem problemIn(Throwable t) {
        if (t instanceof Problem p) {
            return p;
        }
        if (t instanceof TransformerException te && te.getException() instanceof Problem p) {
            return p;
        }
        return null;
    }
}
