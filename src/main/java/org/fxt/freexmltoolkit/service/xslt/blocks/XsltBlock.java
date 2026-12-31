package org.fxt.freexmltoolkit.service.xslt.blocks;

import java.util.List;
import java.util.Optional;

/**
 * A piece of a stylesheet: an element, a run of text, a comment or a processing instruction. All offsets refer to the text
 * of the {@link XsltBlockTree} the block belongs to.
 *
 * @param kind       how the block view shows it
 * @param name       the element's name as written, with its prefix; {@link #TEXT_NAME}, {@link #COMMENT_NAME} or
 *                   {@link #PI_NAME} for what is no element
 * @param range      the whole piece; for text the run between the neighbouring tags with its white space, which is part of
 *                   the output
 * @param startTag   the start tag with its angle brackets; empty at the start of {@code range} for what is no element
 * @param content    what is between the tags, empty behind the tag of a self-closing element; the characters of a comment;
 *                   the text without the white space around it
 * @param line       the line {@code range} starts on, from 1; for text the line of its first visible character
 * @param attributes the attributes in the order of the source, namespace declarations included
 * @param children   the child blocks in document order; empty for {@link BlockKind#CODE}, whatever the source holds
 */
public record XsltBlock(BlockKind kind, String name, Range range, Range startTag, Range content, int line,
                        List<Attr> attributes, List<XsltBlock> children) {

    public static final String TEXT_NAME = "#text";
    public static final String COMMENT_NAME = "#comment";
    public static final String PI_NAME = "#pi";

    public XsltBlock {
        attributes = List.copyOf(attributes);
        children = List.copyOf(children);
    }

    /** Characters {@code [start, end)} of the text. */
    public record Range(int start, int end) {

        public boolean isEmpty() {
            return start == end;
        }

        public boolean contains(int offset) {
            return start <= offset && offset < end;
        }

        /** @return the characters of the range */
        public String of(String text) {
            return text.substring(start, end);
        }
    }

    /**
     * An attribute.
     *
     * @param value      the value with its character references replaced; line breaks stay as written
     * @param valueRange the value as written, without the quotes
     */
    public record Attr(String name, String value, Range nameRange, Range valueRange, char quote) {
    }

    public boolean isElement() {
        return !startTag.isEmpty();
    }

    /** @return whether the element is written as one tag, {@code <a/>} */
    public boolean isSelfClosing() {
        return isElement() && startTag.end() == range.end();
    }

    /** @return the name without its prefix */
    public String localName() {
        return name.substring(name.indexOf(':') + 1);
    }

    /** @param attributeName the name as written */
    public Optional<Attr> attribute(String attributeName) {
        return attributes.stream().filter(a -> a.name().equals(attributeName)).findFirst();
    }
}
