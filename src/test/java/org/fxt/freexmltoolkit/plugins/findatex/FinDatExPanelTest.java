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
    private PluginUi ui;

    @Start
    void start(Stage stage) {
        org.fxt.freexmltoolkit.di.ServiceRegistry.initialize();
        FinDatExSettings.setProfiles("TPT", null);
        host = new EditorHost();
        ui = new PluginUi() {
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
        FinDatExSession.saveTarget = null;
        FinDatExSession.folderSource = null;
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
    @DisplayName("a check shows the quality score; the Excel report is written from the same result")
    void scoreAndExcelReport(@org.junit.jupiter.api.io.TempDir Path dir) throws Exception {
        Map<String, String> values = FinDatExSamples.filled(FinDatExSamples.template("TPT", "V8.0"), "SOLVENCY_II", "DE31");
        values.put("11_Complete_SCR_delivery", "");
        fx(() -> host.openGeneratedDocument(FinDatExSamples.csv(values), EditorFileType.OTHER, "tpt.csv"));
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS, () -> !profiles().isEmpty());
        javafx.scene.control.Label score = fx(() -> (javafx.scene.control.Label) panel.lookup("#findatex-score"));
        assertEquals(false, fx(score::isVisible), "no check yet");
        for (String id : List.of("#findatex-check-excel", "#findatex-open-excel", "#findatex-excel-report")) {
            assertTrue(fx(() -> panel.lookup(id)) != null, id);
        }
        assertEquals(FinDatExOnline.allowed(), fx(() -> panel.lookup("#findatex-online")) != null);

        assertEquals(1, check().size());
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS, () -> fx(score::isVisible));
        String text = fx(score::getText);
        assertTrue(text.startsWith("Quality score 99 % - mandatory 9"), text);
        assertTrue(text.endsWith("format 100 % · code lists 100 % · cross-field 100 % · profiles 98 %"), text);

        java.io.File target = dir.resolve("report.xlsx").toFile();
        List<String> suggested = new java.util.concurrent.CopyOnWriteArrayList<>();
        FinDatExSession.saveTarget = name -> {
            suggested.add(name);
            return target;
        };
        fx(() -> {
            ((javafx.scene.control.ButtonBase) panel.lookup("#findatex-excel-report")).fire();
            return null;
        });
        WaitForAsyncUtils.waitFor(20, TimeUnit.SECONDS, () -> {
            if (!target.isFile() || target.length() == 0) {
                return false;
            }
            try (var workbook = new org.apache.poi.xssf.usermodel.XSSFWorkbook(target)) {
                return workbook.getSheet("Source") != null;
            } catch (Exception e) {
                return false; // still being written
            }
        });
        assertEquals(List.of("tpt-findatex-report.xlsx"), suggested);
        try (var workbook = new org.apache.poi.xssf.usermodel.XSSFWorkbook(target)) {
            assertEquals("PRESENCE/11", workbook.getSheet("Findings").getRow(1).getCell(2).getStringCellValue());
        }

        // another document: the score belongs to the checked one
        fx(() -> host.openGeneratedDocument("<x/>", EditorFileType.XML, "x.xml"));
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS, () -> !fx(score::isVisible));
    }

    @Test
    @DisplayName("an Excel template file is opened as CSV and checked at once; the HTML report names the score")
    void excelFileAndHtmlReport(@org.junit.jupiter.api.io.TempDir Path dir) throws Exception {
        Map<String, String> values = FinDatExSamples.filled(FinDatExSamples.template("TPT", "V8.0"), "SOLVENCY_II", "DE31");
        values.put("52_Issuer_country", "XX");
        java.io.File xlsx = dir.resolve("delivery.xlsx").toFile();
        try (var workbook = new org.apache.poi.xssf.usermodel.XSSFWorkbook();
             var out = java.nio.file.Files.newOutputStream(xlsx.toPath())) {
            var sheet = workbook.createSheet("TPT");
            sheet.createRow(0).createCell(0).setCellValue("Delivery of September");
            var header = sheet.createRow(1);
            var row = sheet.createRow(2);
            int c = 0;
            for (Map.Entry<String, String> e : values.entrySet()) {
                header.createCell(c).setCellValue(e.getKey());
                row.createCell(c++).setCellValue(e.getValue());
            }
            workbook.write(out);
        }
        fx(() -> {
            host.publishValidation(host.validationTarget(), EditorHost.ValidationState.NOT_VALIDATED, 0, "", List.of());
            FinDatExPlugin.openWorkbook(ui, xlsx, panel, true);
            return null;
        });
        WaitForAsyncUtils.waitFor(20, TimeUnit.SECONDS, () -> fx(() -> host.getActiveDocument()
                .map(d -> "delivery.csv".equals(d.getDisplayName())).orElse(false) && !host.getActiveProblems().isEmpty()));
        List<ValidationProblem> problems = fx(() -> List.copyOf(host.getActiveProblems()));
        assertEquals(List.of("FORMAT/52"), problems.stream().map(ValidationProblem::ruleId).toList());
        assertEquals(3, problems.getFirst().line(), "the line is the row in Excel");

        FinDatExSession session = fx(() -> new FinDatExSession(new FinDatExValidator(t -> null)));
        String html = session.report(FinDatExSamples.csv(values), "delivery.csv",
                org.fxt.freexmltoolkit.service.progress.Progress.NONE);
        assertTrue(html.contains("<span>quality score</span>") && html.contains("FORMAT/52"), "score and findings");
        assertEquals(null, session.report("<x/>", "x.xml", org.fxt.freexmltoolkit.service.progress.Progress.NONE));
    }

    @Test
    @DisplayName("Check Folder… checks every file of a folder with the chosen profiles and writes one report")
    void folder(@org.junit.jupiter.api.io.TempDir Path dir) throws Exception {
        var tpt = FinDatExSamples.template("TPT", "V8.0");
        Path folder = java.nio.file.Files.createDirectory(dir.resolve("in"));
        java.nio.file.Files.writeString(folder.resolve("a.csv"), FinDatExSamples.csv(FinDatExSamples.filled(tpt, "SOLVENCY_II", "DE31")));
        Map<String, String> bad = FinDatExSamples.filled(tpt, "SOLVENCY_II", "DE31");
        bad.put("52_Issuer_country", "XX");
        java.nio.file.Files.writeString(folder.resolve("b.csv"), FinDatExSamples.csv(bad));
        java.nio.file.Files.writeString(folder.resolve("c.txt"), "no template\n");
        java.io.File target = dir.resolve("batch.xlsx").toFile();
        FinDatExSession.folderSource = folder::toFile;
        FinDatExSession.saveTarget = name -> target;
        fx(() -> {
            ((javafx.scene.control.ButtonBase) panel.lookup("#findatex-check-folder")).fire();
            return null;
        });
        WaitForAsyncUtils.waitFor(20, TimeUnit.SECONDS, () -> fx(() -> panel.status().getText()).contains("2 files checked"));
        assertEquals("2 files checked, 1 not checked - average score 99 %, 1 errors.", fx(() -> panel.status().getText()));
        try (var workbook = new org.apache.poi.xssf.usermodel.XSSFWorkbook(target)) {
            var files = workbook.getSheet("Files");
            assertEquals("a.csv", files.getRow(1).getCell(0).getStringCellValue());
            assertEquals(100.0, files.getRow(1).getCell(4).getNumericCellValue());
            assertEquals("Solvency II", files.getRow(2).getCell(2).getStringCellValue());
            assertEquals(1.0, files.getRow(2).getCell(9).getNumericCellValue());
            assertEquals("FORMAT/52", workbook.getSheet("All Findings").getRow(1).getCell(3).getStringCellValue());
            assertEquals("c.txt", workbook.getSheet("Not Checked").getRow(1).getCell(0).getStringCellValue());
        }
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
