package org.fxt.freexmltoolkit.service;

import java.io.StringReader;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;

/**
 * What a Schematron schema declares and references, for the Properties pane: patterns and groups
 * (kind {@code pattern}, with their rules, abstract / is-a), phases and their active patterns, variables ({@code sch:let}),
 * namespace prefixes, diagnostics and Quick Fixes - and where they are used ({@code sqf:fix},
 * {@code diagnostics}, {@code is-a}, {@code sch:active}, {@code $name}, {@code prefix:} in
 * expressions). Lines are those of the start tags' ends. Lenient: a schema that is not
 * well-formed contributes what was read before the error.
 */
public final class SchematronIndex {

    private static final String SCH = "http://purl.oclc.org/dsdl/schematron";
    private static final String SCH_LEGACY = "http://www.ascc.net/xml/schematron";
    private static final String SQF = "http://www.schematron-quickfix.com/validator/process";

    /**
     * A rule: its context, the pattern or group it is in (its id, or {@code null}), that container's line, its
     * line and whether the container is an {@code sch:group} (ISO Schematron 2025: every rule fires there).
     */
    public record Rule(String context, String pattern, int patternLine, int line, boolean inGroup) {
    }

    /** A declaration: kind {@code pattern}, {@code phase}, {@code let}, {@code ns}, {@code diagnostic}, {@code fix}. */
    public record Declaration(String kind, String name, int line) {
    }

    /**
     * A use: kind {@code fix} ({@code sqf:fix} / {@code sqf:call-fix}), {@code diagnostic},
     * {@code is-a}, {@code active} (a phase activating a pattern; {@code owner} = the phase),
     * {@code variable} ({@code $name}), {@code prefix} ({@code name:} in an expression).
     */
    public record Reference(String kind, String name, int line, String owner) {
    }

    private final List<Rule> rules = new ArrayList<>();
    private final List<Declaration> declarations = new ArrayList<>();
    private final List<Reference> references = new ArrayList<>();
    private String defaultPhase;

    private static final Pattern VARIABLE_REF = Pattern.compile("\\$([\\p{L}_][\\p{L}\\p{N}_.\\-]*)");
    /** {@code prefix:name} not preceded by a name character or {@code $}, and not an axis ({@code ::}). */
    private static final Pattern PREFIX_REF = Pattern.compile("(?<![\\p{L}\\p{N}_.\\-$:])([\\p{L}_][\\p{L}\\p{N}_.\\-]*):(?![:=/])");
    private static final java.util.Set<String> EXPRESSION_ATTRIBUTES = java.util.Set.of("test", "context", "select",
            "value", "use-when", "match", "path", "subject", "visit-each", "documents", "from", "when",
            // ISO Schematron 2025: evaluated when they are a variable reference
            "severity", "role", "flag");

    private SchematronIndex() {
    }

    /** @return the index of one schema text */
    public static SchematronIndex of(String text) {
        SchematronIndex index = new SchematronIndex();
        index.scan(text == null ? "" : text);
        return index;
    }

    public List<Rule> rules() {
        return List.copyOf(rules);
    }

    /** @return the declarations of a kind with that name */
    public List<Declaration> declarations(String kind, String name) {
        return declarations.stream().filter(d -> d.kind().equals(kind) && d.name().equals(name)).toList();
    }

    /** @return all declarations of a kind */
    public List<Declaration> declarations(String kind) {
        return declarations.stream().filter(d -> d.kind().equals(kind)).toList();
    }

    /** @return the references of a kind to that name */
    public List<Reference> references(String kind, String name) {
        return references.stream().filter(r -> r.kind().equals(kind) && r.name().equals(name)).toList();
    }

    /** @return the schema's {@code defaultPhase}, or {@code null} */
    public String defaultPhase() {
        return defaultPhase;
    }

    private void scan(String text) {
        XMLInputFactory factory = XMLInputFactory.newFactory();
        factory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
        factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
        factory.setProperty(XMLInputFactory.IS_NAMESPACE_AWARE, true);
        XMLStreamReader reader = null;
        Deque<String[]> patterns = new ArrayDeque<>(); // {id, line, group?} of the open sch:pattern / sch:group
        Deque<String> phases = new ArrayDeque<>();
        Deque<String> open = new ArrayDeque<>();
        try {
            reader = factory.createXMLStreamReader(new StringReader(text));
            while (reader.hasNext()) {
                int event = reader.next();
                if (event == XMLStreamConstants.START_ELEMENT) {
                    String key = key(reader);
                    open.push(key);
                    int line = reader.getLocation().getLineNumber();
                    expressions(reader, line);
                    String id = reader.getAttributeValue(null, "id");
                    String name = reader.getAttributeValue(null, "name");
                    switch (key) {
                        case "schema" -> defaultPhase = reader.getAttributeValue(null, "defaultPhase");
                        case "pattern", "group" -> {
                            patterns.push(new String[]{id, Integer.toString(line), key});
                            if (id != null) {
                                declarations.add(new Declaration("pattern", id, line));
                            }
                            String isA = reader.getAttributeValue(null, "is-a");
                            if (isA != null) {
                                references.add(new Reference("is-a", isA.trim(), line, id));
                            }
                        }
                        case "rule" -> {
                            String[] pattern = patterns.peek();
                            String context = reader.getAttributeValue(null, "context");
                            if (context != null) {
                                rules.add(new Rule(context.strip(), pattern == null ? null : pattern[0],
                                        pattern == null ? 0 : Integer.parseInt(pattern[1]), line,
                                        pattern != null && "group".equals(pattern[2])));
                            }
                        }
                        case "phase" -> {
                            phases.push(id == null ? "" : id);
                            if (id != null) {
                                declarations.add(new Declaration("phase", id, line));
                            }
                        }
                        case "active" -> {
                            String pattern = reader.getAttributeValue(null, "pattern");
                            if (pattern != null) {
                                references.add(new Reference("active", pattern.trim(), line, phases.peek()));
                            }
                        }
                        case "let", "param" -> {
                            // a schema parameter (ISO Schematron 2025) is a variable like a let
                            if (name != null && ("let".equals(key) || !open.contains("pattern") && !open.contains("group"))) {
                                declarations.add(new Declaration("let", name, line));
                            }
                        }
                        case "ns" -> {
                            String prefix = reader.getAttributeValue(null, "prefix");
                            if (prefix != null) {
                                declarations.add(new Declaration("ns", prefix, line));
                            }
                        }
                        case "diagnostic" -> {
                            if (id != null) {
                                declarations.add(new Declaration("diagnostic", id, line));
                            }
                        }
                        case "sqf:fix" -> {
                            if (id != null) {
                                declarations.add(new Declaration("fix", id, line));
                            }
                        }
                        case "sqf:call-fix" -> {
                            String ref = reader.getAttributeValue(null, "ref");
                            if (ref != null) {
                                references.add(new Reference("fix", ref.trim(), line, null));
                            }
                        }
                        default -> {
                            // not a declaration
                        }
                    }
                    if (key.equals("assert") || key.equals("report") || key.equals("rule")) {
                        idList(reader.getAttributeValue(SQF, "fix"), "fix", line);
                        idList(reader.getAttributeValue(null, "diagnostics"), "diagnostic", line);
                    }
                } else if (event == XMLStreamConstants.END_ELEMENT) {
                    String key = open.isEmpty() ? "" : open.pop();
                    if ((key.equals("pattern") || key.equals("group")) && !patterns.isEmpty()) {
                        patterns.pop();
                    } else if (key.equals("phase") && !phases.isEmpty()) {
                        phases.pop();
                    }
                }
            }
        } catch (XMLStreamException | RuntimeException e) {
            // not well-formed: keep what was read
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

    /** {@code rule}, {@code assert}, … for Schematron elements, {@code sqf:fix} … for Quick Fix ones, else {@code ""}. */
    private static String key(XMLStreamReader reader) {
        String ns = reader.getNamespaceURI();
        if (SCH.equals(ns) || SCH_LEGACY.equals(ns)) {
            return reader.getLocalName();
        }
        return SQF.equals(ns) ? "sqf:" + reader.getLocalName() : "";
    }

    private void idList(String value, String kind, int line) {
        if (value == null) {
            return;
        }
        for (String id : value.trim().split("\\s+")) {
            if (!id.isEmpty()) {
                references.add(new Reference(kind, id, line, null));
            }
        }
    }

    /** {@code $name} and {@code prefix:} in the expression attributes of an element. */
    private void expressions(XMLStreamReader reader, int line) {
        for (int i = 0; i < reader.getAttributeCount(); i++) {
            String attribute = reader.getAttributeLocalName(i);
            if (reader.getAttributeNamespace(i) != null && !reader.getAttributeNamespace(i).isEmpty()) {
                continue;
            }
            String value = reader.getAttributeValue(i);
            if (value == null || !EXPRESSION_ATTRIBUTES.contains(attribute)) {
                continue;
            }
            String code = value.replaceAll("'[^']*'|\"[^\"]*\"", "''"); // not inside string literals
            Matcher m = VARIABLE_REF.matcher(code);
            while (m.find()) {
                references.add(new Reference("variable", m.group(1), line, null));
            }
            m = PREFIX_REF.matcher(code);
            while (m.find()) {
                references.add(new Reference("prefix", m.group(1), line, null));
            }
        }
    }
}
