package org.fxt.freexmltoolkit.service.xmledit;

import java.io.StringReader;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import javax.xml.transform.stream.StreamSource;

import org.fxt.freexmltoolkit.service.SaxonXPathHelper;
import org.fxt.freexmltoolkit.service.sqf.XmlNodeSpanLocator;
import org.fxt.freexmltoolkit.service.sqf.XmlNodeSpanLocator.ElementRegion;
import org.fxt.freexmltoolkit.service.sqf.XmlNodeSpanLocator.Span;
import org.fxt.freexmltoolkit.service.sqf.XmlNodeSpanLocator.Step;

import net.sf.saxon.s9api.Axis;
import net.sf.saxon.s9api.DocumentBuilder;
import net.sf.saxon.s9api.Processor;
import net.sf.saxon.s9api.SaxonApiException;
import net.sf.saxon.s9api.XPathCompiler;
import net.sf.saxon.s9api.XPathSelector;
import net.sf.saxon.s9api.XdmItem;
import net.sf.saxon.s9api.XdmNode;
import net.sf.saxon.s9api.XdmNodeKind;
import net.sf.saxon.s9api.XdmValue;

/**
 * Evaluates an XPath 3.1 expression against a document's raw text and maps
 * every matched node to its exact character span — the search half of
 * XPath-based search/replace. Node→offset correlation reuses the SQF engine's
 * generic {@link XmlNodeSpanLocator} (positional local-name paths resolved by
 * scanning the text; Saxon's column numbers are unreliable). Matches whose span
 * cannot be located (comments, PIs, ambiguous same-local-name namespaces) carry
 * an {@code error} instead of a span and are excluded from replacement.
 */
public final class XPathMatchLocator {

    private XPathMatchLocator() {
    }

    /**
     * The user's XPath with its namespace bindings ({@code ""} = default element namespace) and the XPath version
     * it is written in ({@code null} = 3.1).
     */
    public record XPathQuery(String xpath, Map<String, String> namespaces,
                             org.fxt.freexmltoolkit.service.standards.XPathVersion version) {
        public XPathQuery(String xpath, Map<String, String> namespaces) {
            this(xpath, namespaces, null);
        }
    }

    /**
     * One matched node. {@code span} is null when {@code error} explains why the
     * node could not be located in the text; {@code node} is the live Saxon node
     * (valid only against the snapshot this locate ran on) used as the context
     * item for computed replacement values.
     */
    public record NodeMatch(Span span, XdmNodeKind kind, int line, List<Step> path,
                            String attrName, int textIndex, String preview, String matchedText,
                            int contentStart, int contentEnd, XdmNode node, String error) {

        public boolean located() {
            return span != null;
        }
    }

    /** Thrown when the XPath is invalid or selects non-node values. */
    public static final class XPathEditException extends Exception {
        public XPathEditException(String message) {
            super(message);
        }

        public XPathEditException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    /** Max preview length shown per match in the results tree. */
    private static final int PREVIEW_LIMIT = 100;

    /**
     * Evaluates {@code query} against {@code xml} and locates each matched node.
     *
     * @throws XPathEditException when the document or the XPath cannot be parsed,
     *                            or the XPath yields only atomic values
     */
    public static List<NodeMatch> locate(String xml, XPathQuery query) throws XPathEditException {
        Processor processor = SaxonXPathHelper.getProcessor();
        XdmNode document;
        try {
            DocumentBuilder builder = processor.newDocumentBuilder();
            builder.setLineNumbering(true);
            document = builder.build(new StreamSource(new StringReader(xml)));
        } catch (SaxonApiException e) {
            throw new XPathEditException("Document is not well-formed XML: " + rootMessage(e), e);
        }
        XdmValue result;
        try {
            XPathSelector selector = compile(query).load();
            selector.setContextItem(document);
            result = selector.evaluate();
        } catch (SaxonApiException e) {
            throw new XPathEditException("XPath error: " + rootMessage(e), e);
        }
        List<NodeMatch> matches = new ArrayList<>();
        int atomics = 0;
        Lookups lookups = new Lookups(xml);
        for (XdmItem item : result) {
            if (!(item instanceof XdmNode node)) {
                atomics++;
                continue;
            }
            matches.add(toMatch(xml, node, lookups));
        }
        if (matches.isEmpty() && atomics > 0) {
            throw new XPathEditException("The XPath returns values, not nodes — "
                    + "select elements, attributes or text nodes to search/replace "
                    + "(e.g. //Amount instead of count(//Amount)).");
        }
        return matches;
    }

    /** One step of an {@code fn:path()} result: an element, an attribute or a text node. */
    private static final java.util.regex.Pattern PATH_STEP = java.util.regex.Pattern.compile(
            "/(?:@(?:Q\\{([^}]*)})?([^/\\[]+)|text\\(\\)\\[(\\d+)]|Q\\{([^}]*)}([^/\\[]+)\\[(\\d+)])");

    /**
     * Locates nodes named by {@code fn:path()} results. No expression is evaluated, so paths that come from a sandboxed
     * query can be used here.
     *
     * @throws XPathEditException when the document is not well-formed, or a path names no element, attribute or text
     */
    public static List<NodeMatch> locatePaths(String xml, List<String> paths) throws XPathEditException {
        XdmNode document = parseLineNumbered(xml);
        Map<String, XdmNode> known = new HashMap<>();
        known.put("", document);
        Map<XdmNode, Map<String, List<XdmNode>>> children = new HashMap<>();
        Lookups lookups = new Lookups(xml);
        List<NodeMatch> matches = new ArrayList<>();
        for (String path : paths) {
            XdmNode node = resolve(path, known, children);
            if (node == null) {
                throw new XPathEditException("The XPath must select elements, attributes or text, not " + path);
            }
            matches.add(toMatch(xml, node, lookups));
        }
        return matches;
    }

    private static XdmNode resolve(String path, Map<String, XdmNode> known,
                                   Map<XdmNode, Map<String, List<XdmNode>>> children) {
        XdmNode node = known.get("");
        java.util.regex.Matcher step = PATH_STEP.matcher(path);
        int at = 0;
        while (at < path.length()) {
            if (!step.find(at) || step.start() != at) {
                return null;
            }
            at = step.end();
            XdmNode next = known.get(path.substring(0, at));
            if (next == null) {
                if (step.group(2) != null) {
                    String value = step.group(1) == null ? "" : step.group(1);
                    String name = step.group(2);
                    next = first(node, Axis.ATTRIBUTE, n -> n.getNodeName().getLocalName().equals(name)
                            && n.getNodeName().getNamespaceUri().toString().equals(value));
                } else {
                    boolean text = step.group(3) != null;
                    int position = Integer.parseInt(text ? step.group(3) : step.group(6));
                    List<XdmNode> same = children.computeIfAbsent(node, XPathMatchLocator::childrenByName)
                            .getOrDefault(text ? "text()" : "{" + step.group(4) + "}" + step.group(5), List.of());
                    next = position <= same.size() ? same.get(position - 1) : null;
                }
                if (next == null) {
                    return null;
                }
                known.put(path.substring(0, at), next);
            }
            node = next;
        }
        return node == known.get("") ? null : node;
    }

    private static XdmNode first(XdmNode node, Axis axis, java.util.function.Predicate<XdmNode> wanted) {
        for (var it = node.axisIterator(axis); it.hasNext(); ) {
            XdmNode candidate = it.next();
            if (wanted.test(candidate)) {
                return candidate;
            }
        }
        return null;
    }

    private static Map<String, List<XdmNode>> childrenByName(XdmNode parent) {
        Map<String, List<XdmNode>> byName = new HashMap<>();
        for (var it = parent.axisIterator(Axis.CHILD); it.hasNext(); ) {
            XdmNode child = it.next();
            String key = child.getNodeKind() == XdmNodeKind.TEXT ? "text()"
                    : child.getNodeKind() == XdmNodeKind.ELEMENT ? "{" + child.getNodeName().getNamespaceUri() + "}"
                    + child.getNodeName().getLocalName() : null;
            if (key != null) {
                byName.computeIfAbsent(key, k -> new ArrayList<>()).add(child);
            }
        }
        return byName;
    }

    /**
     * One item of a query result: a node of the queried document ({@code match}, located or not)
     * or anything else - an atomic value, a map, a node the query built - ({@code match == null}).
     *
     * @param value the item as text (the node's string value, the atomic value)
     */
    public record ResultItem(NodeMatch match, String value) {
        /** @return whether the item is a node that can be shown in the document */
        public boolean isLocated() {
            return match != null && match.located();
        }
    }

    /**
     * Evaluates an XPath and returns every result item (nodes located like {@link #locate}, atomic
     * values as they are): the Query Console's hits. Atomic values are no error here.
     *
     * @throws XPathEditException when the document or the XPath cannot be parsed
     */
    public static List<ResultItem> locateItems(String xml, XPathQuery query) throws XPathEditException {
        XdmNode document = parseLineNumbered(xml);
        XdmValue result;
        try {
            XPathSelector selector = compile(query).load();
            selector.setContextItem(document);
            result = selector.evaluate();
        } catch (SaxonApiException e) {
            throw new XPathEditException("XPath error: " + rootMessage(e), e);
        }
        return items(xml, document, result);
    }

    /**
     * Evaluates an XQuery with the document as context item and returns every result item; nodes
     * of the document are located, nodes the query constructs and atomic values are not.
     *
     * @param variables external variables (string values), or {@code null}
     * @throws XPathEditException when the document or the query cannot be parsed or run
     */
    public static List<ResultItem> locateXQueryItems(String xml, String xquery, Map<String, String> variables)
            throws XPathEditException {
        return locateXQueryItems(xml, xquery, variables, null);
    }

    /**
     * As {@link #locateXQueryItems(String, String, Map)} with {@code baseUri} (the document's {@code file:}
     * URI, or {@code null}) as the query's static base URI and the document's base URI.
     */
    public static List<ResultItem> locateXQueryItems(String xml, String xquery, Map<String, String> variables,
                                                     String baseUri) throws XPathEditException {
        XdmNode document = parseLineNumbered(xml, baseUri);
        XdmValue result;
        try {
            var compiler = SaxonXPathHelper.getProcessor().newXQueryCompiler();
            if (baseUri != null) {
                compiler.setBaseURI(java.net.URI.create(baseUri));
            }
            var evaluator = compiler.compile(xquery).load();
            evaluator.setContextItem(document);
            if (variables != null) {
                for (var entry : variables.entrySet()) {
                    evaluator.setExternalVariable(new net.sf.saxon.s9api.QName(entry.getKey()),
                            new net.sf.saxon.s9api.XdmAtomicValue(entry.getValue()));
                }
            }
            result = evaluator.evaluate();
        } catch (SaxonApiException e) {
            throw new XPathEditException("XQuery error: " + rootMessage(e), e);
        }
        return items(xml, document, result);
    }

    /** Upper bound of result items turned into hits (a query selecting every node of a large file). */
    public static final int MAX_ITEMS = 10_000;

    /**
     * The result items of a value computed on {@code document} (parsed from {@code xml} with line numbers): nodes of
     * the document are located, other items keep their value only. At most {@link #MAX_ITEMS}.
     */
    public static List<ResultItem> items(String xml, XdmNode document, XdmValue result) {
        List<ResultItem> items = new ArrayList<>();
        Lookups lookups = new Lookups(xml);
        for (XdmItem item : result) {
            if (items.size() >= MAX_ITEMS) {
                break;
            }
            String value = preview(item.getStringValue());
            if (item instanceof XdmNode node && node.getRoot() != null
                    && node.getRoot().equals(document)
                    && node.getNodeKind() != XdmNodeKind.DOCUMENT) {
                items.add(new ResultItem(toMatch(xml, node, lookups), value));
            } else {
                items.add(new ResultItem(null, value));
            }
        }
        return items;
    }

    private static XdmNode parseLineNumbered(String xml) throws XPathEditException {
        return parseLineNumbered(xml, null);
    }

    private static XdmNode parseLineNumbered(String xml, String baseUri) throws XPathEditException {
        try {
            DocumentBuilder builder = SaxonXPathHelper.getProcessor().newDocumentBuilder();
            builder.setLineNumbering(true);
            return builder.build(new StreamSource(new StringReader(xml), baseUri));
        } catch (SaxonApiException e) {
            throw new XPathEditException("Document is not well-formed XML: " + rootMessage(e), e);
        }
    }

    /**
     * Compiles the query in its XPath version. XPath 1.0 is first checked by the JDK's XPath 1.0 engine (so only
     * valid 1.0 passes), then evaluated by Saxon in XPath 1.0 compatibility mode to locate the nodes.
     */
    private static net.sf.saxon.s9api.XPathExecutable compile(XPathQuery query) throws SaxonApiException,
            XPathEditException {
        var version = query.version() == null ? org.fxt.freexmltoolkit.service.standards.XPathVersion.V3_1
                : query.version();
        if (version == org.fxt.freexmltoolkit.service.standards.XPathVersion.V1_0) {
            try {
                org.fxt.freexmltoolkit.service.standards.Xpath10Engine.check(query.xpath(), query.namespaces());
            } catch (org.fxt.freexmltoolkit.service.standards.Xpath10Engine.Xpath10Exception e) {
                throw new XPathEditException("XPath error: " + e.getMessage(), e);
            }
        }
        return newCompiler(query.namespaces(), version).compile(query.xpath());
    }

    /** Builds an XPath 3.1 compiler with the app's standard prefixes plus user bindings. */
    public static XPathCompiler newCompiler(Map<String, String> namespaces) {
        return newCompiler(namespaces, org.fxt.freexmltoolkit.service.standards.XPathVersion.V3_1);
    }

    /**
     * Builds an XPath compiler of {@code version} (Saxon's parser level and function library; 1.0 = 2.0 in
     * backwards-compatible mode) with the app's standard prefixes plus user bindings.
     */
    public static XPathCompiler newCompiler(Map<String, String> namespaces,
                                            org.fxt.freexmltoolkit.service.standards.XPathVersion version) {
        XPathCompiler compiler = SaxonXPathHelper.getProcessor().newXPathCompiler();
        var v = version == null ? org.fxt.freexmltoolkit.service.standards.XPathVersion.V3_1 : version;
        compiler.setLanguageVersion(v == org.fxt.freexmltoolkit.service.standards.XPathVersion.V1_0 ? "1.0"
                : v.saxonLanguageVersion());
        // Standard function-namespace prefixes, as in XmlServiceImpl.newXPathCompiler.
        compiler.declareNamespace("map", "http://www.w3.org/2005/xpath-functions/map");
        compiler.declareNamespace("array", "http://www.w3.org/2005/xpath-functions/array");
        compiler.declareNamespace("math", "http://www.w3.org/2005/xpath-functions/math");
        compiler.declareNamespace("fn", "http://www.w3.org/2005/xpath-functions");
        compiler.declareNamespace("xs", "http://www.w3.org/2001/XMLSchema");
        if (namespaces != null) {
            namespaces.forEach((prefix, uri) -> {
                if (uri != null && !uri.isBlank()) {
                    compiler.declareNamespace(prefix == null ? "" : prefix, uri);
                }
            });
        }
        return compiler;
    }

    /**
     * @return the namespace bindings in scope on the root element (prefix → URI,
     *         {@code ""} for the default namespace), or an empty map for
     *         malformed documents — feeds the namespace table's "Detect" action
     */
    public static Map<String, String> extractRootNamespaces(String xml) {
        Map<String, String> namespaces = new LinkedHashMap<>();
        try {
            DocumentBuilder builder = SaxonXPathHelper.getProcessor().newDocumentBuilder();
            XdmNode document = builder.build(new StreamSource(new StringReader(xml)));
            XdmNode root = null;
            for (var it = document.axisIterator(Axis.CHILD); it.hasNext(); ) {
                XdmNode child = it.next();
                if (child.getNodeKind() == XdmNodeKind.ELEMENT) {
                    root = child;
                    break;
                }
            }
            if (root != null) {
                for (var it = root.axisIterator(Axis.NAMESPACE); it.hasNext(); ) {
                    XdmNode ns = it.next();
                    String prefix = ns.getNodeName() != null ? ns.getNodeName().getLocalName() : "";
                    if (!"xml".equals(prefix)) {
                        namespaces.put(prefix, ns.getStringValue());
                    }
                }
            }
        } catch (SaxonApiException e) {
            // malformed document — nothing to detect
        }
        return namespaces;
    }

    // ---------------------------------------------------------------------

    /** Per-document lookups shared by the matches of one run: one scan of the text, sibling positions. */
    private record Lookups(XmlNodeSpanLocator.Index index, Map<XdmNode, Integer> positions) {
        Lookups(String xml) {
            this(new XmlNodeSpanLocator.Index(xml), new HashMap<>());
        }
    }

    private static NodeMatch toMatch(String xml, XdmNode node, Lookups lookups) {
        XdmNodeKind kind = node.getNodeKind();
        switch (kind) {
            case ELEMENT -> {
                List<Step> path = XmlNodeSpanLocator.pathOf(node, lookups.positions());
                Optional<ElementRegion> region = lookups.index().region(path);
                if (region.isEmpty() || !tagNameMatches(xml, region.get(), node)) {
                    return unlocated(node, kind, path, null,
                            "Cannot locate the element in the document text");
                }
                return located(xml, node, kind, path, null, -1, region.get().span(),
                        region.get().contentStart(), region.get().contentEnd());
            }
            case ATTRIBUTE -> {
                XdmNode parent = node.getParent();
                if (parent == null || parent.getNodeKind() != XdmNodeKind.ELEMENT) {
                    return unlocated(node, kind, List.of(), null, "Attribute without element parent");
                }
                List<Step> path = XmlNodeSpanLocator.pathOf(parent, lookups.positions());
                Optional<ElementRegion> region = lookups.index().region(path);
                if (region.isEmpty() || !tagNameMatches(xml, region.get(), parent)) {
                    return unlocated(node, kind, path, node.getNodeName().getLocalName(),
                            "Cannot locate the owning element in the document text");
                }
                String attrName = node.getNodeName().getLocalName();
                Optional<Span> span = XmlNodeSpanLocator.attributeSpan(xml, region.get(), attrName);
                if (span.isEmpty()) {
                    return unlocated(node, kind, path, attrName,
                            "Cannot locate the attribute in the start tag");
                }
                NodeMatch match = located(xml, node, kind, path, attrName, -1, span.get(), -1, -1);
                // attributes have no own line number; use the owning element's
                return match.line() > 0 ? match : withLine(match, parent.getLineNumber());
            }
            case TEXT -> {
                XdmNode parent = node.getParent();
                if (parent == null || parent.getNodeKind() != XdmNodeKind.ELEMENT) {
                    return unlocated(node, kind, List.of(), null, "Text node without element parent");
                }
                List<Step> path = XmlNodeSpanLocator.pathOf(parent, lookups.positions());
                Optional<ElementRegion> region = lookups.index().region(path);
                if (region.isEmpty() || !tagNameMatches(xml, region.get(), parent)) {
                    return unlocated(node, kind, path, null,
                            "Cannot locate the owning element in the document text");
                }
                List<Span> segments = XmlNodeSpanLocator.textSegmentSpans(xml, region.get());
                int index = XmlNodeSpanLocator.textNodeIndex(node);
                if (index >= segments.size()) {
                    return unlocated(node, kind, path, null,
                            "Cannot locate the text segment (mixed content with comments/CDATA)");
                }
                return located(xml, node, kind, path, null, index, segments.get(index), -1, -1);
            }
            default -> {
                return unlocated(node, kind, List.of(), null,
                        kind + " nodes cannot be replaced as text ranges");
            }
        }
    }

    /**
     * Guard against the locator's local-name-only paths: the resolved start tag's
     * local name must equal the Saxon node's local name, else the span is refused.
     */
    private static boolean tagNameMatches(String xml, ElementRegion region, XdmNode element) {
        int start = region.span().start();
        int i = start + 1;
        while (i < xml.length()) {
            char c = xml.charAt(i);
            if (c == ' ' || c == '\t' || c == '\n' || c == '\r' || c == '>' || c == '/') {
                break;
            }
            i++;
        }
        String raw = xml.substring(start + 1, i);
        int colon = raw.indexOf(':');
        String local = colon >= 0 ? raw.substring(colon + 1) : raw;
        return local.equals(element.getNodeName().getLocalName());
    }

    private static NodeMatch located(String xml, XdmNode node, XdmNodeKind kind,
                                     List<Step> path, String attrName, int textIndex, Span span,
                                     int contentStart, int contentEnd) {
        String matched = xml.substring(span.start(), Math.min(span.end(), xml.length()));
        return new NodeMatch(span, kind, Math.max(node.getLineNumber(), 0), path,
                attrName, textIndex, preview(matched), matched, contentStart, contentEnd, node, null);
    }

    private static NodeMatch unlocated(XdmNode node, XdmNodeKind kind, List<Step> path,
                                       String attrName, String reason) {
        return new NodeMatch(null, kind, Math.max(node.getLineNumber(), 0), path,
                attrName, -1, preview(node.toString()), null, -1, -1, node, reason);
    }

    private static NodeMatch withLine(NodeMatch match, int line) {
        return new NodeMatch(match.span(), match.kind(), Math.max(line, 0), match.path(),
                match.attrName(), match.textIndex(), match.preview(), match.matchedText(),
                match.contentStart(), match.contentEnd(), match.node(), match.error());
    }

    private static String preview(String text) {
        String oneLine = text.strip().replaceAll("\\s+", " ");
        return oneLine.length() <= PREVIEW_LIMIT ? oneLine : oneLine.substring(0, PREVIEW_LIMIT) + "…";
    }

    private static String rootMessage(Throwable t) {
        Throwable cause = t;
        while (cause.getCause() != null && cause.getCause() != cause) {
            cause = cause.getCause();
        }
        return cause.getMessage() != null ? cause.getMessage() : t.toString();
    }
}
