package org.fxt.freexmltoolkit.service;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.fxt.freexmltoolkit.controls.shell.editor.DocumentationOptions;
import org.fxt.freexmltoolkit.controls.shell.editor.DocumentationRunner;
import org.fxt.freexmltoolkit.domain.XsdExtendedElement;
import org.fxt.freexmltoolkit.service.XsdDocumentationService.ElementScope;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Documentation with one entry per declaration, for schemas whose components contain each other. */
class DocumentationByDeclarationTest {

    private static final String HEAD = "<xs:schema xmlns:xs=\"http://www.w3.org/2001/XMLSchema\">";

    /** A person has an address, an address a contact person: name is declared once and used on many paths. */
    private static final String MUTUAL = HEAD + """
              <xs:element name="order">
                <xs:complexType><xs:sequence>
                  <xs:element name="buyer" type="Person"/>
                  <xs:element name="seller" type="Person" minOccurs="0"/>
                  <xs:element ref="note" minOccurs="0" maxOccurs="unbounded"/>
                  <xs:element name="deliverTo" type="Address"/>
                </xs:sequence></xs:complexType>
                <xs:key name="cityKey"><xs:selector xpath=".//address"/><xs:field xpath="city"/></xs:key>
              </xs:element>
              <xs:element name="note" type="xs:string">
                <xs:annotation><xs:appinfo source="@see">{@link /order/seller/address/contact/address/city}</xs:appinfo></xs:annotation>
              </xs:element>
              <xs:complexType name="Person"><xs:sequence>
                <xs:element name="name" type="xs:string"/>
                <xs:element name="address" type="Address" minOccurs="0"/>
                <xs:element ref="note"/>
              </xs:sequence><xs:attribute name="id" type="xs:string" use="required"/></xs:complexType>
              <xs:complexType name="Address"><xs:sequence>
                <xs:element name="city" type="xs:string"/>
                <xs:element name="contact" type="Person" minOccurs="0"/>
              </xs:sequence></xs:complexType>
            </xs:schema>""";

    private static Path write(Path dir, String text) throws Exception {
        return Files.writeString(dir.resolve("schema.xsd"), text);
    }

    private static XsdDocumentationService service(Path xsd, ElementScope scope) throws Exception {
        XsdDocumentationService service = new XsdDocumentationService();
        service.setXsdFilePath(xsd.toString());
        service.setElementScope(scope);
        service.processForDocumentation(XsdDocumentationService.MarkdownMode.OFF);
        return service;
    }

    /** Ten types that each contain all others: millions of paths, 111 declarations. */
    private static String entangled() {
        StringBuilder xsd = new StringBuilder(HEAD + "<xs:element name=\"root\" type=\"T0\"/>");
        for (int type = 0; type < 10; type++) {
            xsd.append("<xs:complexType name=\"T").append(type).append("\"><xs:sequence>");
            for (int child = 0; child < 10; child++) {
                xsd.append("<xs:element name=\"e").append(child).append("\" type=\"T").append(child)
                        .append("\" minOccurs=\"0\"/>");
            }
            xsd.append("</xs:sequence></xs:complexType>");
        }
        return xsd.append("</xs:schema>").toString();
    }

    @Test
    void everyDeclarationHasOneEntry(@TempDir Path dir) throws Exception {
        var data = service(write(dir, MUTUAL), ElementScope.DECLARATIONS).xsdDocumentationData;
        List<String> names = data.getDocumentedElements().stream()
                .filter(element -> !"(container)".equals(element.getElementType()))
                .map(XsdExtendedElement::getElementName).sorted().toList();
        assertEquals(List.of("@id", "address", "buyer", "city", "contact", "deliverTo", "name", "note", "order", "seller"), names);

        XsdExtendedElement note = data.getExtendedXsdElementMap().get("/note");
        assertEquals(4, note.getOtherPlaces().size(), "order, buyer, seller, contact");
        assertTrue(note.getOtherPlaces().stream().allMatch(place -> place.getPageName().equals(note.getPageName())));
        assertTrue(note.getOtherPlaces().stream().allMatch(place -> place.getChildren().isEmpty()));
    }

    @Test
    void automaticSwitchesOnlyWhenThereAreTooManyPaths(@TempDir Path dir) throws Exception {
        assertFalse(service(write(dir, MUTUAL), ElementScope.AUTOMATIC).xsdDocumentationData.isDocumentedByDeclaration());
        var data = service(write(dir, entangled()), ElementScope.AUTOMATIC).xsdDocumentationData;
        assertTrue(data.isDocumentedByDeclaration());
        assertEquals(101, data.getDocumentedElements().stream()
                .filter(element -> !"(container)".equals(element.getElementType())).count(), "root and 10 x 10 elements");
        assertThrows(SchemaTooLargeException.class, () -> {
            var full = XsdDocumentationService.memoryNearlyFull;
            XsdDocumentationService.memoryNearlyFull = () -> true;
            try {
                service(dir.resolve("schema.xsd"), ElementScope.EVERY_PATH);
            } finally {
                XsdDocumentationService.memoryNearlyFull = full;
            }
        });
    }

    @Test
    void elementsOfIncludedFilesAreDocumented(@TempDir Path dir) throws Exception {
        write(dir, MUTUAL);
        Path main = Files.writeString(dir.resolve("main.xsd"), HEAD + "<xs:include schemaLocation=\"schema.xsd\"/></xs:schema>");
        for (ElementScope scope : ElementScope.values()) {
            assertTrue(service(main, scope).xsdDocumentationData.getExtendedXsdElementMap().containsKey("/order"), scope.name());
            Path site = dir.resolve(scope.name());
            DocumentationRunner.generate(main.toFile(), site.toFile(), new DocumentationOptions().elementScope(scope), null);
            assertTrue(Files.isRegularFile(site.resolve("index.html")), "the start page, " + scope);
            assertEquals(new TreeSet<String>(), deadLinks(site), scope.name());
        }
    }

    @Test
    void theHtmlSiteHasNoDeadLinksAndListsThePlaces(@TempDir Path dir) throws Exception {
        for (String schema : List.of(MUTUAL, entangled())) {
            Path out = dir.resolve("site" + schema.length());
            DocumentationRunner.generate(write(dir, schema).toFile(), out.toFile(),
                    new DocumentationOptions().elementScope(ElementScope.DECLARATIONS).constraintTargets(true), null);
            assertEquals(new TreeSet<String>(), deadLinks(out));
        }
        Path details = dir.resolve("site" + MUTUAL.length()).resolve("details");
        String note = page(details, "note_");
        assertTrue(note.contains("id=\"used-in\""));
        assertTrue(note.contains("/order/buyer") && note.contains("/order/seller"), "the elements it is used in");
        assertTrue(note.matches("(?s).*used-in.*>0\\.\\.\\*<.*") && note.matches("(?s).*used-in.*>1<.*"),
                "each place with its own cardinality");
        String city = page(details, "city_");
        assertTrue(note.replace('"', '\'').contains(cityLink(details)), "a link below a repeated place leads to the declaration");
        assertTrue(city.contains("cityKey"), "the key whose field is the city");
    }

    private static String cityLink(Path details) throws Exception {
        try (Stream<Path> files = Files.list(details)) {
            return "href='" + files.map(file -> file.getFileName().toString()).filter(name -> name.startsWith("city_"))
                    .findFirst().orElseThrow() + "'";
        }
    }

    @Test
    void pdfAndWordAreBuiltFromTheDeclarations(@TempDir Path dir) throws Exception {
        Path xsd = write(dir, MUTUAL);
        Path pdf = dir.resolve("doc.pdf");
        Path docx = dir.resolve("doc.docx");
        for (Path target : List.of(pdf, docx)) {
            boolean byDeclaration = DocumentationRunner.generate(xsd.toFile(), target.toFile(), new DocumentationOptions()
                    .format(target == pdf ? DocumentationOptions.Format.PDF : DocumentationOptions.Format.DOCX)
                    .elementScope(ElementScope.DECLARATIONS), null);
            assertTrue(byDeclaration);
        }
        assertTrue(Files.size(pdf) > 1000);
        try (var in = Files.newInputStream(docx); XWPFDocument document = new XWPFDocument(in)) {
            List<String> rows = new ArrayList<>();
            document.getTables().stream().filter(table -> "Element Path".equals(table.getRow(0).getCell(0).getText()))
                    .forEach(table -> table.getRows().forEach(row -> rows.add(row.getCell(0).getText() + " " + row.getCell(2).getText())));
            assertEquals(11, rows.size(), "a header and one row per declaration: " + rows);
            assertTrue(rows.contains("/note 1 / 0..*"), rows.toString());
        }
    }

    private static String page(Path details, String prefix) throws Exception {
        try (Stream<Path> files = Files.list(details)) {
            List<Path> pages = files.filter(file -> file.getFileName().toString().startsWith(prefix)).toList();
            assertEquals(1, pages.size(), "one page per declaration: " + pages);
            return Files.readString(pages.getFirst());
        }
    }

    private static TreeSet<String> deadLinks(Path site) throws Exception {
        Pattern link = Pattern.compile("href=[\"']([^\"'#$]+)[^\"'$]*[\"']");
        TreeSet<String> dead = new TreeSet<>();
        try (Stream<Path> files = Files.walk(site)) {
            for (Path file : files.filter(f -> f.toString().endsWith(".html")).toList()) {
                Matcher matcher = link.matcher(Files.readString(file));
                while (matcher.find()) {
                    String target = java.net.URLDecoder.decode(matcher.group(1), StandardCharsets.UTF_8);
                    if (!target.matches("(https?|data|mailto|javascript):.*") && !Files.exists(file.resolveSibling(target))) {
                        dead.add(file.getFileName() + " -> " + target);
                    }
                }
            }
        }
        return dead;
    }
}
