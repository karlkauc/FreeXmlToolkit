package org.fxt.freexmltoolkit.plugins.findatex;

import java.io.File;
import java.io.IOException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.stream.Collectors;

import javafx.application.Platform;
import javafx.stage.FileChooser;

import org.fxt.freexmltoolkit.controls.shell.editor.EditorFileType;
import org.fxt.freexmltoolkit.controls.theme.ActionColor;
import org.fxt.freexmltoolkit.controls.theme.Workflow;
import org.fxt.freexmltoolkit.i18n.I18n;
import org.fxt.freexmltoolkit.plugin.DocumentBadge;
import org.fxt.freexmltoolkit.plugin.FxtPlugin;
import org.fxt.freexmltoolkit.plugin.PluginActivity;
import org.fxt.freexmltoolkit.plugin.PluginContext;
import org.fxt.freexmltoolkit.plugin.PluginUi;
import org.fxt.freexmltoolkit.plugin.SpreadsheetOpener;
import org.fxt.freexmltoolkit.plugins.IdentifierKind;
import org.fxt.freexmltoolkit.plugins.IndustryPanel;
import org.fxt.freexmltoolkit.util.DialogHelper;
import org.fxt.freexmltoolkit.util.FileChooserHelper;

/**
 * FinDatEx templates (EMT, EET, EPT, TPT, two versions each): checks template files in CSV form against the
 * official field definitions and the profiles chosen in the panel ({@link FinDatExValidator},
 * {@link FinDatExCheck}), opens Excel template files as CSV, and creates new files with the template's header
 * row. Off by default.
 */
public final class FinDatExPlugin implements FxtPlugin {

    public static final String ID = "findatex";

    @Override public String id() { return ID; }
    @Override public String name() { return "FinDatEx Templates (EMT, EET, EPT, TPT)"; }
    @Override public String version() { return "2.0"; }
    @Override public boolean enabledByDefault() { return false; }

    @Override
    public boolean recognises(String content) {
        return content != null && describe(content) != null;
    }

    @Override
    public String description() {
        return I18n.t("FinDatExPlugin.description");
    }

    @Override
    public void register(PluginContext context) {
        context.addActivity(new PluginActivity(ID, "FinDatEx", "bi-table", Workflow.VALIDATION, FinDatExPlugin::panel, null));
        context.addDocumentBadge(FinDatExPlugin::badgeFor);
        // the "Open Binary File" question of an Excel workbook: open it as CSV and check it right away
        context.addSpreadsheetOpener(new SpreadsheetOpener(ID, I18n.t("FinDatExPlugin.check-with-findatex"), (ui, path) -> {
            ui.showActivity(ID);
            openWorkbook(ui, path.toFile(), panel == null ? null : panel.get(), true);
        }));
    }

    /** The panel of the window, once its activity was shown (for the workbook opener, which starts its check). */
    private static java.lang.ref.WeakReference<IndustryPanel> panel;

    /** The side panel: new-file and Excel actions, the check, the reports, score and profiles under OPTIONS. */
    static IndustryPanel panel(PluginUi ui) {
        String versions = FinDatExTemplates.names().stream()
                .map(name -> name + " " + FinDatExTemplates.versions(name).stream().map(t -> t.version)
                        .collect(Collectors.joining(" / ")))
                .collect(Collectors.joining(", "));
        FinDatExSession session = new FinDatExSession(new FinDatExValidator());
        List<IndustryPanel.Action> actions = new java.util.ArrayList<>();
        actions.add(new IndustryPanel.Action("findatex-check-excel", I18n.t("FinDatExPlugin.check-excel"),
                "bi-file-earmark-check", ActionColor.NAVIGATE, u -> chooseWorkbook(u, true)));
        actions.add(new IndustryPanel.Action("findatex-open-excel", I18n.t("FinDatExPlugin.open-excel"),
                "bi-file-earmark-spreadsheet", ActionColor.NAVIGATE, u -> chooseWorkbook(u, false)));
        if (FinDatExOnline.allowed()) {
            actions.add(new IndustryPanel.Action("findatex-online", I18n.t("FinDatExPlugin.check-online"),
                    "bi-cloud-check", ActionColor.NEUTRAL, session::checkOnline));
        }
        actions.add(new IndustryPanel.Action("findatex-excel-report", I18n.t("FinDatExPlugin.excel-report"),
                "bi-file-earmark-excel", ActionColor.TOOL, session::exportExcel));
        actions.add(new IndustryPanel.Action("findatex-check-folder", I18n.t("FinDatExPlugin.check-folder"),
                "bi-folder-check", ActionColor.TOOL, session::checkFolder));
        for (FinDatExTemplates.Template template : newFileTemplates()) {
            actions.add(new IndustryPanel.Action(newFileActionId(template),
                    I18n.t("FinDatExPlugin.new-file", template.title()), "bi-file-earmark-plus", ActionColor.CREATE,
                    ui2 -> newFile(ui2, template)));
        }
        FinDatExProfilesPane profiles = new FinDatExProfilesPane(ui);
        javafx.scene.layout.VBox options = new javafx.scene.layout.VBox(8, session.scoreLabel(), profiles);
        IndustryPanel created = new IndustryPanel(ui, "FINDATEX", I18n.t("FinDatExPlugin.about", versions), actions, content -> {
            // the panel asks whenever the document changes: the profiles and the score follow it
            profiles.show(FinDatExFile.templateOf(head(content)).orElse(null));
            session.documentChanged(content);
            return describe(content);
        }, IndustryPanel.Checker.withProgress(session::check), List.of(IdentifierKind.ISIN, IdentifierKind.LEI))
                .withOptions(options)
                .withReport(IndustryPanel.ReportBuilder.withProgress(session::report), "-findatex-report.html");
        panel = new java.lang.ref.WeakReference<>(created);
        return created;
    }

    private static String head(String content) {
        return content.length() > 200_000 ? content.substring(0, 200_000) : content;
    }

    /** The status-bar mark of a template file: which template it is; a click opens the FinDatEx panel. */
    static DocumentBadge.Badge badgeFor(java.nio.file.Path path, String content) {
        return FinDatExFile.templateOf(content).map(template -> new DocumentBadge.Badge("FinDatEx " + template, "bi-table",
                I18n.t("FinDatExPlugin.badge-tooltip", template), Workflow.VALIDATION, ui -> ui.showActivity(ID)))
                .orElse(null);
    }

    /** @return the templates the panel offers a new file for: the newest version of each, and every TPT version */
    static List<FinDatExTemplates.Template> newFileTemplates() {
        return FinDatExTemplates.all().stream()
                .filter(t -> t.template.equals("TPT") || FinDatExTemplates.byName(t.template).orElse(null) == t).toList();
    }

    /**
     * @return the id of a template's "New … File" action: {@code findatex-new-emt}; with the version when
     *         the panel offers several versions of the template ({@code findatex-new-tpt-v8-0})
     */
    static String newFileActionId(FinDatExTemplates.Template template) {
        String id = "findatex-new-" + template.template.toLowerCase(java.util.Locale.ROOT);
        long versions = newFileTemplates().stream().filter(t -> t.template.equals(template.template)).count();
        return versions > 1 ? id + "-" + template.version.toLowerCase(java.util.Locale.ROOT).replace('.', '-') : id;
    }

    /** @return what the file is, or {@code null} when it is no template file */
    static String describe(String content) {
        return FinDatExFile.parse(content).map(file -> {
            String version = file.records().isEmpty() ? "" : file.cell(file.records().getFirst(),
                    file.template().versionField()).value().strip();
            long known = file.codes().stream().filter(c -> file.template().field(c).isPresent()).distinct().count();
            int instruments = file.records().size();
            String text = I18n.t(instruments == 1 ? "FinDatExPlugin.describe-one" : "FinDatExPlugin.describe",
                    file.template().template + (version.isEmpty() ? "" : " " + version), instruments, known,
                    file.template().fields.size());
            return file.transposed() ? text + " · " + I18n.t("FinDatExPlugin.describe-transposed") : text;
        }).orElse(null);
    }

    /** A new file: the template's header row and one empty row, semicolon separated. */
    static void newFile(PluginUi ui, FinDatExTemplates.Template template) {
        ui.editorHost().openGeneratedDocument(headerFile(template), EditorFileType.OTHER,
                template.template + "-" + template.version + ".csv");
    }

    static String headerFile(FinDatExTemplates.Template template) {
        String header = template.fields.stream().map(f -> f.code).collect(Collectors.joining(";"));
        String row = template.fields.stream().map(f -> "version".equals(f.type) ? template.version
                : "datetime".equals(f.type) ? LocalDateTime.now(java.time.ZoneOffset.UTC)
                        .format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")) : "").collect(Collectors.joining(";"));
        return header + "\n" + row + "\n";
    }

    /** Asks for an Excel template file and opens it as CSV text; with {@code check} the check starts at once. */
    static void chooseWorkbook(PluginUi ui, boolean check) {
        FileChooser chooser = new FileChooser();
        chooser.setTitle(I18n.t("FinDatExPlugin.open-findatex-excel-file"));
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("Excel", "*.xlsx", "*.xls", "*.xlsm"));
        File file = FileChooserHelper.showOpenDialog(chooser, ui.window());
        if (file != null) {
            openWorkbook(ui, file, IndustryPanel.invoking(), check);
        }
    }

    /**
     * Opens a workbook's template sheet as CSV text in a new tab (a row keeps its number, so a finding's line is
     * the row in Excel).
     *
     * @param panel the FinDatEx panel (its progress block shows the reading), or {@code null}
     * @param check whether to check the new document once it is open (needs the panel)
     */
    static void openWorkbook(PluginUi ui, File file, IndustryPanel panel, boolean check) {
        String name = file.getName().replaceFirst("(?i)\\.xls[xm]?$", "") + ".csv";
        java.util.function.Consumer<String> open = csv -> {
            ui.editorHost().openGeneratedDocument(csv, EditorFileType.OTHER, name);
            if (check && panel != null) {
                // the new tab's text is in place only after the tab switch has been processed
                Platform.runLater(() -> Platform.runLater(panel::onCheck));
            }
        };
        if (panel != null) {
            // in the panel's progress block, refused while it runs
            panel.background(I18n.t("FinDatExPlugin.reading-excel", file.getName()), () -> excelToCsv(file), open);
            return;
        }
        org.fxt.freexmltoolkit.FxtGui.executorService.submit(() -> {
            try {
                String csv = excelToCsv(file);
                Platform.runLater(() -> open.accept(csv));
            } catch (IOException | RuntimeException e) {
                Platform.runLater(() -> DialogHelper.showError(I18n.t("FinDatExPlugin.findatex"), I18n.t("FinDatExPlugin.the-excel-file-could-not"),
                        String.valueOf(e.getMessage())));
            }
        });
    }

    /** @return the workbook's template sheet as semicolon-separated text (see {@link FinDatExWorkbook#toCsv}) */
    static String excelToCsv(File file) throws IOException {
        return FinDatExWorkbook.toCsv(file.toPath());
    }
}
