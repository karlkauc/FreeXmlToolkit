package org.fxt.freexmltoolkit.service;

import static org.junit.jupiter.api.Assertions.*;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import javax.imageio.ImageIO;

import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.fxt.freexmltoolkit.controls.shell.editor.DocumentationOptions;
import org.fxt.freexmltoolkit.controls.shell.editor.DocumentationRunner;
import org.fxt.freexmltoolkit.service.XsdDocumentationService.ElementScope;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Components included by {@code ref} are documented with the bounds of the reference, not with those of the global
 * declaration, which has none. Also: diagrams for Word have no drop shadows.
 */
class ReferenceOccurrenceDocTest {

    private static final String XSD = """
            <xs:schema xmlns:xs="http://www.w3.org/2001/XMLSchema">
              <xs:element name="order"><xs:complexType>
                <xs:sequence>
                  <xs:element ref="note" minOccurs="0" maxOccurs="7"/>
                  <xs:element name="own" type="xs:string" minOccurs="2" maxOccurs="3"/>
                </xs:sequence>
                <xs:attribute ref="code" use="required"/>
              </xs:complexType></xs:element>
              <xs:element name="note" type="xs:string"/>
              <xs:attribute name="code" type="xs:string"/>
            </xs:schema>""";

    private static XsdDocumentationService service(Path dir) throws Exception {
        XsdDocumentationService service = new XsdDocumentationService();
        service.setXsdFilePath(Files.writeString(dir.resolve("order.xsd"), XSD).toString());
        service.setElementScope(ElementScope.EVERY_PATH);
        service.processForDocumentation(XsdDocumentationService.MarkdownMode.OFF);
        return service;
    }

    @Test
    void htmlPagesShowTheBoundsOfTheReference(@TempDir Path dir) throws Exception {
        Path xsd = Files.writeString(dir.resolve("order.xsd"), XSD);
        Path site = dir.resolve("site");
        DocumentationRunner.generate(xsd.toFile(), site.toFile(),
                new DocumentationOptions().elementScope(ElementScope.EVERY_PATH), null);
        List<String> notes = new ArrayList<>();
        try (Stream<Path> files = Files.list(site.resolve("details"))) {
            for (Path page : files.filter(file -> file.getFileName().toString().startsWith("note_")).toList()) {
                notes.add(Files.readString(page));
            }
        }
        assertEquals(2, notes.size(), "the global element and its place in the order");
        assertEquals(1, notes.stream().filter(page -> page.matches("(?s).*>\\s*0\\.\\.7\\s*<.*")).count(),
                "only the place in the order has the bounds of the reference");
    }

    @Test
    void theHtmlServiceReadsElementAndAttributeReferences(@TempDir Path dir) throws Exception {
        var data = service(dir).xsdDocumentationData;
        XsdDocumentationHtmlService html = new XsdDocumentationHtmlService();
        html.setDocumentationData(data);
        var order = data.getExtendedXsdElementMap().values().stream()
                .filter(element -> element.getCurrentXpath().startsWith("/order/")).toList();
        assertEquals(List.of("0..7"), order.stream().filter(e -> "note".equals(e.getElementName())).map(html::getCardinality).toList());
        assertEquals(List.of("2..3"), order.stream().filter(e -> "own".equals(e.getElementName())).map(html::getCardinality).toList());
        assertEquals(List.of("1"), order.stream().filter(e -> "@code".equals(e.getElementName())).map(html::getCardinality).toList());
        assertEquals("1", html.getCardinality(data.getExtendedXsdElementMap().get("/note")));
    }

    @Test
    void theOverviewDiagramShowsTheBoundsOfTheReference(@TempDir Path dir) throws Exception {
        XsdDocumentationSvgService svg = new XsdDocumentationSvgService();
        svg.setDocumentationData(service(dir).xsdDocumentationData);
        assertTrue(svg.printOverviewSvg().contains("0..7"));
    }

    @Test
    void theDataDictionaryShowsTheBoundsOfTheReference(@TempDir Path dir) throws Exception {
        XsdDocumentationService service = service(dir);
        var data = service.xsdDocumentationData;
        XsdDocumentationHtmlService html = new XsdDocumentationHtmlService();
        html.setDocumentationData(data);
        html.setXsdDocumentationService(service);
        Path file = dir.resolve("dictionary.xlsx");
        new DataDictionaryExcelExporter(data, html)
                .exportToExcel(file.toFile(), new ArrayList<>(data.getDocumentedElements()));
        List<String> rows = new ArrayList<>();
        try (var in = Files.newInputStream(file); XSSFWorkbook workbook = new XSSFWorkbook(in)) {
            for (Row row : workbook.getSheet("DEFAULT")) {
                rows.add(row.getCell(2) + " " + row.getCell(5) + " " + row.getCell(6) + " " + row.getCell(7));
            }
        }
        assertTrue(rows.contains("note 0 7 0..7"), rows.toString());
        assertTrue(rows.contains("note 1 1 1"), rows.toString());
    }

    @Test
    void diagramsForWordHaveNoShadow(@TempDir Path dir) throws Exception {
        var elements = service(dir).xsdDocumentationData.getExtendedXsdElementMap();
        Path png = dir.resolve("order.png");
        assertNotNull(new XsdDocumentationImageService(elements).generateImage(elements.get("/order"), png.toFile(), 2f));
        BufferedImage image = ImageIO.read(png.toFile());
        // The first column that is not white is the box's border; a shadow would put a faint grey one before it
        for (int x = 0; x < image.getWidth(); x++) {
            int darkest = 255;
            for (int y = 0; y < image.getHeight(); y++) {
                darkest = Math.min(darkest, new Color(image.getRGB(x, y)).getRed());
            }
            if (darkest < 255) {
                assertTrue(darkest < 150, "the border comes first, but column " + x + " is only " + darkest);
                return;
            }
        }
        fail("nothing was drawn");
    }
}
