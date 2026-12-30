package org.fxt.freexmltoolkit.service;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.file.Files;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;

import org.fxt.freexmltoolkit.i18n.I18n;
import org.fxt.freexmltoolkit.util.SecureXmlFactory;

/**
 * What a Schematron declares and references across the schema and the local files it pulls in with
 * {@code sch:include} or {@code sch:extends/@href} (libraries), followed transitively and cycle-safe: its phases,
 * patterns and groups, diagnostics and properties, and the references to them that the ISO standard requires to
 * resolve ({@code phase/active/@pattern}, {@code assert|report/@diagnostics}, {@code @properties}).
 * <p>
 * SchXslt2 checks these references only when its static parameter {@code schxslt:check-assembled-schema} is on,
 * which ph-schematron does not set: a phase naming an unknown pattern then silently checks nothing, and an
 * unknown diagnostic is silently left out.
 *
 * @param phases       the ids of every {@code sch:phase}, in document order (the schema's own first)
 * @param defaultPhase the schema's {@code @defaultPhase}, or null
 * @param problems     the references that do not resolve, as messages
 */
public record SchematronDeclarations(Set<String> phases, String defaultPhase, List<String> problems) {

    private static final String SCH = SchematronServiceImpl.ISO_SCHEMATRON_NS;

    /** @return what {@code schematron} declares; empty when the file cannot be read */
    public static SchematronDeclarations of(File schematron) {
        Scan scan = new Scan();
        Set<File> seen = new HashSet<>();
        Deque<File> todo = new ArrayDeque<>();
        todo.add(schematron.getAbsoluteFile());
        while (!todo.isEmpty()) {
            File file = todo.poll();
            if (!seen.add(file) || !file.isFile()) {
                continue;
            }
            scan.read(file, todo);
        }
        return new SchematronDeclarations(java.util.Collections.unmodifiableSet(new LinkedHashSet<>(scan.phases)),
                scan.defaultPhase, scan.problems());
    }

    /**
     * @param file where the schema is stored
     * @param text its text (it may differ from the file's)
     * @return the local files it pulls in, transitively
     */
    static Set<File> parts(File file, String text) {
        Scan scan = new Scan();
        Set<File> seen = new HashSet<>();
        Deque<File> todo = new ArrayDeque<>();
        scan.read(file.getAbsoluteFile(), new java.io.StringReader(text), todo);
        while (!todo.isEmpty()) {
            File part = todo.poll();
            if (part.isFile() && seen.add(part)) {
                scan.read(part, todo);
            }
        }
        return seen;
    }

    /** The collected ids and references. */
    private static final class Scan {
        final Set<String> phases = new LinkedHashSet<>();
        String defaultPhase;
        boolean rootSeen;
        final Set<String> concretePatterns = new HashSet<>();
        final Set<String> abstractPatterns = new HashSet<>();
        final Set<String> diagnostics = new HashSet<>();
        final Set<String> properties = new HashSet<>();
        /** phase id, pattern id */
        final List<String[]> active = new ArrayList<>();
        /** owner description, diagnostic id */
        final List<String[]> diagnosticRefs = new ArrayList<>();
        final List<String[]> propertyRefs = new ArrayList<>();

        void read(File file, Deque<File> todo) {
            try (InputStream in = new java.io.BufferedInputStream(Files.newInputStream(file.toPath()))) {
                read(file, new javax.xml.transform.stream.StreamSource(in), todo);
            } catch (IOException e) {
                // an unreadable part: the compiler reports it with its own words
            }
        }

        void read(File file, java.io.Reader text, Deque<File> todo) {
            read(file, new javax.xml.transform.stream.StreamSource(text), todo);
        }

        private void read(File file, javax.xml.transform.stream.StreamSource source, Deque<File> todo) {
            XMLStreamReader reader = null;
            Deque<String> phaseStack = new ArrayDeque<>();
            try {
                var factory = SecureXmlFactory.createSecureXMLInputFactory();
                reader = source.getReader() != null ? factory.createXMLStreamReader(source.getReader())
                        : factory.createXMLStreamReader(source.getInputStream());
                while (reader.hasNext()) {
                    int event = reader.next();
                    if (event == XMLStreamConstants.END_ELEMENT && SCH.equals(reader.getNamespaceURI())
                            && "phase".equals(reader.getLocalName()) && !phaseStack.isEmpty()) {
                        phaseStack.pop();
                    }
                    if (event != XMLStreamConstants.START_ELEMENT || !SCH.equals(reader.getNamespaceURI())) {
                        continue;
                    }
                    String id = attribute(reader, "id");
                    if (!rootSeen) {
                        rootSeen = true;
                        if ("schema".equals(reader.getLocalName())) {
                            defaultPhase = attribute(reader, "defaultPhase");
                        }
                    }
                    switch (reader.getLocalName()) {
                        case "phase" -> {
                            if (id != null) {
                                phases.add(id);
                            }
                            phaseStack.push(id == null ? "" : id);
                        }
                        case "active" -> {
                            String pattern = attribute(reader, "pattern");
                            if (pattern != null) {
                                active.add(new String[] {phaseStack.isEmpty() ? "" : phaseStack.peek(), pattern});
                            }
                        }
                        case "pattern", "group" -> {
                            if (id != null) {
                                ("true".equals(attribute(reader, "abstract")) ? abstractPatterns : concretePatterns)
                                        .add(id);
                            }
                        }
                        case "diagnostic" -> {
                            if (id != null) {
                                diagnostics.add(id);
                            }
                        }
                        case "property" -> {
                            if (id != null) {
                                properties.add(id);
                            }
                        }
                        case "assert", "report" -> {
                            String owner = reader.getLocalName() + " "
                                    + (id != null ? id : "test=\"" + attribute(reader, "test") + "\"");
                            for (String ref : tokens(attribute(reader, "diagnostics"))) {
                                diagnosticRefs.add(new String[] {owner, ref});
                            }
                            for (String ref : tokens(attribute(reader, "properties"))) {
                                propertyRefs.add(new String[] {owner, ref});
                            }
                        }
                        case "include", "extends" -> {
                            File target = resolve(file, attribute(reader, "href"));
                            if (target != null) {
                                todo.add(target);
                            }
                        }
                        default -> {
                            // nothing to collect
                        }
                    }
                }
            } catch (XMLStreamException e) {
                // an unreadable part: the compiler reports it with its own words
            } finally {
                if (reader != null) {
                    try {
                        reader.close();
                    } catch (XMLStreamException ignored) {
                        // nothing to release
                    }
                }
            }
        }

        List<String> problems() {
            List<String> problems = new ArrayList<>();
            for (String[] ref : active) {
                if (abstractPatterns.contains(ref[1]) && !concretePatterns.contains(ref[1])) {
                    problems.add(I18n.t("SchematronDeclarations.abstract-active", ref[0], ref[1]));
                } else if (!concretePatterns.contains(ref[1])) {
                    problems.add(I18n.t("SchematronDeclarations.unknown-active", ref[0], ref[1]));
                }
            }
            for (String[] ref : diagnosticRefs) {
                if (!diagnostics.contains(ref[1])) {
                    problems.add(I18n.t("SchematronDeclarations.unknown-diagnostic", ref[0], ref[1]));
                }
            }
            for (String[] ref : propertyRefs) {
                if (!properties.contains(ref[1])) {
                    problems.add(I18n.t("SchematronDeclarations.unknown-property", ref[0], ref[1]));
                }
            }
            return List.copyOf(problems);
        }
    }

    private static String attribute(XMLStreamReader reader, String name) {
        String value = reader.getAttributeValue(null, name);
        return value == null || value.isBlank() ? null : value.strip();
    }

    private static List<String> tokens(String value) {
        return value == null ? List.of() : List.of(value.split("\\s+"));
    }

    /** A local file the href points to, or null for none / a remote one. */
    private static File resolve(File base, String href) {
        if (href == null) {
            return null;
        }
        String path = href;
        int hash = path.indexOf('#');
        if (hash >= 0) {
            path = path.substring(0, hash);
        }
        if (path.isEmpty()) {
            return null;
        }
        try {
            URI uri = base.toURI().resolve(path);
            return "file".equals(uri.getScheme()) ? new File(uri).getAbsoluteFile() : null;
        } catch (IllegalArgumentException e) {
            // not a URI reference (a space, a backslash): read it as a path next to the file
            return new File(base.getParentFile(), path).getAbsoluteFile();
        }
    }
}
