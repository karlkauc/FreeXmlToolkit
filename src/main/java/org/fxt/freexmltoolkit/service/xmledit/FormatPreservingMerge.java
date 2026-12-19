package org.fxt.freexmltoolkit.service.xmledit;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Writes a model change back into a document without reformatting it: the {@code generated} text
 * (a serializer's output of the changed model) is compared with the {@code original} text element
 * by element, and only what differs is replaced in the original - a changed attribute value in
 * place (with the original quote, the other attributes keep their order and line breaks), an
 * added or removed attribute, an added or removed child element, or else the smallest element
 * whose content changed. Replaced fragments get the original's indentation.
 * <p>
 * Elements are compared by name, attributes as a map (order and quoting ignored, values with
 * entities decoded), comments and non-blank text. When the result does not have the generated
 * structure (or the prolog's comments changed), {@link #merge} returns {@code null} and the caller
 * keeps the generated text - never a wrong document.
 */
public final class FormatPreservingMerge {

    private FormatPreservingMerge() {
    }

    /**
     * @param original  the document as the user wrote it
     * @param generated the serialization of the changed model
     * @return the original with the differences applied, or {@code null} when that is not possible
     */
    public static String merge(String original, String generated) {
        if (original == null || generated == null) {
            return null;
        }
        Doc o = Doc.parse(original);
        Doc g = Doc.parse(generated);
        if (o == null || g == null || !o.prologComments.equals(g.prologComments)) {
            return null;
        }
        Merger merger = new Merger(o, g);
        if (!merger.merge(o.root, g.root)) {
            return null;
        }
        String merged = merger.apply();
        Doc check = Doc.parse(merged);
        return check != null && same(check.root, g.root) ? merged : null;
    }

    /**
     * @param text a document
     * @return the indentation one nesting level adds in it (the most frequent step between an
     * element's line indentation and its children's), or {@code null} when it has none
     */
    public static String indentUnit(String text) {
        Doc doc = Doc.parse(text);
        if (doc == null) {
            return null;
        }
        Map<String, Integer> steps = new HashMap<>();
        Deque<El> todo = new ArrayDeque<>();
        todo.add(doc.root);
        while (!todo.isEmpty()) {
            El el = todo.pop();
            String parentIndent = lineIndent(doc.text, el.start);
            for (El child : el.children) {
                String childIndent = lineIndent(doc.text, child.start);
                if (parentIndent != null && childIndent != null && childIndent.length() > parentIndent.length()
                        && childIndent.startsWith(parentIndent)) {
                    steps.merge(childIndent.substring(parentIndent.length()), 1, Integer::sum);
                }
                todo.add(child);
            }
        }
        return steps.entrySet().stream().max(Map.Entry.<String, Integer>comparingByValue()
                .thenComparing(e -> -e.getKey().length())).map(Map.Entry::getKey).orElse(null);
    }

    // ----- comparison ------------------------------------------------------------------------

    /** Same element: name, attributes, content and children (recursively). */
    static boolean same(El a, El b) {
        if (!a.qname.equals(b.qname) || !a.attributes().equals(b.attributes()) || !a.content.equals(b.content)
                || a.children.size() != b.children.size()) {
            return false;
        }
        for (int i = 0; i < a.children.size(); i++) {
            if (!same(a.children.get(i), b.children.get(i))) {
                return false;
            }
        }
        return true;
    }

    /** Aligns children by element name and identifying attribute. */
    private static String key(El el) {
        Map<String, String> attributes = el.attributes();
        String id = attributes.get("name");
        if (id == null) {
            id = attributes.get("ref");
        }
        if (id == null) {
            id = attributes.get("value");
        }
        return el.qname + "|" + Objects.requireNonNullElse(id, "");
    }

    // ----- applying differences --------------------------------------------------------------

    private record Edit(int from, int to, String text) {
    }

    private static final class Merger {
        private final Doc o;
        private final Doc g;
        private final String unit;
        private final List<Edit> edits = new ArrayList<>();

        Merger(Doc o, Doc g) {
            this.o = o;
            this.g = g;
            this.unit = Objects.requireNonNullElse(indentUnit(o.text), "    ");
        }

        /** @return {@code false} when the difference cannot be expressed locally */
        boolean merge(El oe, El ge) {
            if (same(oe, ge)) {
                return true;
            }
            if (!oe.qname.equals(ge.qname)) {
                return oe != o.root && replace(oe, ge);
            }
            if (!oe.content.equals(ge.content) || (oe.selfClosing && !ge.children.isEmpty())) {
                return replace(oe, ge);
            }
            if (ge.selfClosing && !oe.selfClosing) {
                // the element lost all its content: one empty-element tag, its attributes as written
                String tag = patchStartTag(oe, ge);
                int close = tag.length() - 1;
                while (close > 0 && Character.isWhitespace(tag.charAt(close - 1))) {
                    close--;
                }
                edits.add(new Edit(oe.start, oe.end, tag.substring(0, close) + "/>"));
                return true;
            }
            if (!oe.attributes().equals(ge.attributes())) {
                edits.add(new Edit(oe.start, oe.startTagEnd + 1, patchStartTag(oe, ge)));
            }
            return mergeChildren(oe, ge);
        }

        private boolean mergeChildren(El oe, El ge) {
            List<El> oc = oe.children;
            List<El> gc = ge.children;
            if (oc.size() == gc.size() && sameNames(oc, gc)) {
                for (int i = 0; i < oc.size(); i++) {
                    if (!merge(oc.get(i), gc.get(i))) {
                        return false;
                    }
                }
                return true;
            }
            int prefix = 0;
            while (prefix < oc.size() && prefix < gc.size() && key(oc.get(prefix)).equals(key(gc.get(prefix)))) {
                prefix++;
            }
            int suffix = 0;
            while (suffix < oc.size() - prefix && suffix < gc.size() - prefix
                    && key(oc.get(oc.size() - 1 - suffix)).equals(key(gc.get(gc.size() - 1 - suffix)))) {
                suffix++;
            }
            for (int i = 0; i < prefix; i++) {
                if (!merge(oc.get(i), gc.get(i))) {
                    return false;
                }
            }
            for (int i = 0; i < suffix; i++) {
                if (!merge(oc.get(oc.size() - 1 - i), gc.get(gc.size() - 1 - i))) {
                    return false;
                }
            }
            List<El> removed = oc.subList(prefix, oc.size() - suffix);
            List<El> added = gc.subList(prefix, gc.size() - suffix);
            if (!removed.isEmpty() && !added.isEmpty()) {
                if (removed.size() == added.size() && sameNames(removed, added)) {
                    for (int i = 0; i < removed.size(); i++) {
                        if (!merge(removed.get(i), added.get(i))) {
                            return false;
                        }
                    }
                    return true;
                }
                return oe != o.root ? replace(oe, ge) : replaceChildren(oe, removed, added);
            }
            for (El gone : removed) {
                edits.add(deletion(oe, gone));
            }
            if (!added.isEmpty()) {
                El before = prefix > 0 ? oc.get(prefix - 1) : null;
                String indent = childIndent(oe);
                List<String> fragments = added.stream().map(add -> fragment(add, indent)).toList();
                if (before == null && oc.size() > prefix) {
                    // in front of the first existing child: the new ones take its place, it follows on its own line
                    int first = oc.get(prefix).start;
                    edits.add(new Edit(first, first, String.join("\n" + indent, fragments) + "\n" + indent));
                } else if (before == null && !oe.content.isEmpty()) {
                    return replace(oe, ge); // text content before the new children: let the generator place them
                } else {
                    int at = before != null ? before.end : oe.startTagEnd + 1;
                    StringBuilder text = new StringBuilder();
                    fragments.forEach(f -> text.append('\n').append(indent).append(f));
                    if (before == null) {
                        // an element without children so far: its end tag goes on a line of its own
                        int endTag = o.text.lastIndexOf("</", oe.end);
                        if (endTag >= at && o.text.substring(at, endTag).indexOf('\n') < 0) {
                            text.append('\n').append(Objects.requireNonNullElse(lineIndent(o.text, oe.start), ""));
                            edits.add(new Edit(at, endTag, text.toString()));
                            return true;
                        }
                    }
                    edits.add(new Edit(at, at, text.toString()));
                }
            }
            return true;
        }

        /** The root keeps its start tag: its differing children are replaced one block at a time. */
        private boolean replaceChildren(El oe, List<El> removed, List<El> added) {
            String indent = childIndent(oe);
            StringBuilder text = new StringBuilder();
            for (int i = 0; i < added.size(); i++) {
                if (i > 0) {
                    text.append('\n').append(indent);
                }
                text.append(fragment(added.get(i), indent));
            }
            edits.add(new Edit(removed.get(0).start, removed.get(removed.size() - 1).end, text.toString()));
            return true;
        }

        private static boolean sameNames(List<El> a, List<El> b) {
            for (int i = 0; i < a.size(); i++) {
                if (!a.get(i).qname.equals(b.get(i).qname)) {
                    return false;
                }
            }
            return true;
        }

        private boolean replace(El oe, El ge) {
            String indent = Objects.requireNonNullElse(lineIndent(o.text, oe.start), "");
            edits.add(new Edit(oe.start, oe.end, fragment(ge, indent)));
            return true;
        }

        /** The indentation of the children of {@code parent} in the original. */
        private String childIndent(El parent) {
            for (El child : parent.children) {
                String indent = lineIndent(o.text, child.start);
                if (indent != null) {
                    return indent;
                }
            }
            return Objects.requireNonNullElse(lineIndent(o.text, parent.start), "") + unit;
        }

        /** Removes a child with the whitespace that put it on its own line. */
        private Edit deletion(El parent, El child) {
            int from = child.start;
            int lineStart = o.text.lastIndexOf('\n', child.start - 1);
            if (lineStart > parent.startTagEnd && o.text.substring(lineStart + 1, child.start).isBlank()) {
                from = lineStart;
            }
            return new Edit(from, child.end, "");
        }

        /** The generated element's text, its lines moved from its own indentation to {@code indent}. */
        private String fragment(El ge, String indent) {
            String text = g.text.substring(ge.start, ge.end);
            String own = Objects.requireNonNullElse(lineIndent(g.text, ge.start), "");
            String[] lines = text.split("\n", -1);
            StringBuilder out = new StringBuilder(lines[0]);
            for (int i = 1; i < lines.length; i++) {
                String line = lines[i];
                out.append('\n');
                if (line.startsWith(own)) {
                    out.append(indent).append(line.substring(own.length()));
                } else {
                    out.append(line);
                }
            }
            return out.toString();
        }

        /**
         * The original start tag with the generated attributes: kept ones unchanged, changed values
         * replaced in their quotes, removed ones taken out, new ones appended.
         */
        private String patchStartTag(El oe, El ge) {
            String tag = o.text.substring(oe.start, oe.startTagEnd + 1);
            Map<String, String> wanted = ge.attributes();
            List<Edit> tagEdits = new ArrayList<>();
            for (Attr attr : oe.attrs) {
                String value = wanted.get(attr.name);
                if (value == null) {
                    tagEdits.add(new Edit(attr.wsStart - oe.start, attr.valueEnd + 1 - oe.start, ""));
                } else if (!value.equals(attr.value)) {
                    tagEdits.add(new Edit(attr.valueStart - oe.start, attr.valueEnd - oe.start, escape(value, attr.quote)));
                }
            }
            StringBuilder added = new StringBuilder();
            for (Attr attr : ge.attrs) {
                if (oe.attributes().get(attr.name) == null) {
                    added.append(' ').append(attr.name).append("=\"").append(escape(attr.value, '"')).append('"');
                }
            }
            int close = tag.length() - (oe.selfClosing ? 2 : 1);
            while (close > 0 && Character.isWhitespace(tag.charAt(close - 1))) {
                close--;
            }
            if (!added.isEmpty()) {
                tagEdits.add(new Edit(close, close, added.toString()));
            }
            tagEdits.sort(Comparator.comparingInt(Edit::from).reversed());
            StringBuilder out = new StringBuilder(tag);
            for (Edit edit : tagEdits) {
                out.replace(edit.from(), edit.to(), edit.text());
            }
            return out.toString();
        }

        String apply() {
            edits.sort(Comparator.comparingInt(Edit::from).thenComparingInt(Edit::to));
            StringBuilder out = new StringBuilder();
            int at = 0;
            for (Edit edit : edits) {
                if (edit.from() < at) {
                    continue; // nested in an edit already applied (cannot happen with the rules above)
                }
                out.append(o.text, at, edit.from()).append(edit.text());
                at = edit.to();
            }
            out.append(o.text, at, o.text.length());
            return out.toString();
        }
    }

    /** @return the whitespace before {@code offset} on its line, or {@code null} when other text precedes it */
    static String lineIndent(String text, int offset) {
        int lineStart = text.lastIndexOf('\n', offset - 1) + 1;
        String before = text.substring(lineStart, offset);
        return before.isBlank() ? before : null;
    }

    private static String escape(String value, char quote) {
        StringBuilder out = new StringBuilder();
        for (char c : value.toCharArray()) {
            switch (c) {
                case '&' -> out.append("&amp;");
                case '<' -> out.append("&lt;");
                case '>' -> out.append("&gt;");
                case '"' -> out.append(quote == '"' ? "&quot;" : "\"");
                case '\'' -> out.append(quote == '\'' ? "&apos;" : "'");
                default -> out.append(c);
            }
        }
        return out.toString();
    }

    // ----- a lenient element scanner keeping offsets ------------------------------------------

    private record Attr(String name, String value, int wsStart, int valueStart, int valueEnd, char quote) {
    }

    static final class El {
        final String qname;
        final int start;
        int startTagEnd;
        int end;
        boolean selfClosing;
        final List<Attr> attrs = new ArrayList<>();
        final List<El> children = new ArrayList<>();
        /** Comments, CDATA, processing instructions and non-blank text in document order. */
        final List<String> content = new ArrayList<>();
        private Map<String, String> attributeMap;

        El(String qname, int start) {
            this.qname = qname;
            this.start = start;
        }

        Map<String, String> attributes() {
            if (attributeMap == null) {
                attributeMap = new LinkedHashMap<>();
                attrs.forEach(a -> attributeMap.put(a.name, a.value));
            }
            return attributeMap;
        }
    }

    private static final class Doc {
        final String text;
        final El root;
        final List<String> prologComments;

        private Doc(String text, El root, List<String> prologComments) {
            this.text = text;
            this.root = root;
            this.prologComments = prologComments;
        }

        /** @return the document's elements, or {@code null} when it is not well-formed enough */
        static Doc parse(String text) {
            Deque<El> open = new ArrayDeque<>();
            El root = null;
            List<String> prolog = new ArrayList<>();
            int n = text.length();
            int i = 0;
            while (i < n) {
                int lt = text.indexOf('<', i);
                int textEnd = lt < 0 ? n : lt;
                if (!open.isEmpty()) {
                    String chunk = text.substring(i, textEnd);
                    if (!chunk.isBlank()) {
                        open.peek().content.add("T:" + decode(chunk.strip().replaceAll("\\s+", " ")));
                    }
                } else if (!text.substring(i, textEnd).isBlank()) {
                    return null; // text outside the root element
                }
                if (lt < 0) {
                    break;
                }
                if (text.startsWith("<!--", lt)) {
                    int e = text.indexOf("-->", lt + 4);
                    if (e < 0) {
                        return null;
                    }
                    String comment = "C:" + text.substring(lt + 4, e).strip();
                    if (!open.isEmpty()) {
                        open.peek().content.add(comment);
                    } else if (root == null) {
                        prolog.add(comment);
                    }
                    i = e + 3;
                } else if (text.startsWith("<![CDATA[", lt)) {
                    int e = text.indexOf("]]>", lt + 9);
                    if (e < 0 || open.isEmpty()) {
                        return null;
                    }
                    open.peek().content.add("D:" + text.substring(lt + 9, e));
                    i = e + 3;
                } else if (text.startsWith("<?", lt)) {
                    int e = text.indexOf("?>", lt + 2);
                    if (e < 0) {
                        return null;
                    }
                    if (!open.isEmpty()) {
                        open.peek().content.add("P:" + text.substring(lt + 2, e).strip());
                    }
                    i = e + 2;
                } else if (text.startsWith("<!", lt)) {
                    int e = text.indexOf('>', lt + 2);
                    if (e < 0) {
                        return null;
                    }
                    i = e + 1;
                } else if (text.startsWith("</", lt)) {
                    int gt = text.indexOf('>', lt + 2);
                    if (gt < 0 || open.isEmpty()) {
                        return null;
                    }
                    El closed = open.pop();
                    if (!text.substring(lt + 2, gt).strip().equals(closed.qname)) {
                        return null;
                    }
                    closed.end = gt + 1;
                    i = gt + 1;
                } else {
                    El el = startTag(text, lt);
                    if (el == null) {
                        return null;
                    }
                    if (open.isEmpty()) {
                        if (root != null) {
                            return null; // a second root
                        }
                        root = el;
                    } else {
                        open.peek().children.add(el);
                    }
                    if (el.selfClosing) {
                        el.end = el.startTagEnd + 1;
                    } else {
                        open.push(el);
                    }
                    i = el.startTagEnd + 1;
                }
            }
            return root == null || !open.isEmpty() ? null : new Doc(text, root, prolog);
        }

        private static El startTag(String text, int lt) {
            int n = text.length();
            int p = lt + 1;
            while (p < n && !Character.isWhitespace(text.charAt(p)) && text.charAt(p) != '>' && text.charAt(p) != '/') {
                p++;
            }
            if (p == lt + 1) {
                return null;
            }
            El el = new El(text.substring(lt + 1, p), lt);
            while (p < n) {
                int ws = p;
                while (p < n && Character.isWhitespace(text.charAt(p))) {
                    p++;
                }
                if (p >= n) {
                    return null;
                }
                char c = text.charAt(p);
                if (c == '>') {
                    el.startTagEnd = p;
                    return el;
                }
                if (c == '/' && p + 1 < n && text.charAt(p + 1) == '>') {
                    el.selfClosing = true;
                    el.startTagEnd = p + 1;
                    return el;
                }
                int nameStart = p;
                while (p < n && text.charAt(p) != '=' && !Character.isWhitespace(text.charAt(p))
                        && text.charAt(p) != '>' && text.charAt(p) != '/') {
                    p++;
                }
                String name = text.substring(nameStart, p);
                while (p < n && Character.isWhitespace(text.charAt(p))) {
                    p++;
                }
                if (name.isEmpty() || p >= n || text.charAt(p) != '=') {
                    return null;
                }
                p++;
                while (p < n && Character.isWhitespace(text.charAt(p))) {
                    p++;
                }
                if (p >= n || (text.charAt(p) != '"' && text.charAt(p) != '\'')) {
                    return null;
                }
                char quote = text.charAt(p);
                int valueStart = p + 1;
                int valueEnd = text.indexOf(quote, valueStart);
                if (valueEnd < 0) {
                    return null;
                }
                el.attrs.add(new Attr(name, decode(text.substring(valueStart, valueEnd)), ws, valueStart, valueEnd, quote));
                p = valueEnd + 1;
            }
            return null;
        }
    }

    /** Replaces the predefined and numeric character references (an attribute value or text as XML reads it). */
    public static String decode(String s) {
        if (s.indexOf('&') < 0) {
            return s;
        }
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            int semi = c == '&' ? s.indexOf(';', i) : -1;
            if (semi < 0) {
                out.append(c);
                continue;
            }
            String ref = s.substring(i + 1, semi);
            String value = switch (ref) {
                case "lt" -> "<";
                case "gt" -> ">";
                case "amp" -> "&";
                case "quot" -> "\"";
                case "apos" -> "'";
                default -> {
                    try {
                        if (ref.startsWith("#x") || ref.startsWith("#X")) {
                            yield Character.toString(Integer.parseInt(ref.substring(2), 16));
                        }
                        if (ref.startsWith("#")) {
                            yield Character.toString(Integer.parseInt(ref.substring(1)));
                        }
                    } catch (IllegalArgumentException e) {
                        // not a character reference: keep the text
                    }
                    yield null;
                }
            };
            if (value == null) {
                out.append(c);
            } else {
                out.append(value);
                i = semi;
            }
        }
        return out.toString();
    }
}
