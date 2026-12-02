package org.fxt.freexmltoolkit.service.ai.agent;

import java.io.StringReader;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;

import org.fxt.freexmltoolkit.util.SecureXmlFactory;

/**
 * The element and attribute names an XPath expression or XQuery query asks for, compared with the names a
 * document has. A small model invents names that look right ({@code fund-share-class} for {@code FundShareClass});
 * the expression then runs, returns nothing and used to pass as verified (a local model asked for the most frequent
 * ISINs in a FundsXML file got {@code //fund-share-class[@name='OFFICIAL']/@nav | …}).
 *
 * <p>Deliberately conservative: only names in unambiguous step positions are read (after {@code /}, {@code [},
 * {@code (}, {@code ,}, {@code |}, <code>{</code>, {@code @}, {@code ::}, {@code *:} or at the start). Missing a name costs
 * nothing; flagging a real one would reject a correct answer.
 */
final class QueryNames {

    /** Words of the languages that can stand where a name test stands. */
    private static final Set<String> KEYWORDS = Set.of(
            "for", "let", "in", "return", "where", "order", "by", "group", "some", "every", "satisfies", "if",
            "then", "else", "and", "or", "div", "mod", "idiv", "eq", "ne", "lt", "le", "gt", "ge", "is", "to",
            "union", "intersect", "except", "instance", "of", "as", "cast", "castable", "treat", "ascending",
            "descending", "stable", "empty", "greatest", "least", "collation", "at", "count", "switch", "case",
            "default", "typeswitch", "try", "catch", "element", "attribute", "text", "document", "map", "array",
            "function", "declare", "namespace", "variable", "ordered", "unordered", "allowing", "window", "start",
            "end", "only", "when", "previous", "next", "tumbling", "sliding", "item", "node", "comment",
            "processing-instruction", "schema-element", "schema-attribute", "document-node", "namespace-node",
            "import", "module", "option", "external", "version", "encoding", "boundary-space", "preserve", "strip",
            "copy", "modify", "insert", "delete", "replace", "value", "with", "into", "first", "last", "before",
            "after", "rename", "updating", "xquery", "otherwise");

    /** Prefixes of types and functions, never of the document's names. */
    private static final Set<String> LANGUAGE_PREFIXES = Set.of("xs", "fn", "map", "array", "math", "err", "local",
            "xsi", "saxon", "output");

    private static final Pattern TOKEN = Pattern.compile("[A-Za-z_][\\w.\\-]*(?::[A-Za-z_][\\w.\\-]*)?");

    /**
     * @param elements   names used as element (or untyped) name tests
     * @param attributes names used as attribute tests ({@code @name}), without the {@code @}
     */
    record Referenced(Set<String> elements, Set<String> attributes) {
    }

    /** The local element and attribute names that occur in a document. */
    record DocumentNames(Set<String> elements, Set<String> attributes) {

        boolean contains(String name) {
            return elements.contains(name) || attributes.contains(name);
        }
    }

    private QueryNames() {
    }

    /** The names an expression asks for in step positions (local parts; literals, variables, functions excluded). */
    static Referenced referenced(String expression) {
        Set<String> elements = new LinkedHashSet<>();
        Set<String> attributes = new LinkedHashSet<>();
        if (expression == null || expression.isBlank()) {
            return new Referenced(elements, attributes);
        }
        String text = blankOut(expression);
        Matcher m = TOKEN.matcher(text);
        while (m.find()) {
            int start = m.start();
            int end = m.end();
            String token = m.group();
            if (start > 0 && (text.charAt(start - 1) == '$' || Character.isLetterOrDigit(text.charAt(start - 1))
                    || text.charAt(start - 1) == '-' || text.charAt(start - 1) == '.')) {
                continue; // a variable, or the rest of a longer token
            }
            String after = text.substring(end).stripLeading();
            if (after.startsWith("(") || after.startsWith("::") || after.startsWith("#")) {
                continue; // function call, kind test, axis, function reference
            }
            String local = token;
            int colon = token.indexOf(':');
            if (colon > 0) {
                String prefix = token.substring(0, colon);
                if (LANGUAGE_PREFIXES.contains(prefix.toLowerCase(Locale.ROOT))) {
                    continue;
                }
                local = token.substring(colon + 1);
            }
            String before = text.substring(0, start).stripTrailing();
            boolean attribute = before.endsWith("@");
            boolean wildcardPrefix = start >= 2 && text.startsWith("*:", start - 2);
            boolean step = before.isEmpty() || attribute || wildcardPrefix || before.endsWith("/")
                    || before.endsWith("[") || before.endsWith("(") || before.endsWith(",") || before.endsWith("|")
                    || before.endsWith("{") || before.endsWith("::");
            if (!step || (!attribute && colon < 0 && KEYWORDS.contains(token))) {
                continue;
            }
            (attribute ? attributes : elements).add(local);
        }
        return new Referenced(elements, attributes);
    }

    /** The local names of all elements and attributes of {@code xml}; empty sets when it is not well-formed. */
    static DocumentNames of(String xml) {
        Set<String> elements = new HashSet<>();
        Set<String> attributes = new HashSet<>();
        if (xml == null || xml.isBlank()) {
            return new DocumentNames(elements, attributes);
        }
        XMLStreamReader reader = null;
        try {
            reader = SecureXmlFactory.createSecureXMLInputFactory().createXMLStreamReader(new StringReader(xml));
            while (reader.hasNext()) {
                if (reader.next() == XMLStreamConstants.START_ELEMENT) {
                    elements.add(reader.getLocalName());
                    for (int i = 0; i < reader.getAttributeCount(); i++) {
                        attributes.add(reader.getAttributeLocalName(i));
                    }
                }
            }
        } catch (XMLStreamException e) {
            return new DocumentNames(Set.of(), Set.of());
        } finally {
            if (reader != null) {
                try {
                    reader.close();
                } catch (XMLStreamException ignored) {
                    // nothing to release
                }
            }
        }
        return new DocumentNames(elements, attributes);
    }

    /**
     * Names of the document that look like {@code name}: equal apart from case, hyphens, underscores and dots
     * ({@code fund-share-class} → {@code FundShareClass}), else at most two edits apart (names of four or more
     * characters).
     */
    static List<String> similar(String name, DocumentNames names, int max) {
        String key = squash(name);
        List<String> close = new ArrayList<>();
        Set<String> all = new LinkedHashSet<>(names.elements());
        all.addAll(names.attributes());
        for (String candidate : all.stream().sorted().toList()) {
            if (squash(candidate).equals(key)) {
                close.add(candidate);
            }
        }
        if (close.isEmpty() && key.length() >= 4) {
            for (String candidate : all.stream().sorted().toList()) {
                if (distance(squash(candidate), key) <= 2) {
                    close.add(candidate);
                }
            }
        }
        return close.size() > max ? close.subList(0, max) : close;
    }

    private static String squash(String name) {
        return name.toLowerCase(Locale.ROOT).replace("-", "").replace("_", "").replace(".", "");
    }

    private static int distance(String a, String b) {
        if (Math.abs(a.length() - b.length()) > 2) {
            return 3;
        }
        int[] prev = new int[b.length() + 1];
        int[] cur = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) {
            prev[j] = j;
        }
        for (int i = 1; i <= a.length(); i++) {
            cur[0] = i;
            for (int j = 1; j <= b.length(); j++) {
                int cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                cur[j] = Math.min(Math.min(cur[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost);
            }
            int[] swap = prev;
            prev = cur;
            cur = swap;
        }
        return prev[b.length()];
    }

    /**
     * Replaces string literals, comments and XQuery direct constructors' tags by blanks, so that names inside them
     * are not read (offsets stay the same).
     */
    private static String blankOut(String expression) {
        char[] out = expression.toCharArray();
        int i = 0;
        while (i < out.length) {
            char c = out[i];
            if (c == '"' || c == '\'') {
                int j = i + 1;
                while (j < out.length) {
                    if (out[j] == c) {
                        if (j + 1 < out.length && out[j + 1] == c) {
                            j += 2; // doubled quote inside the literal
                            continue;
                        }
                        break;
                    }
                    j++;
                }
                fill(out, i, Math.min(j + 1, out.length));
                i = j + 1;
            } else if (c == 'Q' && i + 1 < out.length && out[i + 1] == '{'
                    && (i == 0 || !Character.isLetterOrDigit(out[i - 1]))) {
                // Q{uri}name: the URI is no name; the local name after it stays
                int close = expression.indexOf('}', i + 2);
                int end = close < 0 ? out.length : close + 1;
                fill(out, i, end);
                i = end;
            } else if (c == '(' && i + 1 < out.length && out[i + 1] == ':') {
                int close = expression.indexOf(":)", i + 2);
                int end = close < 0 ? out.length : close + 2;
                fill(out, i, end);
                i = end;
            } else if (c == '<' && i + 1 < out.length
                    && (Character.isLetter(out[i + 1]) || out[i + 1] == '_' || out[i + 1] == '/')) {
                // a direct constructor's tag up to its '>' (attribute values are literals, already handled when
                // they come first; enclosed expressions in them are rare and only cost a missed name)
                int end = expression.indexOf('>', i);
                end = end < 0 ? out.length : end + 1;
                fill(out, i, end);
                i = end;
            } else {
                i++;
            }
        }
        return new String(out);
    }

    private static void fill(char[] out, int from, int to) {
        for (int k = from; k < to; k++) {
            out[k] = ' ';
        }
    }
}
