package org.fxt.freexmltoolkit.service.query;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;

import org.junit.jupiter.api.Test;

/** {@link XQueryIndex}: the prolog, bindings with scopes, references, calls and constructors, read lexically. */
public class XQueryIndexTest {

    public static final String QUERY = """
            xquery version "3.1";
            (: a comment with $notAVariable and local:nope() :)
            declare namespace o = "urn:order";
            import module namespace u = "urn:util" at "util.xqm";
            declare variable $limit as xs:integer external := 10;
            (:~
             : Sums the prices of an order.
             : @param $order the order
             :)
            declare %private function local:total($order as element(o:order)) as xs:decimal {
              sum($order/o:item/@price)
            };
            <report>{
              for $o at $i in //o:order
              let $t := local:total($o)
              where $t gt $limit and $o/@id != "<not-a-tag>"
              return <order n="{$i}" total="{u:format($t, 2)}">text { $t }</order>
            }</report>
            """;

    @Test
    void prologDeclarationsAreRead() {
        XQueryIndex index = XQueryIndex.of(QUERY);
        assertEquals("3.1", index.version());
        assertFalse(index.library());
        assertEquals("urn:order", index.namespaceOf("o"));
        assertEquals("urn:util", index.namespaceOf("u"));
        assertEquals(List.of("util.xqm"), index.imports().get(0).locations());

        XQueryIndex.Variable limit = index.globals().get(0);
        assertEquals("limit", limit.name());
        assertTrue(limit.external());
        assertEquals("xs:integer", limit.type());

        XQueryIndex.Function total = index.functions().get(0);
        assertEquals("local:total#1", total.key());
        assertEquals("local:total($order as element(o:order)) as xs:decimal", total.signature());
        assertEquals(List.of("private"), total.annotations());
        assertTrue(total.doc().startsWith("Sums the prices of an order."), total.doc());
        assertEquals(10, total.line());
    }

    @Test
    void bindingsReferencesAndCalls() {
        XQueryIndex index = XQueryIndex.of(QUERY);
        List<String> locals = index.variables().stream().filter(v -> !v.global())
                .map(v -> v.binder() + ":" + v.name()).toList();
        assertEquals(List.of("param:order", "for:o", "at:i", "let:t"), locals);
        XQueryIndex.Variable t = index.variables().stream().filter(v -> v.name().equals("t")).findFirst().orElseThrow();
        assertEquals(3, index.usesOf(t).size(), "where, the attribute and the text content");
        XQueryIndex.Variable limit = index.globals().get(0);
        assertEquals(1, index.usesOf(limit).size());
        assertTrue(index.references().stream().noneMatch(r -> r.name().equals("notAVariable")), "comments are skipped");

        List<String> calls = index.calls().stream().map(XQueryIndex.Call::key).toList();
        assertEquals(List.of("sum#1", "local:total#1", "u:format#2"), calls);
        assertEquals(1, index.callsOf(index.functions().get(0)).size());
    }

    @Test
    void constructorsAndWhatLiesAtTheCaret() {
        XQueryIndex index = XQueryIndex.of(QUERY);
        assertEquals(List.of("report", "order"), index.constructors().stream().map(XQueryIndex.Constructor::name).toList());

        assertEquals(XQueryIndex.Kind.FUNCTION, index.at(QUERY.indexOf("local:total(") + 2).kind());
        assertEquals(XQueryIndex.Kind.CALL, index.at(QUERY.indexOf("local:total($o)") + 2).kind());
        assertEquals(XQueryIndex.Kind.REFERENCE, index.at(QUERY.indexOf("$t gt") + 1).kind());
        assertEquals(XQueryIndex.Kind.VARIABLE, index.at(QUERY.indexOf("$t :=") + 1).kind());
        assertEquals(XQueryIndex.Kind.KEYWORD, index.at(QUERY.indexOf("where") + 1).kind());
        assertEquals("where", index.at(QUERY.indexOf("where") + 1).item());
        assertEquals(XQueryIndex.Kind.CONSTRUCTOR, index.at(QUERY.indexOf(">text {") + 2).kind());
        assertEquals(XQueryIndex.Kind.REFERENCE, index.at(QUERY.indexOf("$t }") + 1).kind(), "enclosed code inside content");
        assertEquals(XQueryIndex.Kind.IMPORT, index.at(QUERY.indexOf("import module") + 2).kind());
        assertEquals(XQueryIndex.Kind.FUNCTION, index.at(QUERY.indexOf("sum(") - 2).kind(), "in the body: the function");
        assertEquals(XQueryIndex.Kind.VERSION, index.at(QUERY.indexOf("version")).kind());
        assertNull(index.at(QUERY.indexOf("<report>") - 1), "between prolog and body: nothing");
    }

    @Test
    void scopesEndWithTheirBlock() {
        String q = "(let $a := 1 return $a), $a, for $b in (1, 2) return $b";
        XQueryIndex index = XQueryIndex.of(q);
        List<XQueryIndex.Reference> refs = index.references();
        assertEquals(3, refs.size());
        assertNotNull(index.declarationOf(refs.get(0)));
        assertNull(index.declarationOf(refs.get(1)), "$a outside the parentheses is not bound");
        assertNotNull(index.declarationOf(refs.get(2)));
    }

    @Test
    void aLibraryModuleAndBrokenTextAreRead() {
        XQueryIndex lib = XQueryIndex.of("""
                module namespace u = "urn:util";
                declare function u:format($v, $digits as xs:integer) { format-number($v, '0.00') };
                """);
        assertTrue(lib.library());
        assertEquals("u:format#2", lib.functions().get(0).key());
        XQueryIndex broken = XQueryIndex.of("declare function local:f($x { $x + ");
        assertNotNull(broken);
        assertEquals("comparison", XQueryIndex.of("$a <b").references().size() == 1 ? "comparison" : "constructor");
    }
}
