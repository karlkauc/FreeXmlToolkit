package org.fxt.freexmltoolkit.controls.v2.editor.intellisense.providers;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.fxt.freexmltoolkit.controls.SchematronErrorDetector;
import org.fxt.freexmltoolkit.controls.XPathValidator;
import org.fxt.freexmltoolkit.controls.v2.editor.intellisense.context.ContextAnalyzer;
import org.fxt.freexmltoolkit.controls.v2.editor.intellisense.model.CompletionItem;
import org.fxt.freexmltoolkit.service.SchematronIndex;
import org.junit.jupiter.api.Test;

/**
 * The editor side of ISO Schematron 2025: completion offers the new elements, attributes and values, the
 * live check accepts groups and libraries, and the Properties index knows groups and schema parameters.
 */
class Schematron2025EditorTest {

    private static final String SCHEMA = "<schema xmlns=\"http://purl.oclc.org/dsdl/schematron\">\n";
    private static final Path DIR = Path.of("src/test/resources/schematron/2025");

    private final SchematronCompletionProvider provider = new SchematronCompletionProvider();

    @Test
    void completionOffersTheNewElementsAttributesAndValues() {
        List<String> top = labels(complete(SCHEMA + "  <|\n</schema>"));
        assertTrue(top.containsAll(List.of("pattern", "group", "rules", "param", "extends")), top::toString);
        assertTrue(labels(complete("<|")).containsAll(List.of("schema", "library")));
        assertTrue(labels(complete(SCHEMA + "  <group>\n    <|\n  </group>\n</schema>")).contains("rule"));

        assertTrue(labels(complete(SCHEMA + "<pattern><rule context=\"a\"><assert |/>")).contains("severity"));
        assertTrue(labels(complete(SCHEMA + "<pattern><rule |>")).contains("visit-each"));
        assertTrue(labels(complete("<schema xmlns=\"http://purl.oclc.org/dsdl/schematron\" |>"))
                .containsAll(List.of("schematronEdition", "queryBinding")));
        assertEquals(List.of("info", "warning", "error", "fatal"),
                labels(complete(SCHEMA + "<pattern><rule context=\"a\"><assert severity=\"|\"/>")));
        assertTrue(labels(complete("<schema xmlns=\"http://purl.oclc.org/dsdl/schematron\" queryBinding=\"|\">"))
                .containsAll(List.of("xslt2", "xslt3")));
    }

    @Test
    void theLiveCheckAcceptsGroupsLibrariesAndAbstractRules() throws Exception {
        SchematronErrorDetector detector = new SchematronErrorDetector();
        for (String file : List.of("group.sch", "library.sch", "uses-library.sch", "severity.sch", "visit-each.sch",
                "schema-param.sch")) {
            var result = detector.detectErrors(Files.readString(DIR.resolve(file)));
            assertTrue(result.getErrors().isEmpty(), file + ": " + result.getErrors());
            assertTrue(result.getWarnings().stream().noneMatch(w -> w.message().toLowerCase().contains("pattern")
                    || w.message().toLowerCase().contains("context")), file + ": " + result.getWarnings());
        }
        detector.dispose();
    }

    @Test
    void visitEachIsCheckedAsAnExpression() {
        var expressions = new XPathValidator().extractXPathExpressions(
                "<rule context=\"order\" visit-each=\"item\"><assert test=\"@qty\"/></rule>");
        assertEquals(List.of("context", "visit-each", "test"),
                expressions.stream().map(XPathValidator.XPathLocation::attributeName).toList());
    }

    @Test
    void theIndexKnowsGroupsAndSchemaParameters() throws Exception {
        SchematronIndex index = SchematronIndex.of(Files.readString(DIR.resolve("group.sch")));
        assertEquals(List.of("order-checks"), index.declarations("pattern").stream().map(d -> d.name()).toList());
        assertTrue(index.rules().stream().allMatch(r -> r.inGroup() && "order-checks".equals(r.pattern())));

        SchematronIndex params = SchematronIndex.of(Files.readString(DIR.resolve("schema-param.sch")));
        assertFalse(params.declarations("let", "max-total").isEmpty());
        assertFalse(params.references("variable", "max-total").isEmpty());

        SchematronIndex severity = SchematronIndex.of(Files.readString(DIR.resolve("severity.sch")));
        assertFalse(severity.references("variable", "level").isEmpty(), "a severity from a variable uses it");
    }

    private List<CompletionItem> complete(String textWithMarker) {
        int caret = textWithMarker.indexOf('|');
        String text = textWithMarker.substring(0, caret) + textWithMarker.substring(caret + 1);
        return provider.getCompletions(ContextAnalyzer.analyze(text, caret));
    }

    private static List<String> labels(List<CompletionItem> items) {
        return items.stream().map(CompletionItem::getLabel).toList();
    }
}
