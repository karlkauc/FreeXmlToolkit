package org.fxt.freexmltoolkit.service;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.MalformedURLException;
import java.net.URL;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.helger.io.resource.FileSystemResource;
import com.helger.io.resource.IReadableResource;

/**
 * A Schematron file as the SchXslt2 compiler reads it. SchXslt 1 declared the {@code xs} prefix in every
 * stylesheet it generated, so Schematrons written for it call {@code xs:date(…)} without an
 * {@code <sch:ns prefix="xs" …/>}; SchXslt2 declares only the schema's own {@code sch:ns} and fails with
 * "Namespace prefix 'xs' has not been declared". When a schema uses {@code xs:} and binds no {@code xs}
 * itself, this resource adds that declaration right after the root's start tag - on the same line, so
 * every line keeps its number. The file on disk is not changed; path and URL stay the file's, so
 * includes, libraries and {@code doc()} resolve relative to it.
 */
final class SchematronSource implements IReadableResource {

    static final String XS_NS = "http://www.w3.org/2001/XMLSchema";
    private static final Pattern ENCODING =
            Pattern.compile("^\\s*<\\?xml[^>]*encoding\\s*=\\s*[\"']([A-Za-z0-9._-]+)[\"']");
    /** An {@code ns} element (any prefix) whose {@code prefix} attribute is {@code xs}. */
    private static final Pattern XS_NS_ELEMENT =
            Pattern.compile("<(?:[\\w.-]+:)?ns\\b[^>]*\\bprefix\\s*=\\s*[\"']xs[\"']");
    private static final Pattern USES_XS = Pattern.compile("(?<![\\w.-])xs:[\\w]");
    /** A namespace declaration binding a prefix (group 1, absent for the default namespace) to ISO Schematron. */
    private static final Pattern ISO_DECLARATION = Pattern.compile(
            "xmlns(?::([\\w.-]+))?\\s*=\\s*[\"']" + Pattern.quote(SchematronServiceImpl.ISO_SCHEMATRON_NS) + "[\"']");

    private final File file;
    /** The text to compile in place of the file's, or {@code null}. */
    private final String text;
    private final FileSystemResource delegate;

    private SchematronSource(File file, String text) {
        this.file = file;
        this.text = text;
        this.delegate = new FileSystemResource(file);
    }

    /** The resource the compiler reads for {@code file}. */
    static IReadableResource of(File file) {
        return new SchematronSource(file, null);
    }

    /** {@code text} in place of the file's content; the file gives the location only and need not exist. */
    static IReadableResource of(File file, String text) {
        return new SchematronSource(file, text);
    }

    /** The text with the {@code xs} declaration added when the schema needs it, else the text itself. */
    static String withImplicitXsPrefix(String text) {
        if (!USES_XS.matcher(text).find() || XS_NS_ELEMENT.matcher(text).find()) {
            return text;
        }
        int end = rootStartTagEnd(text);
        if (end < 0 || text.charAt(end - 1) == '/') {
            return text;
        }
        return text.substring(0, end + 1)
                + "<ns xmlns=\"" + SchematronServiceImpl.ISO_SCHEMATRON_NS + "\" prefix=\"xs\" uri=\"" + XS_NS + "\"/>"
                + text.substring(end + 1);
    }

    /**
     * The text with {@code xml:space="preserve"} on every {@code assert}, {@code report}, {@code diagnostic} and
     * {@code property} that has no {@code xml:space}. SchXslt2 copies a message's nodes into the stylesheet it
     * generates, and the XSLT compiler drops whitespace-only text nodes there: the space in
     * {@code <value-of select="a"/> <value-of select="b"/>} or between {@code emph} elements was lost
     * ("ab"). SchXslt2 copies the attribute onto {@code svrl:text}, so the space survives. Inserted inside the
     * start tag, so every line keeps its number.
     */
    static String withPreservedMessageSpace(String text) {
        java.util.Set<String> prefixes = new java.util.LinkedHashSet<>();
        Matcher declaration = ISO_DECLARATION.matcher(text);
        while (declaration.find()) {
            prefixes.add(declaration.group(1) == null ? "" : declaration.group(1));
        }
        if (prefixes.isEmpty()) {
            return text;
        }
        StringBuilder names = new StringBuilder();
        for (String prefix : prefixes) {
            names.append(names.isEmpty() ? "" : "|").append(prefix.isEmpty() ? "" : Pattern.quote(prefix + ":"));
        }
        Pattern message = Pattern.compile("<(?:" + names + ")(?:assert|report|diagnostic|property)(?=[\\s/>])");
        Matcher m = message.matcher(text);
        StringBuilder out = null;
        int copied = 0;
        while (m.find()) {
            int end = tagEnd(text, m.start());
            if (end < 0 || text.substring(m.end(), end).contains("xml:space")) {
                continue;
            }
            if (out == null) {
                out = new StringBuilder(text.length() + 256);
            }
            out.append(text, copied, m.end()).append(" xml:space=\"preserve\"");
            copied = m.end();
        }
        return out == null ? text : out.append(text, copied, text.length()).toString();
    }

    /** Both adjustments the compiler's input gets. */
    static String adjusted(String text) {
        return withPreservedMessageSpace(withImplicitXsPrefix(text));
    }

    /** The text of a Schematron file with {@link #adjusted(String) the adjustments} (an included file too). */
    static String adjustedText(File file) throws IOException {
        byte[] bytes = Files.readAllBytes(file.toPath());
        String text = new String(bytes, charsetOf(bytes));
        if (!text.isEmpty() && text.charAt(0) == '\uFEFF') {
            text = text.substring(1);
        }
        return adjusted(text);
    }

    /** @return the index of the {@code >} that closes the root element's start tag, or -1 */
    static int rootStartTagEnd(String text) {
        int i = 0;
        int n = text.length();
        while (i < n) {
            int lt = text.indexOf('<', i);
            if (lt < 0 || lt + 1 >= n) {
                return -1;
            }
            if (text.startsWith("<?", lt)) {
                i = indexAfter(text, "?>", lt);
            } else if (text.startsWith("<!--", lt)) {
                i = indexAfter(text, "-->", lt);
            } else if (text.startsWith("<!", lt)) {
                i = doctypeEnd(text, lt);
            } else {
                return tagEnd(text, lt);
            }
            if (i < 0) {
                return -1;
            }
        }
        return -1;
    }

    private static int indexAfter(String text, String marker, int from) {
        int at = text.indexOf(marker, from);
        return at < 0 ? -1 : at + marker.length();
    }

    /** The end of a DOCTYPE, skipping an internal subset in brackets. */
    private static int doctypeEnd(String text, int from) {
        int depth = 0;
        for (int i = from; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '[') {
                depth++;
            } else if (c == ']') {
                depth--;
            } else if (c == '>' && depth <= 0) {
                return i + 1;
            }
        }
        return -1;
    }

    /** The {@code >} of the start tag at {@code from}, skipping {@code >} inside attribute values. */
    private static int tagEnd(String text, int from) {
        char quote = 0;
        for (int i = from + 1; i < text.length(); i++) {
            char c = text.charAt(i);
            if (quote != 0) {
                if (c == quote) {
                    quote = 0;
                }
            } else if (c == '"' || c == '\'') {
                quote = c;
            } else if (c == '>') {
                return i;
            }
        }
        return -1;
    }

    private byte[] content() {
        if (text != null) {
            // characters again, whatever encoding the declaration names
            return adjusted(text).getBytes(charsetOf(text.getBytes(StandardCharsets.UTF_8)));
        }
        try {
            byte[] bytes = Files.readAllBytes(file.toPath());
            Charset charset = charsetOf(bytes);
            String text = new String(bytes, charset);
            String adjusted = adjusted(text);
            // unchanged text: the original bytes (keeps a byte-order mark and the exact encoding)
            return adjusted.length() == text.length() ? bytes : adjusted.getBytes(charset);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static Charset charsetOf(byte[] bytes) {
        String head = new String(bytes, 0, Math.min(bytes.length, 200), StandardCharsets.ISO_8859_1);
        Matcher m = ENCODING.matcher(head.startsWith("\uFEFF") ? head.substring(1) : head);
        if (m.find()) {
            try {
                return Charset.forName(m.group(1));
            } catch (IllegalArgumentException e) {
                return StandardCharsets.UTF_8;
            }
        }
        return StandardCharsets.UTF_8;
    }

    @Override
    public InputStream getInputStream() {
        if (!exists()) {
            return null;
        }
        return new ByteArrayInputStream(content());
    }

    @Override
    public boolean isReadMultiple() {
        return true;
    }

    @Override
    public IReadableResource getReadableCloneForPath(String path) {
        return delegate.getReadableCloneForPath(path);
    }

    @Override
    public String getResourceID() {
        return delegate.getResourceID();
    }

    @Override
    public String getPath() {
        return delegate.getPath();
    }

    @Override
    public boolean exists() {
        return text != null || delegate.exists();
    }

    @Override
    public URL getAsURL() {
        try {
            return file.toURI().toURL();
        } catch (MalformedURLException e) {
            return delegate.getAsURL();
        }
    }

    @Override
    public File getAsFile() {
        return file;
    }

    @Override
    public String toString() {
        return "SchematronSource[" + file + "]";
    }
}
