package org.fxt.freexmltoolkit.service.xslt.blocks.expression;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import javax.xml.parsers.DocumentBuilderFactory;

import org.w3c.dom.Attr;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

/** Every expression of the stylesheets that come with the application. */
final class BundledExpressions {

    private static final String XSLT = "http://www.w3.org/1999/XSL/Transform";
    private static final Set<String> EXPRESSIONS = Set.of("select", "test", "group-by", "use");

    /** @param where {@code select}, {@code test} …, or {@code {}} for one in an attribute of the output */
    record Found(Path file, String where, String text) {
    }

    private BundledExpressions() {
    }

    static List<Found> all() throws Exception {
        List<Found> found = new ArrayList<>();
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        for (String folder : List.of("release/examples", "src/main/resources")) {
            for (Path file : stylesheets(Path.of(folder))) {
                NodeList elements = factory.newDocumentBuilder().parse(file.toFile()).getElementsByTagName("*");
                for (int i = 0; i < elements.getLength(); i++) {
                    Element element = (Element) elements.item(i);
                    for (int a = 0; a < element.getAttributes().getLength(); a++) {
                        add(file, element, (Attr) element.getAttributes().item(a), found);
                    }
                }
            }
        }
        return found;
    }

    private static List<Path> stylesheets(Path folder) throws IOException {
        try (Stream<Path> files = Files.walk(folder)) {
            return files.filter(f -> f.toString().matches(".*\\.xslt?")).sorted().toList();
        }
    }

    private static void add(Path file, Element element, Attr attribute, List<Found> found) {
        if (XSLT.equals(element.getNamespaceURI()) && EXPRESSIONS.contains(attribute.getName())) {
            found.add(new Found(file, attribute.getName(), attribute.getValue()));
            return;
        }
        String value = attribute.getValue();
        for (int open = value.indexOf('{'); open >= 0; open = value.indexOf('{', open + 1)) {
            if (value.startsWith("{{", open)) {
                open++;
                continue;
            }
            int close = value.indexOf('}', open);
            if (close < 0) {
                return;
            }
            found.add(new Found(file, "{}", value.substring(open + 1, close)));
            open = close;
        }
    }
}
