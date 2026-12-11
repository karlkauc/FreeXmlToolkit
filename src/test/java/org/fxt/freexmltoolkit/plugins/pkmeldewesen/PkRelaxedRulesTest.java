package org.fxt.freexmltoolkit.plugins.pkmeldewesen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.fxt.freexmltoolkit.plugin.DocumentValidator;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Rules the regulator does not check ({@link PkRuleCheck.Options#relaxedRules}): their errors and warnings become
 * info, in the findings and in the HTML report; and the rule stylesheet stored in the taxonomy folder.
 */
class PkRelaxedRulesTest {

    private static String xml;

    @BeforeAll
    static void load() throws Exception {
        try (InputStream in = PkRelaxedRulesTest.class.getResourceAsStream("/pkmeldewesen/rules-pfq.xml")) {
            xml = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @AfterEach
    void bundledRules() {
        PkRuleCheck.setRulesLocator(null);
    }

    private static List<PkRuleCheck.Finding> of(List<PkRuleCheck.Finding> findings, String id) {
        return findings.stream().filter(f -> f.rule().id().equals(id)).toList();
    }

    @Test
    void relaxedRulesAreInfoOnly() throws Exception {
        List<PkRuleCheck.Finding> strict = PkRuleCheck.run(xml, "rules-pfq.xml", PkRuleCheck.Options.defaults());
        PkRuleCheck.Options options = PkRuleCheck.Options.defaults()
                .withRelaxedRules(Map.of("PK_186", "FMA prüft das nicht", "PK_VA22", ""));
        List<PkRuleCheck.Finding> relaxed = PkRuleCheck.run(xml, "rules-pfq.xml", options);

        assertFalse(of(strict, "PK_186").isEmpty());
        assertEquals(strict.size(), relaxed.size(), "nothing is hidden");
        for (String id : List.of("PK_186", "PK_VA22")) {
            assertEquals(of(strict, id).size(), of(relaxed, id).size(), id);
            assertTrue(of(relaxed, id).stream().allMatch(f -> "I".equals(f.status()) && "info".equals(f.severity())
                    && f.relaxed() && f.message().contains("(not checked by the regulator")), id);
        }
        assertTrue(of(relaxed, "PK_41").stream().allMatch(f -> "E".equals(f.status())), "other rules unchanged");
        assertTrue(relaxed.stream().noneMatch(f -> f.rule().id().equals("INT_AA2")), "key figures stay no findings");
    }

    @Test
    void theWarningOfAToleranceIsRelaxedToo() throws Exception {
        PkRuleCheck.Options lenient = new PkRuleCheck.Options(new java.math.BigDecimal("60"),
                new java.math.BigDecimal("10"), java.math.BigDecimal.TWO, java.math.BigDecimal.TEN, 25, true,
                Map.of("PK_186", ""));
        PkRuleCheck.Finding f = PkRuleCheck.run(xml, "rules-pfq.xml", lenient).stream()
                .filter(x -> x.rule().id().equals("PK_186") && x.vrg().equals("1")).findFirst().orElseThrow();
        assertEquals("I", f.status());
    }

    @Test
    void theValidatorReportsThemAsInfo() {
        PkRuleValidator validator = new PkRuleValidator(() -> true,
                () -> PkRuleCheck.Options.defaults().withRelaxedRules(Map.of("PK_186", "")));
        List<DocumentValidator.Problem> problems = validator.validate(xml, "x.xml");
        assertTrue(problems.stream().filter(p -> p.message().startsWith("V80020 "))
                .allMatch(p -> "info".equals(p.severity())), problems.toString());
    }

    @Test
    void theReportListsThemWithTheirReason() throws Exception {
        String html = PkRuleCheck.htmlReport(xml, "rules-pfq.xml",
                PkRuleCheck.Options.defaults().withRelaxedRules(Map.of("PK_186", "FMA prüft das nicht")));
        assertTrue(html.contains("id=\"relaxed\""));
        assertTrue(html.contains("FMA prüft das nicht"));
        assertTrue(html.contains("von der Aufsicht nicht geprüft"));
        assertFalse(PkRuleCheck.htmlReport(xml, "rules-pfq.xml", PkRuleCheck.Options.defaults()).contains("id=\"relaxed\""));
        assertTrue(PkRuleCheck.Options.defaults().withRelaxedRules(Map.of("PK_186", "")).describe().contains("PK_186"));
    }

    @Test
    void theSettingKeepsIdsAndReasons() {
        Map<String, String> rules = new LinkedHashMap<>();
        rules.put("PK_261_2", "FMA: Kategorie 8; nicht geprüft = so");
        rules.put("VDL010", "");
        rules.put("PK_7", "Backslash \\ und Ümlaut");
        String stored = PkSettings.encodeRelaxed(rules);
        assertEquals(rules, PkSettings.decodeRelaxed(stored));
        assertEquals(List.of("PK_261_2", "VDL010", "PK_7"), List.copyOf(PkSettings.decodeRelaxed(stored).keySet()));
        assertEquals(Map.of(), PkSettings.decodeRelaxed(""));
        assertEquals(Map.of("A", "", "B", "x"), PkSettings.decodeRelaxed(" A ; ;B=x"));
    }

    @Test
    void theTaxonomyFolderHoldsTheRules(@TempDir Path tmp) throws Exception {
        PkTaxonomy taxonomy = new PkTaxonomy(tmp);
        Path dir = taxonomy.ensureBundled();
        Path rules = dir.resolve(PkTaxonomy.RULES_FILE);
        assertTrue(Files.isRegularFile(rules));
        assertEquals(rules, taxonomy.activeRules());
        assertFalse(taxonomy.rulesCustomised(PkTaxonomy.BUNDLED_VERSION));
        byte[] bundled;
        try (InputStream in = PkTaxonomy.class.getResourceAsStream(PkRuleCatalog.PFQ_RULES)) {
            bundled = in.readAllBytes();
        }
        assertEquals(PkTaxonomy.sha256(bundled), PkTaxonomy.sha256(Files.readAllBytes(rules)));

        // the checks run the taxonomy's copy: a changed message shows in the findings
        String changed = Files.readString(rules).replace("name=\"Credit quality step (internes Rating) SubBestand\"",
                "name=\"Credit quality step\"").replaceFirst("(<rule id=\"PK_186\"[^>]*name=\")[^\"]*\"", "$1Eigene Summe\"");
        Files.writeString(rules, changed);
        assertTrue(taxonomy.rulesCustomised(PkTaxonomy.BUNDLED_VERSION));
        PkRuleCheck.setRulesLocator(taxonomy::activeRules);
        assertEquals("Eigene Summe", PkRuleCatalog.active().rule("PK_186").name());
        assertTrue(PkRuleCheck.run(xml, "rules-pfq.xml", PkRuleCheck.Options.defaults()).stream()
                .anyMatch(f -> f.message().startsWith("V80020 Eigene Summe")));

        // a changed copy is the user's: a new session does not overwrite it
        new PkTaxonomy(tmp).ensureBundled();
        assertEquals(changed, Files.readString(rules));
    }

    @Test
    void anUnchangedOlderCopyFollowsTheApplication(@TempDir Path tmp) throws Exception {
        Path dir = new PkTaxonomy(tmp).ensureBundled();
        Path rules = dir.resolve(PkTaxonomy.RULES_FILE);
        String old = "<xsl:stylesheet/>";
        Files.writeString(rules, old);
        Files.writeString(dir.resolve(PkTaxonomy.RULES_MARKER), PkTaxonomy.sha256(old.getBytes(StandardCharsets.UTF_8)));
        PkTaxonomy next = new PkTaxonomy(tmp);
        assertTrue(Files.readString(next.activeRules()).contains("<rule id=\"PK_261_2\""));
        assertFalse(next.rulesCustomised(PkTaxonomy.BUNDLED_VERSION));
    }

    @Test
    void ownRulesSurviveAnImportAndAZipMayBringThem(@TempDir Path tmp) throws Exception {
        PkTaxonomy taxonomy = new PkTaxonomy(tmp);
        Path zip = tmp.resolve("t.zip");
        writeZip(zip, "pk_meldung_pfq_3.0.0.xsd", "<xs:schema/>");
        String version = taxonomy.importZip(zip);
        Path rules = taxonomy.rules(version);
        assertTrue(Files.readString(rules).contains("<rule id=\"PK_261_2\""), "the bundled rules are copied");
        Files.writeString(rules, "<mine/>");
        assertEquals(version, taxonomy.importZip(zip));
        assertEquals("<mine/>", Files.readString(taxonomy.rules(version)), "kept across a new import");

        Path withRules = tmp.resolve("r.zip");
        writeZip(withRules, "pk_meldung_pfq_3.1.0.xsd", "<xs:schema/>", "rules/" + PkTaxonomy.RULES_FILE, "<theirs/>");
        String v31 = taxonomy.importZip(withRules);
        assertEquals("<theirs/>", Files.readString(taxonomy.rules(v31)));
        assertTrue(taxonomy.rulesCustomised(v31));
    }

    private static void writeZip(Path zip, String... entries) throws Exception {
        try (var out = new java.util.zip.ZipOutputStream(Files.newOutputStream(zip))) {
            for (int i = 0; i < entries.length; i += 2) {
                out.putNextEntry(new java.util.zip.ZipEntry(entries[i]));
                out.write(entries[i + 1].getBytes(StandardCharsets.UTF_8));
                out.closeEntry();
            }
        }
    }
}
