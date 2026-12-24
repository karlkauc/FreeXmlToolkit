package org.fxt.freexmltoolkit.controls.shell.editor;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

import javafx.scene.Scene;
import javafx.scene.control.ListView;
import javafx.scene.layout.HBox;
import javafx.stage.Stage;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.testfx.framework.junit5.ApplicationExtension;
import org.testfx.framework.junit5.Start;
import org.testfx.util.WaitForAsyncUtils;

/**
 * TestFX verification of the Validation panel's RESULTS list (Figma mockup):
 * a batch run fills one row per file, selecting a failed row shows its
 * problems, and the segmented Single-file/Batch toggle switches modes.
 */
@ExtendWith(ApplicationExtension.class)
class ValidationPanelBatchResultsTest {

    private static final String SCHEMATRON = """
            <sch:schema xmlns:sch="http://purl.oclc.org/dsdl/schematron">
              <sch:pattern><sch:rule context="root">
                <sch:assert test="name">root must have a name child</sch:assert>
              </sch:rule></sch:pattern>
            </sch:schema>
            """;

    private EditorHost host;
    private ValidationPanel panel;

    @Start
    void start(Stage stage) {
        org.fxt.freexmltoolkit.di.ServiceRegistry.initialize();
        host = new EditorHost();
        panel = new ValidationPanel(host);
        stage.setScene(new Scene(new HBox(host, panel), 1100, 600));
        stage.show();
    }

    @Test
    void selectingAFailedBatchRowShowsItsProblems(@TempDir Path tmp) throws Exception {
        Path sch = tmp.resolve("rules.sch");
        Files.writeString(sch, SCHEMATRON);
        Path bad = tmp.resolve("bad.xml");
        Files.writeString(bad, "<root/>");
        Path good = tmp.resolve("good.xml");
        Files.writeString(good, "<root><name>x</name></root>");

        WaitForAsyncUtils.waitForAsyncFx(2000, () -> host.openFile(bad));
        WaitForAsyncUtils.waitFor(3, TimeUnit.SECONDS,
                () -> host.getActiveText().map(t -> t.contains("root")).orElse(false));
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> {
            host.setActiveSchematron(sch.toFile());
            panel.runBatch(java.util.List.of(bad.toFile(), good.toFile()));
            return null;
        });
        // Poll the combined condition: list visibility is a sibling effect of the same
        // runLater that fills the results — asserting it right after the count is racy.
        ListView<?> results = (ListView<?>) panel.lookup("#validation-results-list");
        WaitForAsyncUtils.waitFor(6, TimeUnit.SECONDS,
                () -> panel.batchResultCount() == 2 && results.isVisible());
        assertTrue(results.isVisible(), "the RESULTS list must show after a batch run");

        // Selecting the failed file (index 0 = bad.xml) shows its problems.
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> {
            results.getSelectionModel().select(0);
            return null;
        });
        WaitForAsyncUtils.waitFor(3, TimeUnit.SECONDS, () -> panel.getProblemCount() > 0);
        assertTrue(panel.getProblemCount() > 0,
                "selecting the failed batch row must list its problems");
    }

    @Test
    void theExcelExportOfABatchRunHoldsEveryFile(@TempDir Path tmp) throws Exception {
        var results = java.util.List.of(
                new ValidationRunner.FileValidationResult(tmp.resolve("one.xml").toFile(),
                        java.util.List.of(new ValidationProblem("XSD", "error", 1, "first")), null),
                new ValidationRunner.FileValidationResult(tmp.resolve("two.xml").toFile(),
                        java.util.List.of(new ValidationProblem("XSD", "error", 2, "second")), null));
        javafx.scene.Node export = panel.lookup("#validation-export-problems");
        Path target = tmp.resolve("out.xlsx");
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> {
            assertTrue(export.isDisabled(), "nothing to export yet");
            panel.setBatchMode(true);
            panel.showBatchResults(results, "report");
            assertFalse(export.isDisabled(), "a run with problems can be exported without picking a file");
            panel.exportProblemsTo(target.toFile(), null);
            return null;
        });
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS, () -> Files.isRegularFile(target) && isWorkbook(target));
        try (var workbook = new org.apache.poi.xssf.usermodel.XSSFWorkbook(Files.newInputStream(target))) {
            var sheet = workbook.getSheet("Problems");
            assertEquals("one.xml", sheet.getRow(1).getCell(ValidationExcelExporter.FILE_COLUMN).getStringCellValue());
            assertEquals("two.xml", sheet.getRow(2).getCell(ValidationExcelExporter.FILE_COLUMN).getStringCellValue());
        }
    }

    /** @return whether the workbook is written completely (the export runs in the background) */
    private static boolean isWorkbook(Path file) {
        try (var in = Files.newInputStream(file); var workbook = new org.apache.poi.xssf.usermodel.XSSFWorkbook(in)) {
            return workbook.getNumberOfSheets() > 0;
        } catch (Exception e) {
            return false;
        }
    }

    @Test
    void runBatchForDirectoryValidatesAllXmlFilesRecursively(@TempDir Path tmp) throws Exception {
        Path sch = tmp.resolve("rules.sch");
        Files.writeString(sch, SCHEMATRON);
        Path bad = tmp.resolve("a.xml");
        Files.writeString(bad, "<root/>");
        Path sub = Files.createDirectory(tmp.resolve("sub"));
        Path good = sub.resolve("b.xml");
        Files.writeString(good, "<root><name>x</name></root>");
        Files.writeString(tmp.resolve("notes.txt"), "not xml");

        WaitForAsyncUtils.waitForAsyncFx(2000, () -> host.openFile(bad));
        WaitForAsyncUtils.waitFor(3, TimeUnit.SECONDS,
                () -> host.getActiveText().map(t -> t.contains("root")).orElse(false));
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> {
            host.setActiveSchematron(sch.toFile());
            panel.runBatchForDirectory(tmp.toFile());
            return null;
        });
        // The scan only picks up *.xml (recursively): a.xml + sub/b.xml, not rules.sch
        // or notes.txt. Poll count and visibility together (same-pulse sibling effects).
        ListView<?> results = (ListView<?>) panel.lookup("#validation-results-list");
        WaitForAsyncUtils.waitFor(6, TimeUnit.SECONDS,
                () -> panel.batchResultCount() == 2 && results.isVisible());
        assertEquals(2, panel.batchResultCount(),
                "the recursive folder scan must find exactly the two .xml files");
        assertEquals(1, panel.batchFailedCount(),
                "only a.xml violates the Schematron rule");
    }

    @Test
    void segmentedToggleSwitchesBetweenSingleAndBatchMode() {
        WaitForAsyncUtils.waitForFxEvents();
        assertFalse(panel.isBatchMode(), "Single file is the default mode");
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> {
            panel.setBatchMode(true);
            return null;
        });
        assertTrue(panel.isBatchMode());
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> {
            panel.setBatchMode(false);
            return null;
        });
        assertFalse(panel.isBatchMode());
    }

    @Test
    void runBatchWithExplicitSchematronNeedsNoOpenDocument(@TempDir Path tmp) throws Exception {
        Path sch = tmp.resolve("rules.sch");
        Files.writeString(sch, SCHEMATRON);
        Path bad = tmp.resolve("bad.xml");
        Files.writeString(bad, "<root/>");
        Path good = tmp.resolve("good.xml");
        Files.writeString(good, "<root><name>x</name></root>");

        // No document is opened: the Schematron comes in as an argument
        // (the Explorer's one-click validation path).
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> {
            panel.runBatch(java.util.List.of(bad.toFile(), good.toFile()), sch.toFile());
            return null;
        });
        WaitForAsyncUtils.waitFor(6, TimeUnit.SECONDS,
                () -> panel.batchResultCount() == 2);
        assertEquals(1, panel.batchFailedCount(),
                "bad.xml must fail against the explicitly passed Schematron");
    }
}
