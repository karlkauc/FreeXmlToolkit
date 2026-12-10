package org.fxt.freexmltoolkit.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The engine side of phases, external parameter values and the richer findings (ids, flag, role, pattern, rule,
 * diagnostics, properties).
 */
class SchematronOptionsTest {

    @TempDir
    Path dir;

    private static final String XML = "<orders><order total='-5' id='o1'/><order total='500' id='o2'/></orders>";

    private File schema(String body, String rootAttributes) throws Exception {
        File file = dir.resolve("rules.sch").toFile();
        Files.writeString(file.toPath(), """
                <sch:schema xmlns:sch="http://purl.oclc.org/dsdl/schematron" queryBinding="xslt3" %s>
                %s
                </sch:schema>""".formatted(rootAttributes, body));
        return file;
    }

    private List<SchematronService.SchematronValidationError> run(File sch, SchematronOptions options)
            throws Exception {
        return new SchematronServiceImpl().validateXmlWithSvrl(XML, sch, options).errors();
    }

    private static final String PHASED = """
            <sch:phase id="sign"><sch:active pattern="p-sign"/></sch:phase>
            <sch:phase id="size"><sch:active pattern="p-size"/></sch:phase>
            <sch:pattern id="p-sign"><sch:rule context="order"><sch:assert test="@total >= 0">negative</sch:assert></sch:rule></sch:pattern>
            <sch:pattern id="p-size"><sch:rule context="order"><sch:assert test="@total &lt; 100">large</sch:assert></sch:rule></sch:pattern>
            """;

    @Test
    void phaseSelectsItsActivePatterns() throws Exception {
        File sch = schema(PHASED, "");
        assertEquals(List.of("negative", "large"), messages(run(sch, SchematronOptions.DEFAULT)));
        assertEquals(List.of("negative"), messages(run(sch, SchematronOptions.DEFAULT.withPhase("sign"))));
        assertEquals(List.of("large"), messages(run(sch, SchematronOptions.DEFAULT.withPhase("size"))));
        assertEquals(List.of("negative", "large"), messages(run(sch, SchematronOptions.DEFAULT.withPhase("#ALL"))));
    }

    @Test
    void defaultPhaseIsUsedUnlessAnotherIsAskedFor() throws Exception {
        File sch = schema(PHASED, "defaultPhase='size'");
        assertEquals(List.of("large"), messages(run(sch, SchematronOptions.DEFAULT)));
        assertEquals(List.of("large"), messages(run(sch, SchematronOptions.DEFAULT.withPhase("#DEFAULT"))));
        assertEquals(List.of("negative"), messages(run(sch, SchematronOptions.DEFAULT.withPhase("sign"))));
        assertEquals(List.of("negative", "large"), messages(run(sch, SchematronOptions.DEFAULT.withPhase("#ALL"))));
    }

    @Test
    void anUnknownPhaseIsALoadError() throws Exception {
        File sch = schema(PHASED, "");
        SchematronLoadException e = assertThrows(SchematronLoadException.class,
                () -> run(sch, SchematronOptions.DEFAULT.withPhase("nope")));
        assertTrue(e.getMessage().contains("nope") && e.getMessage().contains("sign, size"), e.getMessage());
    }

    @Test
    void aParameterValueFromOutsideIsConvertedToItsType() throws Exception {
        File sch = schema("""
                <sch:param name="limit" value="1000" as="xs:integer"/>
                <sch:pattern><sch:rule context="order">
                  <sch:assert test="xs:integer(@total) le $limit">over <sch:value-of select="$limit"/></sch:assert>
                </sch:rule></sch:pattern>""", "xmlns:xs='http://www.w3.org/2001/XMLSchema'");
        assertEquals(List.of(), messages(run(sch, SchematronOptions.DEFAULT)));
        assertEquals(List.of("over 100"),
                messages(run(sch, SchematronOptions.DEFAULT.withParams(Map.of("limit", "100")))));
        // the compiled form for the default values is not disturbed by the run with a value
        assertEquals(List.of(), messages(run(sch, SchematronOptions.DEFAULT)));
    }

    @Test
    void findingsCarryIdsFlagRolePatternRuleDiagnosticsAndProperties() throws Exception {
        File sch = schema("""
                <sch:pattern id="money">
                  <sch:rule id="r-order" context="order">
                    <sch:assert id="a-sign" test="@total >= 0" role="sign" flag="bad"
                        diagnostics="d1 d2" properties="p1">negative</sch:assert>
                    <sch:report id="r-big" test="@total > 100" severity="info">big</sch:report>
                  </sch:rule>
                </sch:pattern>
                <sch:diagnostics>
                  <sch:diagnostic id="d1">Total is <sch:value-of select="@total"/>.</sch:diagnostic>
                  <sch:diagnostic id="d2" role="hint">Use   a credit note.</sch:diagnostic>
                </sch:diagnostics>
                <sch:properties>
                  <sch:property id="p1" role="code" scheme="internal">E<sch:value-of select="@id"/></sch:property>
                </sch:properties>""", "");
        var findings = run(sch, SchematronOptions.DEFAULT);
        assertEquals(2, findings.size());
        var failed = findings.get(0);
        assertEquals(SchematronService.Kind.ASSERT, failed.kind());
        assertEquals("a-sign", failed.assertionId());
        assertEquals("sign", failed.role());
        assertEquals("bad", failed.flag());
        assertEquals("money", failed.patternId());
        assertEquals("r-order", failed.firedRuleId());
        assertEquals("order", failed.ruleContext());
        assertEquals("@total >= 0", failed.ruleId());
        // SchXslt2 1.11 does not copy a diagnostic's @role into svrl:diagnostic-reference (known deviation,
        // see src/test/resources/schematron/conformance/SPEC-COVERAGE.md)
        assertEquals(List.of(new SchematronService.Diagnostic("d1", null, "Total is -5."),
                new SchematronService.Diagnostic("d2", null, "Use a credit note.")), failed.diagnostics());
        assertEquals(List.of(new SchematronService.Property("p1", "code", "internal", "Eo1")), failed.properties());
        var report = findings.get(1);
        assertEquals(SchematronService.Kind.REPORT, report.kind());
        assertEquals("info", report.severity());
        assertEquals("r-big", report.assertionId());
        assertNull(report.flag());
        assertTrue(report.diagnostics().isEmpty());
    }

    @Test
    void parseParamsReadsNameValuePairs() {
        assertEquals(Map.of("a", "1", "b", "x=y", "c", ""), SchematronOptions.parseParams(List.of("a=1", "b=x=y", "c=")));
        assertThrows(IllegalArgumentException.class, () -> SchematronOptions.parseParams(List.of("novalue")));
        assertThrows(IllegalArgumentException.class, () -> SchematronOptions.parseParams(List.of("=1")));
    }

    @Test
    void messageElementsKeepTheirWhitespace() {
        String sch = "<sch:schema xmlns:sch='http://purl.oclc.org/dsdl/schematron'>\n"
                + "<sch:assert test='a'>x</sch:assert><sch:report test='b' xml:space='default'/>\n"
                + "<sch:diagnostic id='d'/><sch:property id='p'>v</sch:property><sch:assertion/><x:assert xmlns:x='urn:x'/>"
                + "</sch:schema>";
        String adjusted = SchematronSource.withPreservedMessageSpace(sch);
        assertEquals("<sch:schema xmlns:sch='http://purl.oclc.org/dsdl/schematron'>\n"
                + "<sch:assert xml:space=\"preserve\" test='a'>x</sch:assert><sch:report test='b' xml:space='default'/>\n"
                + "<sch:diagnostic xml:space=\"preserve\" id='d'/><sch:property xml:space=\"preserve\" id='p'>v</sch:property>"
                + "<sch:assertion/><x:assert xmlns:x='urn:x'/></sch:schema>", adjusted);
        assertEquals(sch.lines().count(), adjusted.lines().count(), "same lines");
        String defaultNamespace = "<schema xmlns=\"http://purl.oclc.org/dsdl/schematron\"><assert\ntest='a'/></schema>";
        assertEquals("<schema xmlns=\"http://purl.oclc.org/dsdl/schematron\"><assert xml:space=\"preserve\"\ntest='a'/></schema>",
                SchematronSource.withPreservedMessageSpace(defaultNamespace));
        String foreign = "<rules xmlns='urn:other'><assert test='a'/></rules>";
        assertEquals(foreign, SchematronSource.withPreservedMessageSpace(foreign));
    }

    @Test
    void eachPhaseIsCompiledOnItsOwnAndTheDefaultStaysUntouched() throws Exception {
        File sch = schema(PHASED, "defaultPhase='size'");
        for (int i = 0; i < 2; i++) {
            assertEquals(List.of("negative"), messages(run(sch, SchematronOptions.DEFAULT.withPhase("sign"))));
            assertEquals(List.of("large"), messages(run(sch, SchematronOptions.DEFAULT)));
            assertEquals(List.of("negative", "large"), messages(run(sch, SchematronOptions.DEFAULT.withPhase("#ALL"))));
        }
    }

    @Test
    void aSchemaThatDoesNotCompileKeepsItsReasonOnTheNextRun() throws Exception {
        File sch = schema("<sch:pattern><sch:rule context='order'><sch:extends rule='nope'/></sch:rule></sch:pattern>", "");
        for (int i = 0; i < 2; i++) {
            SchematronLoadException e = assertThrows(SchematronLoadException.class,
                    () -> run(sch, SchematronOptions.DEFAULT));
            assertTrue(e.getMessage().contains("no abstract rule named 'nope'"), e.getMessage());
        }
    }

    private static List<String> messages(List<SchematronService.SchematronValidationError> findings) {
        return findings.stream().map(SchematronService.SchematronValidationError::message).toList();
    }
}
