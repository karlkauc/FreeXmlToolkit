package org.fxt.freexmltoolkit.controls.shell.editor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;

import javafx.scene.Scene;
import javafx.scene.layout.HBox;
import javafx.stage.Stage;

import org.fxt.freexmltoolkit.service.SchematronOptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.testfx.framework.junit5.ApplicationExtension;
import org.testfx.framework.junit5.Start;
import org.testfx.util.WaitForAsyncUtils;

/**
 * The phase box of the Validation panel: shown for a Schematron with phases (default, all patterns, each phase),
 * the picked phase validates the document and is remembered for the Schematron file, hidden for a Schematron
 * without phases.
 */
@ExtendWith(ApplicationExtension.class)
class ValidationPanelSchematronPhaseTest {

    private static final String PHASED = """
            <schema xmlns="http://purl.oclc.org/dsdl/schematron" queryBinding="xslt3" defaultPhase="sign">
              <phase id="sign"><active pattern="p-sign"/></phase>
              <phase id="ids"><active pattern="p-ids"/></phase>
              <pattern id="p-sign"><rule context="order">
                <assert test="number(@total) ge 0">Negative total</assert>
              </rule></pattern>
              <pattern id="p-ids"><rule context="order">
                <assert test="@id">Missing id</assert>
              </rule></pattern>
            </schema>
            """;
    private static final String PLAIN = """
            <schema xmlns="http://purl.oclc.org/dsdl/schematron">
              <pattern><rule context="order"><assert test="@id">Missing id</assert></rule></pattern>
            </schema>
            """;

    private EditorHost host;
    private ValidationPanel panel;

    @BeforeAll
    static void warmUpSchematron() {
        SchematronWarmUp.warmUp();
    }

    @Start
    void start(Stage stage) {
        org.fxt.freexmltoolkit.di.ServiceRegistry.initialize();
        host = new EditorHost();
        panel = new ValidationPanel(host);
        stage.setScene(new Scene(new HBox(host, panel), 1100, 600));
        stage.show();
    }

    private List<String> problemMessages() {
        return host.getActiveProblems().stream().filter(p -> "Schematron".equals(p.source()))
                .map(ValidationProblem::message).sorted().toList();
    }

    @Test
    void aPickedPhaseValidatesAndIsRememberedForTheSchematron(@TempDir Path tmp) throws Exception {
        Path sch = tmp.resolve("rules.sch");
        Files.writeString(sch, PHASED);
        Path xml = tmp.resolve("orders.xml");
        Files.writeString(xml, "<orders><order total='-5'/></orders>");
        try {
            WaitForAsyncUtils.waitForAsyncFx(2000, () -> host.openFile(xml));
            WaitForAsyncUtils.waitFor(3, TimeUnit.SECONDS,
                    () -> host.getActiveText().map(t -> t.contains("orders")).orElse(false));
            WaitForAsyncUtils.waitForAsyncFx(2000, () -> {
                panel.pickSchematron(sch.toFile());
                return null;
            });
            WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS, () -> panel.isSchematronPhaseShown());
            assertEquals(List.of("", SchematronOptions.ALL_PHASES, "sign", "ids"), panel.schematronPhaseItems());

            // the default phase: only "sign" runs
            WaitForAsyncUtils.waitForAsyncFx(2000, () -> {
                panel.revalidate();
                return null;
            });
            WaitForAsyncUtils.waitFor(8, TimeUnit.SECONDS, () -> problemMessages().equals(List.of("Negative total")));

            WaitForAsyncUtils.waitForAsyncFx(2000, () -> {
                panel.chooseSchematronPhase("ids");
                return null;
            });
            WaitForAsyncUtils.waitFor(8, TimeUnit.SECONDS, () -> problemMessages().equals(List.of("Missing id")));
            assertEquals("ids", SchematronPhaseChoice.get(sch.toFile()));

            WaitForAsyncUtils.waitForAsyncFx(2000, () -> {
                panel.chooseSchematronPhase(SchematronOptions.ALL_PHASES);
                return null;
            });
            WaitForAsyncUtils.waitFor(8, TimeUnit.SECONDS,
                    () -> problemMessages().equals(List.of("Missing id", "Negative total")));
        } finally {
            SchematronPhaseChoice.set(sch.toFile(), null);
        }
    }

    @Test
    void aSchematronWithoutPhasesShowsNoPhaseBox(@TempDir Path tmp) throws Exception {
        Path sch = tmp.resolve("plain.sch");
        Files.writeString(sch, PLAIN);
        Path xml = tmp.resolve("orders.xml");
        Files.writeString(xml, "<orders><order/></orders>");
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> host.openFile(xml));
        WaitForAsyncUtils.waitFor(3, TimeUnit.SECONDS,
                () -> host.getActiveText().map(t -> t.contains("orders")).orElse(false));
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> {
            panel.pickSchematron(sch.toFile());
            return null;
        });
        // filled with only "default" and "all patterns": no phase to choose, so not shown
        WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS, () -> panel.schematronPhaseItems().size() == 2);
        WaitForAsyncUtils.waitForFxEvents();
        assertFalse(panel.isSchematronPhaseShown());
    }

    @Test
    void aRememberedPhaseTheSchemaNoLongerDeclaresFallsBackToTheDefault(@TempDir Path tmp) throws Exception {
        Path sch = tmp.resolve("rules.sch");
        Files.writeString(sch, PHASED);
        try {
            SchematronPhaseChoice.set(sch.toFile(), "ids");
            assertEquals("ids", SchematronPhaseChoice.optionsFor(sch.toFile()).phase());
            SchematronPhaseChoice.set(sch.toFile(), "#ALL");
            assertEquals("#ALL", SchematronPhaseChoice.optionsFor(sch.toFile()).phase());
            SchematronPhaseChoice.set(sch.toFile(), "removed");
            assertEquals(SchematronOptions.DEFAULT, SchematronPhaseChoice.optionsFor(sch.toFile()));
            SchematronPhaseChoice.set(sch.toFile(), null);
            assertTrue(SchematronPhaseChoice.get(sch.toFile()) == null);
        } finally {
            SchematronPhaseChoice.set(sch.toFile(), null);
        }
    }
}
