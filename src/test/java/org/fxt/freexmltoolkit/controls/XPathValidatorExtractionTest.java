package org.fxt.freexmltoolkit.controls;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;

import org.fxt.freexmltoolkit.controls.shell.editor.SchematronCheckRunner;
import org.junit.jupiter.api.Test;

/**
 * The XPath of test/context/select attributes is checked as XML reads it: entities decoded, the other quote allowed
 * inside the value (the bundled example-rules.sch showed "Invalid character '&amp;'" for {@code $difference &lt; 1}).
 */
class XPathValidatorExtractionTest {

    private static final String SCH = """
            <sch:schema xmlns:sch="http://purl.oclc.org/dsdl/schematron">
              <sch:pattern>
                <sch:rule context="order[@state = 'open']">
                  <sch:let name="difference" value="1"/>
                  <sch:assert test="$difference &lt; 1 and @a &gt; 0">small</sch:assert>
                  <sch:assert test='@b != "x" and true() &amp;&#x26; false()'>never</sch:assert>
                </sch:rule>
              </sch:pattern>
            </sch:schema>
            """;

    @Test
    void entitiesAreDecodedAndTheOtherQuoteStaysInside() {
        XPathValidator validator = new XPathValidator();
        try {
            List<String> expressions = validator.extractXPathExpressions(SCH).stream()
                    .map(XPathValidator.XPathLocation::expression).toList();
            assertTrue(expressions.contains("order[@state = 'open']"), expressions.toString());
            assertTrue(expressions.contains("$difference < 1 and @a > 0"), expressions.toString());
            assertTrue(expressions.contains("@b != \"x\" and true() && false()"), expressions.toString());
        } finally {
            validator.dispose();
        }
    }

    @Test
    void theLocationPointsIntoTheSourceText() {
        XPathValidator validator = new XPathValidator();
        try {
            var location = validator.extractXPathExpressions(SCH).stream()
                    .filter(l -> l.expression().startsWith("$difference")).findFirst().orElseThrow();
            assertEquals("$difference &lt; 1 and @a &gt; 0", SCH.substring(location.start(), location.end()));
        } finally {
            validator.dispose();
        }
    }

    @Test
    void escapedComparisonsAreNoXPathErrors() {
        String sch = """
                <sch:schema xmlns:sch="http://purl.oclc.org/dsdl/schematron">
                  <sch:pattern><sch:rule context="a"><sch:let name="d" value="2"/>
                    <sch:assert test="$d &lt; 1">small</sch:assert>
                    <sch:assert test="count(b) &gt;= 1 and c = 'x'">b</sch:assert>
                  </sch:rule></sch:pattern>
                </sch:schema>
                """;
        var issues = SchematronCheckRunner.check(sch);
        assertTrue(issues.stream().noneMatch(i -> i.message().contains("XPath error")), issues.toString());
    }

    @Test
    void xsltFunctionsAndOwnFunctionsAreNoErrorsInSchematron() {
        String sch = """
                <sch:schema xmlns:sch="http://purl.oclc.org/dsdl/schematron" queryBinding="xslt2">
                  <sch:ns prefix="f" uri="urn:f"/>
                  <sch:pattern><sch:rule context="a">
                    <sch:assert test="not(//a[@id = current()/@ref]) or key('k', @id)">once</sch:assert>
                    <sch:assert test="f:check(.)">own function</sch:assert>
                  </sch:rule></sch:pattern>
                </sch:schema>
                """;
        var issues = SchematronCheckRunner.check(sch);
        assertTrue(issues.stream().noneMatch(i -> i.message().contains("XPath error")), issues.toString());
    }

    @Test
    void anActualErrorInAQuotedValueIsStillFound() {
        String sch = """
                <sch:schema xmlns:sch="http://purl.oclc.org/dsdl/schematron">
                  <sch:pattern><sch:rule context="a">
                    <sch:assert test="@x = 'y' and (">broken</sch:assert>
                  </sch:rule></sch:pattern>
                </sch:schema>
                """;
        var issues = SchematronCheckRunner.check(sch);
        assertTrue(issues.stream().anyMatch(i -> i.message().contains("XPath error")), issues.toString());
    }
}
