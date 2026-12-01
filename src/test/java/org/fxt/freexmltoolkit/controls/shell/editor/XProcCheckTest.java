package org.fxt.freexmltoolkit.controls.shell.editor;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;

import org.junit.jupiter.api.Test;

/** {@link XProcRunner#check}: compiles a pipeline without running it. */
class XProcCheckTest {

    @Test
    void aValidPipelineHasNoFindings() {
        List<XProcRunner.Finding> findings = XProcRunner.check("""
                <p:declare-step xmlns:p="http://www.w3.org/ns/xproc" version="3.0">
                  <p:input port="source"/>
                  <p:output port="result"/>
                  <p:identity/>
                </p:declare-step>
                """, null);
        assertEquals(List.of(), findings);
    }

    @Test
    void aStaticErrorIsReportedWithItsLine() {
        List<XProcRunner.Finding> findings = XProcRunner.check("""
                <p:declare-step xmlns:p="http://www.w3.org/ns/xproc" version="3.0">
                  <p:input port="source"/>
                  <p:output port="result"/>
                  <p:identity/>
                  <p:no-such-step/>
                </p:declare-step>
                """, null);
        assertEquals(1, findings.size(), findings.toString());
        assertFalse(findings.get(0).warning());
        assertEquals(5, findings.get(0).line(), findings.toString());
    }

    @Test
    void unavailableStepsAreNamed() {
        List<XProcRunner.Finding> findings = XProcRunner.check("""
                <p:declare-step xmlns:p="http://www.w3.org/ns/xproc" version="3.0">
                  <p:input port="source"/>
                  <p:output port="result"/>
                  <p:xsl-formatter/>
                </p:declare-step>
                """, null);
        assertTrue(findings.stream().anyMatch(f -> f.warning() && f.line() == 4 && f.message().contains("p:xsl-formatter")),
                findings.toString());
    }
}
