package org.fxt.freexmltoolkit.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * ISO Schematron 2025 (4th edition) on the SchXslt2 engine: groups, severities, refined rule context,
 * libraries, schema parameters and typed variables - against {@code schematron/2025/orders.xml}.
 */
class Schematron2025Test {

    private static final Path DIR = Path.of("src/test/resources/schematron/2025");
    private static String orders;
    private final SchematronServiceImpl service = new SchematronServiceImpl();

    @BeforeAll
    static void read() throws Exception {
        orders = Files.readString(DIR.resolve("orders.xml"));
    }

    private List<String> findings(String schematron) throws Exception {
        return service.validateXmlWithSvrl(orders, DIR.resolve(schematron).toFile()).errors().stream()
                .map(e -> e.severity() + " " + e.message() + " @ " + e.context().replace("Q{}", ""))
                .sorted()
                .toList();
    }

    @Test
    void everyRuleOfAGroupFires() throws Exception {
        // in a pattern only the first of two rules on "order" would fire
        assertEquals(List.of(
                "error An order needs an id @ /orders[1]/order[2]",
                "error The total of an order must not be negative @ /orders[1]/order[1]"), findings("group.sch"));
    }

    @Test
    void severityDecidesHowSeriousAFindingIs() throws Exception {
        assertEquals(List.of(
                "error Price must not be negative @ /orders[1]/order[1]/item[2]",
                "fatal Quantity must be positive @ /orders[1]/order[1]/item[1]",
                "info Single item @ /orders[1]/order[2]/item[1]",
                // a severity from a variable
                "warning Expensive item @ /orders[1]/order[2]/item[1]"), findings("severity.sch"));
    }

    @Test
    void visitEachRunsTheChecksForEveryVisitedNode() throws Exception {
        assertEquals(List.of("error Item of order o1 has no quantity @ /orders[1]/order[1]"),
                findings("visit-each.sch"));
    }

    @Test
    void aLibraryIsUsedThroughExtendsAndIsNoSchemaOfItsOwn() throws Exception {
        assertEquals(List.of("error Needs an id @ /orders[1]/order[2]"), findings("uses-library.sch"));
        NotIsoSchematronException e = assertThrows(NotIsoSchematronException.class,
                () -> findings("library.sch"));
        assertTrue(e.getMessage().contains("library") && e.getMessage().contains("extends"), e.getMessage());
    }

    @Test
    void schemaParametersAndTypedVariables() throws Exception {
        assertEquals(List.of("error Total 20 is above 10 @ /orders[1]/order[2]"), findings("schema-param.sch"));
    }

    @Test
    void quickFixesAreFoundInGroupsAndLibraries() throws Exception {
        var catalog = org.fxt.freexmltoolkit.service.sqf.SqfParser.parse(DIR.resolve("fixes.sch").toFile());
        var fixIds = catalog.fixesByKey().values().stream().map(f -> f.id()).sorted().toList();
        assertEquals(List.of("add-id", "set-qty"), fixIds);
        assertTrue(catalog.fixKeysByAssertId().containsKey("item-qty"), "a rule in a group");
        assertTrue(catalog.fixKeysByAssertId().containsKey("order-id"), "an abstract rule of a library");
        // and the validation offers them with its findings
        assertEquals(List.of(
                "error An order needs an id @ /orders[1]/order[2]",
                "error Quantity must be positive @ /orders[1]/order[1]/item[1]"), findings("fixes.sch"));
    }

    @Test
    void theDebuggerMapsRulesAndChecksOfGroupsAndVisitEach() {
        for (String file : List.of("group.sch", "visit-each.sch", "severity.sch")) {
            var compiled = SchematronDebugCompiler.compile(DIR.resolve(file).toFile());
            var map = compiled.sourceMap();
            var unmapped = map.items().stream().filter(i -> map.mappedLines(i) == 0)
                    .map(i -> i.kind() + ":" + i.line()).toList();
            assertTrue(unmapped.isEmpty(), file + " unmapped: " + unmapped);
            assertTrue(map.items().stream().anyMatch(i -> i.kind() == org.fxt.freexmltoolkit.debugger
                    .SchematronSourceMap.Kind.ASSERT), file);
        }
    }

    @Test
    void severityWithoutAttributeFollowsRoleThenTheDefault() {
        assertEquals("warning", SchematronServiceImpl.severityOf(null, null, "warning"));
        assertEquals("info", SchematronServiceImpl.severityOf(null, "info", "error"));
        assertEquals("fatal", SchematronServiceImpl.severityOf("FATAL", "info", "error"));
        assertEquals("error", SchematronServiceImpl.severityOf("nonsense", null, "error"));
    }

    @Test
    void theXsPrefixIsDeclaredForSchemasWrittenForSchXslt1(@TempDir Path dir) throws Exception {
        String sch = """
                <?xml version="1.0"?>
                <sch:schema xmlns:sch="http://purl.oclc.org/dsdl/schematron" queryBinding="xslt2">
                  <sch:pattern>
                    <sch:rule context="order">
                      <sch:assert test="xs:decimal(@total) ge 0">negative</sch:assert>
                    </sch:rule>
                  </sch:pattern>
                </sch:schema>
                """;
        File file = dir.resolve("legacy.sch").toFile();
        Files.writeString(file.toPath(), sch);
        assertEquals(1, service.validateXmlWithSvrl(orders, file).errors().size());
        // the declaration goes on the root's line: every other line keeps its number
        String adjusted = SchematronSource.withImplicitXsPrefix(sch);
        assertEquals(sch.lines().count(), adjusted.lines().count());
        assertTrue(adjusted.lines().toList().get(1).contains("prefix=\"xs\""), adjusted);
        // a schema that binds xs itself, or does not use it, stays as it is
        String own = sch.replace("<sch:pattern>",
                "<sch:ns prefix=\"xs\" uri=\"http://www.w3.org/2001/XMLSchema\"/><sch:pattern>");
        assertEquals(own, SchematronSource.withImplicitXsPrefix(own));
        String none = sch.replace("xs:decimal(@total)", "number(@total)");
        assertEquals(none, SchematronSource.withImplicitXsPrefix(none));
        // a '>' inside an attribute value of the root does not end its start tag
        assertEquals("<s a=\"x>y\">".length() - 1, SchematronSource.rootStartTagEnd("<!-- c --><s a=\"x>y\"><x/></s>")
                - "<!-- c -->".length());
    }
}
