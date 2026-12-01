package org.fxt.freexmltoolkit.service.html;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.nodes.Node;
import org.jsoup.nodes.TextNode;
import org.jsoup.parser.ParseError;
import org.jsoup.parser.Parser;

/**
 * An HTML document read the way a browser reads it (jsoup's HTML5 parser with source positions):
 * void elements, implied end tags and inserted elements ({@code tbody}) as in the browser's tree,
 * with the source range of every start and end tag and attribute. Gives the element at a text
 * offset, its CSS selector and XPath, the elements referring to an id, the document's metadata and
 * heading outline, and the parser's errors with their position.
 */
public final class HtmlIndex {

    /** Largest text that is parsed for the Properties pane and the check while typing. */
    public static final int MAX_CHARS = 4 * 1024 * 1024;

    /** A parse error: offset, line, column, message. */
    public record Problem(int offset, int line, int column, String message) {
    }

    /** A heading of the outline. */
    public record Heading(int level, String text, Element element) {
    }

    private final String text;
    private final Document document;
    private final List<Problem> errors = new ArrayList<>();
    private final int[] lineStarts;
    private final java.util.Map<Element, Integer> extents = new java.util.IdentityHashMap<>();

    private HtmlIndex(String text) {
        this.text = text;
        Parser parser = Parser.htmlParser().setTrackPosition(true).setTrackErrors(200);
        document = parser.parseInput(text, "");
        List<Integer> starts = new ArrayList<>();
        starts.add(0);
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) == '\n') {
                starts.add(i + 1);
            }
        }
        lineStarts = starts.stream().mapToInt(Integer::intValue).toArray();
        extent(document);
        for (ParseError e : parser.getErrors()) {
            int offset = Math.max(0, Math.min(e.getPosition(), text.length()));
            int line = lineOf(offset);
            errors.add(new Problem(offset, line, offset - lineStarts[line - 1] + 1, e.getErrorMessage()));
        }
    }

    /** @return the index of an HTML text */
    public static HtmlIndex of(String text) {
        return new HtmlIndex(text == null ? "" : text);
    }

    public Document document() {
        return document;
    }

    public String text() {
        return text;
    }

    /** @return the parser's errors (at most 200) */
    public List<Problem> errors() {
        return List.copyOf(errors);
    }

    /** @return the 1-based line of an offset */
    public int lineOf(int offset) {
        int i = Arrays.binarySearch(lineStarts, offset);
        return i >= 0 ? i + 1 : -i - 1;
    }

    /** @return the 1-based column of an offset */
    public int columnOf(int offset) {
        return offset - lineStarts[lineOf(offset) - 1] + 1;
    }

    /** @return whether the element's start tag is in the text (not inserted by the parser) */
    public static boolean written(Element e) {
        return e.sourceRange().isTracked() && e.sourceRange().endPos() > e.sourceRange().startPos();
    }

    /** @return {start, end} of the start tag, or {@code null} for an element the parser inserted */
    public static int[] startTag(Element e) {
        return written(e) ? new int[]{e.sourceRange().startPos(), e.sourceRange().endPos()} : null;
    }

    /** @return {start, end} of the written end tag, or {@code null} (void element, implied end) */
    public static int[] endTag(Element e) {
        var end = e.endSourceRange();
        if (!end.isTracked() || end.endPos() <= end.startPos() || end.equals(e.sourceRange())) {
            return null;
        }
        return new int[]{end.startPos(), end.endPos()};
    }

    /** @return the offset after the element's last character: its end tag, or where it ends implicitly */
    public int extentEnd(Element e) {
        Integer known = extents.get(e);
        return known != null ? known : extent(e);
    }

    private int extent(Element e) {
        int end = e.sourceRange().isTracked() ? e.sourceRange().endPos() : 0;
        var close = e.endSourceRange();
        if (close.isTracked()) {
            end = Math.max(end, close.endPos());
        }
        for (Node child : e.childNodes()) {
            if (child instanceof Element c) {
                end = Math.max(end, extent(c));
            } else if (child.sourceRange().isTracked()) {
                end = Math.max(end, child.sourceRange().endPos());
            }
        }
        extents.put(e, end);
        return end;
    }

    /** @return the 1-based line of the element's start tag, or 0 */
    public int line(Element e) {
        return written(e) ? lineOf(e.sourceRange().startPos()) : 0;
    }

    /** @return the line of the start tag's end */
    public int startTagEndLine(Element e) {
        return written(e) ? lineOf(Math.max(e.sourceRange().startPos(), e.sourceRange().endPos() - 1)) : 0;
    }

    /** @return the innermost written element whose text contains the offset, or {@code null} (before {@code <html>}, the doctype) */
    public Element elementAt(int offset) {
        Element best = null;
        for (Element e : document.getAllElements()) {
            if (e == document || !written(e)) {
                continue;
            }
            int start = e.sourceRange().startPos();
            if (offset >= start && offset < Math.max(extentEnd(e), e.sourceRange().endPos())) {
                best = e; // document order: a later match lies inside an earlier one
            }
        }
        return best;
    }

    /** @return the XPath of the element ({@code /html/body/table/tbody/tr/td[2]}) */
    public static String xpath(Element e) {
        StringBuilder path = new StringBuilder();
        for (Element current = e; current != null && !(current instanceof Document); current = current.parent()) {
            String name = current.tagName();
            int same = 0;
            int index = 0;
            if (current.parent() != null) {
                for (Element sibling : current.parent().children()) {
                    if (sibling.tagName().equals(name)) {
                        same++;
                        if (sibling == current) {
                            index = same;
                        }
                    }
                }
            }
            path.insert(0, "/" + name + (same > 1 ? "[" + index + "]" : ""));
        }
        return path.toString();
    }

    /** @return the child-element indices from {@code <body>} to the element, or {@code null} outside the body */
    public static List<Integer> bodyPath(Element e) {
        List<Integer> path = new ArrayList<>();
        for (Element current = e; current != null; current = current.parent()) {
            if (current.tagName().equals("body") && current.parent() != null && current.parent().tagName().equals("html")) {
                java.util.Collections.reverse(path);
                return path;
            }
            path.add(current.elementSiblingIndex());
        }
        return null;
    }

    /** @return the element at a {@link #bodyPath}, or {@code null} */
    public Element byBodyPath(List<Integer> path) {
        Element current = document.body();
        for (int index : path) {
            if (current == null || index < 0 || index >= current.childrenSize()) {
                return null;
            }
            current = current.child(index);
        }
        return current;
    }

    /** @return the elements with that id (more than one is an error) */
    public List<Element> withId(String id) {
        return document.getAllElements().stream().filter(e -> id.equals(e.attr("id")) && e.hasAttr("id")).toList();
    }

    /** @return the elements with the class */
    public List<Element> withClass(String cls) {
        return document.getAllElements().stream().filter(e -> e.hasClass(cls)).toList();
    }

    /**
     * @return the elements referring to an id: {@code href="#id"} and the id-reference attributes
     *         ({@code for}, {@code aria-labelledby}, {@code list}, {@code headers} …)
     */
    public List<Element> referencesTo(String id) {
        List<Element> refs = new ArrayList<>();
        for (Element e : document.getAllElements()) {
            if (e.attr("href").equals("#" + id) || e.attr("usemap").equals("#" + id)) {
                refs.add(e);
                continue;
            }
            for (var attribute : e.attributes()) {
                if (org.fxt.freexmltoolkit.controls.v2.editor.intellisense.providers.HtmlCatalog.ID_REFERENCES
                        .contains(attribute.getKey()) && Set.of(attribute.getValue().trim().split("\\s+")).contains(id)) {
                    refs.add(e);
                    break;
                }
            }
        }
        return refs;
    }

    /** @return the headings h1–h6 in document order */
    public List<Heading> outline() {
        List<Heading> headings = new ArrayList<>();
        for (Element e : document.select("h1, h2, h3, h4, h5, h6")) {
            headings.add(new Heading(e.tagName().charAt(1) - '0', e.text(), e));
        }
        return headings;
    }

    /** @return the page title, or {@code null} */
    public String title() {
        Element title = document.selectFirst("head > title");
        return title == null ? null : title.text();
    }

    /** @return the {@code lang} of {@code <html>}, or {@code null} */
    public String lang() {
        Element html = document.selectFirst("html");
        return html == null || !html.hasAttr("lang") ? null : html.attr("lang");
    }

    /** @return the declared character set, or {@code null} */
    public String charset() {
        Element meta = document.selectFirst("meta[charset]");
        if (meta != null) {
            return meta.attr("charset");
        }
        Element equiv = document.selectFirst("meta[http-equiv=content-type]");
        if (equiv != null) {
            String content = equiv.attr("content").toLowerCase(Locale.ROOT);
            int at = content.indexOf("charset=");
            return at < 0 ? null : content.substring(at + 8).trim();
        }
        return null;
    }

    /** @return the content of {@code <meta name="…">}, or {@code null} */
    public String meta(String name) {
        Element meta = document.selectFirst("meta[name=" + name + "]");
        return meta == null ? null : meta.attr("content");
    }

    /** @return the {@code <link rel="stylesheet">} elements */
    public List<Element> stylesheets() {
        return document.select("link[href]").stream()
                .filter(e -> Set.of(e.attr("rel").toLowerCase(Locale.ROOT).split("\\s+")).contains("stylesheet")).toList();
    }

    /** @return the {@code <script src>} elements */
    public List<Element> scripts() {
        return document.select("script[src]");
    }

    /** @return the {@code <style>} elements */
    public List<Element> styles() {
        return document.select("style");
    }

    /** @return the offset where the text of a {@code <style>} (or any element's first text) starts, or -1 */
    public static int contentStart(Element e) {
        for (Node child : e.childNodes()) {
            if (child.sourceRange().isTracked()) {
                return child.sourceRange().startPos();
            }
        }
        int[] tag = startTag(e);
        return tag == null ? -1 : tag[1];
    }

    /**
     * @return {start, end} of the element's content when it is written with an end tag and holds only
     *         text (no child elements, no comments), else {@code null}
     */
    public static int[] textContent(Element e) {
        int[] start = startTag(e);
        int[] end = endTag(e);
        if (start == null || end == null || !e.children().isEmpty()) {
            return null;
        }
        for (Node child : e.childNodes()) {
            if (!(child instanceof TextNode)) {
                return null;
            }
        }
        return new int[]{start[1], end[0]};
    }
}
