package org.fxt.freexmltoolkit.service.largefile;

import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.StringReader;
import java.math.BigDecimal;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.LongConsumer;
import java.util.function.Predicate;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

import javax.xml.transform.stream.StreamSource;

import net.sf.saxon.s9api.DocumentBuilder;
import net.sf.saxon.s9api.Processor;
import net.sf.saxon.s9api.SaxonApiException;
import net.sf.saxon.s9api.XPathCompiler;
import net.sf.saxon.s9api.XPathExecutable;
import net.sf.saxon.s9api.XPathSelector;
import net.sf.saxon.s9api.XdmItem;
import net.sf.saxon.s9api.XdmNode;
import net.sf.saxon.s9api.XdmNodeKind;

import org.fxt.freexmltoolkit.service.largefile.LargeXmlStructure.Node;

/**
 * Filters the children ("records") of one element of a large XML file in one streaming pass: by conditions on
 * the record's fields (the same columns as the Structure tab's table) or by an XPath expression evaluated on
 * each record. Lists the first matches, counts all, and writes the matches as a new XML file.
 */
public final class LargeRecordFilter {

    /** The pseudo field for the record's element name. */
    public static final String FIELD_ELEMENT = "Element";
    /** The pseudo field for the record's own text. */
    public static final String FIELD_TEXT = "Text";
    /** Field values are compared up to this many characters. */
    static final int VALUE_LIMIT = 4096;
    /** A record larger than this is not handed to XPath (it does not match). */
    static final int MAX_XPATH_RECORD = 16 * 1024 * 1024;

    /** How a field is compared. */
    public enum Op {
        EQUALS, NOT_EQUALS, CONTAINS, STARTS_WITH, MATCHES, LESS, GREATER, LESS_OR_EQUAL, GREATER_OR_EQUAL, EMPTY, NOT_EMPTY;

        /** @return whether the operator needs a value */
        public boolean takesValue() {
            return this != EMPTY && this != NOT_EMPTY;
        }
    }

    /**
     * One condition on a field.
     *
     * @param field an attribute ({@code @id}), a leaf child element's name, {@link #FIELD_ELEMENT} or
     *              {@link #FIELD_TEXT}
     */
    public record Condition(String field, Op op, String value) {

        /** @throws IllegalArgumentException for an invalid regular expression */
        Predicate<Node> compile(boolean matchCase) {
            String wanted = value == null ? "" : value;
            Pattern regex = null;
            if (op == Op.MATCHES) {
                try {
                    regex = Pattern.compile(wanted, matchCase ? 0 : Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
                } catch (PatternSyntaxException e) {
                    throw new IllegalArgumentException(e.getDescription(), e);
                }
            }
            Pattern compiled = regex;
            String folded = matchCase ? wanted : wanted.toLowerCase(Locale.ROOT);
            return node -> {
                String actual = valueOf(node, field);
                return switch (op) {
                    case EMPTY -> actual == null || actual.isEmpty();
                    case NOT_EMPTY -> actual != null && !actual.isEmpty();
                    case MATCHES -> actual != null && compiled.matcher(actual).find();
                    case EQUALS -> actual != null && same(actual, wanted, matchCase);
                    case NOT_EQUALS -> actual == null || !same(actual, wanted, matchCase);
                    case CONTAINS -> actual != null && fold(actual, matchCase).contains(folded);
                    case STARTS_WITH -> actual != null && fold(actual, matchCase).startsWith(folded);
                    case LESS -> actual != null && compare(actual, wanted) < 0;
                    case GREATER -> actual != null && compare(actual, wanted) > 0;
                    case LESS_OR_EQUAL -> actual != null && compare(actual, wanted) <= 0;
                    case GREATER_OR_EQUAL -> actual != null && compare(actual, wanted) >= 0;
                };
            };
        }
    }

    /**
     * The outcome of a run.
     *
     * @param listed   the first matches (at most the limit asked for)
     * @param cursors  for each listed match, where a listing starting with it begins (for a window)
     * @param matched  how many records matched
     * @param scanned  how many records were looked at
     * @param skipped  records XPath could not read (too large, an entity from the DTD); they do not match
     */
    public record Result(List<Node> listed, List<LargeXmlStructure.Cursor> cursors, long matched, long scanned,
                         long skipped) {
    }

    private LargeRecordFilter() {
    }

    private static String fold(String text, boolean matchCase) {
        return matchCase ? text : text.toLowerCase(Locale.ROOT);
    }

    /** @return the field's value of a record, or {@code null} when the record does not have it */
    static String valueOf(Node node, String field) {
        String value = node.fields().get(field);
        if (value != null) {
            return value;
        }
        if (FIELD_ELEMENT.equals(field)) {
            return node.name();
        }
        if (FIELD_TEXT.equals(field)) {
            return node.text();
        }
        return null;
    }

    private static BigDecimal number(String text) {
        String t = text.strip();
        if (t.isEmpty() || t.length() > 60) {
            return null;
        }
        char c = t.charAt(0);
        if (!(Character.isDigit(c) || c == '-' || c == '+' || c == '.')) {
            return null;
        }
        try {
            return new BigDecimal(t);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static boolean same(String actual, String wanted, boolean matchCase) {
        return (matchCase ? actual.equals(wanted) : actual.equalsIgnoreCase(wanted)) || numbersEqual(actual, wanted);
    }

    private static boolean numbersEqual(String a, String b) {
        BigDecimal x = number(a);
        BigDecimal y = number(b);
        return x != null && y != null && x.compareTo(y) == 0;
    }

    /**
     * Numbers compare by value; everything else (also ISO dates and times, which sort as text) by text.
     */
    static int compare(String a, String b) {
        BigDecimal x = number(a);
        BigDecimal y = number(b);
        if (x != null && y != null) {
            return x.compareTo(y);
        }
        return a.strip().compareTo(b.strip());
    }

    /**
     * A filter from conditions.
     *
     * @param any       {@code true}: a record matches when one condition holds (OR); else all must (AND)
     * @param matchCase whether text comparisons are case-sensitive
     * @throws IllegalArgumentException for an invalid regular expression
     */
    public static Predicate<Node> conditions(List<Condition> conditions, boolean any, boolean matchCase) {
        List<Predicate<Node>> tests = conditions.stream().map(c -> c.compile(matchCase)).toList();
        if (tests.isEmpty()) {
            return node -> true;
        }
        return any ? node -> tests.stream().anyMatch(t -> t.test(node))
                : node -> tests.stream().allMatch(t -> t.test(node));
    }

    /**
     * An XPath 3.1 filter: the expression is evaluated with each record as the context item and matches when
     * its effective boolean value is true (e.g. {@code @status = 'open' and sum(item/@price) > 100}). The
     * namespace prefixes declared on the record's ancestors can be used, and unprefixed names mean the
     * default namespace in scope.
     *
     * @param ancestors the elements from the root down to the parent's parent
     * @throws IllegalArgumentException when the expression does not compile (message = Saxon's)
     */
    public static XPathFilter xpath(LargeXmlStructure structure, Node parent, List<Node> ancestors, String expression)
            throws IOException {
        List<Node> chain = new ArrayList<>(ancestors);
        chain.add(parent);
        Map<String, String> declared = LargeXmlWindow.declarations(structure, chain);
        Processor processor = new Processor(false);
        XPathCompiler compiler = processor.newXPathCompiler();
        declared.forEach((attribute, quoted) -> {
            String uri = quoted.substring(1, quoted.length() - 1);
            if ("xmlns".equals(attribute)) {
                compiler.declareNamespace("", uri);
            } else {
                compiler.declareNamespace(attribute.substring("xmlns:".length()), uri);
            }
        });
        try {
            XPathExecutable executable = compiler.compile(expression);
            return new XPathFilter(structure, processor.newDocumentBuilder(), executable.load(), declared);
        } catch (SaxonApiException e) {
            throw new IllegalArgumentException(e.getMessage(), e);
        }
    }

    /** A compiled XPath filter; runs one record at a time (several jobs may share it). */
    public static final class XPathFilter implements Predicate<Node> {
        private final LargeXmlStructure structure;
        private final DocumentBuilder builder;
        private final XPathSelector selector;
        private final Map<String, String> declared;
        private long skipped;

        private XPathFilter(LargeXmlStructure structure, DocumentBuilder builder, XPathSelector selector,
                            Map<String, String> declared) {
            this.structure = structure;
            this.builder = builder;
            this.selector = selector;
            this.declared = declared;
        }

        /** @return the records that could not be read */
        public synchronized long skipped() {
            return skipped;
        }

        @Override
        public synchronized boolean test(Node node) {
            if (node.end() - node.start() > MAX_XPATH_RECORD) {
                skipped++;
                return false;
            }
            try {
                String text = structure.text(node.start(), node.end(), MAX_XPATH_RECORD);
                String record = LargeXmlWindow.withInheritedNamespaces(text, node.name(), declared);
                XdmNode document = builder.build(new StreamSource(new StringReader(record)));
                XdmItem element = null;
                for (XdmNode child : document.children()) {
                    if (child.getNodeKind() == XdmNodeKind.ELEMENT) {
                        element = child;
                        break;
                    }
                }
                if (element == null) {
                    skipped++;
                    return false;
                }
                selector.setContextItem(element);
                return selector.effectiveBooleanValue();
            } catch (SaxonApiException | IOException | RuntimeException e) {
                skipped++;
                return false;
            }
        }
    }

    /**
     * Runs a filter over all children of {@code parent}.
     *
     * @param maxListed the most matches to keep in {@link Result#listed()}
     * @param batches   receives the listed matches as they are found (may be {@code null})
     * @param progress  receives the offset reached in the file (may be {@code null})
     */
    public static Result run(LargeXmlStructure structure, Node parent, Predicate<Node> filter, int maxListed,
                             Consumer<List<Node>> batches, BooleanSupplier cancelled, LongConsumer progress)
            throws IOException {
        List<Node> listed = new ArrayList<>();
        List<LargeXmlStructure.Cursor> cursors = new ArrayList<>();
        Map<String, Integer> counters = new java.util.HashMap<>();
        List<Node> batch = new ArrayList<>();
        long[] counts = new long[2];
        long[] lastFlush = {System.nanoTime()};
        structure.forEachChild(parent, null, VALUE_LIMIT, child -> {
            counts[1]++;
            if (filter.test(child)) {
                counts[0]++;
                if (listed.size() < maxListed) {
                    listed.add(child);
                    cursors.add(new LargeXmlStructure.Cursor(child.start(), counters));
                    batch.add(child);
                }
            }
            counters.merge(child.name(), 1, Integer::sum);
            if (batches != null && !batch.isEmpty()
                    && (batch.size() >= 200 || System.nanoTime() - lastFlush[0] > 200_000_000L)) {
                batches.accept(List.copyOf(batch));
                batch.clear();
                lastFlush[0] = System.nanoTime();
            }
            return true;
        }, cancelled, progress);
        if (batches != null && !batch.isEmpty()) {
            batches.accept(List.copyOf(batch));
        }
        long skipped = filter instanceof XPathFilter x ? x.skipped() : 0;
        return new Result(List.copyOf(listed), List.copyOf(cursors), counts[0], counts[1], skipped);
    }

    /**
     * Writes the matching children of {@code parent} as a new XML file of the same shape: the start tags of
     * the ancestors and the parent as in the file, then each matching record byte for byte, then the end
     * tags. The file has the source's encoding.
     *
     * @return the records written
     */
    public static long extract(LargeXmlStructure structure, Node parent, List<Node> ancestors, Predicate<Node> filter,
                               Path target, BooleanSupplier cancelled, LongConsumer progress) throws IOException {
        LargeFileIndex index = structure.index();
        Charset charset = index.charset();
        List<Node> chain = new ArrayList<>(ancestors);
        chain.add(parent);
        long[] written = {0};
        IOException[] failure = new IOException[1];
        try (OutputStream out = new BufferedOutputStream(Files.newOutputStream(target), 1 << 16)) {
            out.write(("<?xml version=\"1.0\" encoding=\"" + charset.name() + "\"?>\n").getBytes(charset));
            for (Node ancestor : chain) {
                copy(index, ancestor.start(), ancestor.contentStart(), out);
                out.write('\n');
            }
            structure.forEachChild(parent, null, VALUE_LIMIT, child -> {
                if (!filter.test(child)) {
                    return true;
                }
                try {
                    copy(index, child.start(), child.end(), out);
                    out.write('\n');
                    written[0]++;
                    return true;
                } catch (IOException e) {
                    failure[0] = e;
                    return false;
                }
            }, cancelled, progress);
            if (failure[0] != null) {
                throw failure[0];
            }
            for (int i = chain.size() - 1; i >= 0; i--) {
                out.write(("</" + chain.get(i).name() + ">\n").getBytes(charset));
            }
        }
        return written[0];
    }

    private static void copy(LargeFileIndex index, long from, long to, OutputStream out) throws IOException {
        for (long at = from; at < to; ) {
            int n = (int) Math.min(1 << 20, to - at);
            out.write(index.read(at, n));
            at += n;
        }
    }
}
