package org.fxt.freexmltoolkit.plugins.findatex;

import java.io.File;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import javafx.application.Platform;
import javafx.scene.control.Label;
import javafx.stage.FileChooser;

import org.fxt.freexmltoolkit.controls.shell.editor.ExportResult;
import org.fxt.freexmltoolkit.controls.shell.editor.PanelStatus;
import org.fxt.freexmltoolkit.i18n.I18n;
import org.fxt.freexmltoolkit.plugin.DocumentValidator.Problem;
import org.fxt.freexmltoolkit.plugin.PluginUi;
import org.fxt.freexmltoolkit.plugins.IndustryPanel;
import org.fxt.freexmltoolkit.plugins.findatex.FinDatExFinding.Severity;
import org.fxt.freexmltoolkit.service.progress.Progress;
import org.fxt.freexmltoolkit.service.telemetry.UsageEvents;
import org.fxt.freexmltoolkit.util.FileChooserHelper;

/**
 * What the FinDatEx panel does with the active document beyond listing problems: the check with the online
 * rules, the quality score shown in the panel, the HTML report and the Excel report. The last check is kept, so
 * that a report of the same text and profiles shows the same findings (the online ones included) without
 * checking again.
 */
final class FinDatExSession {

    /** The last check: of which text, held against which profiles. */
    private record Checked(String content, String profiles, FinDatExCheck.Result result) {
    }

    /** Test seam: names the report file instead of the save dialog (gets the suggested name); {@code null} = ask. */
    static java.util.function.Function<String, File> saveTarget;

    /** Test seam: names the folder to check instead of the folder dialog; {@code null} = ask. */
    static java.util.function.Supplier<File> folderSource;

    private final FinDatExValidator validator;
    private final Label score = new Label();
    private final AtomicBoolean onlineNext = new AtomicBoolean();
    private volatile Checked last;

    FinDatExSession(FinDatExValidator validator) {
        this.validator = validator;
        score.setId("findatex-score");
        score.setWrapText(true);
        showScore(null);
    }

    /** @return the label with the last check's quality score (hidden until a check ran) */
    Label scoreLabel() {
        return score;
    }

    /** Hides the score when the document shown is not the one it was computed for; FX thread. */
    void documentChanged(String content) {
        Checked checked = last;
        if (checked != null && !checked.content().equals(content)) {
            showScore(null);
        }
    }

    /** The panel's check: the rules, once with the online rules after {@link #checkOnline}; off the FX thread. */
    List<Problem> check(String content, Path path, String name, Progress progress) {
        long started = System.nanoTime();
        boolean online = onlineNext.getAndSet(false);
        FinDatExFile file = FinDatExFile.parse(content).orElse(null);
        if (file == null) {
            return List.of(new Problem("error", 0, I18n.t("FinDatEx.file.unknown")));
        }
        progress.message(I18n.t("FinDatExPlugin.progress.rules", file.template().title()));
        List<String> profiles = validator.profilesFor(file.template());
        FinDatExCheck.Result result = FinDatExCheck.run(file, profiles);
        List<Problem> notes = new ArrayList<>();
        if (online) {
            progress.checkCancelled();
            long asked = System.nanoTime();
            FinDatExOnline.Outcome outcome = FinDatExOnline.check(file, progress);
            UsageEvents.identifierCheck("findatex", content.length(), (System.nanoTime() - asked) / 1_000_000,
                    outcome.leis(), outcome.isins(), 0, outcome.findings().size(), outcome.examples(),
                    outcome.unchecked(), outcome.cancelled(), outcome.failedSources());
            result = FinDatExCheck.withOnline(result, outcome.findings());
            outcome.failures().forEach(f -> notes.add(new Problem("warning", 0, I18n.t("FinDatEx.online.failed", f))));
            if (outcome.leis() + outcome.isins() == 0 && outcome.failures().isEmpty()) {
                notes.add(new Problem("info", 0, I18n.t("FinDatEx.online.nothing")));
            }
        }
        progress.checkCancelled();
        remember(content, profiles, result);
        report("panel", result, content.length(), started, online);
        List<Problem> problems = new ArrayList<>(notes);
        problems.addAll(FinDatExValidator.problems(result));
        return problems;
    }

    /** Makes the next check of the panel ask the registers too, and starts it. */
    void checkOnline(PluginUi ui) {
        IndustryPanel panel = IndustryPanel.invoking();
        if (panel == null) {
            return;
        }
        onlineNext.set(true);
        panel.onCheck();
    }

    /** The HTML report of a template file's text, or {@code null} when it is none; off the FX thread. */
    String report(String content, String name, Progress progress) {
        long started = System.nanoTime();
        FinDatExCheck.Result result = resultFor(content, progress);
        if (result == null) {
            return null;
        }
        report("report", result, content.length(), started, false);
        return FinDatExReport.html(result, name);
    }

    /** Asks where to save the Excel report of the active document, and writes it. */
    void exportExcel(PluginUi ui) {
        IndustryPanel panel = IndustryPanel.invoking();
        String content = ui.editorHost().getActiveText().orElse(null);
        if (panel == null || content == null) {
            return;
        }
        if (FinDatExFile.templateOf(head(content)).isEmpty()) {
            PanelStatus.precondition(panel.status(), I18n.t("IndustryPanel.not-recognised"));
            return;
        }
        String name = ui.editorHost().getActiveDocument()
                .map(doc -> doc.getPath() != null ? doc.getPath().getFileName().toString() : doc.getDisplayName())
                .orElse("findatex.csv");
        String suggested = name.replaceFirst("(?i)\\.(csv|txt|xlsx?)$", "") + "-findatex-report.xlsx";
        File target;
        if (saveTarget != null) {
            target = saveTarget.apply(suggested);
        } else {
            FileChooser chooser = new FileChooser();
            chooser.setTitle(I18n.t("FinDatExPlugin.excel-report"));
            chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("Excel", "*.xlsx"));
            chooser.setInitialFileName(suggested);
            target = FileChooserHelper.showSaveDialog(chooser, ui.window());
        }
        if (target == null) {
            return;
        }
        panel.background(I18n.t("FinDatExPlugin.excel-report.progress"), (IndustryPanel.ProgressJob<Path>) progress -> {
            long started = System.nanoTime();
            FinDatExCheck.Result result = resultFor(content, progress);
            if (result == null) {
                return null;
            }
            progress.message(I18n.t("FinDatExPlugin.excel-report.writing", target.getName()));
            FinDatExReport.writeXlsx(result, name, target.toPath());
            report("excel-report", result, content.length(), started, false);
            return target.toPath();
        }, saved -> {
            if (saved == null) {
                PanelStatus.precondition(panel.status(), I18n.t("IndustryPanel.not-recognised"));
            } else {
                ExportResult.saved(ui.window(), I18n.t("FinDatExPlugin.excel-report.what"), saved);
            }
        });
    }

    /**
     * Asks for a folder and for the report file, checks every CSV, text and Excel file of the folder against the
     * profiles chosen per template, and writes one report for all of them.
     */
    void checkFolder(PluginUi ui) {
        IndustryPanel panel = IndustryPanel.invoking();
        if (panel == null) {
            return;
        }
        File folder;
        if (folderSource != null) {
            folder = folderSource.get();
        } else {
            javafx.stage.DirectoryChooser chooser = new javafx.stage.DirectoryChooser();
            chooser.setTitle(I18n.t("FinDatExPlugin.check-folder.title"));
            folder = FileChooserHelper.showDialog(chooser, ui.window());
        }
        if (folder == null) {
            return;
        }
        String suggested = "findatex-batch-report.xlsx";
        File target;
        if (saveTarget != null) {
            target = saveTarget.apply(suggested);
        } else {
            FileChooser chooser = new FileChooser();
            chooser.setTitle(I18n.t("FinDatExPlugin.excel-report"));
            chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("Excel", "*.xlsx"));
            chooser.setInitialDirectory(folder);
            chooser.setInitialFileName(suggested);
            target = FileChooserHelper.showSaveDialog(chooser, ui.window());
        }
        if (target == null) {
            return;
        }
        panel.background(I18n.t("FinDatExPlugin.check-folder.progress"),
                (IndustryPanel.ProgressJob<List<FinDatExRunner.FileResult>>) progress -> {
            List<Path> files = FinDatExRunner.collect(List.of(folder.toPath()), false);
            if (files.isEmpty()) {
                return List.of();
            }
            List<FinDatExRunner.FileResult> results = FinDatExRunner.checkAll(files,
                    new FinDatExRunner.Options(null, validator::profilesFor, false), progress);
            progress.message(I18n.t("FinDatExPlugin.excel-report.writing", target.getName()));
            FinDatExReport.writeBatchXlsx(results, folder.getName(), target.toPath());
            for (FinDatExRunner.FileResult r : results) {
                if (r.result() != null) {
                    FinDatExTemplates.Template template = r.result().file().template();
                    UsageEvents.findatexCheck("batch", template.template, template.version, r.result().profiles(),
                            r.result().file().records().size(), 0, r.millis(), (int) r.count(Severity.ERROR),
                            (int) r.count(Severity.WARNING), FinDatExScore.percent(r.score().overall()), false);
                }
            }
            return results;
        }, results -> {
            if (results.isEmpty()) {
                PanelStatus.precondition(panel.status(), I18n.t("FinDatExPlugin.check-folder.none"));
                return;
            }
            List<FinDatExRunner.FileResult> checked = results.stream().filter(r -> r.result() != null).toList();
            PanelStatus.info(panel.status(), I18n.t("FinDatExPlugin.check-folder.done", checked.size(),
                    results.size() - checked.size(),
                    FinDatExScore.percent(checked.stream().mapToDouble(r -> r.score().overall()).average().orElse(1.0)),
                    checked.stream().mapToLong(r -> r.count(Severity.ERROR)).sum()));
            ExportResult.saved(ui.window(), I18n.t("FinDatExPlugin.check-folder.what"), target.toPath());
        });
    }

    /** @return the last check when it is of this text and the profiles chosen now, else a new check (no lookups) */
    private FinDatExCheck.Result resultFor(String content, Progress progress) {
        FinDatExFile file = FinDatExFile.parse(content).orElse(null);
        if (file == null) {
            return null;
        }
        List<String> profiles = validator.profilesFor(file.template());
        Checked checked = last;
        if (checked != null && checked.profiles().equals(String.valueOf(profiles)) && checked.content().equals(content)) {
            return checked.result();
        }
        progress.message(I18n.t("FinDatExPlugin.progress.rules", file.template().title()));
        FinDatExCheck.Result result = FinDatExCheck.run(file, profiles);
        remember(content, profiles, result);
        return result;
    }

    private void remember(String content, List<String> profiles, FinDatExCheck.Result result) {
        last = new Checked(content, String.valueOf(profiles), result);
        FinDatExScore computed = FinDatExScore.of(result);
        Platform.runLater(() -> showScore(computed));
    }

    private void showScore(FinDatExScore computed) {
        score.setVisible(computed != null);
        score.setManaged(computed != null);
        score.setText(computed == null ? "" : scoreText(computed));
    }

    /** @return {@code Quality score 87 % — mandatory 92 % · format 100 % · …} */
    static String scoreText(FinDatExScore score) {
        return I18n.t("FinDatExPlugin.score", FinDatExScore.percent(score.overall()),
                FinDatExScore.percent(score.mandatory()), FinDatExScore.percent(score.format()),
                FinDatExScore.percent(score.codeList()), FinDatExScore.percent(score.crossField()),
                FinDatExScore.percent(score.profile()));
    }

    private static void report(String trigger, FinDatExCheck.Result result, long chars, long started, boolean online) {
        FinDatExTemplates.Template template = result.file().template();
        UsageEvents.findatexCheck(trigger, template.template, template.version, result.profiles(),
                result.file().records().size(), chars, (System.nanoTime() - started) / 1_000_000,
                (int) result.count(Severity.ERROR), (int) result.count(Severity.WARNING),
                FinDatExScore.percent(FinDatExScore.of(result).overall()), online);
    }

    private static String head(String content) {
        return content.length() > 200_000 ? content.substring(0, 200_000) : content;
    }
}
