package org.fxt.freexmltoolkit.plugins.pkmeldewesen;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;

import org.fxt.freexmltoolkit.di.ServiceRegistry;
import org.fxt.freexmltoolkit.plugin.PluginManager;
import org.fxt.freexmltoolkit.plugin.ProblemAction;
import org.fxt.freexmltoolkit.plugin.ProblemAction.Problem;
import org.fxt.freexmltoolkit.service.PropertiesService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** "Mark as Not Checked by the Regulator" in the Problems panel's menus, contributed through {@link ProblemAction}. */
class PkProblemActionsTest {

    @TempDir
    Path store;
    private PropertiesService props;
    private Function<String, Optional<String>> asker;

    @BeforeEach
    void setUp() {
        ServiceRegistry.initialize();
        props = ServiceRegistry.get(PropertiesService.class);
        System.setProperty("fxt.pk.dir", store.toString());
        props.set(PkSettings.ENABLED, "true");
        props.set(PkSettings.RULES_RELAXED, "");
        asker = PkProblemActions.reasonAsker;
        PluginManager.getInstance().resetForTesting();
    }

    @AfterEach
    void tearDown() {
        PkProblemActions.reasonAsker = asker;
        props.set(PkSettings.ENABLED, "");
        props.set(PkSettings.RULES_RELAXED, "");
        System.clearProperty("fxt.pk.dir");
        PkRuleCheck.setRulesLocator(null);
        PluginManager.getInstance().resetForTesting();
    }

    private static Problem pk(String code) {
        return new Problem(PkRuleValidator.NAME, "error", code, code + " …", 12);
    }

    @Test
    void theRuleOfTheFindingsIsFoundByItsCode() {
        PkRuleCatalog catalog = PkRuleCatalog.pfq();
        assertEquals("PK_64", PkProblemActions.ruleOf(List.of(pk("VA00033"), pk("VA00033")), catalog).id());
        assertEquals("PK_261_2", PkProblemActions.ruleOf(List.of(pk("PK_261_2")), catalog).id());
        assertNull(PkProblemActions.ruleOf(List.of(pk("VA00033"), pk("PK_261_2")), catalog), "two rules");
        assertNull(PkProblemActions.ruleOf(List.of(new Problem("XSD", "error", "cvc-type", "x", 1)), catalog));
        assertNull(PkProblemActions.ruleOf(List.of(pk("INT_A02")), catalog), "additional checks are no FMA rules");
        assertNull(PkProblemActions.ruleOf(List.of(pk("NOPE")), catalog));
    }

    @Test
    void marksAndUnmarksTheRuleFromTheMenu() {
        PluginManager manager = PluginManager.getInstance();
        manager.loadAll();
        List<ProblemAction.Entry> entries = manager.problemEntries(List.of(pk("PK_261_2")));
        assertEquals(1, entries.size(), entries.toString());
        ProblemAction.Entry relax = entries.getFirst();
        assertEquals("pk-problem-relax", relax.id());
        assertTrue(relax.text().contains("PK_261_2"), relax.text());

        PkProblemActions.reasonAsker = code -> Optional.empty();
        relax.action().accept(null);
        assertTrue(PkSettings.ruleOptions().relaxedRules().isEmpty(), "cancelled");

        PkProblemActions.reasonAsker = code -> Optional.of(" FMA prüft Kategorie 8 nicht ");
        relax.action().accept(null);
        assertEquals(java.util.Map.of("PK_261_2", "FMA prüft Kategorie 8 nicht"), PkSettings.ruleOptions().relaxedRules());

        // the finding is info now, and the menu offers the way back
        ProblemAction.Entry unrelax = manager.problemEntries(
                List.of(new Problem(PkRuleValidator.NAME, "info", "PK_261_2", "x", 3))).getFirst();
        assertEquals("pk-problem-unrelax", unrelax.id());
        unrelax.action().accept(null);
        assertTrue(PkSettings.ruleOptions().relaxedRules().isEmpty());
    }

    @Test
    void nothingWhileTheExtensionIsOff() {
        props.set(PkSettings.ENABLED, "false");
        PluginManager manager = PluginManager.getInstance();
        manager.loadAll();
        assertTrue(manager.problemEntries(List.of(pk("PK_261_2"))).isEmpty());
    }
}
