package org.fxt.freexmltoolkit.plugins.findatex;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.CheckBox;
import javafx.scene.layout.HBox;
import javafx.stage.Stage;
import javafx.stage.Window;

import org.fxt.freexmltoolkit.controls.shell.editor.EditorFileType;
import org.fxt.freexmltoolkit.controls.shell.editor.EditorHost;
import org.fxt.freexmltoolkit.controls.shell.editor.ProblemSubject;
import org.fxt.freexmltoolkit.controls.shell.editor.ValidationProblem;
import org.fxt.freexmltoolkit.plugin.PluginUi;
import org.fxt.freexmltoolkit.plugins.IndustryPanel;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.testfx.framework.junit5.ApplicationExtension;
import org.testfx.framework.junit5.Start;
import org.testfx.util.WaitForAsyncUtils;

/** The FinDatEx side panel: the profiles under OPTIONS follow the document, the check's problems keep their rule. */
@ExtendWith(ApplicationExtension.class)
@DisplayName("FinDatEx panel")
class FinDatExPanelTest {

    private EditorHost host;
    private IndustryPanel panel;

    @Start
    void start(Stage stage) {
        org.fxt.freexmltoolkit.di.ServiceRegistry.initialize();
        FinDatExSettings.setProfiles("TPT", null);
        host = new EditorHost();
        PluginUi ui = new PluginUi() {
            @Override public EditorHost editorHost() { return host; }
            @Override public Window window() { return stage; }
            @Override public void openFile(Path file) { host.openFile(file); }
            @Override public void showActivity(String id) { }
            @Override public void refreshContributions() { }
            @Override public void showEditorBar(Node bar) { }
            @Override public void hideEditorBar() { }
        };
        panel = FinDatExPlugin.panel(ui);
        stage.setScene(new Scene(new HBox(host, panel), 1200, 700));
        stage.show();
    }

    @AfterEach
    void reset() {
        FinDatExSettings.setProfiles("TPT", null);
    }

    private static <T> T fx(java.util.concurrent.Callable<T> action) {
        return WaitForAsyncUtils.waitForAsyncFx(5000, action);
    }

    private List<String> profiles() {
        return fx(() -> panel.lookupAll(".check-box").stream().filter(n -> n.getId() != null
                && n.getId().startsWith("findatex-profile-")).map(n -> n.getId().substring("findatex-profile-".length())
                + (((CheckBox) n).isSelected() ? "*" : "")).toList());
    }

    private List<ValidationProblem> check() throws Exception {
        fx(() -> {
            host.publishValidation(host.validationTarget(), EditorHost.ValidationState.NOT_VALIDATED, 0, "", List.of());
            panel.onCheck();
            return null;
        });
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS, () -> fx(() -> host.validationStatusProperty().get() != null
                && host.validationStatusProperty().get().state() != EditorHost.ValidationState.NOT_VALIDATED));
        return fx(() -> List.copyOf(host.getActiveProblems()));
    }

    @Test
    @DisplayName("profiles follow the document's template; the choice is stored and used by the next check")
    void profilesAndCheck() throws Exception {
        assertEquals(List.of(), profiles(), "no document: nothing to choose");

        Map<String, String> values = FinDatExSamples.filled(FinDatExSamples.template("TPT", "V8.0"), "SOLVENCY_II", "DE31");
        values.put("11_Complete_SCR_delivery", "");
        fx(() -> host.openGeneratedDocument(FinDatExSamples.csv(values), EditorFileType.OTHER, "tpt.csv"));
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS, () -> !profiles().isEmpty());
        assertEquals(List.of("SOLVENCY_II*", "NW_675", "SST", "IORP_EIOPA_ECB"), profiles());

        List<ValidationProblem> problems = check();
        assertEquals(1, problems.size(), problems.toString());
        ValidationProblem problem = problems.getFirst();
        assertEquals("Row 1 (US0378331005): 11_Complete_SCR_delivery: the mandatory field is empty (Solvency II).", problem.message());
        assertEquals("PRESENCE/11", problem.ruleId());
        assertEquals(ValidationProblem.Level.ERROR, problem.level());
        assertEquals(new ProblemSubject(ProblemSubject.Kind.ISIN, "US0378331005", null), problem.subject());
        assertEquals("FINDATEX", problem.source());

        // SST instead of Solvency II: the SCR flag is not asked for, the custodian's name is
        fx(() -> {
            ((CheckBox) panel.lookup("#findatex-profile-SOLVENCY_II")).setSelected(false);
            ((CheckBox) panel.lookup("#findatex-profile-SST")).setSelected(true);
            return null;
        });
        assertEquals(List.of("SST"), FinDatExSettings.profiles(FinDatExSamples.template("TPT", "V7.0")), "one choice for all versions");
        problems = check();
        assertEquals(List.of("PRESENCE/133"), problems.stream().map(ValidationProblem::ruleId).toList());
        assertTrue(problems.getFirst().message().contains("the column is missing; the field is mandatory for SST (FINMA)"),
                problems.getFirst().message());

        // another template: its own profiles, the TPT choice is kept for the next TPT file
        Map<String, String> emt = FinDatExSamples.filled(FinDatExSamples.template("EMT", "V4.3"), "EMT_BASE", null);
        fx(() -> host.openGeneratedDocument(FinDatExSamples.csv(emt), EditorFileType.OTHER, "emt.csv"));
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS, () -> profiles().equals(List.of("EMT_BASE*")));
        assertEquals(List.of(), check());
        fx(() -> host.openGeneratedDocument("<x/>", EditorFileType.XML, "x.xml"));
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS, () -> profiles().isEmpty());
    }

    @Test
    @DisplayName("the status bar badge names the template")
    void badge() {
        var badge = FinDatExPlugin.badgeFor(null, "1000_TPT_Version;12_CIC_code_of_the_instrument\nV8.0;DE31\n");
        assertEquals("FinDatEx TPT", badge.text());
        assertEquals("bi-table", badge.icon());
        assertEquals(null, FinDatExPlugin.badgeFor(null, "<root/>"));
    }
}
