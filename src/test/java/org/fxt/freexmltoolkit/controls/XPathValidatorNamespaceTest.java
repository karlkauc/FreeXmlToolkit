package org.fxt.freexmltoolkit.controls;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;

import org.junit.jupiter.api.Test;

/** Prefixes declared with sch:ns (any prefix, any attribute order) are known to the XPath check. */
class XPathValidatorNamespaceTest {

    private static final String SCH = """
            <sch:schema xmlns:sch="http://purl.oclc.org/dsdl/schematron">
              <sch:ns prefix="o" uri="urn:order"/>
              <sch:ns uri="urn:x" prefix="x"/>
              <ns prefix="p" uri="urn:p"/>
              <sch:pattern><sch:rule context="o:order"><sch:let name="max" value="3"/><sch:assert test="(x:a or p:b) and count(*) le $max">m</sch:assert></sch:rule></sch:pattern>
            </sch:schema>
            """;

    @Test
    void schNsDeclarationsAreRead() {
        XPathValidator validator = new XPathValidator();
        try {
            List<XPathValidator.NamespaceDeclaration> namespaces = validator.parseNamespaceDeclarations(SCH);
            assertTrue(namespaces.contains(new XPathValidator.NamespaceDeclaration("o", "urn:order")), namespaces.toString());
            assertTrue(namespaces.contains(new XPathValidator.NamespaceDeclaration("x", "urn:x")), namespaces.toString());
            assertTrue(namespaces.contains(new XPathValidator.NamespaceDeclaration("p", "urn:p")), namespaces.toString());
        } finally {
            validator.dispose();
        }
    }

    @Test
    void theRuleCheckReportsNoUndeclaredPrefix() {
        var issues = org.fxt.freexmltoolkit.controls.shell.editor.SchematronCheckRunner.check(SCH);
        assertTrue(issues.stream().noneMatch(i -> i.message().contains("has not been declared")
                || i.message().contains("Undeclared variable")), issues.toString());
    }
}
