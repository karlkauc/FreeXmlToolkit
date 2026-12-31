package org.fxt.freexmltoolkit.service.xslt.blocks;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.fxt.freexmltoolkit.i18n.I18n;
import org.fxt.freexmltoolkit.service.xslt.blocks.XsltBlock.Attr;
import org.fxt.freexmltoolkit.service.xslt.blocks.XsltBlock.Range;
import org.fxt.freexmltoolkit.service.xslt.blocks.XsltBlockTree.ParseError;

/**
 * Splits the text of a stylesheet into {@link XsltBlock}s in one forward pass. It has a scanner of its own because edits need
 * exact offsets of tags, attribute values, text and comments, which the positions of Saxon and StAX do not give, and because
 * malformed text has to say where it is wrong. It checks what decides the structure (tags, quotes, references), not
 * every rule of XML: the live check reports the rest.
 */
public final class XsltBlockParser {

    private static final String XSLT_NS = "http://www.w3.org/1999/XSL/Transform";
    private static final Set<String> PREDEFINED_ENTITIES = Set.of("lt", "gt", "amp", "quot", "apos");

    /** The kinds of the elements in the XSLT namespace; the instructions with {@code select} are decided in the code. */
    private static final Map<String, BlockKind> KINDS = kinds();

    private final String text;
    private final Deque<Open> open = new ArrayDeque<>();
    private int pos;
    private int line = 1;
    private int lineCountedTo;
    private boolean hasDoctype;
    private String xsltPrefix;
    private XsltBlock root;

    private XsltBlockParser(String text) {
        this.text = text;
    }

    /** An element whose end tag has not been read yet. */
    private record Open(BlockKind kind, String name, Range startTag, int line, List<Attr> attributes,
                        List<XsltBlock> children, Scope scope) {
    }

    /** The namespaces and extension namespaces in scope of an element. */
    private record Scope(Map<String, String> namespaces, Set<String> extensions) {
    }

    /** Leaves the scan at the first error. */
    private static final class Malformed extends Exception {
        private static final long serialVersionUID = 1L;
        private final transient ParseError error;

        Malformed(ParseError error) {
            super(error.message(), null, false, false);
            this.error = error;
        }
    }

    /**
     * @param text a stylesheet, possibly while it is being typed; {@code null} is empty text
     * @return its blocks, or a tree with {@link XsltBlockTree#error()} and without a root; never throws for bad markup
     */
    public static XsltBlockTree parse(String text) {
        XsltBlockParser parser = new XsltBlockParser(text == null ? "" : text);
        try {
            parser.scan();
            return new XsltBlockTree(parser.text, parser.xsltPrefix, parser.root, null);
        } catch (Malformed e) {
            return new XsltBlockTree(parser.text, parser.xsltPrefix, null, e.error);
        }
    }

    // ----- scanning ---------------------------------------------------------

    private void scan() throws Malformed {
        if (text.startsWith("\uFEFF")) {
            pos = 1;
        }
        while (pos < text.length()) {
            if (text.charAt(pos) != '<' || text.startsWith("<![CDATA[", pos)) {
                text();
            } else if (text.startsWith("<!--", pos)) {
                comment();
            } else if (text.startsWith("<?", pos)) {
                int end = endOf("?>", pos + 2, "pi");
                leaf(BlockKind.CODE, XsltBlock.PI_NAME, new Range(pos + 2, end - 2), end);
            } else if (text.startsWith("<!DOCTYPE", pos)) {
                doctype();
            } else if (text.startsWith("</", pos)) {
                endTag();
            } else {
                startTag();
            }
        }
        if (!open.isEmpty()) {
            Open unclosed = open.peek();
            throw error(unclosed.startTag().start(), "unclosed", unclosed.name());
        }
        if (root == null) {
            throw error(text.length(), "noRoot");
        }
    }

    /** Characters and CDATA sections up to the next other markup: one run of text. */
    private void text() throws Malformed {
        int start = pos;
        boolean visible = false;
        while (pos < text.length()) {
            if (text.startsWith("<![CDATA[", pos)) {
                int end = endOf("]]>", pos + 9, "cdata");
                if (open.isEmpty()) {
                    throw error(pos, "outsideRoot");
                }
                visible |= !isBlank(pos + 9, end - 3);
                pos = end;
            } else if (text.charAt(pos) == '<') {
                break;
            } else {
                int next = text.indexOf('<', pos);
                int end = next < 0 ? text.length() : next;
                if (!isBlank(pos, end)) {
                    if (open.isEmpty()) {
                        throw error(skipSpace(pos), "outsideRoot");
                    }
                    int cdataEnd = text.indexOf("]]>", pos, end); // never to the end of the text: once per run
                    if (cdataEnd >= 0) {
                        throw error(cdataEnd, "cdataEnd");
                    }
                    checkReferences(pos, end);
                    visible = true;
                }
                pos = end;
            }
        }
        if (visible) {
            int from = skipSpace(start);
            int to = pos;
            while (to > from && isSpace(text.charAt(to - 1))) {
                to--;
            }
            add(new XsltBlock(BlockKind.TEXT, XsltBlock.TEXT_NAME, new Range(start, pos), new Range(start, start),
                    new Range(from, to), lineAt(from), List.of(), List.of()));
        }
    }

    private void comment() throws Malformed {
        int end = endOf("-->", pos + 4, "comment");
        int dashes = text.indexOf("--", pos + 4);
        if (dashes < end - 3) {
            throw error(dashes, "commentDashes");
        }
        leaf(BlockKind.COMMENT, XsltBlock.COMMENT_NAME, new Range(pos + 4, end - 3), end);
    }

    private void leaf(BlockKind kind, String name, Range content, int end) {
        if (!open.isEmpty()) {
            add(new XsltBlock(kind, name, new Range(pos, end), new Range(pos, pos), content, lineAt(pos),
                    List.of(), List.of()));
        }
        pos = end;
    }

    /** Skips the document type declaration with its internal subset, where quotes and comments may hold any bracket. */
    private void doctype() throws Malformed {
        int start = pos;
        if (root != null || !open.isEmpty()) {
            throw error(start, "doctypePlace");
        }
        hasDoctype = true;
        int depth = 0;
        int i = pos + 9;
        while (i < text.length()) {
            char c = text.charAt(i);
            if (text.startsWith("<!--", i)) {
                i = endOf("-->", i + 4, "comment");
                continue;
            }
            if (text.startsWith("<?", i)) {
                i = endOf("?>", i + 2, "pi");
                continue;
            }
            if (c == '"' || c == '\'') {
                i = endOf(String.valueOf(c), i + 1, "doctype");
                continue;
            }
            if (c == '[') {
                depth++;
            } else if (c == ']') {
                depth--;
            } else if (c == '>' && depth <= 0) {
                pos = i + 1;
                return;
            }
            i++;
        }
        throw error(start, "doctype");
    }

    private void endTag() throws Malformed {
        int nameEnd = nameEnd(pos + 2);
        String name = text.substring(pos + 2, nameEnd);
        int gt = skipSpace(nameEnd);
        if (open.isEmpty()) {
            throw error(pos, "endWithoutStart", name);
        }
        if (!open.peek().name().equals(name)) {
            throw error(pos, "endMismatch", name, open.peek().name());
        }
        if (gt >= text.length() || text.charAt(gt) != '>') {
            throw error(pos, "endTag", name);
        }
        Open element = open.pop();
        close(element, new Range(element.startTag().end(), pos), gt + 1);
        pos = gt + 1;
    }

    private void startTag() throws Malformed {
        int start = pos;
        int nameEnd = nameEnd(start + 1);
        if (nameEnd == start + 1 || !isNameStart(text.charAt(start + 1))) {
            throw error(start, "lessThan");
        }
        if (root != null) {
            throw error(start, "secondRoot");
        }
        String name = text.substring(start + 1, nameEnd);
        List<Attr> attributes = new ArrayList<>();
        Set<String> names = new HashSet<>();
        int i = nameEnd;
        while (true) {
            int next = skipSpace(i);
            if (next >= text.length()) {
                throw error(start, "tagNotClosed", name);
            }
            char c = text.charAt(next);
            boolean selfClosing = c == '/' && next + 1 < text.length() && text.charAt(next + 1) == '>';
            if (c == '>' || selfClosing) {
                int end = next + (selfClosing ? 2 : 1);
                element(name, new Range(start, end), attributes, selfClosing);
                pos = end;
                return;
            }
            if (c == '<') {
                throw error(start, "tagNotClosed", name);
            }
            if (next == i || !isNameStart(c)) {
                throw error(next, "attributeExpected", name);
            }
            Attr attribute = attribute(next);
            if (!names.add(attribute.name())) {
                throw error(next, "attributeTwice", attribute.name());
            }
            attributes.add(attribute);
            i = attribute.valueRange().end() + 1;
        }
    }

    private Attr attribute(int start) throws Malformed {
        int nameEnd = nameEnd(start);
        String name = text.substring(start, nameEnd);
        int equals = skipSpace(nameEnd);
        if (equals >= text.length() || text.charAt(equals) != '=') {
            throw error(start, "attributeValue", name);
        }
        int open = skipSpace(equals + 1);
        if (open >= text.length() || text.charAt(open) != '"' && text.charAt(open) != '\'') {
            throw error(start, "attributeQuotes", name);
        }
        char quote = text.charAt(open);
        int close = text.indexOf(quote, open + 1);
        if (close < 0 || text.indexOf('<', open + 1, close) >= 0) {
            // an unclosed quote runs into the next tag as well
            throw error(start, "attributeNotClosed", name);
        }
        checkReferences(open + 1, close);
        return new Attr(name, decode(text.substring(open + 1, close)), new Range(start, nameEnd),
                new Range(open + 1, close), quote);
    }

    // ----- blocks -----------------------------------------------------------

    private void element(String name, Range startTag, List<Attr> attributes, boolean selfClosing) {
        Scope scope = scope(name, attributes);
        Open element = new Open(kind(name, attributes, scope, selfClosing), name, startTag, lineAt(startTag.start()),
                attributes, new ArrayList<>(), scope);
        if (selfClosing) {
            close(element, new Range(startTag.end(), startTag.end()), startTag.end());
        } else {
            open.push(element);
        }
    }

    private void close(Open element, Range content, int end) {
        add(new XsltBlock(element.kind(), element.name(), new Range(element.startTag().start(), end), element.startTag(),
                content, element.line(), element.attributes(),
                element.kind() == BlockKind.CODE ? List.of() : element.children()));
    }

    private void add(XsltBlock block) {
        if (open.isEmpty()) {
            root = block;
        } else {
            open.peek().children().add(block);
        }
    }

    private Scope scope(String elementName, List<Attr> attributes) {
        Scope outer = open.isEmpty() ? new Scope(Map.of(), Set.of()) : open.peek().scope();
        Map<String, String> namespaces = null;
        for (Attr a : attributes) {
            String prefix = a.name().equals("xmlns") ? "" : a.name().startsWith("xmlns:") ? a.name().substring(6) : null;
            if (prefix != null) {
                if (namespaces == null) {
                    namespaces = new HashMap<>(outer.namespaces());
                }
                namespaces.put(prefix, a.value());
                if (xsltPrefix == null && XSLT_NS.equals(a.value())) {
                    xsltPrefix = prefix;
                }
            }
        }
        Map<String, String> inScope = namespaces == null ? outer.namespaces() : namespaces;
        Set<String> extensions = outer.extensions();
        boolean instruction = XSLT_NS.equals(inScope.get(prefixOf(elementName)));
        for (Attr a : attributes) {
            // xsl:extension-element-prefixes on a literal element, without a prefix on an XSLT element
            boolean declares = instruction ? a.name().equals("extension-element-prefixes")
                    : a.name().endsWith(":extension-element-prefixes")
                            && XSLT_NS.equals(inScope.get(prefixOf(a.name())));
            if (declares) {
                extensions = new HashSet<>(extensions);
                for (String prefix : a.value().trim().split("\\s+")) {
                    String uri = inScope.get("#default".equals(prefix) ? "" : prefix);
                    if (uri != null) {
                        extensions.add(uri);
                    }
                }
            }
        }
        return new Scope(inScope, extensions);
    }

    private static BlockKind kind(String name, List<Attr> attributes, Scope scope, boolean selfClosing) {
        String uri = scope.namespaces().get(prefixOf(name));
        if (!XSLT_NS.equals(uri)) {
            return uri != null && scope.extensions().contains(uri) ? BlockKind.CODE : BlockKind.ELEMENT;
        }
        String local = name.substring(name.indexOf(':') + 1);
        return switch (local) {
            case "value-of", "sequence", "copy-of" -> attributes.stream().anyMatch(a -> a.name().equals("select"))
                    ? BlockKind.VALUE : selfClosing ? BlockKind.CODE : BlockKind.CONTAINER;
            default -> KINDS.getOrDefault(local, BlockKind.CODE);
        };
    }

    private static Map<String, BlockKind> kinds() {
        Map<String, BlockKind> kinds = new HashMap<>();
        put(kinds, BlockKind.STYLESHEET, "stylesheet", "transform", "package");
        put(kinds, BlockKind.TEMPLATE, "template");
        put(kinds, BlockKind.FUNCTION, "function");
        put(kinds, BlockKind.ELEMENT, "element");
        put(kinds, BlockKind.TEXT, "text");
        put(kinds, BlockKind.ATTRIBUTE, "attribute");
        put(kinds, BlockKind.LOOP, "for-each", "iterate");
        put(kinds, BlockKind.GROUP, "for-each-group");
        put(kinds, BlockKind.CONDITION, "if");
        put(kinds, BlockKind.CHOICE, "choose");
        put(kinds, BlockKind.BRANCH, "when", "otherwise");
        put(kinds, BlockKind.APPLY, "apply-templates");
        put(kinds, BlockKind.CALL, "call-template");
        put(kinds, BlockKind.VARIABLE, "variable");
        put(kinds, BlockKind.PARAM, "param", "with-param");
        put(kinds, BlockKind.KEY, "key");
        put(kinds, BlockKind.PART, "sort", "on-empty", "on-non-empty");
        put(kinds, BlockKind.CONTAINER, "copy", "result-document", "document", "try", "catch", "map", "map-entry",
                "perform-sort", "where-populated");
        return Map.copyOf(kinds);
    }

    private static void put(Map<String, BlockKind> kinds, BlockKind kind, String... names) {
        for (String name : names) {
            kinds.put(name, kind);
        }
    }

    private static String prefixOf(String name) {
        int colon = name.indexOf(':');
        return colon < 0 ? "" : name.substring(0, colon);
    }

    // ----- characters -------------------------------------------------------

    /** Checks every {@code &} between the offsets; with a DOCTYPE any entity name may be declared. */
    private void checkReferences(int from, int to) throws Malformed {
        for (int amp = text.indexOf('&', from, to); amp >= 0; amp = text.indexOf('&', amp + 1, to)) {
            int semicolon = text.indexOf(';', amp, to);
            String name = semicolon < 0 ? "" : text.substring(amp + 1, semicolon);
            boolean valid = name.startsWith("#") ? codePoint(name) >= 0
                    : hasDoctype ? !name.isEmpty() && nameEnd(amp + 1) == semicolon : PREDEFINED_ENTITIES.contains(name);
            if (!valid) {
                throw error(amp, "reference");
            }
        }
    }

    /** @return the character of {@code #10} or {@code #xA}, or -1 */
    private static int codePoint(String reference) {
        try {
            int value = reference.startsWith("#x") ? Integer.parseInt(reference.substring(2), 16)
                    : Integer.parseInt(reference.substring(1));
            return Character.isValidCodePoint(value) ? value : -1;
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    /** @return the characters that raw text stands for, with CDATA sections and references resolved */
    public static String decodeText(String raw) {
        StringBuilder out = new StringBuilder(raw.length());
        int i = 0;
        while (i < raw.length()) {
            int cdata = raw.indexOf("<![CDATA[", i);
            out.append(decode(raw.substring(i, cdata < 0 ? raw.length() : cdata)));
            if (cdata < 0) {
                break;
            }
            int end = raw.indexOf("]]>", cdata);
            out.append(raw, cdata + 9, end);
            i = end + 3;
        }
        return out.toString();
    }

    /** @return the text with its character references replaced; entities of the DTD stay as written */
    static String decode(String raw) {
        if (raw.indexOf('&') < 0) {
            return raw;
        }
        StringBuilder out = new StringBuilder(raw.length());
        int i = 0;
        while (i < raw.length()) {
            int semicolon = raw.charAt(i) == '&' ? raw.indexOf(';', i) : -1;
            if (semicolon < 0) {
                out.append(raw.charAt(i++));
                continue;
            }
            String name = raw.substring(i + 1, semicolon);
            switch (name) {
                case "lt" -> out.append('<');
                case "gt" -> out.append('>');
                case "amp" -> out.append('&');
                case "quot" -> out.append('"');
                case "apos" -> out.append('\'');
                default -> {
                    int codePoint = name.startsWith("#") ? codePoint(name) : -1;
                    if (codePoint >= 0) {
                        out.appendCodePoint(codePoint);
                    } else {
                        out.append(raw, i, semicolon + 1); // an entity of the DTD
                    }
                }
            }
            i = semicolon + 1;
        }
        return out.toString();
    }

    private int endOf(String end, int from, String problem) throws Malformed {
        int at = text.indexOf(end, from);
        if (at < 0) {
            throw error(pos, problem);
        }
        return at + end.length();
    }

    private int nameEnd(int from) {
        int i = from;
        while (i < text.length() && isNamePart(text.charAt(i))) {
            i++;
        }
        return i;
    }

    private static boolean isNameStart(char c) {
        return Character.isLetter(c) || c == '_' || c == ':' || Character.isSurrogate(c);
    }

    private static boolean isNamePart(char c) {
        return isNameStart(c) || Character.isDigit(c) || c == '-' || c == '.' || c == '\u00B7'
                || Character.getType(c) == Character.NON_SPACING_MARK
                || Character.getType(c) == Character.COMBINING_SPACING_MARK;
    }

    private int skipSpace(int from) {
        int i = from;
        while (i < text.length() && isSpace(text.charAt(i))) {
            i++;
        }
        return i;
    }

    private boolean isBlank(int from, int to) {
        return skipSpace(from) >= to;
    }

    /** White space as XML knows it: a no-break space is text. */
    private static boolean isSpace(char c) {
        return c == ' ' || c == '\n' || c == '\r' || c == '\t';
    }

    /** The line of {@code offset}, counted on from the last call; an offset further back is counted from the start. */
    private int lineAt(int offset) {
        if (offset < lineCountedTo) {
            line = 1;
            lineCountedTo = 0;
        }
        for (; lineCountedTo < offset; lineCountedTo++) {
            char c = text.charAt(lineCountedTo);
            if (c == '\n' || c == '\r' && (lineCountedTo + 1 >= text.length() || text.charAt(lineCountedTo + 1) != '\n')) {
                line++;
            }
        }
        return line;
    }

    private Malformed error(int offset, String problem, Object... args) {
        return new Malformed(new ParseError(I18n.t("XsltBlockParser." + problem, args), offset, lineAt(offset)));
    }
}
