package org.fxt.freexmltoolkit.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The checks of stylesheets and Schematrons say whether they ran, and find what only a compiler finds. */
class CodeChecksTest {

    private static final String XSLT = """
            <xsl:stylesheet version="3.0" xmlns:xsl="http://www.w3.org/1999/XSL/Transform">
              %s
              <xsl:template match="/"><xsl:value-of select="%s"/></xsl:template>
            </xsl:stylesheet>""";

    private static final String SCH = """
            <sch:schema xmlns:sch="http://purl.oclc.org/dsdl/schematron" queryBinding="xslt2">
              %s
              <sch:pattern><sch:rule context="n"><sch:assert test="%s">wrong</sch:assert></sch:rule></sch:pattern>
            </sch:schema>""";

    @TempDir
    Path temp;

    private static XsltTransformationEngine.StylesheetCheck check(String declarations, String select) {
        return XsltTransformationEngine.getInstance().checkStylesheetResult(XSLT.formatted(declarations, select), null,
                null);
    }

    @Test
    void aCheckedStylesheetWithoutErrorsRan() {
        assertTrue(check("", "1").ran());
        assertEquals(List.of(), check("", "1").diagnostics());
    }

    @Test
    void anErrorIsReportedByACheckThatRan() {
        var result = check("", "$undef");
        assertTrue(result.ran());
        assertEquals("XPST0008", result.diagnostics().getFirst().code());
    }

    @Test
    void aStylesheetThatReadsAFileWhileCompilingWasNotChecked() {
        var result = check("<xsl:variable name=\"d\" static=\"yes\" select=\"doc('x.xml')\"/>", "$undef");
        assertFalse(result.ran(), "the undeclared variable is not reported, so no finding must not mean no error");
        assertEquals(List.of(), result.diagnostics());
    }

    @Test
    void theCompilerFindsWhatTheEditorCheckMisses() {
        assertEquals(Optional.empty(), compileError(SCH.formatted("", "1 = 1"), null));
        assertTrue(compileError(SCH.formatted("", "$y = 1"), null).orElseThrow().contains("$y"));
        assertTrue(compileError(SCH.formatted("", "foo(.)"), null).orElseThrow().contains("foo"));
        assertEquals(Optional.empty(), compileError(
                SCH.formatted("<sch:let name=\"y\" value=\"1\"/>", "$y = 1"), null));
    }

    @Test
    void theTextIsCompiledInPlaceOfTheFileAndIncludesResolveNextToIt() throws IOException {
        Files.writeString(temp.resolve("lets.sch"),
                "<sch:let xmlns:sch=\"http://purl.oclc.org/dsdl/schematron\" name=\"y\" value=\"1\"/>");
        File file = Files.writeString(temp.resolve("main.sch"), "not a schema").toFile();
        List<Path> before = files();
        String text = SCH.formatted("<sch:include href=\"lets.sch\"/>", "$y = 1");
        assertEquals(Optional.empty(), compileError(text, file));
        assertTrue(compileError(text.replace("$y", "$z"), file).isPresent(), "nothing cached");
        assertEquals(before, files(), "nothing written");
        assertEquals("not a schema", Files.readString(file.toPath()));
    }

    private static Optional<String> compileError(String text, File file) {
        return SchematronServiceImpl.compileError(text, text, file);
    }

    @Test
    void compilingAProposalReadsOnlyWhatTheUsersSchemaPullsIn() throws IOException {
        Files.writeString(temp.resolve("own file.sch"),
                "<sch:let xmlns:sch=\"http://purl.oclc.org/dsdl/schematron\" name=\"y\" value=\"1\"/>");
        Files.writeString(temp.resolve("other.xml"), "<other>MARKER</other>");
        Files.writeString(temp.resolve("other.txt"), "MARKER");
        File file = temp.resolve("main.sch").toFile();
        String own = SCH.formatted("<sch:include href=\"own%20file.sch\"/>", "$y = 1");
        assertEquals(Optional.empty(), SchematronServiceImpl.compileError(own, own, file));
        String base = temp.toUri().toString();
        for (String expression : new String[] {"string(doc('" + base + "other.xml'))",
            "unparsed-text('" + base + "other.txt')", "string(collection('" + base + "?select=*.xml'))",
            "'MARKER'[environment-variable('PATH')]", "'MARKER'[system-property('user.home') != '']"}) {
            String changed = own.replace("<sch:pattern>", "<xsl:function xmlns:xsl=\"http://www.w3.org/1999/XSL/Transform\" "
                    + "xmlns:f=\"f\" name=\"f:x\" use-when=\"error(QName('', 'E'), 'got ' || " + expression
                    + ")\"><xsl:sequence select=\"1\"/></xsl:function><sch:pattern>");
            String error = SchematronServiceImpl.compileError(changed, own, file).orElseThrow();
            assertFalse(error.contains("MARKER"), expression + " → " + error);
        }
        String include = own.replace("own%20file.sch", "other.xml");
        assertTrue(SaxonResourceAccess.isNotRead(SchematronServiceImpl.compileError(include, own, file).orElseThrow()));
    }

    private List<Path> files() throws IOException {
        try (Stream<Path> files = Files.walk(temp)) {
            return files.sorted().toList();
        }
    }
}
