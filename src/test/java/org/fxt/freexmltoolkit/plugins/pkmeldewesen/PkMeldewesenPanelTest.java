package org.fxt.freexmltoolkit.plugins.pkmeldewesen;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.stage.Stage;
import javafx.stage.Window;

import org.fxt.freexmltoolkit.controls.shell.editor.EditorHost;
import org.fxt.freexmltoolkit.plugin.PluginUi;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.testfx.framework.junit5.ApplicationExtension;
import org.testfx.framework.junit5.Start;
import org.testfx.util.WaitForAsyncUtils;

/** The PK-Meldewesen panel describes the active report and opens the taxonomy's schema. */
@ExtendWith(ApplicationExtension.class)
class PkMeldewesenPanelTest {

    @TempDir
    static Path store;
    private EditorHost host;
    private PkMeldewesenPanel panel;
    private Path opened;

    @Start
    void start(Stage stage) {
        org.fxt.freexmltoolkit.di.ServiceRegistry.initialize();
        host = new EditorHost();
        PkTaxonomy taxonomy = new PkTaxonomy(store);
        taxonomy.ensureBundled();
        PluginUi ui = new PluginUi() {
            @Override public EditorHost editorHost() { return host; }
            @Override public Window window() { return stage; }
            @Override public void openFile(Path file) { opened = file; }
            @Override public void showActivity(String id) { }
            @Override public void refreshContributions() { }
            @Override public void showEditorBar(Node bar) { }
            @Override public void hideEditorBar() { }
        };
        panel = new PkMeldewesenPanel(ui, taxonomy);
        stage.setScene(new Scene(new HBox(panel, host), 1100, 700));
        stage.show();
    }

    private String text(String id) {
        return WaitForAsyncUtils.waitForAsyncFx(2000, () -> ((Label) panel.lookup(id)).getText());
    }

    @Test
    void describesTheActiveReportAndOpensItsSchema(@TempDir Path tmp) throws Exception {
        assertTrue(text("#pk-report-summary").contains("QMV"), "without a report the panel says what it is for");
        Path report = tmp.resolve("report.xml");
        try (var in = getClass().getResourceAsStream("/pkmeldewesen/synthetic-pfq.xml")) {
            Files.write(report, in.readAllBytes());
        }
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> host.openFile(report));
        WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS, () -> text("#pk-report-summary").startsWith("PK-QMV Q1/2026"));
        String summary = text("#pk-report-summary");
        assertTrue(summary.contains("Quartalsmeldung"), summary);
        assertTrue(summary.contains("99"), summary);
        assertTrue(summary.contains("Testmeldung"), summary);
        assertTrue(text("#pk-taxonomy").contains(PkTaxonomy.BUNDLED_VERSION), text("#pk-taxonomy"));

        WaitForAsyncUtils.waitForAsyncFx(2000, () -> {
            panel.onOpenSchema();
            return null;
        });
        assertNotNull(opened);
        assertTrue(opened.getFileName().toString().startsWith("pk_meldung_pfq_"), String.valueOf(opened));
    }

    @Test
    void ruleReportOpensInThePreviewAndOptionsAreStored(@TempDir Path tmp) throws Exception {
        Path report = tmp.resolve("rules-pfq.xml");
        try (var in = getClass().getResourceAsStream("/pkmeldewesen/rules-pfq.xml")) {
            Files.write(report, in.readAllBytes());
        }
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> host.openFile(report));
        WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS, () -> text("#pk-report-summary").startsWith("PK-QMV"));

        WaitForAsyncUtils.waitForAsyncFx(2000, () -> {
            ((javafx.scene.control.TextField) panel.lookup("#pk-tolerance")).setText("60,5");
            ((javafx.scene.control.TextField) panel.lookup("#pk-tolerance")).fireEvent(new javafx.event.ActionEvent());
            ((javafx.scene.control.CheckBox) panel.lookup("#pk-additional-checks")).setSelected(false);
            return null;
        });
        PkRuleCheck.Options stored = PkSettings.ruleOptions();
        assertEquals(new java.math.BigDecimal("60.5"), stored.tolerance());
        assertFalse(stored.additional());

        WaitForAsyncUtils.waitForAsyncFx(2000, () -> {
            panel.onRuleReport();
            return null;
        });
        WaitForAsyncUtils.waitFor(60, TimeUnit.SECONDS, () -> WaitForAsyncUtils.waitForAsyncFx(2000,
                () -> host.getActiveDocument().map(d -> d.getDisplayName().equals("rules-pfq-pruefbericht.html")).orElse(false)));
        String html = WaitForAsyncUtils.waitForAsyncFx(2000, () -> host.getActiveText().orElse(""));
        assertTrue(html.contains("Prüfbericht"), "the report opened");
        assertFalse(html.contains("INT_A02"), "additional checks were switched off");
        PkSettings.setRuleOptions(PkRuleCheck.Options.defaults());
    }

    @Test
    void theRuleReportIsSavedAsPdfAWithTheChosenContents(@TempDir Path tmp) throws Exception {
        Path report = tmp.resolve("rules-pfq.xml");
        try (var in = getClass().getResourceAsStream("/pkmeldewesen/rules-pfq.xml")) {
            Files.write(report, in.readAllBytes());
        }
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> host.openFile(report));
        WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS, () -> text("#pk-report-summary").startsWith("PK-QMV"));
        assertNotNull(panel.lookup("#pk-rule-report-pdf"), "the panel offers the PDF");

        char[] password = "pk".toCharArray();
        Path keystore = org.fxt.freexmltoolkit.service.pdf.TestPki.keystore(tmp, "pruefer", password);
        Path target = tmp.resolve("archiv.pdf");
        java.util.concurrent.atomic.AtomicReference<String> wrongPassword = new java.util.concurrent.atomic.AtomicReference<>();
        PkMeldewesenPanel.setReportPdfAnswer(dialog -> {
            assertEquals(tmp.resolve("rules-pfq-pruefbericht.pdf").toString(), dialog.targetField().getText(),
                    "proposed next to the report");
            dialog.targetField().setText(target.toString());
            dialog.fingerprintBox().setSelected(true);
            dialog.embedBox().setSelected(true);
            dialog.signBox().setSelected(true);
            dialog.keystoreField().setText(keystore.toString());
            dialog.tsaField().setText("");
            dialog.passwordField().setText("falsch");
            assertNull(dialog.confirmForTest(), "a wrong password keeps the dialog open");
            wrongPassword.set(dialog.errorText());
            dialog.passwordField().setText("pk");
            return dialog.confirmForTest();
        });
        try {
            WaitForAsyncUtils.waitForAsyncFx(2000, () -> {
                panel.onRuleReportPdf();
                return null;
            });
            WaitForAsyncUtils.waitFor(90, TimeUnit.SECONDS, () -> Files.exists(target));
        } finally {
            PkMeldewesenPanel.setReportPdfAnswer(null);
            PkSettings.set(PkReportPdfDialog.KEY + "sign", "false");
            PkSettings.set(PkReportPdfDialog.KEY + "keystore", "");
        }
        assertTrue(wrongPassword.get().contains("password") || wrongPassword.get().contains("Passwort"), wrongPassword.get());
        byte[] pdf = Files.readAllBytes(target);
        try (var doc = org.apache.pdfbox.Loader.loadPDF(pdf)) {
            assertEquals(1, doc.getSignatureDictionaries().size(), "signed");
            assertEquals(java.util.List.of("rules-pfq.xml"), org.fxt.freexmltoolkit.service.pdf.PdfAttachments.names(doc));
            assertTrue(new org.apache.pdfbox.text.PDFTextStripper().getText(doc)
                    .contains(org.fxt.freexmltoolkit.util.Sha256.hex(Files.readAllBytes(report))), "fingerprint of the file");
        }
        WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS, () -> text("#pk-status").contains("archiv.pdf"));
    }

    @Test
    void submissionChecksTheReportAndWritesTheZip(@TempDir Path tmp) throws Exception {
        Path report = tmp.resolve("rules-pfq.xml");
        try (var in = getClass().getResourceAsStream("/pkmeldewesen/rules-pfq.xml")) {
            Files.write(report, in.readAllBytes());
        }
        Files.writeString(tmp.resolve("99.pfq.20260331.00002.test.zip"), "earlier");
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> host.openFile(report));
        WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS, () -> text("#pk-report-summary").startsWith("PK-QMV"));

        java.util.concurrent.atomic.AtomicReference<String> checks = new java.util.concurrent.atomic.AtomicReference<>();
        PkMeldewesenPanel.submissionAnswer = dialog -> {
            checks.set(((Label) dialog.getDialogPane().lookup("#pk-submission-checks")).getText());
            assertEquals("", dialog.errorText());
            assertEquals(3, dialog.sequenceSpinner().getValue(), "the next free running number");
            assertEquals("99.pfq.20260331.00003.test.xml", dialog.name());
            dialog.sequenceSpinner().getValueFactory().setValue(2);
            assertFalse(dialog.errorText().isEmpty(), "running number 2 exists already");
            dialog.sequenceSpinner().getValueFactory().setValue(3);
            return new PkSubmissionDialog.Choice(tmp, dialog.name());
        };
        try {
            WaitForAsyncUtils.waitForAsyncFx(2000, () -> {
                panel.onPrepareSubmission();
                return null;
            });
            Path zip = tmp.resolve("99.pfq.20260331.00003.test.zip");
            WaitForAsyncUtils.waitFor(60, TimeUnit.SECONDS, () -> Files.isRegularFile(zip));
            assertTrue(checks.get().contains("FMA"), checks.get());
            assertTrue(checks.get().contains("Blocking"), "the synthetic report has planted errors: " + checks.get());
            WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS, () -> text("#pk-status").contains("99.pfq.20260331.00003.test.zip"));
        } finally {
            PkMeldewesenPanel.submissionAnswer = null;
        }
    }
    private static void fakeGleif() {
        org.fxt.freexmltoolkit.service.finance.gleif.Gleif.setCache(new org.fxt.freexmltoolkit.service.finance.gleif.LeiCache(
                new org.fxt.freexmltoolkit.service.finance.gleif.GleifClient(uri -> {
                    try (var in = org.fxt.freexmltoolkit.service.finance.gleif.Gleif.class.getResourceAsStream("/gleif/lei-records.json")) {
                        return new org.fxt.freexmltoolkit.service.finance.gleif.GleifClient.Response(200, in.readAllBytes());
                    }
                }, java.time.Clock.systemUTC()), null, java.time.Clock.systemUTC(), java.time.Duration.ofHours(1)));
    }

    @Test
    void checksTheReportsLeisAtGleif() throws Exception {
        fakeGleif();
        org.fxt.freexmltoolkit.service.finance.OnlineFakes.install();
        try {
            String xml;
            try (var in = getClass().getResourceAsStream("/pkmeldewesen/synthetic-pfq.xml")) {
                xml = new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8)
                        .replace("LEI/5299000000000000TEST", "LEI/5299009FXTMMFCP00069");
            }
            String report = xml;
            WaitForAsyncUtils.waitForAsyncFx(2000, () -> host.openGeneratedDocument(report,
                    org.fxt.freexmltoolkit.controls.shell.editor.EditorFileType.XML, "gleif-pfq.xml"));
            WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS, () -> text("#pk-report-summary").startsWith("PK-QMV"));
            WaitForAsyncUtils.waitForAsyncFx(2000, () -> {
                panel.onIdentifiersOnline();
                return null;
            });
            WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS, () -> !host.getActiveProblems().isEmpty());
            var problem = WaitForAsyncUtils.waitForAsyncFx(2000, () -> host.getActiveProblems().stream()
                    .filter(p -> "GLEIF".equals(p.source())).findFirst().orElseThrow());
            org.junit.jupiter.api.Assertions.assertEquals("GLEIF", problem.source());
            assertTrue(problem.message().contains("5299009FXTMMFCP00069"), problem.message());
            WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS, () -> text("#pk-status").contains("1 LEIs"));
        } finally {
            org.fxt.freexmltoolkit.service.finance.OnlineFakes.reset();
        }
    }

    @Test
    void identifierCheckerLooksAnLeiUpAtGleif() throws Exception {
        fakeGleif();
        org.fxt.freexmltoolkit.service.finance.OnlineFakes.install();
        try {
            javafx.scene.Node checker = panel;
            WaitForAsyncUtils.waitForAsyncFx(3000, () -> {
                @SuppressWarnings("unchecked")
                var kind = (javafx.scene.control.ComboBox<org.fxt.freexmltoolkit.plugins.IdentifierKind>) checker.lookup("#industry-identifier-kind");
                kind.setValue(org.fxt.freexmltoolkit.plugins.IdentifierKind.ISIN);
                ((javafx.scene.control.TextField) checker.lookup("#industry-identifier")).setText("US0378331005");
                return null;
            });
            org.junit.jupiter.api.Assertions.assertEquals("✓ Valid ISIN", WaitForAsyncUtils.waitForAsyncFx(2000,
                    () -> ((javafx.scene.control.Label) checker.lookup("#industry-identifier-result")).getText()));
            WaitForAsyncUtils.waitForAsyncFx(3000, () -> {
                @SuppressWarnings("unchecked")
                var kind = (javafx.scene.control.ComboBox<org.fxt.freexmltoolkit.plugins.IdentifierKind>) checker.lookup("#industry-identifier-kind");
                kind.setValue(org.fxt.freexmltoolkit.plugins.IdentifierKind.LEI);
                ((javafx.scene.control.TextField) checker.lookup("#industry-identifier")).setText("506700GE1G29325QX363");
                ((javafx.scene.control.Button) checker.lookup("#industry-identifier-gleif")).fire();
                return null;
            });
            WaitForAsyncUtils.waitFor(5, java.util.concurrent.TimeUnit.SECONDS, () -> WaitForAsyncUtils.waitForAsyncFx(2000,
                    () -> ((javafx.scene.layout.VBox) checker.lookup("#industry-identifier-gleif-result")).getChildren().stream()
                            .anyMatch(n -> n instanceof javafx.scene.control.Label l
                                    && "Global Legal Entity Identifier Foundation".equals(l.getText()))));
        } finally {
            org.fxt.freexmltoolkit.service.finance.OnlineFakes.reset();
        }
    }

    @Test
    void validatingTheReportShowsTheResultInThePanel(@TempDir Path tmp) throws Exception {
        Path report = tmp.resolve("report.xml");
        try (var in = getClass().getResourceAsStream("/pkmeldewesen/synthetic-pfq.xml")) {
            Files.write(report, in.readAllBytes());
        }
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> host.openFile(report));
        WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS, () -> text("#pk-report-summary").startsWith("PK-QMV"));
        // the shell's validation, replaced: one FMA error and one warning, published like the Validation panel does
        WaitForAsyncUtils.waitForAsyncFx(2000, () -> {
            host.setValidateHandler(() -> { });
            host.setValidateInPlaceHandler(() -> javafx.application.Platform.runLater(() -> host.publishValidation(
                    host.validationTarget(), org.fxt.freexmltoolkit.controls.shell.editor.EditorHost.ValidationState.INVALID,
                    2, "2 problems", java.util.List.of(
                            new org.fxt.freexmltoolkit.controls.shell.editor.ValidationProblem("PK-Meldewesen", "error", 3, "a"),
                            new org.fxt.freexmltoolkit.controls.shell.editor.ValidationProblem("PK-Meldewesen", "warning", 4, "b"),
                            new org.fxt.freexmltoolkit.controls.shell.editor.ValidationProblem("ISIN", "info", 5, "c")))));
            panel.onValidate();
            return null;
        });
        try {
            WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS, () -> text("#pk-status").startsWith("✗"));
        } catch (java.util.concurrent.TimeoutException e) {
            fail("status: " + text("#pk-status"));
        }
        assertEquals("✗ 1 errors · ⚠ 1 warnings - see Problems", text("#pk-status"), "hints are not counted");
    }

    @Test
    void relaxedRulesAreChosenInTheDialogAndTheRulesOpenFromTheTaxonomy() throws Exception {
        assertTrue(text("#pk-relaxed-summary").startsWith("Every rule"), text("#pk-relaxed-summary"));
        java.util.Map<String, String> chosen = WaitForAsyncUtils.waitForAsyncFx(5000, () -> {
            PkRelaxedRulesDialog dialog = new PkRelaxedRulesDialog(PkRuleCatalog.pfq(),
                    java.util.Map.of("VDL010", "per FMA", "OLD_1", "from an older version"));
            var rows = dialog.rowsForTest();
            PkRelaxedRulesDialog.Row byCode = rows.stream().filter(r -> r.marked.get()).findFirst().orElseThrow();
            assertEquals("VDL010", byCode.rule.code(), "an FMA code marks its rule");
            assertEquals("per FMA", byCode.reason.get());
            PkRelaxedRulesDialog.Row pk261 = rows.stream().filter(r -> r.rule.id().equals("PK_261_2")).findFirst().orElseThrow();
            assertTrue(PkRelaxedRulesDialog.matches(pk261, "261", false));
            assertFalse(PkRelaxedRulesDialog.matches(pk261, "261", true));
            pk261.marked.set(true);
            pk261.reason.set("Kategorie 8");
            return dialog.selection();
        });
        assertEquals("Kategorie 8", chosen.get("PK_261_2"));
        assertEquals("per FMA", chosen.get(byId("VDL010")));

        WaitForAsyncUtils.waitForAsyncFx(2000, () -> panel.onOpenRules());
        assertNotNull(opened);
        assertEquals(PkTaxonomy.RULES_FILE, opened.getFileName().toString());
        assertTrue(Files.readString(opened).contains("<rule id=\"PK_261_2\""));
    }

    private static String byId(String code) {
        return PkRuleCatalog.pfq().rules().stream().filter(r -> r.code().equals(code)).findFirst().orElseThrow().id();
    }
}
