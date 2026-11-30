package org.fxt.freexmltoolkit.service.query;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** {@link XQueryLint}: unused declarations, wrong arities, missing modules, the declared version. */
class XQueryLintTest {

    @Test
    void findsWhatACompilerDoesNotSay(@TempDir Path dir) {
        String q = """
                xquery version "3.0";
                import module namespace u = "urn:util" at "missing.xqm";
                declare variable $unused := 1;
                declare function local:twice($x) { $x * 2 };
                declare function local:never() { () };
                let $y := 2
                let $z := 3
                return local:twice($z, 1)
                """;
        List<XQueryLint.Finding> findings = XQueryLint.check(XQueryIndex.of(q), "3.1", dir);
        List<String> codes = findings.stream().map(f -> f.code() + "@" + f.line()).toList();
        assertTrue(codes.contains("version@1"), codes.toString());
        assertTrue(codes.contains("missing-module@2"), codes.toString());
        assertTrue(codes.contains("unused-variable@3"), codes.toString());
        assertTrue(codes.contains("unused-function@4"), "twice#1 is never called with one argument: " + codes);
        assertTrue(codes.contains("unused-function@5"), codes.toString());
        assertTrue(codes.contains("unused-variable@6"), "$y: " + codes);
        assertTrue(codes.contains("arity@8"), codes.toString());
        assertFalse(codes.contains("unused-variable@7"), "$z is used: " + codes);
        assertEquals("warning", findings.stream().filter(f -> f.code().equals("arity")).findFirst().orElseThrow().severity());
    }

    @Test
    void aLibraryModuleExportsItsFunctions() {
        String q = """
                module namespace u = "urn:util";
                declare variable $u:rate := 2;
                declare function u:f() { 1 };
                declare %private function u:g() { 2 };
                """;
        List<String> codes = XQueryLint.check(XQueryIndex.of(q), null, null).stream().map(f -> f.code() + "@" + f.line()).toList();
        assertEquals(List.of("unused-function@4"), codes);
    }
}
