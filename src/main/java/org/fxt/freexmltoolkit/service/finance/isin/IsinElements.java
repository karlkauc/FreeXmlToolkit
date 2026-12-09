package org.fxt.freexmltoolkit.service.finance.isin;

import java.io.StringReader;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;

import org.fxt.freexmltoolkit.util.SecureXmlFactory;

/**
 * Finds the values an XML document itself declares as ISINs - also those that are no valid ISIN. {@link IsinScanner}
 * recognises an ISIN by its form (country prefix, check digit), so a value with a wrong check digit is not found and
 * would go unchecked; where the document says "this is an ISIN" such a value is an error of its own:
 * <ul>
 *   <li>PK-Meldewesen look-through (PK.006.03): {@code Wert_C1010PK} when its sibling {@code Wert_C1020PK} (type of
 *       code) is {@code ISIN};</li>
 *   <li>PK-Meldewesen positions (PK.006.02): {@code Wert_C0010PK} when {@code Wert_C0020PK} is {@code ISIN} or
 *       {@code CAU/ISIN} (then the ISIN before the {@code +currency} suffix);</li>
 *   <li>elements named {@code ISIN} (FundsXML, MiFIR, FIRDS …).</li>
 * </ul>
 */
public final class IsinElements {

    /** A value the document declares as an ISIN: 1-based line and column of its element, and why it is one. */
    public record Found(String value, int line, int column, String declaredBy) {
    }

    /** A value element and the sibling that names its type, with the type values that mean "ISIN". */
    private record TypedPair(String value, String type, Set<String> isinTypes) {
    }

    private static final List<TypedPair> PAIRS = List.of(
            new TypedPair("wert_c1010pk", "wert_c1020pk", Set.of("ISIN")),
            new TypedPair("wert_c0010pk", "wert_c0020pk", Set.of("ISIN", "CAU/ISIN")));
    private static final Set<String> NAMES = Set.of("isin");
    private static final int MAX_VALUE = 64;

    private record Leaf(String name, String value, int line, int column) {
    }

    private static final class Frame {
        final String name;
        final int line;
        final int column;
        final StringBuilder text = new StringBuilder();
        boolean hasChildren;
        /** Leaf children by lower-case name (the first of each name), for the typed pairs. */
        final Map<String, Leaf> leaves = new LinkedHashMap<>();

        Frame(String name, int line, int column) {
            this.name = name;
            this.line = line;
            this.column = column;
        }
    }

    private IsinElements() {
    }

    /** @return the declared ISIN values of the document in document order; empty for a text that is no XML */
    public static List<Found> scan(String xml) {
        List<Found> found = new ArrayList<>();
        if (xml == null || xml.isBlank() || xml.stripLeading().charAt(0) != '<') {
            return found;
        }
        Deque<Frame> stack = new ArrayDeque<>();
        XMLStreamReader r = null;
        try {
            r = SecureXmlFactory.createSecureXMLInputFactory().createXMLStreamReader(new StringReader(xml));
            while (r.hasNext()) {
                switch (r.next()) {
                    case XMLStreamConstants.START_ELEMENT -> {
                        if (!stack.isEmpty()) {
                            stack.peek().hasChildren = true;
                        }
                        stack.push(new Frame(r.getLocalName(), r.getLocation().getLineNumber(),
                                r.getLocation().getColumnNumber()));
                    }
                    case XMLStreamConstants.CHARACTERS, XMLStreamConstants.CDATA -> {
                        Frame top = stack.peek();
                        if (top != null && top.text.length() < MAX_VALUE) {
                            top.text.append(r.getText());
                        }
                    }
                    case XMLStreamConstants.END_ELEMENT -> {
                        Frame f = stack.pop();
                        Frame parent = stack.peek();
                        if (!f.hasChildren) {
                            String value = f.text.toString().strip();
                            String lower = f.name.toLowerCase(Locale.ROOT);
                            if (NAMES.contains(lower) && !value.isEmpty()) {
                                found.add(new Found(value, f.line, f.column, f.name));
                            }
                            if (parent != null) {
                                parent.leaves.putIfAbsent(lower, new Leaf(f.name, value, f.line, f.column));
                            }
                        } else {
                            pairs(f, found);
                        }
                    }
                    default -> {
                    }
                }
            }
        } catch (XMLStreamException | RuntimeException e) {
            // not well-formed: what was found so far
        } finally {
            if (r != null) {
                try {
                    r.close();
                } catch (XMLStreamException ignored) {
                    // nothing to release
                }
            }
        }
        found.sort(java.util.Comparator.comparingInt(Found::line).thenComparingInt(Found::column));
        return found;
    }

    /** The typed pairs among the leaf children of a finished element. */
    private static void pairs(Frame parent, List<Found> found) {
        for (TypedPair pair : PAIRS) {
            Leaf value = parent.leaves.get(pair.value());
            Leaf type = parent.leaves.get(pair.type());
            if (value == null || type == null || value.value().isEmpty()
                    || !pair.isinTypes().contains(type.value().toUpperCase(Locale.ROOT))) {
                continue;
            }
            String isin = value.value();
            if ("CAU/ISIN".equalsIgnoreCase(type.value()) && isin.indexOf('+') > 0) {
                isin = isin.substring(0, isin.indexOf('+')); // ISIN+currency
            }
            found.add(new Found(isin, value.line(), value.column(), type.name() + " = " + type.value()));
        }
    }
}
