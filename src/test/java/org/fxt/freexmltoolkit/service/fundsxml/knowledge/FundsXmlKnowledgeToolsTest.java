package org.fxt.freexmltoolkit.service.fundsxml.knowledge;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.List;

import org.fxt.freexmltoolkit.plugin.PluginAiTool;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.google.gson.JsonParser;

class FundsXmlKnowledgeToolsTest {

    @TempDir
    Path temp;

    private PluginAiTool tool(String name, boolean enabled) {
        var tools = new FundsXmlKnowledgeTools(new FundsXmlKnowledgeStore(temp), () -> "4.2.11", () -> enabled);
        return tools.tools().stream().filter(t -> t.name().equals(name)).findFirst().orElseThrow();
    }

    @Test
    void toolsWithValidSchemasOfferedWhileFundsXmlIsOn() {
        var tools = new FundsXmlKnowledgeTools(new FundsXmlKnowledgeStore(temp), () -> null, () -> true).tools();
        assertEquals(List.of("fundsxml_overview", "fundsxml_find_element", "fundsxml_describe", "fundsxml_map_field",
                        "fundsxml_modelling_guide", "fundsxml_changes", "fundsxml_skeleton",
                        "fundsxml_coverage"),
                tools.stream().map(PluginAiTool::name).toList());
        tools.forEach(t -> assertTrue(JsonParser.parseString(t.inputSchema()).isJsonObject()));
        assertFalse(tool("fundsxml_describe", false).available());
    }

    @Test
    void withoutAPackTheResultSaysHowToGetOne() {
        PluginAiTool.Result r = tool("fundsxml_describe", true).call("{\"path\": \"ControlData\"}");
        assertTrue(r.error());
        assertTrue(r.text().contains("FundsXML extension"), r.text());
    }

    @Test
    void answersFromThePackOfTheActiveVersion() throws Exception {
        KnowledgeTestPacks.write(temp, "4.2.11");
        KnowledgeTestPacks.write(temp, "4.2.12-unreleased");
        PluginAiTool.Result r = tool("fundsxml_describe", true).call("{\"path\": \"ControlData/ContentDate\"}");
        assertFalse(r.error(), r.text());
        var json = JsonParser.parseString(r.structuredJson()).getAsJsonObject();
        assertEquals("4.2.11", json.get("schema_version").getAsString());

        r = tool("fundsxml_map_field", true).call("{\"template\": \"XYZ\", \"code\": \"1\"}");
        assertTrue(r.error(), "an unknown template is an error result");

        r = tool("fundsxml_overview", true).call("{\"schema_version\": \"4.2.12-unreleased\"}");
        assertTrue(r.text().contains("installed_schema_versions"));
        assertTrue(r.text().contains("\"schema_version\":\"4.2.12-unreleased\""), r.text());

        // the version in development, asked for by its number
        r = tool("fundsxml_overview", true).call("{\"schema_version\": \"4.2.12\"}");
        assertFalse(r.error(), r.text());
        assertTrue(r.text().contains("\"schema_version\":\"4.2.12-unreleased\""), r.text());
    }

    @Test
    void misuseIsAnIllegalArgument() throws Exception {
        KnowledgeTestPacks.write(temp, "4.2.11");
        assertThrows(IllegalArgumentException.class, () -> tool("fundsxml_describe", true).call("{\"pth\": \"x\"}"));
        assertThrows(IllegalArgumentException.class, () -> tool("fundsxml_describe", true).call("{}"));
        assertThrows(IllegalArgumentException.class,
                () -> tool("fundsxml_find_element", true).call("{\"query\": \"x\", \"lang\": \"it\"}"));
    }

    @Test
    void guideAndChangesAnswerFromThePack() throws Exception {
        KnowledgeTestPacks.write(temp, "4.2.11");
        var guide = JsonParser.parseString(tool("fundsxml_modelling_guide", true).call("{\"topic\": \"root\"}")
                .structuredJson()).getAsJsonObject();
        assertEquals("document-structure", guide.get("id").getAsString());
        var changes = JsonParser.parseString(tool("fundsxml_changes", true).call("{}").structuredJson())
                .getAsJsonObject();
        assertEquals("/FundsXML4/ControlData/ContentDate", changes.getAsJsonArray("changes").get(0).getAsJsonObject()
                .getAsJsonArray("elements").get(0).getAsJsonObject().get("path").getAsString());
        assertThrows(IllegalArgumentException.class,
                () -> tool("fundsxml_changes", true).call("{\"limit\": \"many\"}"));
    }

    @Test
    void skeletonIsValidatedAgainstTheSchemaOfItsVersion() throws Exception {
        KnowledgeTestPacks.write(temp, "4.2.11");
        List<String> checked = new java.util.ArrayList<>();
        var tools = new FundsXmlKnowledgeTools(new FundsXmlKnowledgeStore(temp), () -> "4.2.11", () -> true,
                (version, xml) -> {
                    checked.add(version + ":" + xml);
                    return FundsXmlSkeletonCheck.report(version, List.of());
                });
        PluginAiTool skeleton = tools.tools().stream().filter(t -> t.name().equals("fundsxml_skeleton")).findFirst()
                .orElseThrow();
        var r = JsonParser.parseString(skeleton.call("{\"include\": [\"ControlData/ContentDate\"]}").structuredJson())
                .getAsJsonObject();
        assertEquals("<FundsXML4>\n  <ControlData>\n    <ContentDate>2025-12-31</ContentDate>\n  </ControlData>\n"
                + "</FundsXML4>\n", r.get("xml").getAsString());
        assertEquals(List.of("4.2.11:" + r.get("xml").getAsString()), checked);
        assertTrue(r.getAsJsonObject("validation").get("valid").getAsBoolean());

        assertTrue(skeleton.call("{\"include\": [\"Nowhere\"]}").error());
        assertThrows(IllegalArgumentException.class, () -> skeleton.call("{\"include\": \"ControlData\"}"));
    }

    @Test
    void withoutTheSchemaTheSkeletonSaysItIsNotValidated() throws Exception {
        KnowledgeTestPacks.write(temp.resolve("knowledge"), "4.2.11");
        var tools = new FundsXmlKnowledgeTools(new FundsXmlKnowledgeStore(temp.resolve("knowledge")), () -> "4.2.11",
                () -> true);
        PluginAiTool skeleton = tools.tools().stream().filter(t -> t.name().equals("fundsxml_skeleton")).findFirst()
                .orElseThrow();
        var r = JsonParser.parseString(skeleton.call("{}").structuredJson()).getAsJsonObject();
        assertFalse(r.getAsJsonObject("validation").get("validated").getAsBoolean());
        assertTrue(r.getAsJsonObject("validation").get("reason").getAsString().contains("4.2.11 is not installed"));
    }

    private static com.google.gson.JsonObject args(String xml) {
        var args = new com.google.gson.JsonObject();
        var d = new com.google.gson.JsonObject();
        d.addProperty("text", xml);
        args.add("xml", d);
        return args;
    }

    private static String doc(String xml) {
        return args(xml).toString();
    }

    private static String tpl(String xml) {
        var a = args(xml);
        a.addProperty("template", "TPT");
        return a.toString();
    }

    @Test
    void coverageCountsTheDatapointsOfTheTemplatesInTheDocument() throws Exception {
        KnowledgeTestPacks.write(temp, "4.2.11");
        PluginAiTool coverage = tool("fundsxml_coverage", true);
        assertEquals(List.of("xml"), coverage.documentInputs());

        var r = JsonParser.parseString(coverage.call(tpl(
                "<FundsXML4><ControlData><ContentDate>2025-12-31</ContentDate></ControlData></FundsXML4>"))
                .structuredJson()).getAsJsonObject().getAsJsonArray("templates").get(0).getAsJsonObject();
        assertEquals("TPT", r.get("template").getAsString());
        assertEquals(1, r.get("filled").getAsInt());
        assertEquals(0, r.get("gaps_total").getAsInt());

        r = JsonParser.parseString(coverage.call(tpl("<FundsXML4><ControlData/></FundsXML4>")).structuredJson())
                .getAsJsonObject().getAsJsonArray("templates").get(0).getAsJsonObject();
        assertEquals(1, r.get("missing").getAsInt());
        assertEquals(1, r.get("required_missing").getAsInt());
        var gap = r.getAsJsonArray("gaps").get(0).getAsJsonObject();
        assertEquals("missing", gap.get("status").getAsString());
        assertTrue(gap.get("required").getAsBoolean());

        r = JsonParser.parseString(coverage.call(tpl(
                "<FundsXML4><ControlData><ContentDate> </ContentDate></ControlData></FundsXML4>")).structuredJson())
                .getAsJsonObject().getAsJsonArray("templates").get(0).getAsJsonObject();
        assertEquals(1, r.get("empty").getAsInt());

        assertTrue(coverage.call(tpl("<FundsXML4/>")).error(), "no template in the document");
        assertTrue(coverage.call(doc("<Other/>")).error());
        assertTrue(coverage.call(doc("<FundsXML4>")).error(), "not well-formed");
        assertTrue(coverage.call(doc("<!DOCTYPE x [<!ENTITY e SYSTEM \"file:///etc/passwd\">]><FundsXML4>&e;</FundsXML4>"))
                .error(), "no DTD");
        assertThrows(IllegalArgumentException.class, () -> coverage.call("{}"));
    }

    @Test
    void coreCoverageListsRecordsAndTheFieldsOfOne() throws Exception {
        KnowledgeTestPacks.write(temp, "4.2.11");
        PluginAiTool coverage = tool("fundsxml_coverage", true);
        var overview = JsonParser.parseString(coverage.call(doc(
                "<FundsXML4><ControlData><ContentDate>2025-12-31</ContentDate></ControlData></FundsXML4>"))
                .structuredJson()).getAsJsonObject();
        var root = overview.getAsJsonArray("records").get(0).getAsJsonObject();
        assertEquals("/FundsXML4", root.get("path").getAsString());
        assertEquals(1, root.get("fields_used").getAsInt());
        assertEquals("TPT 8.0", overview.getAsJsonArray("templates_in_document").get(0).getAsString());

        var a = args("<FundsXML4><ControlData/></FundsXML4>");
        a.addProperty("path", "ControlData");
        var rec = JsonParser.parseString(coverage.call(a.toString()).structuredJson()).getAsJsonObject()
                .getAsJsonArray("records").get(0).getAsJsonObject();
        assertEquals("/FundsXML4/ControlData", rec.get("path").getAsString());
        var gap = rec.getAsJsonArray("required_gaps").get(0).getAsJsonObject();
        assertEquals("ContentDate", gap.get("path").getAsString());
        assertEquals(1, gap.get("missing_in").getAsInt());

        var nowhere = args("<FundsXML4/>");
        nowhere.addProperty("path", "ControlData");
        assertTrue(coverage.call(nowhere.toString()).error(), "the document has no ControlData");
        var both = args("<FundsXML4/>");
        both.addProperty("path", "ControlData");
        both.addProperty("template", "TPT");
        assertThrows(IllegalArgumentException.class, () -> coverage.call(both.toString()));
        var versionOnly = args("<FundsXML4/>");
        versionOnly.addProperty("version", "8");
        assertThrows(IllegalArgumentException.class, () -> coverage.call(versionOnly.toString()));
    }
}
