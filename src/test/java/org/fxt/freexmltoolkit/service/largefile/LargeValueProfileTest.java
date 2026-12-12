package org.fxt.freexmltoolkit.service.largefile;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.BufferedWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import javax.xml.XMLConstants;
import javax.xml.transform.stream.StreamSource;
import javax.xml.validation.SchemaFactory;

import org.fxt.freexmltoolkit.service.largefile.LargeValueProfile.Kind;
import org.fxt.freexmltoolkit.service.largefile.LargeXmlStatistics.PathStats;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Tests value profiles, the profiled statistics and the schema written from them. */
@DisplayName("Large file: value profile and XSD from statistics")
class LargeValueProfileTest {

    @TempDir
    Path dir;

    @Test
    @DisplayName("kinds, min/max, lengths, empties; exact top values while few, an estimate beyond")
    void profile() {
        LargeValueProfile ints = new LargeValueProfile();
        for (String v : List.of("10", "9", "-3", "", "100")) {
            ints.add(v);
        }
        LargeValueProfile.Profile p = ints.snapshot();
        assertEquals(5, p.count());
        assertEquals(1, p.empty());
        assertEquals(Kind.INTEGER, p.kind());
        assertEquals("-3", p.min());
        assertEquals("100", p.max(), "numbers by value");
        assertEquals(1, p.minLength());
        assertEquals(3, p.maxLength());
        assertTrue(p.distinctExact());
        assertEquals(4, p.distinct());

        LargeValueProfile mixed = new LargeValueProfile();
        for (String v : List.of("1", "2.5", "3")) {
            mixed.add(v);
        }
        assertEquals(Kind.DECIMAL, mixed.snapshot().kind());
        mixed.add("abc");
        assertEquals(Kind.STRING, mixed.snapshot().kind());
        assertEquals(Kind.DATE, LargeValueProfile.classify("2026-12-12"));
        assertEquals(Kind.DATE_TIME, LargeValueProfile.classify("2026-12-12T10:00:00.5+01:00"));
        assertEquals(Kind.TIME, LargeValueProfile.classify("10:00:00"));
        assertEquals(Kind.BOOLEAN, LargeValueProfile.classify("true"));

        LargeValueProfile many = new LargeValueProfile();
        for (int i = 0; i < 100_000; i++) {
            many.add("v" + (i % 50_000));
            if (i % 10 == 0) {
                many.add("hot");
            }
        }
        LargeValueProfile.Profile big = many.snapshot();
        assertFalse(big.distinctExact());
        assertTrue(Math.abs(big.distinct() - 50_001) < 50_001 * 0.06, "estimate " + big.distinct());
        assertEquals("hot", big.top().getFirst().value(), "the frequent value stays on top");
        assertTrue(big.top().getFirst().count() >= 10_000);
    }

    private Path sample() throws Exception {
        Path file = dir.resolve("data.xml");
        try (BufferedWriter out = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
            out.write("<?xml version=\"1.0\"?>\n<shop xmlns=\"urn:shop\" xmlns:x=\"urn:x\" version=\"2\">\n");
            for (int i = 1; i <= 300; i++) {
                out.write("  <order id=\"" + i + "\" status=\"" + List.of("open", "paid", "sent").get(i % 3) + "\""
                        + (i % 2 == 0 ? " note=\"n" + i + "\"" : "") + " x:flag=\"y\">\n");
                out.write("    <date>2026-01-" + String.format("%02d", i % 28 + 1) + "</date>\n");
                out.write("    <total currency=\"EUR\">" + (i * 1.25) + "</total>\n");
                for (int k = 0; k < i % 4; k++) {
                    out.write("    <item sku=\"S" + k + "\">" + (k + 1) + "</item>\n");
                }
                out.write("    <comment>" + (i % 5 == 0 ? "" : "text " + i) + "</comment>\n");
                out.write("    <paid>" + (i % 2 == 0) + "</paid>\n");
                if (i % 7 == 0) {
                    out.write("    <x:extra>foreign</x:extra>\n");
                }
                out.write("  </order>\n");
            }
            out.write("  <info>Mixed <b>bold</b> text</info>\n");
            out.write("</shop>\n");
        }
        return file;
    }

    @Test
    @DisplayName("the statistics profile leaf texts and attributes and note the children's order")
    void statistics() throws Exception {
        try (LargeFileIndex index = LargeFileIndex.build(sample(), null, null)) {
            LargeXmlStatistics.Result result = LargeXmlStatistics.scan(new LargeXmlStructure(index), null, null);
            PathStats order = path(result, "/shop/order");
            assertTrue(order.ordered());
            assertNull(order.values(), "has children: no text profile");
            assertEquals(300, order.attributeValues().get("id").count());
            assertEquals(Kind.INTEGER, order.attributeValues().get("id").kind());
            assertEquals(3, order.attributeValues().get("status").distinct());
            assertEquals(150, order.attributeValues().get("note").count());
            PathStats total = path(result, "/shop/total");
            assertEquals(Kind.DECIMAL, total.values().kind());
            assertEquals("1.25", total.values().min());
            assertEquals("375.0", total.values().max());
            assertEquals(60, path(result, "/shop/order/comment").values().empty());
            assertEquals(Kind.DATE, path(result, "/shop/order/date").values().kind());

            LargeXmlStatistics.Result plain = LargeXmlStatistics.scan(new LargeXmlStructure(index), false, null, null);
            assertNull(path(plain, "/shop/order/date").values());
        }
    }

    private static PathStats path(LargeXmlStatistics.Result result, String path) {
        String withNames = path.replace("/shop/total", "/shop/order/total");
        return result.paths().stream().filter(p -> p.path().equals(withNames)).findFirst().orElseThrow(() ->
                new AssertionError(withNames + " not in " + result.paths().stream().map(PathStats::path).toList()));
    }

    @Test
    @DisplayName("the schema written from the statistics validates the file")
    void schemaValidatesTheFile() throws Exception {
        Path file = sample();
        String xsd;
        try (LargeFileIndex index = LargeFileIndex.build(file, null, null)) {
            xsd = LargeXsdInference.generate(LargeXmlStatistics.scan(new LargeXmlStructure(index), null, null), "urn:shop");
        }
        assertTrue(xsd.contains("targetNamespace=\"urn:shop\""), xsd);
        assertTrue(xsd.contains("<xs:attribute name=\"id\" type=\"xs:integer\" use=\"required\"/>"), xsd);
        assertTrue(xsd.contains("<xs:attribute name=\"note\" type=\"xs:string\"/>"), xsd);
        assertTrue(xsd.contains("<xs:enumeration value=\"paid\"/>"), xsd);
        assertTrue(xsd.contains("<xs:element name=\"date\" type=\"xs:date\"/>"), xsd);
        assertTrue(xsd.contains("<xs:element name=\"paid\" type=\"xs:boolean\"/>"), xsd);
        assertTrue(xsd.contains("<xs:element name=\"item\" minOccurs=\"0\" maxOccurs=\"unbounded\">"), xsd);
        assertTrue(xsd.contains("mixed=\"true\""), xsd);
        assertTrue(xsd.contains("<xs:any namespace=\"##other\""), xsd);
        Path schema = dir.resolve("data.xsd");
        Files.writeString(schema, xsd);
        var factory = SchemaFactory.newInstance(XMLConstants.W3C_XML_SCHEMA_NS_URI);
        factory.newSchema(schema.toFile()).newValidator().validate(new StreamSource(file.toFile()));
    }
}
