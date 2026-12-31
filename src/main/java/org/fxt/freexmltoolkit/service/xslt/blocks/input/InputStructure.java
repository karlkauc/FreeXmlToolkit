package org.fxt.freexmltoolkit.service.xslt.blocks.input;

import java.io.StringReader;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Map;

import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;

import org.fxt.freexmltoolkit.util.SecureXmlFactory;

/**
 * The structure of an input document, for the input tree of the block view: every place once, with its count and a first value.
 *
 * @param document the node above the root element
 * @param complete whether all places are in it; {@code false} from {@link #MAX_NODES} on
 */
public record InputStructure(InputNode document, boolean complete) {

    /** More different places are not shown. */
    static final int MAX_NODES = 5_000;

    private static final class Open {
        final InputNode node;
        final Map<InputNode, Boolean> seen = new HashMap<>();
        final StringBuilder text = new StringBuilder();

        Open(InputNode node) {
            this.node = node;
        }
    }

    /** Reads a document once; not for the FX thread. */
    public static InputStructure of(String xml) throws XMLStreamException {
        InputNode document = new InputNode(null, "", "", false);
        XMLStreamReader reader = SecureXmlFactory.createSecureXMLInputFactory().createXMLStreamReader(new StringReader(xml));
        Deque<Open> open = new ArrayDeque<>();
        open.push(new Open(document));
        int nodes = 0;
        int skipped = 0;
        boolean complete = true;
        try {
            while (reader.hasNext()) {
                switch (reader.next()) {
                    case XMLStreamConstants.START_ELEMENT -> {
                        Open parent = open.peek();
                        InputNode node = skipped > 0 ? null
                                : parent.node.child(reader.getLocalName(), reader.getNamespaceURI(), false);
                        if (skipped == 0 && node == null && nodes < MAX_NODES) {
                            node = parent.node.addChild(reader.getLocalName(), reader.getNamespaceURI(), false);
                            nodes++;
                        }
                        if (node == null) {
                            skipped++;
                            complete = false;
                        } else {
                            node.count++;
                            if (parent.seen.put(node, true) != null) {
                                node.repeats = true;
                            }
                            nodes += attributes(reader, node);
                            open.push(new Open(node));
                        }
                    }
                    case XMLStreamConstants.CHARACTERS, XMLStreamConstants.CDATA -> {
                        if (skipped == 0 && open.peek().text.length() <= 200) {
                            open.peek().text.append(reader.getText());
                        }
                    }
                    case XMLStreamConstants.END_ELEMENT -> {
                        if (skipped > 0) {
                            skipped--;
                        } else {
                            Open done = open.pop();
                            String text = done.text.toString().strip();
                            done.node.text = done.node.text || !text.isEmpty();
                            if (done.node.isLeaf()) {
                                done.node.addValue(text);
                            }
                        }
                    }
                    default -> { }
                }
            }
        } finally {
            reader.close();
        }
        return new InputStructure(document, complete);
    }

    private static int attributes(XMLStreamReader reader, InputNode node) {
        int added = 0;
        for (int i = 0; i < reader.getAttributeCount(); i++) {
            InputNode attribute = node.child(reader.getAttributeLocalName(i), reader.getAttributeNamespace(i), true);
            if (attribute == null) {
                attribute = node.addChild(reader.getAttributeLocalName(i), reader.getAttributeNamespace(i), true);
                added++;
            }
            attribute.count++;
            attribute.addValue(reader.getAttributeValue(i));
        }
        return added;
    }
}
