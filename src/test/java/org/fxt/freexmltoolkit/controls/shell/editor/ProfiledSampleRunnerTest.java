package org.fxt.freexmltoolkit.controls.shell.editor;

import static org.junit.jupiter.api.Assertions.*;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.fxt.freexmltoolkit.domain.GeneratedFile;
import org.fxt.freexmltoolkit.domain.GenerationProfile;
import org.fxt.freexmltoolkit.domain.GenerationStrategy;
import org.fxt.freexmltoolkit.domain.XPathInfo;
import org.fxt.freexmltoolkit.domain.XPathRule;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * UI-free runner that drives the profiled XML generator (per-XPath rules, named profiles, batch) for
 * the shell — the foundation for the advanced "Generate Sample XML" UI. Wraps
 * {@link org.fxt.freexmltoolkit.service.ProfiledXmlGeneratorService} + {@code XsdDocumentationService}.
 */
class ProfiledSampleRunnerTest {

    private static final String XSD = """
            <?xml version="1.0" encoding="UTF-8"?>
            <xs:schema xmlns:xs="http://www.w3.org/2001/XMLSchema">
              <xs:element name="order">
                <xs:complexType>
                  <xs:sequence>
                    <xs:element name="country" type="xs:string"/>
                  </xs:sequence>
                  <xs:attribute name="id" type="xs:string"/>
                </xs:complexType>
              </xs:element>
            </xs:schema>
            """;

    private File writeXsd(Path tmp) throws Exception {
        Path xsd = tmp.resolve("order.xsd");
        Files.writeString(xsd, XSD);
        return xsd.toFile();
    }

    @Test
    void extractsXPathsFromSchema(@TempDir Path tmp) throws Exception {
        List<XPathInfo> xpaths = ProfiledSampleRunner.extractXPaths(writeXsd(tmp));
        assertFalse(xpaths.isEmpty(), "schema XPaths must be extracted for rule editing");
        assertTrue(xpaths.stream().anyMatch(x -> x.xpath().endsWith("country")),
                "the country element XPath must be present, was: " + xpaths);
    }

    @Test
    void fixedRuleProducesTheLiteralValue(@TempDir Path tmp) throws Exception {
        File xsd = writeXsd(tmp);
        String countryXPath = ProfiledSampleRunner.extractXPaths(xsd).stream()
                .map(XPathInfo::xpath).filter(x -> x.endsWith("country")).findFirst().orElseThrow();

        GenerationProfile profile = new GenerationProfile("test");
        profile.addRule(new XPathRule(countryXPath, GenerationStrategy.FIXED,
                java.util.Map.of("value", "AT")));

        String xml = ProfiledSampleRunner.generate(xsd, profile);
        assertFalse(xml.startsWith("ERROR"), xml);
        assertTrue(xml.contains("<country>AT</country>"),
                "the FIXED rule value must appear in the generated XML, was:\n" + xml);
    }

    /** Ten types that each contain all others: far more paths than fit into memory. */
    private static File entangled(Path tmp) throws Exception {
        StringBuilder xsd = new StringBuilder("<xs:schema xmlns:xs=\"http://www.w3.org/2001/XMLSchema\">"
                + "<xs:element name=\"root\" type=\"T0\"/>");
        for (int type = 0; type < 10; type++) {
            xsd.append("<xs:complexType name=\"T").append(type).append("\"><xs:sequence>")
                    .append("<xs:element name=\"value\" type=\"xs:string\" minOccurs=\"0\"/>");
            for (int child = 0; child < 10; child++) {
                xsd.append("<xs:element name=\"e").append(child).append("\" type=\"T").append(child)
                        .append("\" minOccurs=\"0\"/>");
            }
            xsd.append("</xs:sequence></xs:complexType>");
        }
        return Files.writeString(tmp.resolve("entangled.xsd"), xsd.append("</xs:schema>")).toFile();
    }

    @Test
    void aRuleReachesDeepIntoTypesThatContainEachOther(@TempDir Path tmp) throws Exception {
        File xsd = entangled(tmp);
        for (boolean mandatoryOnly : new boolean[]{true, false}) {
            GenerationProfile profile = new GenerationProfile("deep");
            profile.setMandatoryOnly(mandatoryOnly);
            profile.setMaxOccurrences(1);
            profile.addRule(new XPathRule("/root/e3/e7/e2/e9/value", GenerationStrategy.FIXED,
                    java.util.Map.of("value", "deep down")));
            String xml = ProfiledSampleRunner.generate(xsd, profile);
            assertTrue(xml.contains("<value>deep down</value>"), xml.substring(0, Math.min(500, xml.length())));
        }
    }

    @Test
    void aSchemaWithTooManyPathsOffersThoseNearTheRoot(@TempDir Path tmp) throws Exception {
        ProfiledSampleRunner.OfferedPaths offered = ProfiledSampleRunner.offeredPaths(entangled(tmp));
        assertFalse(offered.complete());
        assertEquals(ProfiledSampleRunner.MAX_OFFERED_PATHS, offered.paths().size());
        List<String> paths = offered.paths().stream().map(XPathInfo::xpath).toList();
        assertEquals(List.of("/root", "/root/value", "/root/e0", "/root/e0/value"), paths.subList(0, 4));
        assertTrue(paths.contains("/root/e9/e9/value"));
        assertTrue(ProfiledSampleRunner.offeredPaths(writeXsd(tmp)).complete());
    }

    @Test
    void aRuleSelectsItsBranchInNestedChoices(@TempDir Path tmp) throws Exception {
        StringBuilder branches = new StringBuilder();
        for (int i = 0; i < 12; i++) {
            branches.append("<xs:choice><xs:element name=\"a").append(i).append("\" type=\"xs:string\"/><xs:element name=\"b")
                    .append(i).append("\" type=\"xs:string\"/></xs:choice>");
        }
        Path xsd = Files.writeString(tmp.resolve("choices.xsd"), "<xs:schema xmlns:xs=\"http://www.w3.org/2001/XMLSchema\">"
                + "<xs:element name=\"root\"><xs:complexType><xs:choice>" + branches
                + "</xs:choice></xs:complexType></xs:element></xs:schema>");
        GenerationProfile profile = new GenerationProfile("branch");
        profile.addRule(new XPathRule("/root/b7", GenerationStrategy.FIXED, java.util.Map.of("value", "chosen")));
        for (int run = 0; run < 10; run++) {
            String xml = ProfiledSampleRunner.generate(xsd.toFile(), profile);
            assertTrue(xml.contains("<b7>chosen</b7>"), xml);
        }
    }

    @Test
    void elementsOfAnIncludedFileAreOffered(@TempDir Path tmp) throws Exception {
        writeXsd(tmp);
        Path main = Files.writeString(tmp.resolve("main.xsd"), "<xs:schema xmlns:xs=\"http://www.w3.org/2001/XMLSchema\">"
                + "<xs:include schemaLocation=\"order.xsd\"/></xs:schema>");
        ProfiledSampleRunner.OfferedPaths offered = ProfiledSampleRunner.offeredPaths(main.toFile());
        assertTrue(offered.complete());
        assertEquals(java.util.Set.of("/order", "/order/country", "/order/@id"),
                offered.paths().stream().map(XPathInfo::xpath).collect(java.util.stream.Collectors.toSet()));
    }

    @Test
    void theLanguagesAreReadWithoutBuildingTheTree(@TempDir Path tmp) throws Exception {
        String text = Files.readString(entangled(tmp).toPath());
        Files.writeString(tmp.resolve("types.xsd"), text.replace("<xs:element name=\"root\" type=\"T0\"/>",
                "<xs:annotation><xs:documentation xml:lang=\"DE\">x</xs:documentation></xs:annotation>"));
        Path main = Files.writeString(tmp.resolve("main.xsd"), "<xs:schema xmlns:xs=\"http://www.w3.org/2001/XMLSchema\">"
                + "<xs:include schemaLocation=\"types.xsd\"/><xs:element name=\"root\" type=\"T0\"><xs:annotation>"
                + "<xs:documentation>y</xs:documentation></xs:annotation></xs:element></xs:schema>");
        assertEquals(java.util.Set.of("default", "de"), DocumentationRunner.discoverLanguages(main.toFile()));
    }

    @Test
    void batchGeneratesMultipleNamedFiles(@TempDir Path tmp) throws Exception {
        File xsd = writeXsd(tmp);
        GenerationProfile profile = new GenerationProfile("batch");
        profile.setBatchCount(3);
        profile.setFileNamePattern("order_{seq:3}.xml");

        List<GeneratedFile> files = ProfiledSampleRunner.generateBatch(xsd, profile);
        assertEquals(3, files.size(), "batchCount files must be generated");
        assertTrue(files.stream().allMatch(f -> f.fileName().startsWith("order_")), files.toString());
        assertEquals(3, files.stream().map(GeneratedFile::fileName).distinct().count(),
                "each batch file must have a distinct name");
    }

    @Test
    void writeBatchWritesEachFileToDisk(@TempDir Path tmp) throws Exception {
        File xsd = writeXsd(tmp);
        GenerationProfile profile = new GenerationProfile("batch");
        profile.setBatchCount(2);
        profile.setFileNamePattern("order_{seq:2}.xml");
        List<GeneratedFile> files = ProfiledSampleRunner.generateBatch(xsd, profile);

        Path outDir = Files.createDirectory(tmp.resolve("out"));
        List<File> written = ProfiledSampleRunner.writeBatch(outDir.toFile(), files);

        assertEquals(2, written.size());
        for (File f : written) {
            assertTrue(f.isFile(), "file must exist: " + f);
            assertTrue(Files.readString(f.toPath()).contains("<order"), "file must hold generated XML");
        }
    }

    @Test
    void missingFileYieldsErrorOrEmpty(@TempDir Path tmp) {
        File missing = tmp.resolve("nope.xsd").toFile();
        assertTrue(ProfiledSampleRunner.generate(missing, new GenerationProfile("x")).startsWith("ERROR"));
        assertTrue(ProfiledSampleRunner.extractXPaths(missing).isEmpty());
        assertTrue(ProfiledSampleRunner.generateBatch(missing, new GenerationProfile("x")).isEmpty());
    }
}
