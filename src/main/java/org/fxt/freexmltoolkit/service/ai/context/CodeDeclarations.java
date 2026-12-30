package org.fxt.freexmltoolkit.service.ai.context;

import java.io.StringReader;
import java.util.Map;
import java.util.Set;

import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;

import org.fxt.freexmltoolkit.util.SecureXmlFactory;

/**
 * What a stylesheet or a Schematron declares, one line each: a model that corrects an expression needs the names it may
 * use, and they are rarely in the lines around the error. Names and signatures only, no values and no comments.
 */
final class CodeDeclarations {

    private static final String XSL = "http://www.w3.org/1999/XSL/Transform";
    private static final String SCH = "http://purl.oclc.org/dsdl/schematron";
    private static final Map<String, Set<String>> ELEMENTS = Map.of(
            XSL, Set.of("template", "function", "variable", "param", "key", "mode", "accumulator", "include", "import"),
            SCH, Set.of("schema", "ns", "let", "param", "pattern", "rule", "phase", "include", "extends"));
    private static final java.util.List<String> ATTRIBUTES = java.util.List.of("version", "queryBinding", "name", "id",
            "prefix", "uri", "match", "context", "mode", "as", "abstract", "is-a", "rule", "href");

    private CodeDeclarations() {
    }

    /** The declarations with their lines; what was read before an error when the text is not well-formed. */
    static String of(String code) {
        StringBuilder out = new StringBuilder();
        try {
            XMLStreamReader reader = SecureXmlFactory.createSecureXMLInputFactory()
                    .createXMLStreamReader(new StringReader(code));
            boolean root = true;
            while (reader.hasNext()) {
                if (reader.next() != XMLStreamConstants.START_ELEMENT) {
                    continue;
                }
                if (root || ELEMENTS.getOrDefault(reader.getNamespaceURI(), Set.of()).contains(reader.getLocalName())) {
                    append(out, reader, root);
                }
                root = false;
            }
        } catch (XMLStreamException e) {
            return out.toString();
        }
        return out.toString();
    }

    private static void append(StringBuilder out, XMLStreamReader reader, boolean root) {
        out.append(reader.getLocation().getLineNumber()).append(": ").append(reader.getLocalName());
        for (String name : ATTRIBUTES) {
            String value = reader.getAttributeValue(null, name);
            if (value != null) {
                out.append(' ').append(name).append("=\"").append(name.equals("href")
                        ? value.substring(Math.max(value.lastIndexOf('/'), value.lastIndexOf('\\')) + 1) : value)
                        .append('"');
            }
        }
        for (int i = 0; root && i < reader.getNamespaceCount(); i++) {
            out.append(" xmlns").append(reader.getNamespacePrefix(i) == null ? "" : ":" + reader.getNamespacePrefix(i))
                    .append("=\"").append(reader.getNamespaceURI(i)).append('"');
        }
        out.append('\n');
    }
}
