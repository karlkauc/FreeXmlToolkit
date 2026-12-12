package org.fxt.freexmltoolkit.service.largefile;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.BufferedWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

import javax.xml.parsers.DocumentBuilderFactory;

import org.fxt.freexmltoolkit.service.largefile.LargeRecordFilter.Condition;
import org.fxt.freexmltoolkit.service.largefile.LargeRecordFilter.Op;
import org.fxt.freexmltoolkit.service.largefile.LargeXmlStructure.Node;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Tests {@link LargeRecordFilter}: conditions, XPath per record, run with batches, extract. */
@DisplayName("LargeRecordFilter")
class LargeRecordFilterTest {

    @TempDir
    Path dir;

    /** order i: status open for even i, amount i * 1.5, date 2026-01-dd, two items priced i and 10. */
    private LargeXmlStructure orders(int count) throws Exception {
        Path file = dir.resolve("orders.xml");
        try (BufferedWriter out = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
            out.write("<?xml version=\"1.0\"?>\n<db xmlns=\"urn:o\" xmlns:x=\"urn:x\">\n <orders>\n");
            for (int i = 1; i <= count; i++) {
                out.write("  <order id=\"" + i + "\" status=\"" + (i % 2 == 0 ? "open" : "Closed") + "\" x:tag=\"t"
                        + (i % 3) + "\"><amount>" + (i * 1.5) + "</amount><date>2026-01-" + String.format("%02d", i % 28 + 1)
                        + "</date><item price=\"" + i + "\"/><item price=\"10\"/></order>\n");
            }
            out.write(" </orders>\n</db>\n");
        }
        return new LargeXmlStructure(LargeFileIndex.build(file, null, null));
    }

    private static Node ordersElement(LargeXmlStructure structure) throws Exception {
        Node root = structure.root();
        return structure.children(root, root.start(), null, 10, null, null).children().getFirst();
    }

    private static List<String> ids(LargeXmlStructure structure, Node parent, Predicate<Node> filter) throws Exception {
        List<String> ids = new ArrayList<>();
        for (Node node : LargeRecordFilter.run(structure, parent, filter, 1000, null, null, null).listed()) {
            ids.add(node.fields().get("@id"));
        }
        return ids;
    }

    @Test
    @DisplayName("conditions: text and numeric comparisons, AND and OR, case")
    void conditions() throws Exception {
        LargeXmlStructure structure = orders(30);
        Node parent = ordersElement(structure);
        assertEquals(List.of("2", "4", "6"), ids(structure, parent, LargeRecordFilter.conditions(List.of(
                new Condition("@status", Op.EQUALS, "OPEN"), new Condition("amount", Op.LESS, "10")), false, false)));
        assertEquals(List.of(), ids(structure, parent, LargeRecordFilter.conditions(List.of(
                new Condition("@status", Op.EQUALS, "OPEN")), false, true)), "match case");
        assertEquals(List.of("1", "29", "30"), ids(structure, parent, LargeRecordFilter.conditions(List.of(
                new Condition("@id", Op.EQUALS, "1.0"), new Condition("amount", Op.GREATER_OR_EQUAL, "43.5")), true, false)),
                "numbers compare by value");
        assertEquals(2, ids(structure, parent, LargeRecordFilter.conditions(List.of(
                new Condition("date", Op.GREATER, "2026-01-26")), false, false)).size(), "ISO dates sort as text");
        assertEquals(10, ids(structure, parent, LargeRecordFilter.conditions(List.of(
                new Condition("@x:tag", Op.MATCHES, "^t0$")), false, false)).size());
        assertEquals(30, ids(structure, parent, LargeRecordFilter.conditions(List.of(
                new Condition(LargeRecordFilter.FIELD_ELEMENT, Op.STARTS_WITH, "ord"),
                new Condition("missing", Op.EMPTY, "")), false, false)).size());
        assertThrows(IllegalArgumentException.class, () -> LargeRecordFilter.conditions(List.of(
                new Condition("@id", Op.MATCHES, "(")), false, false));
    }

    @Test
    @DisplayName("XPath on each record with the namespaces in scope; batches; counts")
    void xpath() throws Exception {
        LargeXmlStructure structure = orders(30);
        Node root = structure.root();
        Node parent = ordersElement(structure);
        var filter = LargeRecordFilter.xpath(structure, parent, List.of(root),
                "@status = 'open' and sum(item/@price) > 30 and @x:tag = 't0'");
        List<Node> streamed = new ArrayList<>();
        LargeRecordFilter.Result result = LargeRecordFilter.run(structure, parent, filter, 2, streamed::addAll, null, null);
        // even, i + 10 > 30 → i > 20, i % 3 == 0: 24, 30
        assertEquals(2, result.matched());
        assertEquals(30, result.scanned());
        assertEquals(List.of("24", "30"), result.listed().stream().map(n -> n.fields().get("@id")).toList());
        assertEquals(result.listed(), streamed);
        assertEquals(0, result.skipped());

        var unprefixed = LargeRecordFilter.xpath(structure, parent, List.of(root), "amount > 40");
        assertEquals(List.of("27", "28", "29", "30"), ids(structure, parent, unprefixed),
                "unprefixed names mean the default namespace");
        assertThrows(IllegalArgumentException.class,
                () -> LargeRecordFilter.xpath(structure, parent, List.of(root), "@id = = 3"));
        LargeRecordFilter.Result limited = LargeRecordFilter.run(structure, parent,
                LargeRecordFilter.xpath(structure, parent, List.of(root), "true()"), 5, null, null, null);
        assertEquals(5, limited.listed().size());
        assertEquals(30, limited.matched());
    }

    @Test
    @DisplayName("extract writes the matches as a well-formed file of the same shape")
    void extract() throws Exception {
        LargeXmlStructure structure = orders(30);
        Node root = structure.root();
        Node parent = ordersElement(structure);
        Path target = dir.resolve("open.xml");
        long written = LargeRecordFilter.extract(structure, parent, List.of(root), LargeRecordFilter.conditions(
                List.of(new Condition("@status", Op.EQUALS, "open")), false, true), target, null, null);
        assertEquals(15, written);
        var factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        var document = factory.newDocumentBuilder().parse(target.toFile());
        assertEquals("db", document.getDocumentElement().getLocalName());
        assertEquals("urn:o", document.getDocumentElement().getNamespaceURI());
        assertEquals(15, document.getElementsByTagNameNS("urn:o", "order").getLength());
        assertTrue(Files.readString(target).contains("<order id=\"2\" status=\"open\" x:tag=\"t2\">"), "bytes kept");

        Path csv = dir.resolve("open.csv");
        var exported = LargeRecordExport.export(structure, parent, LargeRecordExport.Format.CSV, csv,
                node -> "open".equals(node.fields().get("@status")), null, null);
        assertEquals(15, exported.rows());
    }
}
