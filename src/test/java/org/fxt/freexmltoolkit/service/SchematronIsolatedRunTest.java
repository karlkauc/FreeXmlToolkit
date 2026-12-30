package org.fxt.freexmltoolkit.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** A Schematron nobody has approved sees the document and nothing else. */
class SchematronIsolatedRunTest {

    private static final String XML = "<r><n>1</n><n>5</n></r>";

    @TempDir
    Path temp;

    @BeforeAll
    static void services() {
        org.fxt.freexmltoolkit.di.ServiceRegistry.initialize();
    }

    private static SchematronServiceImpl.IsolatedRun run(String rule) {
        return SchematronServiceImpl.runIsolated(XML, "<sch:schema xmlns:sch=\"http://purl.oclc.org/dsdl/schematron\" "
                + "queryBinding=\"xslt2\"><sch:pattern>" + rule + "</sch:pattern></sch:schema>");
    }

    private static String rule(String context, String test) {
        return "<sch:rule context=\"" + context + "\"><sch:assert test=\"" + test + "\">too big: <sch:value-of select=\".\"/>"
                + "</sch:assert></sch:rule>";
    }

    @Test
    void findingsAndFiredRulesAreReported() {
        var run = run(rule("n", ". &lt; 3"));
        assertTrue(run.ran(), run.notRunReason());
        assertEquals(2, run.firedRules());
        assertEquals(1, run.findings().size());
        assertEquals("too big: 5", run.findings().getFirst().message());
        assertEquals(0, run(rule("nothing", "false()")).firedRules());
    }

    @Test
    void whatDoesNotCompileSaysWhy() {
        var run = run(rule("n", "$unknown"));
        assertFalse(run.ran());
        assertTrue(run.notRunReason().contains("unknown"), run.notRunReason());
        assertFalse(SchematronServiceImpl.runIsolated("<r>", "<x/>").ran());
    }

    @Test
    void otherFilesAreNotRead() throws IOException {
        Files.writeString(temp.resolve("other.xml"), "<other>MARKER</other>");
        Files.writeString(temp.resolve("other.txt"), "MARKER");
        String base = temp.toUri().toString();
        for (String expression : new String[] {"doc('" + base + "other.xml')", "document('" + base + "other.xml')",
            "unparsed-text('" + base + "other.txt')", "collection('" + base + "?select=*.xml')",
            "json-doc('" + base + "other.txt')"}) {
            // the assertion passes when the file can be read, and the message would show it
            var run = run("<sch:let name=\"o\" value=\"string(" + expression + ")\"/>" + rule("n", "$o = ''")
                    .replace("select=\".\"", "select=\"$o\""));
            assertFalse(run.ran(), expression + " → " + run);
            assertFalse(String.valueOf(run).contains("MARKER"), expression);
        }
        var exists = run(rule("n", "doc-available('" + base + "other.xml') or unparsed-text-available('" + base
                + "other.txt')"));
        assertTrue(!exists.ran() || exists.findings().size() == 2, "not even whether a file exists: " + exists);
    }

    @Test
    void theEnvironmentAndJavaPropertiesAreNotRead() {
        for (String expression : new String[] {"environment-variable('PATH')", "system-property('user.home')",
            "string-join(available-environment-variables())"}) {
            var run = run(rule("n", "string(" + expression + ") = ''"));
            assertTrue(!run.ran() || run.findings().isEmpty(), expression + " → " + run);
        }
    }

    @Test
    void aStaticExpressionReadsNothingEither() throws IOException {
        String uri = Files.writeString(temp.resolve("other.xml"), "<other>MARKER</other>").toUri().toString();
        var run = SchematronServiceImpl.runIsolated(XML, "<sch:schema xmlns:sch=\"http://purl.oclc.org/dsdl/schematron\" "
                + "queryBinding=\"xslt3\"><xsl:function xmlns:xsl=\"http://www.w3.org/1999/XSL/Transform\" xmlns:f=\"f\" "
                + "name=\"f:x\" use-when=\"error(QName('', 'E'), string(doc('" + uri + "')))\"><xsl:sequence select=\"1\"/>"
                + "</xsl:function><sch:pattern>" + rule("n", "true()") + "</sch:pattern></sch:schema>");
        assertTrue(SaxonResourceAccess.isNotRead(run.notRunReason()), String.valueOf(run));
        assertFalse(String.valueOf(run).contains("MARKER"), String.valueOf(run));
    }
}
