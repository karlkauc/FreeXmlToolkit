package org.fxt.freexmltoolkit.service.ai.context;

import java.io.StringReader;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;

import org.fxt.freexmltoolkit.util.SecureXmlFactory;

/** The elements many problems are about, found in one pass over the document. Names only, no positions, no values. */
final class ProblemPlaces {

    private ProblemPlaces() {
    }

    /** Element path (names without positions) → number of problems there, in the order of the problems. */
    static Map<String, Integer> paths(String xml, List<ValidationProblemFacts> problems) {
        TreeMap<Long, String> byTagStart = new TreeMap<>();
        Map<Integer, String> byLine = new HashMap<>();
        Deque<String> open = new ArrayDeque<>();
        open.push("");
        try {
            XMLStreamReader reader = SecureXmlFactory.createSecureXMLInputFactory()
                    .createXMLStreamReader(new StringReader(xml));
            while (reader.hasNext()) {
                int event = reader.next();
                if (event != XMLStreamConstants.START_ELEMENT && event != XMLStreamConstants.END_ELEMENT) {
                    continue;
                }
                int line = reader.getLocation().getLineNumber();
                if (event == XMLStreamConstants.START_ELEMENT) {
                    String prefix = reader.getPrefix();
                    open.push(open.peek() + "/" + (prefix == null || prefix.isEmpty() ? "" : prefix + ":")
                            + reader.getLocalName());
                    byLine.putIfAbsent(line, open.peek());
                }
                byTagStart.put(key(line, reader.getLocation().getColumnNumber()), open.peek());
                if (event == XMLStreamConstants.END_ELEMENT) {
                    open.pop();
                }
            }
        } catch (XMLStreamException e) {
            return Map.of();
        }
        Map<String, Integer> paths = new LinkedHashMap<>();
        for (ValidationProblemFacts problem : problems) {
            // a validator reports the position after a tag, so it is the last tag that starts before it
            Map.Entry<Long, String> tag = problem.column() <= 1 ? null
                    : byTagStart.lowerEntry(key(problem.line(), problem.column()));
            String path = tag == null ? byLine.get(problem.line()) : tag.getValue();
            if (path != null) {
                paths.merge(path, 1, Integer::sum);
            }
        }
        return paths;
    }

    private static long key(int line, int column) {
        return (long) line << 32 | column;
    }
}
