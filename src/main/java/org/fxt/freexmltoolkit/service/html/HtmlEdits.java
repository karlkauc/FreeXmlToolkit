package org.fxt.freexmltoolkit.service.html;

import org.fxt.freexmltoolkit.service.xmledit.TextEdit;
import org.jsoup.nodes.Element;
import org.jsoup.nodes.Range;

/**
 * Edits of an HTML element as changes of its text - HTML is often not well-formed XML, so it is
 * never re-serialized: an attribute value is replaced in place (its quotes kept), a new attribute is
 * inserted before the start tag's {@code >} (or {@code />}), a removed one is cut with the white
 * space before it, and the text of a text-only element is replaced between its tags.
 */
public final class HtmlEdits {

    private HtmlEdits() {
    }

    /** @return the edit that sets (or adds) an attribute, or {@code null} when the start tag is not in the text */
    public static TextEdit setAttribute(String text, Element element, String name, String value) {
        int[] tag = HtmlIndex.startTag(element);
        if (tag == null) {
            return null;
        }
        if (element.hasAttr(name)) {
            Range.AttributeRange range = element.attributes().sourceRange(name);
            if (!range.isTracked()) {
                return null;
            }
            Range valueRange = range.valueRange();
            int nameEnd = range.nameRange().endPos();
            if (!valueRange.isTracked() || valueRange.endPos() <= nameEnd && !hasEquals(text, nameEnd)) {
                // a boolean attribute written without value
                return new TextEdit(nameEnd, nameEnd, "=" + quoted(value));
            }
            int start = valueRange.startPos();
            int end = valueRange.endPos();
            if (start == end) {
                // an empty value: name="" or name='' - replace the quotes with the new quoted value
                int i = nameEnd;
                while (i < text.length() && (Character.isWhitespace(text.charAt(i)) || text.charAt(i) == '=')) {
                    i++;
                }
                if (i + 1 < text.length() && (text.charAt(i) == '"' || text.charAt(i) == '\'') && text.charAt(i + 1) == text.charAt(i)) {
                    return new TextEdit(i, i + 2, quoted(value));
                }
                return new TextEdit(i, i, quoted(value));
            }
            char before = start > 0 ? text.charAt(start - 1) : ' ';
            if (before == '"' || before == '\'') {
                if (value.indexOf(before) >= 0) {
                    return new TextEdit(start - 1, Math.min(text.length(), end + 1), quoted(value));
                }
                return new TextEdit(start, end, escapeText(value));
            }
            return new TextEdit(start, end, quoted(value));
        }
        int insert = tag[1] - 1; // the '>'
        if (insert > tag[0] && text.charAt(insert - 1) == '/') {
            insert--;
        }
        while (insert > tag[0] && Character.isWhitespace(text.charAt(insert - 1))) {
            insert--;
        }
        return new TextEdit(insert, insert, " " + name + "=" + quoted(value));
    }

    /** @return the edit that removes an attribute (with the white space before it), or {@code null} */
    public static TextEdit removeAttribute(String text, Element element, String name) {
        if (!element.hasAttr(name)) {
            return null;
        }
        Range.AttributeRange range = element.attributes().sourceRange(name);
        if (!range.isTracked()) {
            return null;
        }
        int start = range.nameRange().startPos();
        int end = range.valueRange().isTracked() ? Math.max(range.nameRange().endPos(), range.valueRange().endPos())
                : range.nameRange().endPos();
        if (end < text.length() && (text.charAt(end) == '"' || text.charAt(end) == '\'')) {
            end++;
        }
        while (start > 0 && Character.isWhitespace(text.charAt(start - 1))) {
            start--;
        }
        return new TextEdit(start, end, "");
    }

    /** @return the edit that renames an attribute, or {@code null} */
    public static TextEdit renameAttribute(Element element, String name, String newName) {
        if (!element.hasAttr(name)) {
            return null;
        }
        Range.AttributeRange range = element.attributes().sourceRange(name);
        return range.isTracked() ? new TextEdit(range.nameRange().startPos(), range.nameRange().endPos(), newName) : null;
    }

    /** @return the edit that replaces the text of a text-only element, or {@code null} */
    public static TextEdit setText(Element element, String value) {
        int[] content = HtmlIndex.textContent(element);
        if (content == null) {
            return null;
        }
        String tag = element.tagName();
        boolean raw = tag.equals("script") || tag.equals("style");
        String replacement = raw ? value : value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
        return new TextEdit(content[0], content[1], replacement);
    }

    private static boolean hasEquals(String text, int from) {
        int i = from;
        while (i < text.length() && Character.isWhitespace(text.charAt(i))) {
            i++;
        }
        return i < text.length() && text.charAt(i) == '=';
    }

    private static String quoted(String value) {
        return "\"" + escapeText(value).replace("\"", "&quot;") + "\"";
    }

    private static String escapeText(String value) {
        return value.replace("&", "&amp;");
    }
}
