package org.fxt.freexmltoolkit.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.io.IOException;
import java.io.StringReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import javax.xml.XMLConstants;
import javax.xml.transform.stream.StreamSource;
import javax.xml.validation.Schema;
import javax.xml.validation.SchemaFactory;
import javax.xml.validation.Validator;

import org.fxt.freexmltoolkit.service.SaxonXmlValidationService;
import org.fxt.freexmltoolkit.service.XercesXmlValidationService;
import org.fxt.freexmltoolkit.service.XmlValidationService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.xml.sax.SAXParseException;
import org.xml.sax.helpers.DefaultHandler;

/** Validating a document must not read the files its external entities and DTDs name. */
class ValidatorCreationGuardTest {

    private static final String XSD = """
            <xs:schema xmlns:xs="http://www.w3.org/2001/XMLSchema">
              <xs:element name="r"><xs:simpleType><xs:restriction base="xs:string">
                <xs:enumeration value="ok"/></xs:restriction></xs:simpleType></xs:element>
            </xs:schema>
            """;

    @TempDir
    Path dir;

    @Test
    void validatorsAreCreatedInOnePlace() throws IOException {
        List<String> offenders = new ArrayList<>();
        try (Stream<Path> files = Files.walk(Path.of("src/main/java"))) {
            for (Path file : files.filter(f -> f.toString().endsWith(".java")).toList()) {
                if (file.getFileName().toString().equals("SecureXmlFactory.java")) {
                    continue;
                }
                List<String> lines = Files.readAllLines(file);
                for (int i = 0; i < lines.size(); i++) {
                    if (lines.get(i).matches(".*\\.newValidator(Handler)?\\(\\).*")) {
                        offenders.add(file + ":" + (i + 1));
                    }
                }
            }
        }
        assertEquals(List.of(), offenders, "use SecureXmlFactory.newValidator(schema)");
    }

    private String attack() throws IOException {
        Path secret = Files.writeString(dir.resolve("secret.txt"), "TOP-SECRET");
        return "<!DOCTYPE r [<!ENTITY s SYSTEM \"" + secret.toUri() + "\">]>\n<r>&s;</r>";
    }

    @Test
    void theServicesDoNotReportAnEntitysContent() throws Exception {
        Path xsd = Files.writeString(dir.resolve("s.xsd"), XSD);
        for (XmlValidationService service : List.of(new XercesXmlValidationService(), new SaxonXmlValidationService())) {
            List<SAXParseException> problems = service.validateText(attack(), xsd.toFile());
            assertFalse(problems.isEmpty(), service + ": the empty value is not in the enumeration");
            assertFalse(problems.toString().contains("TOP-SECRET"), service + ": " + problems);
        }
    }

    @Test
    void anExternalDtdIsNotRead() throws Exception {
        Path dtd = Files.writeString(dir.resolve("x.dtd"), "<!ENTITY s \"TOP-SECRET\">");
        Schema schema = SchemaFactory.newInstance(XMLConstants.W3C_XML_SCHEMA_NS_URI)
                .newSchema(new StreamSource(new StringReader(XSD)));
        Validator validator = SecureXmlFactory.newValidator(schema);
        List<String> messages = new ArrayList<>();
        validator.setErrorHandler(new DefaultHandler() {
            @Override
            public void error(SAXParseException e) {
                messages.add(e.getMessage());
            }
        });
        validator.validate(new StreamSource(new StringReader("<!DOCTYPE r SYSTEM \"" + dtd.toUri() + "\"><r>ok</r>")));
        assertEquals(List.of(), messages);
    }
}
