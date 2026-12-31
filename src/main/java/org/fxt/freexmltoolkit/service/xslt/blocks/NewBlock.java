package org.fxt.freexmltoolkit.service.xslt.blocks;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Something to insert into a stylesheet, without its layout: {@link XsltBlockEdits} writes it with the prefix, indentation,
 * line ends and quotes of the stylesheet.
 *
 * @param name        the element's name, without a prefix for an instruction; {@code null} for source text
 * @param instruction whether it is an XSLT element
 * @param attributes  the attributes in their order, with values as they are meant (not escaped)
 * @param text        the text of {@code xsl:text}, or the source; else {@code null}
 */
public record NewBlock(String name, boolean instruction, Map<String, String> attributes, String text,
                       List<NewBlock> children) {

    public NewBlock {
        attributes = Collections.unmodifiableMap(new LinkedHashMap<>(attributes));
        children = List.copyOf(children);
    }

    public static NewBlock element(String name, NewBlock... children) {
        return new NewBlock(name, false, Map.of(), null, List.of(children));
    }

    /** Text as {@code xsl:text}, so that it never merges with the text beside it and keeps its white space. */
    public static NewBlock text(String text) {
        return new NewBlock("text", true, Map.of(), text, List.of());
    }

    public static NewBlock value(String select) {
        return instruction("value-of", Map.of("select", select));
    }

    public static NewBlock loop(String select, NewBlock... children) {
        return instruction("for-each", Map.of("select", select), children);
    }

    public static NewBlock condition(String test, NewBlock... children) {
        return instruction("if", Map.of("test", test), children);
    }

    /** A {@code choose} with one {@code when}. */
    public static NewBlock choice(String test, NewBlock... children) {
        return instruction("choose", Map.of(), instruction("when", Map.of("test", test), children));
    }

    public static NewBlock applyTemplates(String select) {
        return instruction("apply-templates", Map.of("select", select));
    }

    public static NewBlock variable(String name, String select) {
        Map<String, String> attributes = new LinkedHashMap<>();
        attributes.put("name", name);
        attributes.put("select", select);
        return instruction("variable", attributes);
    }

    public static NewBlock template(String match, NewBlock... children) {
        return instruction("template", Map.of("match", match), children);
    }

    /** Any other XSLT element. */
    public static NewBlock instruction(String localName, Map<String, String> attributes, NewBlock... children) {
        return new NewBlock(localName, true, attributes, null, List.of(children));
    }

    /** Source text, such as a copied block or code typed by the user; it may hold several blocks. */
    public static NewBlock code(String source) {
        return new NewBlock(null, false, Map.of(), source, List.of());
    }

    /** @return the same element with one more attribute */
    public NewBlock with(String attribute, String value) {
        Map<String, String> more = new LinkedHashMap<>(attributes);
        more.put(attribute, value);
        return new NewBlock(name, instruction, more, text, children);
    }
}
