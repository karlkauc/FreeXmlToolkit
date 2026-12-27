package org.fxt.freexmltoolkit.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import org.fxt.freexmltoolkit.domain.XsdDocumentationData;
import org.fxt.freexmltoolkit.domain.XsdElementPaths;
import org.fxt.freexmltoolkit.domain.XsdExtendedElement;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** {@link XsdDocumentationService#processXsdOnDemand}: the same declarations as the full tree, but only those asked for. */
class XsdOnDemandExpansionTest {

    @TempDir
    Path dir;

    private static XsdDocumentationData onDemand(Path xsd) throws Exception {
        XsdDocumentationService service = new XsdDocumentationService();
        service.setXsdFilePath(xsd.toString());
        service.processXsdOnDemand(XsdDocumentationService.MarkdownMode.ALL);
        return service.xsdDocumentationData;
    }

    private Path schema(String name, String body) throws Exception {
        return Files.writeString(dir.resolve(name),
                "<xs:schema xmlns:xs=\"http://www.w3.org/2001/XMLSchema\">" + body + "</xs:schema>");
    }

    private static XsdExtendedElement find(XsdDocumentationData data, String path) {
        return XsdElementPaths.find(data, List.of(path.split("/")));
    }

    /** Names, types and obligation of everything directly inside an element, compositors included. */
    private static List<String> content(XsdExtendedElement element, Map<String, XsdExtendedElement> map) {
        List<String> out = new ArrayList<>();
        for (String key : element.getChildren()) {
            XsdExtendedElement child = map.get(key);
            out.add(child.getElementName() + ":" + child.getElementType() + ":" + child.isMandatory());
            if ("(container)".equals(child.getElementType())) {
                out.addAll(content(child, map));
                out.add(")");
            }
        }
        return out;
    }

    @ParameterizedTest
    @ValueSource(strings = {"src/main/resources/examples/getting-started/order.xsd", "src/test/resources/FundsXML_306.xsd",
            "src/test/resources/FundsXML_420.xsd"})
    void everyPathOfTheFullTreeHasTheSameContent(String file) throws Exception {
        Path xsd = Path.of(file);
        XsdDocumentationService full = new XsdDocumentationService();
        full.setXsdFilePath(file);
        full.setEagerSampleData(false);
        full.setSourceSnippets(false);
        full.processXsd(true);
        XsdDocumentationData all = full.xsdDocumentationData;
        XsdDocumentationData lazy = onDemand(xsd);

        List<String> paths = all.getExtendedXsdElementMap().keySet().stream()
                .filter(key -> !key.contains("@") && !key.contains(":"))
                .map(key -> String.join("/", Arrays.stream(key.substring(1).split("/"))
                        .filter(s -> !s.matches("(SEQUENCE|CHOICE|ALL)_\\d+"))
                        .map(s -> s.replaceAll("\\[\\d+]", "")).toList()))
                .distinct().sorted().limit(5_000).toList();
        assertFalse(paths.isEmpty());
        for (String path : paths) {
            XsdExtendedElement expected = find(all, path);
            XsdExtendedElement actual = find(lazy, path);
            if (expected == null) {
                continue; // the root compositor itself
            }
            assertNotNull(actual, path);
            assertEquals(expected.getElementType(), actual.getElementType(), path);
            assertEquals(expected.isMandatory(), actual.isMandatory(), path);
            List<String> old = content(expected, all.getExtendedXsdElementMap());
            List<String> now = content(actual, lazy.getExtendedXsdElementMap());
            // the full tree cuts a recursion, on demand it goes on: nothing may be missing
            assertTrue(now.containsAll(old), () -> path + ": " + old + " / " + now);
        }
    }

    /** Twelve types, each containing all others: the full tree has a path for every order of them. */
    private Path entangled() throws Exception {
        StringBuilder body = new StringBuilder("<xs:element name=\"root\" type=\"T0\"/>");
        for (int type = 0; type < 12; type++) {
            body.append("<xs:complexType name=\"T").append(type).append("\"><xs:sequence>");
            for (int child = 0; child < 12; child++) {
                body.append("<xs:element name=\"e").append(child).append("\" type=\"T").append(child)
                        .append("\" minOccurs=\"0\"/>");
            }
            body.append("</xs:sequence><xs:attribute name=\"a").append(type).append("\"/></xs:complexType>");
        }
        return schema("entangled.xsd", body.toString());
    }

    @Test
    @Timeout(value = 30, unit = TimeUnit.SECONDS)
    void typesThatContainEachOtherLoadWithoutTheirProduct() throws Exception {
        XsdDocumentationData data = onDemand(entangled());
        assertEquals(1, data.getExtendedXsdElementMap().size(), "only the root before anyone asks");

        XsdExtendedElement deep = find(data, "root/e3/e7/e3/e3/e11");
        assertEquals("T11", deep.getElementType());
        assertEquals(1, deep.getChildren().stream().filter(key -> key.endsWith("/@a11")).count());
        assertTrue(data.getExtendedXsdElementMap().size() < 150, "size " + data.getExtendedXsdElementMap().size());
    }

    @Test
    void severalThreadsReadTheSameContentOnce() throws Exception {
        XsdDocumentationData data = onDemand(entangled());
        CyclicBarrier together = new CyclicBarrier(8);
        Callable<Integer> read = () -> {
            together.await();
            return content(find(data, "root/e1/e2/e3"), data.getExtendedXsdElementMap()).size();
        };
        try (var pool = Executors.newFixedThreadPool(8)) {
            for (var size : pool.invokeAll(java.util.Collections.nCopies(8, read))) {
                assertEquals(15, size.get(), "compositor, twelve elements, its end, one attribute");
            }
        }
    }

    @Test
    void elementsOfAnIncludedFileAreRoots() throws Exception {
        schema("elements.xsd", "<xs:element name=\"article\"><xs:complexType><xs:sequence>"
                + "<xs:element name=\"title\" type=\"xs:string\"/></xs:sequence></xs:complexType></xs:element>");
        XsdDocumentationData data = onDemand(schema("driver.xsd", "<xs:include schemaLocation=\"elements.xsd\"/>"));
        assertEquals("xs:string", find(data, "article/title").getElementType());
    }

    @Test
    void aPathThatLeavesTheSchemaIsPickedUpAtTheNextDeclaration() throws Exception {
        XsdDocumentationData data = onDemand(schema("closest.xsd", "<xs:element name=\"root\"><xs:complexType>"
                + "<xs:sequence><xs:element name=\"a\"><xs:complexType><xs:sequence>"
                + "<xs:element name=\"value\" type=\"xs:int\"/></xs:sequence></xs:complexType></xs:element>"
                + "<xs:element name=\"b\"><xs:complexType><xs:sequence>"
                + "<xs:element name=\"value\" type=\"xs:date\"/></xs:sequence></xs:complexType></xs:element>"
                + "</xs:sequence></xs:complexType></xs:element>"));
        assertNull(find(data, "unknown/b/value"));
        assertEquals("xs:date", XsdElementPaths.findClosest(data, List.of("unknown", "b", "value")).getElementType());
        assertEquals(2, data.declarationsNamed("value").size());
        assertNull(XsdElementPaths.findClosest(data, List.of("root", "nowhere")));
    }

    @Test
    void aNameInTwoBranchesOfAChoiceIsFollowedInBoth() throws Exception {
        XsdDocumentationData data = onDemand(schema("branches.xsd", "<xs:element name=\"root\"><xs:complexType>"
                + "<xs:choice><xs:sequence><xs:element name=\"x\" type=\"xs:string\"/></xs:sequence>"
                + "<xs:sequence><xs:element name=\"y\" type=\"xs:string\"/><xs:element name=\"x\" type=\"X\"/></xs:sequence>"
                + "</xs:choice></xs:complexType></xs:element><xs:complexType name=\"X\"><xs:sequence>"
                + "<xs:element name=\"inner\" type=\"xs:int\"/></xs:sequence></xs:complexType>"));
        assertEquals("xs:int", find(data, "root/x/inner").getElementType());
    }
}
