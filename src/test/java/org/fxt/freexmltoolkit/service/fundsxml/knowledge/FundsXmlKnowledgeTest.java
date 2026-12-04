package org.fxt.freexmltoolkit.service.fundsxml.knowledge;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.google.gson.JsonObject;

class FundsXmlKnowledgeTest {

    @TempDir
    Path temp;

    private FundsXmlKnowledge pack() throws Exception {
        return FundsXmlKnowledge.load(KnowledgeTestPacks.write(temp, "4.2.12"));
    }

    @Test
    void wordsSplitCamelCaseAndUmlauts() {
        assertEquals(List.of("total", "net", "asset", "value"), FundsXmlKnowledge.words("TotalNetAssetValue"));
        assertEquals(List.of("isin", "code"), FundsXmlKnowledge.words("ISINCode"));
        assertEquals(List.of("ruecknahmepreis"), FundsXmlKnowledge.words("Rücknahmepreis"));
        assertEquals(List.of("gross", "aenderung"), FundsXmlKnowledge.words("Groß Änderung"));
    }

    @Test
    void pathsAcceptPrefixesPositionsAndTails() throws Exception {
        assertEquals("/FundsXML4/Funds/Fund", FundsXmlKnowledge.normalisePath("fx:FundsXML4/fx:Funds/Fund[2]"));
        JsonObject d = pack().describe("ControlData/ContentDate", null, "en");
        assertTrue(d.get("found").getAsBoolean());
        assertEquals("/FundsXML4/ControlData/ContentDate", d.get("path").getAsString());
        assertEquals("4.2.12", d.get("since").getAsString());
        assertEquals("TPT", d.getAsJsonArray("datapoints").get(0).getAsJsonObject().get("template").getAsString());
    }

    @Test
    void anUnknownPathNamesTheNearestOne() throws Exception {
        JsonObject d = pack().describe("/FundsXML4/ControlData/Nothing", null, "en");
        assertFalse(d.get("found").getAsBoolean());
        assertEquals("/FundsXML4/ControlData", d.get("nearest_existing_path").getAsString());
    }

    @Test
    void findsByMeaningAndMapsDatapoints() throws Exception {
        FundsXmlKnowledge k = pack();
        assertEquals("ContentDate", k.findElement("content date", "en", null, 5).getAsJsonArray("results")
                .get(0).getAsJsonObject().get("name").getAsString());
        JsonObject m = k.mapField("Solvency II", "1", "8", null);
        assertTrue(m.get("found").getAsBoolean());
        assertEquals("8.0", m.get("version").getAsString());
        assertTrue(k.mapField("XYZ", "1", null, null).has("error"));
    }

    @Test
    void versionsCompareNumerically() {
        assertTrue(FundsXmlKnowledge.compareVersions("4.2.10", "4.2.9") > 0);
        assertTrue(FundsXmlKnowledge.compareVersions("4.2.12-unreleased", "4.2.11") > 0);
        assertEquals(0, FundsXmlKnowledge.compareVersions("8.0", "8.0"));
    }
}
