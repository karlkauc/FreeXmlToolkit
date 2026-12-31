package org.fxt.freexmltoolkit.service.xslt.blocks;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.StringReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.stream.Stream;

import javax.xml.parsers.SAXParserFactory;

import org.fxt.freexmltoolkit.controls.shared.utilities.XmlElementAtCaret;
import org.fxt.freexmltoolkit.service.xslt.blocks.XsltBlock.Attr;
import org.fxt.freexmltoolkit.service.xslt.blocks.XsltBlock.Range;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.xml.sax.Attributes;
import org.xml.sax.InputSource;
import org.xml.sax.helpers.DefaultHandler;

/** The parser on every stylesheet the application ships. */
class XsltBlockParserExamplesTest {

    static Stream<Path> stylesheets() throws IOException {
        List<Path> files = new ArrayList<>();
        for (String folder : List.of("release/examples", "src/main/resources")) {
            try (Stream<Path> all = Files.walk(Path.of(folder))) {
                all.filter(p -> p.toString().matches(".*\\.xslt?") && !p.toString().contains("node_modules"))
                        .sorted().forEach(files::add);
            }
        }
        assertTrue(files.size() >= 50, "found only " + files.size());
        return files.stream();
    }

    @ParameterizedTest
    @MethodSource("stylesheets")
    void blocksCoverTheSource(Path file) throws IOException {
        XsltBlockTree tree = parse(file);
        String text = tree.text();
        assertEquals("xsl", tree.xsltPrefix());
        visit(tree.root(), block -> {
            Range range = block.range();
            String source = range.of(text);
            if (block.kind() != BlockKind.TEXT || block.isElement()) {
                assertTrue(source.startsWith("<") && source.endsWith(">"), source);
            }
            assertEquals(text.substring(0, block.isElement() ? range.start() : block.content().start()).split("\n", -1).length,
                    block.kind() == BlockKind.COMMENT || block.name().equals(XsltBlock.PI_NAME)
                            ? block.line() + text.substring(range.start(), block.content().start()).split("\n", -1).length - 1
                            : block.line(), source);
            int from = block.content().start();
            for (XsltBlock child : block.children()) {
                assertTrue(child.range().start() >= from, "children do not overlap");
                assertTrue(child.range().end() <= block.content().end(), "children lie inside the content");
                from = child.range().end();
            }
            for (Attr attribute : block.attributes()) {
                Range value = attribute.valueRange();
                assertEquals(attribute.name(), attribute.nameRange().of(text));
                assertEquals(attribute.quote(), text.charAt(value.start() - 1));
                assertEquals(attribute.quote(), text.charAt(value.end()));
            }
        });
    }

    /** An independent parser finds the same elements with the same attribute values. */
    @ParameterizedTest
    @MethodSource("stylesheets")
    void sameElementsAsAnXmlParser(Path file) throws Exception {
        XsltBlockTree tree = parse(file);
        List<String> blocks = new ArrayList<>();
        List<Range> code = new ArrayList<>();
        visit(tree.root(), block -> {
            if (block.isElement()) {
                StringBuilder element = new StringBuilder(block.name());
                block.attributes().forEach(a -> element.append(' ').append(a.name()).append('=')
                        .append(spaces(a.value())));
                blocks.add(element.toString());
                if (block.kind() == BlockKind.CODE) {
                    code.add(block.range());
                }
            }
        });
        List<String> expected = new ArrayList<>();
        SAXParserFactory factory = SAXParserFactory.newInstance();
        factory.newSAXParser().parse(new InputSource(new StringReader(tree.text())), new DefaultHandler() {
            private int codeDepth;

            @Override
            public void startElement(String uri, String localName, String qName, Attributes attributes) {
                if (codeDepth > 0) {
                    codeDepth++;
                    return;
                }
                StringBuilder element = new StringBuilder(qName);
                for (int i = 0; i < attributes.getLength(); i++) {
                    element.append(' ').append(attributes.getQName(i)).append('=').append(spaces(attributes.getValue(i)));
                }
                expected.add(element.toString());
                // the content of a code block has no blocks
                if (qName.startsWith("xsl:") && isCode(qName, attributes)) {
                    codeDepth = 1;
                }
            }

            @Override
            public void endElement(String uri, String localName, String qName) {
                if (codeDepth > 0) {
                    codeDepth--;
                }
            }

            private boolean isCode(String qName, Attributes attributes) {
                return XsltBlockParser.parse("<" + qName + " xmlns:xsl=\"http://www.w3.org/1999/XSL/Transform\""
                        + (attributes.getValue("select") != null ? " select=\"a\"" : "") + "> </" + qName + ">")
                        .root().kind() == BlockKind.CODE;
            }
        });
        assertEquals(expected, blocks);
    }

    /** An XML parser turns written line breaks into spaces and keeps those of references; the blocks keep both. */
    private static String spaces(String value) {
        return value.replace("\r\n", " ").replaceAll("[\r\n\t]", " ");
    }

    /** The path is the one the other views use, so the place survives a switch of the view. */
    @ParameterizedTest
    @MethodSource("stylesheets")
    void indexPathsAreThoseOfTheEditor(Path file) throws IOException {
        XsltBlockTree tree = parse(file);
        List<XsltBlock> elements = new ArrayList<>();
        visit(tree.root(), block -> {
            if (block.isElement()) {
                elements.add(block);
            }
        });
        int step = Math.max(1, elements.size() / 25); // each comparison scans the whole text
        for (int i = 0; i < elements.size(); i += step) {
            XsltBlock block = elements.get(i);
            assertEquals(XmlElementAtCaret.pathAt(tree.text(), block.range().start() + 1), tree.indexPath(block));
            assertEquals(block, tree.blockAt(block.range().start()).orElseThrow());
        }
    }

    private static XsltBlockTree parse(Path file) throws IOException {
        XsltBlockTree tree = XsltBlockParser.parse(Files.readString(file));
        assertNull(tree.error(), () -> file + ": " + tree.error());
        return tree;
    }

    private static void visit(XsltBlock block, Consumer<XsltBlock> visitor) {
        visitor.accept(block);
        block.children().forEach(child -> visit(child, visitor));
    }
}
