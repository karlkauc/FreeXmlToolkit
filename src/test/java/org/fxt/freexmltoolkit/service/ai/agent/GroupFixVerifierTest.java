package org.fxt.freexmltoolkit.service.ai.agent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTimeout;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;

import org.fxt.freexmltoolkit.service.ai.context.DataLevel;
import org.fxt.freexmltoolkit.service.ai.context.ValidationProblemFacts;
import org.fxt.freexmltoolkit.service.ai.provider.CancelToken;
import org.fxt.freexmltoolkit.service.ai.tool.ToolContext;
import org.fxt.freexmltoolkit.service.ai.tool.ToolLimits;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.google.gson.JsonObject;

class GroupFixVerifierTest {

    private static final String XSD = """
            <xs:schema xmlns:xs="http://www.w3.org/2001/XMLSchema">
              <xs:element name="r"><xs:complexType><xs:sequence>
                <xs:element name="n" maxOccurs="unbounded"><xs:complexType><xs:simpleContent>
                  <xs:extension base="xs:decimal"><xs:attribute name="d" type="xs:date"/></xs:extension>
                </xs:simpleContent></xs:complexType></xs:element>
                <xs:element name="t" type="xs:string" minOccurs="0" maxOccurs="unbounded"/>
              </xs:sequence></xs:complexType></xs:element>
            </xs:schema>""";
    private static final String XML = """
            <r>
              <n>1,5</n>
              <n>2.5</n>
              <n>3,75</n>
              <t>a,b</t>
            </r>""";
    private static final String DOT = "translate(., ',', '.')";

    @TempDir
    Path temp;
    private Path schema;

    @BeforeAll
    static void services() {
        org.fxt.freexmltoolkit.di.ServiceRegistry.initialize();
    }

    @BeforeEach
    void setUp() throws IOException {
        schema = Files.writeString(temp.resolve("s.xsd"), XSD);
    }

    private ToolContext context(Path... files) {
        return InAppToolContext.forFiles(java.util.Arrays.stream(files).map(Path::toFile).toList(), List.of(),
                ToolLimits.DEFAULTS);
    }

    /** The XSD problems of a document whose message contains {@code text}. */
    private List<ValidationProblemFacts> problems(String xml, String text) {
        return new DocumentValidation(schema, null, context(schema)).run(xml).problems().stream()
                .filter(f -> f.message().contains(text))
                .map(f -> new ValidationProblemFacts("XSD", f.severity(), f.line(), f.column(), f.message(), null, null))
                .toList();
    }

    private GroupFixVerifier verifier(String xml, String text) {
        List<ValidationProblemFacts> group = problems(xml, text);
        assertTrue(group.size() >= 2, group.toString());
        return new GroupFixVerifier(xml, group, schema, null, context(schema));
    }

    private static String fix(String xpath, String mode, String replacement) {
        JsonObject o = new JsonObject();
        o.addProperty("xpath", xpath);
        o.addProperty("mode", mode);
        o.addProperty("replacement", replacement);
        return o.toString();
    }

    private static Verification verify(GroupFixVerifier verifier, String candidate) {
        return verifier.verify(candidate, CancelToken.none());
    }

    private static void failsOnlyAt(Verification v, String label) {
        assertEquals(Verification.Status.FAILED, v.status(), v.toString());
        assertEquals(List.of(label), v.checks().stream().filter(c -> !c.passed()).map(Check::label).toList(),
                v.toString());
        assertFalse(v.feedbackForModel().isBlank());
    }

    @Test
    void aComputedValueFixesTheGroupAndListsEveryChange() {
        GroupFixVerifier verifier = verifier(XML, "cvc-datatype-valid");
        String fix = fix("//n", "COMPUTE_VALUE", DOT);
        Verification v = verify(verifier, fix);
        assertTrue(v.verified(), v.toString());
        assertEquals(XML.replace("1,5", "1.5").replace("3,75", "3.75"), verifier.planFor(fix).applyTo(XML));
        assertEquals(List.of(new GroupFixVerifier.Change(2, "/r[1]/n[1]", "1,5", "1.5"),
                new GroupFixVerifier.Change(4, "/r[1]/n[3]", "3,75", "3.75")), verifier.changesFor(fix));
    }

    @Test
    void attributesAreFixedToo() {
        String xml = "<r><n d=\"01.02.2026\">1</n><n d=\"2026-02-03\">1</n><n d=\"04.05.2026\">1</n></r>";
        String iso = "replace(., '^(\\d\\d)\\.(\\d\\d)\\.(\\d{4})$', '$3-$2-$1')";
        Verification v = verify(verifier(xml, "cvc-datatype-valid"), fix("//n/@d", "COMPUTE_VALUE", iso));
        assertTrue(v.verified(), v.toString());
    }

    @Test
    void oneValueForDifferentValuesIsNotVerified() {
        GroupFixVerifier verifier = verifier(XML, "cvc-datatype-valid");
        String zero = fix("//n[contains(., ',')]", "SET_VALUE", "0");
        failsOnlyAt(verify(verifier, zero), "Different values stay different");
        assertNotNull(verifier.planFor(zero), "the user may still apply it");
    }

    @Test
    void placesWithoutAProblemMustNotChange() {
        // t is a string: the validation says nothing about its new value
        failsOnlyAt(verify(verifier(XML, "cvc-datatype-valid"), fix("//n | //t", "COMPUTE_VALUE", DOT)),
                "Only places with a problem change");
    }

    @Test
    void removingTheElementsIsNotVerified() {
        failsOnlyAt(verify(verifier(XML.replace("3,75", "1,5"), "cvc-datatype-valid"),
                fix("//n[contains(., ',')]", "DELETE", "")), "No content removed");
    }

    @Test
    void aRemainingProblemIsNotVerified() {
        Verification v = verify(verifier(XML, "cvc-datatype-valid"), fix("//n[1]", "COMPUTE_VALUE", DOT));
        failsOnlyAt(v, "All problems of the group are gone");
        assertTrue(v.checks().toString().contains("1 of 2 left, lines 4"), v.toString());
    }

    @Test
    void anotherWrongValueIsANewProblem() {
        failsOnlyAt(verify(verifier(XML, "cvc-datatype-valid"), fix("//n", "COMPUTE_VALUE", "translate(., ',', ';')")),
                "No new problem");
    }

    @Test
    void theSameMessageOutsideTheGroupDoesNotCount() {
        String xml = "<r>\n<n>1,5</n>\n<n>1,5</n>\n<n>1,5</n>\n</r>";
        List<ValidationProblemFacts> two = problems(xml, "cvc-datatype-valid").subList(0, 2);
        GroupFixVerifier verifier = new GroupFixVerifier(xml, two, schema, null, context(schema));
        assertTrue(verify(verifier, fix("//n[position() < 3]", "COMPUTE_VALUE", DOT)).verified());
        failsOnlyAt(verify(verifier, fix("//n", "COMPUTE_VALUE", DOT)), "Only places with a problem change");
    }

    @Test
    void whatTheValidationDoesNotReportCannotBeChecked() {
        List<ValidationProblemFacts> unknown = List.of(new ValidationProblemFacts("XSD", "error", 2, 13, "other", null,
                null), new ValidationProblemFacts("XSD", "error", 4, 14, "other", null, null));
        GroupFixVerifier verifier = new GroupFixVerifier(XML, unknown, schema, null, context(schema));
        assertEquals(Verification.Status.NOT_CHECKABLE, verify(verifier, fix("//n", "COMPUTE_VALUE", DOT)).status());
        GroupFixVerifier noSchema = new GroupFixVerifier(XML, problems(XML, "cvc-datatype-valid"),
                temp.resolve("missing.xsd"), null, context(schema));
        assertEquals(Verification.Status.NOT_CHECKABLE, verify(noSchema, fix("//n", "COMPUTE_VALUE", DOT)).status());
    }

    @Test
    void feedbackBelowExcerptsNamesOnlyTheChecks() {
        String xml = XML.replace("3,75", "7431,75");
        Verification v = verify(verifier(xml, "cvc-datatype-valid"),
                fix("//n", "COMPUTE_VALUE", "translate(., ',', ';')"));
        assertTrue(v.feedbackForModel().contains("7431;75"), v.feedbackForModel());
        for (DataLevel level : List.of(DataLevel.SCHEMA, DataLevel.STRUCTURE)) {
            assertEquals("Failed: No new problem", v.feedbackFor(level));
        }
    }

    @Test
    void aSchematronGroupIsComparedByNumber() throws IOException {
        Path rules = Files.writeString(temp.resolve("r.sch"), """
                <schema xmlns="http://purl.oclc.org/dsdl/schematron" queryBinding="xslt2"><pattern><rule context="t">
                <assert test="not(contains(., ','))">No comma in <value-of select="."/></assert>
                </rule></pattern></schema>""");
        String xml = "<r>\n<n>1</n>\n<t>a,b</t>\n<t>c</t>\n<t>d,e</t>\n</r>";
        ToolContext context = context(schema, rules);
        List<ValidationProblemFacts> group = new DocumentValidation(schema, rules, context).run(xml).problems().stream()
                .map(f -> new ValidationProblemFacts("Schematron", f.severity(), f.line(), f.column(), f.message(), null,
                        null)).toList();
        assertEquals(2, group.size(), group.toString());
        GroupFixVerifier verifier = new GroupFixVerifier(xml, group, schema, rules, context);
        assertTrue(verify(verifier, fix("//t", "COMPUTE_VALUE", "translate(., ',', '-')")).verified());
        failsOnlyAt(verify(verifier, fix("//t", "COMPUTE_VALUE", "translate(., ',', '-') || '!'")),
                "Only places with a problem change");
    }

    @Test
    void twoThousandPlacesOnOneLineOrOnManyAreCheckedInTime() {
        for (String separator : List.of("", "\n")) {
            StringBuilder xml = new StringBuilder("<r>");
            for (int i = 0; i < 2_000; i++) {
                xml.append("<n>").append(i).append(",5</n>").append(separator);
            }
            String text = xml.append("</r>").toString();
            GroupFixVerifier verifier = verifier(text, "cvc-datatype-valid");
            Verification v = assertTimeout(Duration.ofSeconds(20),
                    () -> verify(verifier, fix("//n", "COMPUTE_VALUE", DOT)));
            assertTrue(v.verified(), v.toString());
        }
    }
}
