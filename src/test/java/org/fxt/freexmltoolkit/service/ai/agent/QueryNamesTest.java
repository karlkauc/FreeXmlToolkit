package org.fxt.freexmltoolkit.service.ai.agent;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

/** {@link QueryNames}: which names an expression asks for, and look-alikes in a document. */
class QueryNamesTest {

    private static Set<String> elements(String expression) {
        return QueryNames.referenced(expression).elements();
    }

    private static Set<String> attributes(String expression) {
        return QueryNames.referenced(expression).attributes();
    }

    @Test
    void readsTheNamesOfTheUsersExpression() {
        String e = "//fund-share-class[@name='OFFICIAL']/@nav | //total-asset-values/@amount | //asset-master-data/@id";
        assertEquals(Set.of("fund-share-class", "total-asset-values", "asset-master-data"), elements(e));
        assertEquals(Set.of("name", "nav", "amount", "id"), attributes(e));
    }

    @Test
    void readsPathsPredicatesWildcardPrefixesAndPrefixedNames() {
        assertEquals(Set.of("Funds", "Fund", "Names", "OfficialName"),
                elements("/*:Funds/*:Fund[*:Names/*:OfficialName = 'x']"));
        assertEquals(Set.of("Fund", "Currency"), elements("//fx:Fund[child::fx:Currency]"));
        assertEquals(Set.of("ISIN"), elements("count(//Q{http://www.fundsxml.org/XMLSchema/4.0.0}ISIN)"));
        assertEquals(Set.of("a"), elements("a"));
    }

    @Test
    void ignoresLiteralsVariablesFunctionsKeywordsAndTypes() {
        String q = "for $i in distinct-values(//ISIN) let $n := count(//ISIN[. = $i]) "
                + "order by $n descending return concat($i, ' ', $n) (: a comment with Name :)";
        assertEquals(Set.of("ISIN"), elements(q));
        assertEquals(Set.of("Amount"), elements("sum(//Amount ! xs:decimal(.)) cast as xs:integer"));
        assertEquals(Set.of(), elements("'//not-a-name' || \"x\""));
        assertEquals(Set.of("Fund"), elements("//Fund[not(text())]"));
    }

    @Test
    void ignoresXQueryConstructors() {
        String q = "<result>{ for $f in //Fund return <fund id=\"{$f/@ID}\">{ data($f/Name) }</fund> }</result>";
        Set<String> names = elements(q);
        assertFalse(names.contains("result") || names.contains("fund"), names.toString());
        assertTrue(names.contains("Name"), names.toString());
    }

    @Test
    void findsLookAlikes() {
        var doc = new QueryNames.DocumentNames(Set.of("FundShareClass", "AssetMasterData", "ISIN", "Amount"),
                Set.of("ccy", "ID"));
        assertEquals(List.of("FundShareClass"), QueryNames.similar("fund-share-class", doc, 3));
        assertEquals(List.of("AssetMasterData"), QueryNames.similar("asset_master_data", doc, 3));
        assertEquals(List.of("Amount"), QueryNames.similar("Amont", doc, 3));
        assertEquals(List.of(), QueryNames.similar("nav", doc, 3));
    }

    @Test
    void readsTheDocumentsNames() {
        var names = QueryNames.of("<a xmlns:p='urn:p'><p:b c='1'/></a>");
        assertTrue(names.elements().containsAll(Set.of("a", "b")));
        assertTrue(names.attributes().contains("c"));
        assertTrue(QueryNames.of("<a>").elements().isEmpty(), "not well-formed: nothing to compare");
    }
}
