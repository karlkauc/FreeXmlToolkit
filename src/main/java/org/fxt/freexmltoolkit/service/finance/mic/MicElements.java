package org.fxt.freexmltoolkit.service.finance.mic;

import java.io.StringReader;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;

import org.fxt.freexmltoolkit.util.SecureXmlFactory;

/**
 * Finds MICs in an XML document. A MIC is four letters or digits without a check digit, so it is recognised only
 * where the document says a value is one: FundsXML {@code StockMarket} and {@code Exchange} (type
 * {@code MICCodeType}), MiFIR / EMIR {@code TradVn}, {@code TradgVn}, {@code MIC}, {@code MICIdentifier}, AIFMD
 * {@code AIIExchangeCode} and {@code MarketCode} when its sibling {@code MarketCodeType} is {@code MIC}. Values that are
 * not four letters or digits (free text in an older {@code StockMarket}) are left to the schema.
 */
public final class MicElements {

    private static final Set<String> NAMES = Set.of("stockmarket", "exchange", "tradvn", "tradgvn", "mic",
            "micidentifier", "aiiexchangecode");
    private static final String MARKET_CODE = "marketcode";
    private static final String MARKET_CODE_TYPE = "marketcodetype";
    private static final Pattern MIC = Pattern.compile("[A-Z0-9]{4}");

    /** A MIC in the document: 1-based line and column of its element. */
    public record Found(String mic, int line, int column) {
    }

    private static final class Frame {
        final String name;
        final int line;
        final int column;
        final StringBuilder text = new StringBuilder();
        boolean hasChildren;
        /** The value of a {@code MarketCodeType} child, once read. */
        String marketCodeType;
        /** {@code MarketCode} children waiting for their {@code MarketCodeType}. */
        final List<Found> pending = new ArrayList<>();

        Frame(String name, int line, int column) {
            this.name = name;
            this.line = line;
            this.column = column;
        }
    }

    private MicElements() {
    }

    /** @return whether an element's local name says its value is a MIC (without the AIFMD market code) */
    public static boolean isMicName(String localName) {
        return localName != null && NAMES.contains(localName.toLowerCase(Locale.ROOT));
    }

    /** @return the MICs of the document in document order; empty for a text that is no XML */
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
                        stack.push(new Frame(r.getLocalName().toLowerCase(Locale.ROOT),
                                r.getLocation().getLineNumber(), r.getLocation().getColumnNumber()));
                    }
                    case XMLStreamConstants.CHARACTERS, XMLStreamConstants.CDATA -> {
                        Frame top = stack.peek();
                        if (top != null && top.text.length() < 64) {
                            top.text.append(r.getText());
                        }
                    }
                    case XMLStreamConstants.END_ELEMENT -> {
                        Frame f = stack.pop();
                        Frame parent = stack.peek();
                        if (!f.hasChildren) {
                            String value = f.text.toString().strip();
                            if (NAMES.contains(f.name) && MIC.matcher(value).matches()) {
                                found.add(new Found(value, f.line, f.column));
                            } else if (parent != null && MARKET_CODE_TYPE.equals(f.name)) {
                                parent.marketCodeType = value;
                                if (!"MIC".equalsIgnoreCase(value)) {
                                    parent.pending.clear();
                                }
                            } else if (parent != null && MARKET_CODE.equals(f.name) && MIC.matcher(value).matches()) {
                                if (parent.marketCodeType == null) {
                                    parent.pending.add(new Found(value, f.line, f.column));
                                } else if ("MIC".equalsIgnoreCase(parent.marketCodeType)) {
                                    found.add(new Found(value, f.line, f.column));
                                }
                            }
                        }
                        if ("MIC".equalsIgnoreCase(f.marketCodeType)) {
                            found.addAll(f.pending);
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
}
