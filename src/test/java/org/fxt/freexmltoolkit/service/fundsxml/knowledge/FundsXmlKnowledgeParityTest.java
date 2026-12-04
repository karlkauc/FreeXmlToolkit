package org.fxt.freexmltoolkit.service.fundsxml.knowledge;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * The Java lookups answer exactly as {@code lookup.py} of github.com/fundsxml/knowledge. The expected answers
 * ({@code fundsxml/knowledge-parity.json}) were produced by the Python lookups on the pack named in the file;
 * run with {@code FXT_FUNDSXML_KNOWLEDGE_PACK=<that pack>}. Regenerate the file after changing either side, with
 * {@code scripts/parity.py <pack> --calls <this file>} of that repo.
 */
@EnabledIfEnvironmentVariable(named = "FXT_FUNDSXML_KNOWLEDGE_PACK", matches = ".+")
class FundsXmlKnowledgeParityTest {

    @Test
    void javaAnswersAsPython() throws Exception {
        FundsXmlKnowledge k = FundsXmlKnowledge.load(Path.of(System.getenv("FXT_FUNDSXML_KNOWLEDGE_PACK")));
        JsonObject expected = JsonParser.parseString(Files.readString(
                Path.of("src/test/resources/fundsxml/knowledge-parity.json"), StandardCharsets.UTF_8)).getAsJsonObject();
        List<String> differences = new ArrayList<>();
        for (JsonElement e : expected.getAsJsonArray("calls")) {
            JsonObject call = e.getAsJsonObject();
            JsonObject a = call.getAsJsonObject("args");
            JsonObject actual = switch (call.get("call").getAsString()) {
                case "find" -> k.findElement(s(a, "query"), s(a, "lang"), s(a, "under"), a.get("limit").getAsInt());
                case "describe" -> k.describe(s(a, "path"), s(a, "attribute"), s(a, "lang"));
                case "map" -> k.mapField(s(a, "template"), s(a, "code"), s(a, "version"), s(a, "path"));
                case "guide" -> k.guide(s(a, "topic"));
                case "changes" -> k.changes(s(a, "version"), s(a, "since"), a.get("limit").getAsInt());
                case "skeleton" -> {
                    List<String> include = new ArrayList<>();
                    a.getAsJsonArray("include").forEach(x -> include.add(x.getAsString()));
                    yield k.skeleton(include);
                }
                default -> k.overview();
            };
            if (!actual.equals(call.get("result"))) {
                differences.add(call.get("call").getAsString() + " " + a + "\n  python: " + call.get("result")
                        + "\n  java:   " + actual);
            }
        }
        assertEquals("", String.join("\n", differences));
    }

    private static String s(JsonObject o, String key) {
        JsonElement e = o.get(key);
        return e == null || e.isJsonNull() ? null : e.getAsString();
    }
}
