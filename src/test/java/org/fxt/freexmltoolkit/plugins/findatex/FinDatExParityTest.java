package org.fxt.freexmltoolkit.plugins.findatex;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Stream;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * The check finds what the reference implementation finds. {@code src/test/resources/findatex/} holds the
 * synthetic sample files of the findatex-validator project (Apache 2.0) and {@code expected.json}: per file
 * the rule ids, instruments and severities that project's engine (1.0.23) reports for it. Compared are the
 * number of findings per rule id and severity. Deliberate differences are listed in {@link #STRICTER} and
 * {@link #COVERED_ELSEWHERE}.
 */
@DisplayName("FinDatEx check: parity with the reference validator")
class FinDatExParityTest {

    /** Findings only this check has: the reference does not look at these values. */
    private static final Set<String> STRICTER = Set.of(
            // the portfolio's own identification code is an ISIN when its type is 1
            "TPT ISIN/1/2",
            // Y / N fields and the file's date and time: the reference takes any text
            "EMT FORMAT/6", "EPT FORMAT/5", "EET FORMAT/7");

    /** Reference rules this check reports under another id. */
    private static final Map<String, String> COVERED_ELSEWHERE = Map.of(
            // the coupon frequency is a closed list: FORMAT/38 already says so
            "XF-08/COUPON_FREQUENCY", "FORMAT/38");

    static Stream<String> files() throws Exception {
        return expected().keySet().stream();
    }

    private static JsonObject expected() throws Exception {
        try (InputStream in = FinDatExParityTest.class.getResourceAsStream("/findatex/expected.json")) {
            return JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("files")
    void sameFindings(String name) throws Exception {
        JsonObject expected = expected().getAsJsonObject(name);
        String template = expected.get("template").getAsString();
        // the reference names EPT versions V2.0 / V2.1, the template itself V20 / V21
        String version = template.equals("EPT") ? expected.get("version").getAsString().replace(".", "")
                : expected.get("version").getAsString();
        File source = new File(FinDatExParityTest.class.getResource("/findatex/" + name).toURI());
        String text = name.endsWith(".csv") ? Files.readString(source.toPath()) : FinDatExPlugin.excelToCsv(source);
        FinDatExFile file = FinDatExFile.parse(text, FinDatExSamples.template(template, version)).orElseThrow();
        assertEquals(expected.get("rows").getAsInt(), file.records().size(), "instruments");

        List<String> requested = new ArrayList<>();
        expected.getAsJsonArray("profiles").forEach(p -> requested.add(p.getAsString()));
        // EET: every profile is asked for, the file declares which ones apply to it
        FinDatExCheck.Result result = FinDatExCheck.run(file, template.equals("EET") ? null : requested);
        assertEquals(requested, result.profiles(), "profiles");

        Map<String, Integer> want = new TreeMap<>();
        for (JsonElement element : expected.getAsJsonArray("findings")) {
            JsonArray finding = element.getAsJsonArray();
            String rule = finding.get(0).getAsString();
            if (COVERED_ELSEWHERE.containsKey(rule)) {
                String other = COVERED_ELSEWHERE.get(rule);
                assertTrue(result.findings().stream().anyMatch(f -> f.rule().equals(other)), rule + " as " + other);
                continue;
            }
            want.merge(key(rule, finding.get(2).getAsString()), 1, Integer::sum);
        }
        Map<String, Integer> got = new TreeMap<>();
        for (FinDatExFinding finding : result.findings()) {
            for (String rule : finding.ruleIds()) {
                if (!STRICTER.contains(template + " " + rule)) {
                    got.merge(key(rule, finding.severity().name()), Math.max(1, finding.occurrences()), Integer::sum);
                }
            }
        }
        assertEquals(want, got);
    }

    /** The version rule is an error in the reference and a warning here: the file is still checked. */
    private static String key(String rule, String severity) {
        return rule.startsWith("XF-15/") ? rule : rule + " " + severity;
    }

    @Test
    @DisplayName("the samples cover every template")
    void coverage() throws Exception {
        assertEquals(38, expected().size());
        for (String folder : List.of("tpt/", "tpt/v8/", "emt/", "ept/", "eet/")) {
            assertTrue(expected().keySet().stream().anyMatch(name -> name.startsWith(folder)), folder);
        }
    }
}
