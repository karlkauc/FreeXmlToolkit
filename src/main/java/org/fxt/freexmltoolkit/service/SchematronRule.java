package org.fxt.freexmltoolkit.service;

import java.io.StringReader;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;

import org.fxt.freexmltoolkit.service.xmledit.XPathMatchLocator;
import org.fxt.freexmltoolkit.util.SecureXmlFactory;

/**
 * A small Schematron with plain rules, read so that it can be added to another Schematron: its namespaces, its
 * variables and its patterns. Everything that is more than a rule about the document (included files, XSLT, functions,
 * phases, unknown attributes of the schema) is listed in {@link #notAllowed()}.
 *
 * @param namespaces   prefix → URI of the {@code sch:ns}
 * @param variables    the schema's own {@code sch:let}
 * @param patterns     the patterns
 * @param notAllowed   what does not belong into such a schema, empty when it is fine
 * @param wrongExample the change that makes a correct document wrong ({@link #WRONG_EXAMPLE}), or {@code null}
 */
public record SchematronRule(Map<String, String> namespaces, List<Element> variables, List<Element> patterns,
                             List<String> notAllowed, WrongExample wrongExample) {

    private static final String SCH = SchematronServiceImpl.ISO_SCHEMATRON_NS;

    private static final Set<String> ALLOWED = Set.of("schema", "title", "ns", "p", "let", "pattern", "rule", "assert",
            "report", "value-of", "name", "emph", "span", "dir");
    private static final Set<String> SCHEMA_ATTRIBUTES = Set.of("queryBinding", "schemaVersion", "id");

    /** The comment that names the change: {@code <!-- wrong-example: XPATH := VALUE -->}. */
    public static final Pattern WRONG_EXAMPLE = Pattern.compile("<!--\\s*wrong-example:\\s*(.+?)\\s*:=(.*?)-->\\s*",
            Pattern.DOTALL);

    /** One change of a document: the node and its new value. */
    public record WrongExample(String xpath, String value) {
    }

    /** An element of the Schematron namespace; {@code content} holds {@link Element}s and text. */
    public record Element(String name, Map<String, String> attributes, List<Object> content) {

        String serialize(String prefix) {
            StringBuilder out = new StringBuilder("<").append(prefix).append(name);
            attributes.forEach((n, v) -> out.append(' ').append(n).append("=\"").append(escape(v).replace("\"", "&quot;")
                    .replace("\n", "&#10;").replace("\r", "&#13;").replace("\t", "&#9;")).append('"'));
            if (content.isEmpty()) {
                return out.append("/>").toString();
            }
            out.append('>');
            for (Object part : content) {
                out.append(part instanceof Element e ? e.serialize(prefix) : escape((String) part));
            }
            return out.append("</").append(prefix).append(name).append('>').toString();
        }
    }

    /** The rule cannot be added; the message says why and names nothing but parts of the two schemas. */
    public static final class NotMergeableException extends Exception {
        private static final long serialVersionUID = 1L;

        NotMergeableException(String message) {
            super(message);
        }

        NotMergeableException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    /** @throws XMLStreamException when {@code schematron} is not well-formed */
    public static SchematronRule parse(String schematron) throws XMLStreamException {
        List<String> notAllowed = new ArrayList<>();
        XMLStreamReader reader = SecureXmlFactory.createSecureXMLInputFactory()
                .createXMLStreamReader(new StringReader(schematron));
        try {
            while (reader.next() != XMLStreamConstants.START_ELEMENT) {
                if (reader.getEventType() == XMLStreamConstants.DTD) {
                    notAllowed.add("a DOCTYPE");
                }
            }
            Element schema = read(reader, notAllowed);
            if (!schema.name().equals("schema")) {
                notAllowed.add("the root element " + schema.name() + " (it must be schema in the namespace " + SCH + ")");
            }
            schema.attributes().keySet().stream().filter(a -> !SCHEMA_ATTRIBUTES.contains(a))
                    .forEach(a -> notAllowed.add("the attribute " + a + " of schema"));
            Map<String, String> namespaces = new LinkedHashMap<>();
            List<Element> variables = new ArrayList<>();
            List<Element> patterns = new ArrayList<>();
            for (Object part : schema.content()) {
                if (part instanceof Element e) {
                    switch (e.name()) {
                        case "ns" -> namespaces.put(e.attributes().getOrDefault("prefix", ""),
                                e.attributes().getOrDefault("uri", ""));
                        case "let" -> variables.add(e);
                        case "pattern" -> patterns.add(e);
                        default -> {
                            // a title or a paragraph: not part of the rule
                        }
                    }
                }
            }
            Matcher example = WRONG_EXAMPLE.matcher(schematron);
            return new SchematronRule(namespaces, variables, patterns, notAllowed.stream().distinct().toList(),
                    example.find() ? new WrongExample(example.group(1).strip(), example.group(2).strip()) : null);
        } finally {
            reader.close();
        }
    }

    private static Element read(XMLStreamReader reader, List<String> notAllowed) throws XMLStreamException {
        String name = reader.getLocalName();
        if (!SCH.equals(reader.getNamespaceURI()) || !ALLOWED.contains(name)) {
            notAllowed.add("the element " + (reader.getPrefix() == null || reader.getPrefix().isEmpty() ? ""
                    : reader.getPrefix() + ":") + name);
        }
        Map<String, String> attributes = new LinkedHashMap<>();
        for (int i = 0; i < reader.getAttributeCount(); i++) {
            String prefix = reader.getAttributePrefix(i);
            boolean plain = prefix == null || prefix.isEmpty();
            String attribute = (plain ? "" : prefix + ":") + reader.getAttributeLocalName(i);
            if (!plain && !prefix.equals("xml")) {
                notAllowed.add("the attribute " + attribute);
            }
            attributes.put(attribute, reader.getAttributeValue(i));
        }
        List<Object> content = new ArrayList<>();
        while (true) {
            switch (reader.next()) {
                case XMLStreamConstants.START_ELEMENT -> content.add(read(reader, notAllowed));
                case XMLStreamConstants.CHARACTERS, XMLStreamConstants.CDATA, XMLStreamConstants.SPACE ->
                        content.add(reader.getText());
                case XMLStreamConstants.END_ELEMENT -> {
                    return new Element(name, attributes, List.copyOf(content));
                }
                default -> {
                    // comments and processing instructions are not taken over
                }
            }
        }
    }

    /** @return {@code schematron} without the comment that names the wrong example */
    public static String withoutExample(String schematron) {
        return WRONG_EXAMPLE.matcher(schematron).replaceAll("");
    }

    /**
     * Adds namespaces, variables and patterns to {@code schema}, whose other text stays as it is. The patterns come
     * after the last one, written with the prefix that schema uses.
     */
    public String addTo(String schema) throws NotMergeableException {
        Outline outline = Outline.of(schema);
        StringBuilder declarations = new StringBuilder();
        String prefix = outline.prefix.isEmpty() ? "" : outline.prefix + ":";
        for (Map.Entry<String, String> ns : namespaces.entrySet()) {
            String existing = outline.namespaces.get(ns.getKey());
            if (existing == null) {
                declarations.append("\n  ").append(new Element("ns", mapOf("prefix", ns.getKey(), "uri", ns.getValue()),
                        List.of()).serialize(prefix));
            } else if (!existing.equals(ns.getValue())) {
                throw new NotMergeableException("the prefix " + ns.getKey() + " stands for " + existing
                        + " in that Schematron; use another prefix for " + ns.getValue());
            }
        }
        StringBuilder additions = new StringBuilder();
        for (Element variable : variables) {
            if (outline.variables.contains(variable.attributes().get("name"))) {
                throw new NotMergeableException("that Schematron already has a variable "
                        + variable.attributes().get("name") + "; use another name");
            }
            additions.append("\n  ").append(variable.serialize(prefix));
        }
        for (Element pattern : patterns) {
            String id = pattern.attributes().get("id");
            if (id != null && outline.ids.contains(id)) {
                throw new NotMergeableException("that Schematron already has the id " + id + "; use another one");
            }
        }
        StringBuilder added = new StringBuilder();
        patterns.forEach(p -> added.append("\n  ").append(p.serialize(prefix)));
        // from the end to the start, so that the earlier offsets stay right
        StringBuilder out = new StringBuilder(schema);
        out.insert(outline.afterPatterns, added);
        out.insert(outline.afterVariables, additions);
        out.insert(outline.afterNamespaces, declarations);
        return out.toString();
    }

    /** Whether {@code schema} has phases: a new pattern runs in none of them until it is added there. */
    public static boolean hasPhases(String schema) {
        try {
            return Outline.of(schema).names.contains("phase");
        } catch (NotMergeableException e) {
            return false;
        }
    }

    /** What a schema has at its top level, and where something can be added. */
    private static final class Outline {
        String prefix = "";
        final Map<String, String> namespaces = new LinkedHashMap<>();
        final Set<String> variables = new HashSet<>();
        final Set<String> ids = new HashSet<>();
        final List<String> names = new ArrayList<>();
        int afterNamespaces;
        int afterVariables;
        int afterPatterns;

        static Outline of(String schema) throws NotMergeableException {
            Outline outline = new Outline();
            List<String> paths = new ArrayList<>();
            try {
                outline.scan(schema, paths);
                int start = SchematronSource.rootStartTagEnd(schema) + 1;
                if (start <= 0 || schema.charAt(start - 2) == '/') {
                    throw new NotMergeableException("that Schematron is empty");
                }
                List<XPathMatchLocator.NodeMatch> matches = paths.isEmpty() ? List.of()
                        : XPathMatchLocator.locatePaths(schema, paths);
                outline.afterNamespaces = outline.after(matches, start, Set.of("title", "ns"));
                outline.afterVariables = outline.after(matches, start, Set.of("title", "ns", "p", "let"), Set.of("phase",
                        "pattern", "group", "include", "diagnostics", "properties"));
                outline.afterPatterns = Math.max(outline.afterVariables, outline.after(matches, start, Set.of("title",
                        "ns", "p", "let", "phase", "pattern", "group", "include"), Set.of("diagnostics", "properties")));
            } catch (XMLStreamException | XPathMatchLocator.XPathEditException e) {
                throw new NotMergeableException("that Schematron is not well-formed", e);
            }
            return outline;
        }

        private int after(List<XPathMatchLocator.NodeMatch> matches, int start, Collection<String> kinds) {
            return after(matches, start, kinds, Set.of());
        }

        /** The end of the last child of {@code kinds} that comes before the first of {@code stop}. */
        private int after(List<XPathMatchLocator.NodeMatch> matches, int start, Collection<String> kinds,
                          Collection<String> stop) {
            int position = start;
            for (int i = 0; i < names.size() && !stop.contains(names.get(i)); i++) {
                if (kinds.contains(names.get(i)) && matches.get(i).located()) {
                    position = matches.get(i).span().end();
                }
            }
            return position;
        }

        private void scan(String schema, List<String> paths) throws XMLStreamException, NotMergeableException {
            XMLStreamReader reader = SecureXmlFactory.createSecureXMLInputFactory()
                    .createXMLStreamReader(new StringReader(schema));
            Map<String, Integer> positions = new LinkedHashMap<>();
            int depth = 0;
            while (reader.hasNext()) {
                int event = reader.next();
                if (event == XMLStreamConstants.END_ELEMENT) {
                    depth--;
                } else if (event == XMLStreamConstants.START_ELEMENT) {
                    depth++;
                    boolean schematron = SCH.equals(reader.getNamespaceURI());
                    String name = reader.getLocalName();
                    if (depth == 1) {
                        if (!schematron || !name.equals("schema")) {
                            throw new NotMergeableException("that document is no ISO Schematron schema");
                        }
                        prefix = reader.getPrefix() == null ? "" : reader.getPrefix();
                    }
                    String id = reader.getAttributeValue(null, "id");
                    if (id != null) {
                        ids.add(id);
                    }
                    if (depth == 2) {
                        String expanded = "Q{" + (reader.getNamespaceURI() == null ? "" : reader.getNamespaceURI()) + "}" + name;
                        paths.add("/Q{" + SCH + "}schema[1]/" + expanded + "[" + positions.merge(expanded, 1, Integer::sum) + "]");
                        names.add(schematron ? name : "");
                        if (schematron && name.equals("ns")) {
                            namespaces.put(reader.getAttributeValue(null, "prefix"), reader.getAttributeValue(null, "uri"));
                        } else if (schematron && (name.equals("let") || name.equals("param"))) {
                            variables.add(reader.getAttributeValue(null, "name"));
                        }
                    }
                }
            }
            reader.close();
        }
    }

    private static Map<String, String> mapOf(String k1, String v1, String k2, String v2) {
        Map<String, String> map = new LinkedHashMap<>();
        map.put(k1, v1);
        map.put(k2, v2);
        return map;
    }

    private static String escape(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
}
