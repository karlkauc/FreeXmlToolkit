package org.fxt.freexmltoolkit.controls.shell.inspector;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;

import org.fxt.freexmltoolkit.service.query.XQueryIndexTest;
import org.fxt.freexmltoolkit.service.standards.XPathVersion;
import org.junit.jupiter.api.Test;

/** {@link QueryInspection}: what the pane shows for the construct at the caret. */
class QueryInspectionTest {

    private static final String Q = XQueryIndexTest.QUERY;

    private static QueryInspection.Result at(String marker, int plus) {
        return QueryInspection.inspect(Q, Q.indexOf(marker) + plus, true, null, XPathVersion.V3_1);
    }

    private static List<String> texts(QueryInspection.Result r) {
        return r.items().stream().flatMap(i -> switch (i) {
            case QueryInspection.Row row -> java.util.stream.Stream.of(row.label() + "=" + row.value());
            case QueryInspection.Links l -> java.util.stream.Stream.concat(java.util.stream.Stream.of(l.label()),
                    l.links().stream().map(k -> k.text() + (k.line() > 0 ? "@" + k.line() : "")));
        }).toList();
    }

    @Test
    void aFunctionShowsItsSignatureCallersAndCalls() {
        var r = at("local:total(", 2);
        assertEquals("local:total#1", r.name());
        assertTrue(r.description().startsWith("Sums the prices of an order."), r.description());
        assertTrue(r.description().endsWith("local:total($order as element(o:order)) as xs:decimal"), r.description());
        List<String> t = texts(r);
        assertTrue(t.contains("$order=element(o:order)"), t.toString());
        assertTrue(t.contains("query body@15"), t.toString());
        assertTrue(t.contains("sum#1@11"), t.toString());
    }

    @Test
    void aBuiltInCallIsDescribedFromTheCatalog() {
        var r = at("sum(", 1);
        assertEquals("sum", r.name());
        assertTrue(r.description().contains("sum($values"), r.description());
        var old = QueryInspection.inspect("string-join(('a'), ',')", 2, false, null, XPathVersion.V1_0);
        assertTrue(old.description().contains("Needs XPath 2.0"), old.description());
    }

    @Test
    void aReferenceLinksToItsBindingAndAnImportedCallToTheModule() {
        var ref = at("$t gt", 1);
        assertEquals("$t", ref.name());
        assertTrue(texts(ref).contains("$t (let variable)@15"), texts(ref).toString());
        var imported = at("u:format", 1);
        assertTrue(imported.description().contains("urn:util"), imported.description());
        assertTrue(texts(imported).contains("import u = urn:util@4"), texts(imported).toString());
    }

    @Test
    void awayFromAnyConstructTheModuleOverview() {
        var r = at("xquery version", 1);
        assertTrue(r.overview());
        List<String> t = texts(r);
        assertTrue(t.contains("$limit as xs:integer@5"), t.toString());
        assertTrue(t.contains("local:total#1@10"), t.toString());
        assertTrue(t.contains("o = urn:order@3"), t.toString());
    }
}
