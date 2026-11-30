package org.fxt.freexmltoolkit.controls.shell.inspector;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.fxt.freexmltoolkit.controls.v2.editor.intellisense.providers.SchematronCatalog;
import org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlCData;
import org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlElement;
import org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlNode;
import org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlText;

/**
 * The message of a Schematron assertion, report or diagnostic as one line of text: its text as
 * written, {@code <sch:value-of select="E"/>} as {@code {E}}, {@code <sch:name/>} as
 * {@code {name()}} and {@code <sch:name path="P"/>} as {@code {name(P)}}; literal braces are
 * doubled. {@link #nodes} turns such text back into the element's content. A message with other
 * markup ({@code sch:emph}, comments, foreign elements) is shown, but cannot be edited this way.
 */
final class SchematronMessage {

    private static final Pattern NAME_CALL = Pattern.compile("^\\s*name\\s*\\(\\s*(.*?)\\s*\\)\\s*$", Pattern.DOTALL);

    /**
     * @param text     the message as text
     * @param editable whether {@link #nodes} gives back the same content (no other markup in it)
     */
    record Text(String text, boolean editable) {
    }

    private SchematronMessage() {
    }

    /** @return whether the element carries a message (assert, report, diagnostic) */
    static boolean carriesMessage(XmlElement el) {
        String ns = el.getNamespaceURI();
        return (SchematronCatalog.ISO_NAMESPACE.equals(ns) || SchematronCatalog.LEGACY_NAMESPACE.equals(ns))
                && List.of("assert", "report", "diagnostic").contains(el.getName());
    }

    /** @return the element's message as text (surrounding whitespace removed) */
    static Text of(XmlElement element) {
        StringBuilder out = new StringBuilder();
        boolean editable = true;
        for (XmlNode child : element.getChildren()) {
            if (child instanceof XmlText t) {
                out.append(escape(t.getText()));
            } else if (child instanceof XmlCData c) {
                out.append(escape(c.getText()));
            } else if (child instanceof XmlElement e && isSchematron(e) && "value-of".equals(e.getName())) {
                out.append('{').append(nz(e.getAttributes().get("select"))).append('}');
            } else if (child instanceof XmlElement e && isSchematron(e) && "name".equals(e.getName())) {
                String path = e.getAttributes().get("path");
                out.append("{name(").append(path == null ? "" : path).append(")}");
            } else {
                editable = false;
                out.append(child.serialize(0).strip());
            }
        }
        return new Text(out.toString().strip().replaceAll("\\s*\\n\\s*", " "), editable);
    }

    /**
     * @param text   the edited message
     * @param prefix the Schematron prefix of the element ({@code sch}, or {@code null} for a default namespace)
     * @param uri    the Schematron namespace of the element
     * @return the new content of the element
     * @throws IllegalArgumentException for an unclosed or empty {@code {…}}
     */
    static List<XmlNode> nodes(String text, String prefix, String uri) {
        List<XmlNode> nodes = new ArrayList<>();
        StringBuilder literal = new StringBuilder();
        int i = 0;
        int n = text.length();
        while (i < n) {
            char c = text.charAt(i);
            if (c == '{' && i + 1 < n && text.charAt(i + 1) == '{') {
                literal.append('{');
                i += 2;
            } else if (c == '}' && i + 1 < n && text.charAt(i + 1) == '}') {
                literal.append('}');
                i += 2;
            } else if (c == '{') {
                int end = expressionEnd(text, i + 1);
                if (end < 0) {
                    throw new IllegalArgumentException("{ without its }");
                }
                String expression = text.substring(i + 1, end).strip();
                if (expression.isEmpty()) {
                    throw new IllegalArgumentException("{} without an expression");
                }
                if (!literal.isEmpty()) {
                    nodes.add(new XmlText(literal.toString()));
                    literal.setLength(0);
                }
                nodes.add(inline(expression, prefix, uri));
                i = end + 1;
            } else if (c == '}') {
                throw new IllegalArgumentException("} without its {");
            } else {
                literal.append(c);
                i++;
            }
        }
        if (!literal.isEmpty()) {
            nodes.add(new XmlText(literal.toString()));
        }
        return nodes;
    }

    /** @return the {@code {…}} parts of a message (for checking them) */
    static List<String> expressions(String text) {
        List<String> expressions = new ArrayList<>();
        try {
            for (XmlNode node : nodes(text, "sch", SchematronCatalog.ISO_NAMESPACE)) {
                if (node instanceof XmlElement e && "value-of".equals(e.getName())) {
                    expressions.add(e.getAttributes().get("select"));
                } else if (node instanceof XmlElement e && e.getAttributes().get("path") != null) {
                    expressions.add(e.getAttributes().get("path"));
                }
            }
        } catch (IllegalArgumentException e) {
            // reported by nodes() when saving
        }
        return expressions;
    }

    private static XmlElement inline(String expression, String prefix, String uri) {
        Matcher name = NAME_CALL.matcher(expression);
        XmlElement element;
        if (name.matches()) {
            element = new XmlElement("name", prefix, uri);
            if (!name.group(1).isEmpty()) {
                element.setAttribute("path", name.group(1));
            }
        } else {
            element = new XmlElement("value-of", prefix, uri);
            element.setAttribute("select", expression);
        }
        return element;
    }

    /** The closing brace of an expression starting at {@code from}, skipping string literals. */
    private static int expressionEnd(String text, int from) {
        char quote = 0;
        for (int i = from; i < text.length(); i++) {
            char c = text.charAt(i);
            if (quote != 0) {
                if (c == quote) {
                    quote = 0;
                }
            } else if (c == '\'' || c == '"') {
                quote = c;
            } else if (c == '}') {
                return i;
            }
        }
        return -1;
    }

    private static boolean isSchematron(XmlElement e) {
        return SchematronCatalog.ISO_NAMESPACE.equals(e.getNamespaceURI())
                || SchematronCatalog.LEGACY_NAMESPACE.equals(e.getNamespaceURI());
    }

    private static String escape(String s) {
        return s == null ? "" : s.replace("{", "{{").replace("}", "}}");
    }

    private static String nz(String s) {
        return s == null ? "" : s;
    }
}
