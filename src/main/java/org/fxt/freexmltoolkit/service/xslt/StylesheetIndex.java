package org.fxt.freexmltoolkit.service.xslt;

import java.io.StringReader;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;

/**
 * What a stylesheet and its modules declare and reference, for the Properties pane: template
 * rules and named templates, functions, global variables and parameters, keys, modes, and where
 * they are used ({@code xsl:call-template}, {@code xsl:apply-templates mode}, function calls,
 * {@code $variable} and {@code key('name', …)} in expressions). Line numbers are those of the
 * start tags' ends (as the XML parser reports them). Lenient: a module that is not well-formed
 * contributes what was read before the error.
 */
public final class StylesheetIndex {

    /** The XSLT namespace. */
    public static final String XSLT_NAMESPACE = "http://www.w3.org/1999/XSL/Transform";

    /** A place in a module: its path (as handed in) and a 1-based line. */
    public record Location(String path, int line) {
    }

    /**
     * An {@code xsl:template}.
     *
     * @param name     its name, or {@code null}
     * @param match    its pattern, or {@code null}
     * @param modes    its modes as written ({@code #default} when none)
     * @param priority its explicit priority, or {@code null}
     */
    public record Template(String name, String match, List<String> modes, String priority, Location at) {
    }

    /** A named declaration: kind {@code function}, {@code variable}, {@code param}, {@code key} or {@code mode}. */
    public record Declaration(String kind, String name, Location at) {
    }

    /** A use of a name: kind {@code call-template}, {@code apply-templates} (name = mode), {@code function}, {@code variable}, {@code key}. */
    public record Reference(String kind, String name, Location at, String text) {
    }

    private final List<Template> templates = new ArrayList<>();
    private final List<Declaration> declarations = new ArrayList<>();
    private final List<Reference> references = new ArrayList<>();

    private static final Pattern VARIABLE_REF = Pattern.compile("\\$([\\p{L}_][\\p{L}\\p{N}_.\\-]*(?::[\\p{L}_][\\p{L}\\p{N}_.\\-]*)?)");
    private static final Pattern FUNCTION_CALL = Pattern.compile("([\\p{L}_][\\p{L}\\p{N}_.\\-]*:[\\p{L}_][\\p{L}\\p{N}_.\\-]*)\\s*\\(");
    private static final Pattern KEY_CALL = Pattern.compile("\\bkey\\s*\\(\\s*(['\"])([^'\"]+)\\1");

    private StylesheetIndex() {
    }

    /**
     * @param modules module path → its text (the main stylesheet first, then its modules)
     * @return the index over all of them
     */
    public static StylesheetIndex of(Map<String, String> modules) {
        StylesheetIndex index = new StylesheetIndex();
        modules.forEach(index::scan);
        return index;
    }

    public List<Template> templates() {
        return List.copyOf(templates);
    }

    /** @return the declarations of a kind with that name (global ones only for variables / params) */
    public List<Declaration> declarations(String kind, String name) {
        return declarations.stream().filter(d -> d.kind().equals(kind) && d.name().equals(name)).toList();
    }

    /** @return the references of a kind to that name */
    public List<Reference> references(String kind, String name) {
        return references.stream().filter(r -> r.kind().equals(kind) && r.name().equals(name)).toList();
    }

    /** @return the named templates called {@code name} */
    public List<Template> namedTemplates(String name) {
        return templates.stream().filter(t -> name.equals(t.name())).toList();
    }

    /** @return the template rules of a mode ({@code #default} for the unnamed mode; {@code #all} rules count for every mode) */
    public List<Template> rulesInMode(String mode) {
        String m = mode == null || mode.isBlank() ? "#default" : mode;
        return templates.stream().filter(t -> t.match() != null
                && (t.modes().contains(m) || t.modes().contains("#all"))).toList();
    }

    private void scan(String path, String text) {
        XMLInputFactory factory = XMLInputFactory.newFactory();
        factory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
        factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
        factory.setProperty(XMLInputFactory.IS_NAMESPACE_AWARE, true);
        XMLStreamReader reader = null;
        int depth = 0;
        try {
            reader = factory.createXMLStreamReader(new StringReader(text));
            while (reader.hasNext()) {
                int event = reader.next();
                if (event == XMLStreamConstants.START_ELEMENT) {
                    depth++;
                    startElement(path, reader, depth);
                } else if (event == XMLStreamConstants.END_ELEMENT) {
                    depth--;
                } else if (event == XMLStreamConstants.CHARACTERS && !reader.isWhiteSpace()) {
                    String chars = reader.getText();
                    if (chars.indexOf('{') >= 0) { // text value templates
                        expressionReferences(chars, new Location(path, reader.getLocation().getLineNumber()));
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

    private void startElement(String path, XMLStreamReader reader, int depth) {
        Location at = new Location(path, reader.getLocation().getLineNumber());
        boolean xsl = XSLT_NAMESPACE.equals(reader.getNamespaceURI());
        String local = reader.getLocalName();
        for (int i = 0; i < reader.getAttributeCount(); i++) {
            String value = reader.getAttributeValue(i);
            if (value != null && (value.indexOf('$') >= 0 || value.indexOf('(') >= 0)) {
                expressionReferences(value, at);
            }
        }
        if (!xsl) {
            return;
        }
        String name = reader.getAttributeValue(null, "name");
        switch (local) {
            case "template" -> {
                String mode = reader.getAttributeValue(null, "mode");
                List<String> modes = mode == null || mode.isBlank() ? List.of("#default") : List.of(mode.trim().split("\\s+"));
                templates.add(new Template(name, reader.getAttributeValue(null, "match"), modes,
                        reader.getAttributeValue(null, "priority"), at));
            }
            case "function", "key", "mode" -> {
                if (name != null) {
                    declarations.add(new Declaration(local, name, at));
                }
            }
            case "variable", "param" -> {
                // global: a child of xsl:stylesheet / xsl:transform / xsl:package
                if (name != null && depth == 2) {
                    declarations.add(new Declaration(local, name, at));
                }
            }
            case "call-template" -> {
                if (name != null) {
                    references.add(new Reference("call-template", name, at, null));
                }
            }
            case "apply-templates" -> {
                String mode = reader.getAttributeValue(null, "mode");
                references.add(new Reference("apply-templates", mode == null || mode.isBlank() ? "#default" : mode.trim(),
                        at, reader.getAttributeValue(null, "select")));
            }
            default -> {
                // not indexed
            }
        }
    }

    /** {@code $name}, {@code prefix:fn(}, {@code key('name'} in an expression or value template. */
    private void expressionReferences(String expression, Location at) {
        Matcher m = VARIABLE_REF.matcher(expression);
        while (m.find()) {
            references.add(new Reference("variable", m.group(1), at, expression));
        }
        m = FUNCTION_CALL.matcher(expression);
        while (m.find()) {
            references.add(new Reference("function", m.group(1), at, expression));
        }
        m = KEY_CALL.matcher(expression);
        while (m.find()) {
            references.add(new Reference("key", m.group(2), at, expression));
        }
    }
}
