package org.fxt.freexmltoolkit.service;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;

import org.fxt.freexmltoolkit.service.telemetry.QueryFailure;
import org.fxt.freexmltoolkit.service.telemetry.TelemetryEvent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * A file that is no ISO Schematron is rejected before compiling, with a message that names the problem
 * (telemetry 3.7.0: a Schematron 1.5 file failed inside SchXslt with {@code HIERARCHY_REQUEST_ERR}, the
 * user only read "may not be valid XML"), and counts as the user's input, not as an application error.
 */
class SchematronRootCheckTest {

    private static final String XML = "<order><id>1</id></order>";
    private static final String RULES = "<sch:pattern name='p'><sch:rule context='order'>"
            + "<sch:assert test='total'>total needed</sch:assert></sch:rule></sch:pattern>";

    @TempDir
    Path dir;

    @Test
    void aSchematron15FileIsNamedAsSuch() throws Exception {
        Path sch = write("legacy.sch", "<sch:schema xmlns:sch='http://www.ascc.net/xml/schematron'>"
                + RULES + "</sch:schema>");
        NotIsoSchematronException e = assertThrows(NotIsoSchematronException.class,
                () -> new SchematronServiceImpl().validateXmlWithSvrl(XML, sch.toFile()));
        assertTrue(e.getMessage().contains("Schematron 1.5"), e.getMessage());
        assertTrue(e.getMessage().contains("http://purl.oclc.org/dsdl/schematron"), e.getMessage());
        assertTrue(e.getMessage().contains("legacy.sch"), e.getMessage());
        assertFalse(e.getMessage().contains("HIERARCHY_REQUEST_ERR"), e.getMessage());
    }

    @Test
    void anotherRootNamesTheRootAndItsNamespace() throws Exception {
        Path noNamespace = write("plain.sch", "<schema><pattern><rule context='order'>"
                + "<assert test='id'>id</assert></rule></pattern></schema>");
        NotIsoSchematronException e = assertThrows(NotIsoSchematronException.class,
                () -> new SchematronServiceImpl().validateXmlWithSvrl(XML, noNamespace.toFile()));
        assertTrue(e.getMessage().contains("<schema>") && e.getMessage().contains("no namespace"), e.getMessage());

        Path xsd = write("order.xsd", "<xs:schema xmlns:xs='http://www.w3.org/2001/XMLSchema'>"
                + "<xs:element name='order'/></xs:schema>");
        e = assertThrows(NotIsoSchematronException.class,
                () -> new SchematronServiceImpl().validateXmlWithSvrl(XML, xsd.toFile()));
        assertTrue(e.getMessage().contains("http://www.w3.org/2001/XMLSchema"), e.getMessage());
    }

    @Test
    void countsAsTheUsersInput() throws Exception {
        Path sch = write("legacy.sch", "<sch:schema xmlns:sch='http://www.ascc.net/xml/schematron'>"
                + RULES + "</sch:schema>");
        Exception e = assertThrows(SchematronLoadException.class,
                () -> new SchematronServiceImpl().validateXmlWithSvrl(XML, sch.toFile()));
        assertEquals(TelemetryEvent.Status.INVALID_INPUT, QueryFailure.classify(e).status());
    }

    @Test
    void theNamespaceChangeTheMessageSuggestsIsEnough() throws Exception {
        // the 1.5 rules above (pattern/@name) compile once the namespace is ISO
        Path sch = write("converted.sch", "<sch:schema xmlns:sch='http://purl.oclc.org/dsdl/schematron'>"
                + RULES + "</sch:schema>");
        var report = new SchematronServiceImpl().validateXmlWithSvrl(XML, sch.toFile());
        assertEquals(1, report.errors().size());
        assertEquals("total needed", report.errors().get(0).message().trim());
    }

    @Test
    void aFileThatIsNoXmlIsLeftToTheCompiler() throws Exception {
        Path broken = write("broken.sch", "This is not XML");
        Exception e = assertThrows(SchematronLoadException.class,
                () -> new SchematronServiceImpl().validateXmlWithSvrl(XML, broken.toFile()));
        assertFalse(e instanceof NotIsoSchematronException);
    }

    private Path write(String name, String content) throws Exception {
        Path p = dir.resolve(name);
        Files.writeString(p, content);
        return p;
    }
}
