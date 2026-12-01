package org.fxt.freexmltoolkit.service;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

/** {@link SchematronIndex}: declarations and uses in a Schematron schema. */
class SchematronIndexTest {

    private static final String SCH = """
            <sch:schema xmlns:sch="http://purl.oclc.org/dsdl/schematron"
                        xmlns:sqf="http://www.schematron-quickfix.com/validator/process" defaultPhase="quick">
              <sch:ns prefix="o" uri="urn:o"/>
              <sch:let name="max" value="10"/>
              <sch:phase id="quick"><sch:active pattern="p1"/></sch:phase>
              <sch:pattern id="p1">
                <sch:rule context="o:order">
                  <sch:assert test="count(o:item) le $max" sqf:fix="f1 f2" diagnostics="d1">Too many</sch:assert>
                  <sqf:fix id="f1"><sqf:description><sqf:title>Fix</sqf:title></sqf:description></sqf:fix>
                </sch:rule>
                <sch:rule context="o:order">
                  <sch:report test="@x = 'o:no'">x</sch:report>
                </sch:rule>
              </sch:pattern>
              <sch:pattern id="a" abstract="true"/>
              <sch:pattern id="p2" is-a="a"/>
              <sch:diagnostics><sch:diagnostic id="d1">Detail</sch:diagnostic></sch:diagnostics>
            </sch:schema>
            """;

    @Test
    void declarationsAndUses() {
        SchematronIndex index = SchematronIndex.of(SCH);
        assertEquals("quick", index.defaultPhase());
        assertEquals(2, index.rules().size());
        assertEquals(index.rules().get(0).patternLine(), index.rules().get(1).patternLine(), "both rules in p1");
        assertEquals("p1", index.rules().get(0).pattern());
        assertEquals(1, index.references("active", "p1").size());
        assertEquals("quick", index.references("active", "p1").get(0).owner());
        assertEquals(1, index.declarations("fix", "f1").size());
        assertEquals(1, index.references("fix", "f2").size(), "referenced, though not defined");
        assertEquals(1, index.references("diagnostic", "d1").size());
        assertEquals(1, index.references("is-a", "a").size());
        assertEquals(1, index.references("variable", "max").size());
        assertEquals(3, index.references("prefix", "o").size(), "context x2 and the assert, not the string literal");
    }

    @Test
    void notWellFormedKeepsWhatWasRead() {
        SchematronIndex index = SchematronIndex.of("""
                <sch:schema xmlns:sch="http://purl.oclc.org/dsdl/schematron">
                  <sch:pattern id="p"><sch:rule context="a"/>
                  <sch:rule context="b">
                """);
        assertEquals(2, index.rules().size());
    }
}
