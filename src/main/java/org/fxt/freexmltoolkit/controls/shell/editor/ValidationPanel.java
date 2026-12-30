package org.fxt.freexmltoolkit.controls.shell.editor;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.fxml.FXML;
import javafx.geometry.Pos;
import javafx.geometry.Side;
import javafx.scene.control.Button;
import javafx.scene.control.CheckMenuItem;
import javafx.scene.control.ComboBox;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.DirectoryChooser;
import javafx.stage.FileChooser;
import javafx.util.Duration;

import org.fxt.freexmltoolkit.FxtGui;
import org.fxt.freexmltoolkit.controls.icons.IconifyIcon;
import org.fxt.freexmltoolkit.controls.shell.FxmlViews;
import org.fxt.freexmltoolkit.i18n.I18n;
import org.fxt.freexmltoolkit.service.telemetry.UsageEvents;

/**
 * The Validation activity side panel, laid out after the Figma mockup
 * "Redesign · Unified — Validation" (node 40:48): a SOURCES section showing the
 * bound XSD/Schematron (XML family) or JSON Schema (JSON documents) with
 * "Change" links, a Single-file/Batch segmented toggle, a primary "Run
 * Validation" button, a RESULTS list with per-file severity icons and
 * problem-count badges (batch runs), and the PROBLEMS list. Secondary features
 * (Schematron tools, FundsXML, the validate-while-typing toggle, the batch text
 * report) live in the header's overflow (⋮) menu. Validation runs off the UI
 * thread via {@link ValidationRunner}; selecting a problem jumps to its line.
 */
public class ValidationPanel extends VBox {

    private final EditorHost editorHost;
    private final ObservableList<ValidationProblem> problems = FXCollections.observableArrayList();
    private final ListView<ValidationProblem> problemsList = new ListView<>(problems);
    private final ObservableList<ValidationRunner.FileValidationResult> batchResults =
            FXCollections.observableArrayList();
    private final ListView<ValidationRunner.FileValidationResult> batchList = new ListView<>(batchResults);
    @FXML private Label status;
    @FXML private PanelProgress progress;
    @FXML private Label xsdName;
    @FXML private Label schematronName;
    @FXML private Label jsonSchemaName;
    private final Label resultsHeaderLabel = new Label(I18n.t("ValidationPanel.results"));
    private final MenuButton xsdFavoritesMenu;
    private final MenuButton schematronFavoritesMenu;
    @FXML private MenuButton overflowMenu;
    @FXML private CheckMenuItem liveValidation;
    @FXML private PanelActionList authoringTools;
    @FXML private PanelActionButton schematronAiButton;
    /** Single-file mode: "N problems — show below the editor" (jumps to the PROBLEMS dock). */
    private final javafx.scene.control.Button problemsJump =
            PanelActionList.inlineRow("", "bi-arrow-down-square", this::revealProblemsDock);
    @FXML private ToggleGroup modeGroup;
    @FXML private ToggleButton singleMode;
    @FXML private ToggleButton batchMode;
    @FXML private Button run;
    @FXML private PanelActionList tools;
    @FXML private Button exportProblems;
    @FXML private Button schematronReportButton;
    @FXML private Button batchReportButton;
    private SchematronReportData lastSchematronReport;
    @FXML private ContextMenu batchSourceMenu;
    private final PauseTransition debounce = new PauseTransition(Duration.millis(600));
    /**
     * What the last finished run of each document read: text revision, schema and Schematron. A live run of the
     * same input is skipped - a caret move or tab switch changes nothing, and on a large document (the PK rules of
     * a 150 MB report take seconds and gigabytes) every needless run costs as much as a real one. Kept as a
     * property of the tab: the input refers to its tab, so a weak map here never let go of a closed document.
     */
    private final Object lastRun = new Object();
    /** The input of the run in progress, or {@code null}; a request for the same input does not start a second run. */
    private RunInput running;
    /** A request that came in while another input was running: run once afterwards ({@code null} = none). */
    private Boolean pendingLive;
    /** An explicit request (F8, Validate) joined the live run in progress: it reports a failure like its own. */
    private boolean explicitJoined;
    /** The online stage of single validations, in {@link #progress} (batch runs use it directly). */
    private PanelJobs onlineJobs;
    /** Number of runs started (for tests). */
    private int runsStarted;
    private String lastBatchReport;
    private final javafx.beans.property.BooleanProperty batchReportMissing =
            new javafx.beans.property.SimpleBooleanProperty(true);
    // SOURCES rows; the visible set follows the active document's type (XML family
    // shows XSD + Schematron, JSON shows the JSON Schema row).
    @FXML private SourceRow xsdRow;
    @FXML private SourceRow schematronRow;
    /** The Schematron phase (shown when the bound Schematron declares phases); "" = its default, "#ALL" = all. */
    @FXML private HBox schematronPhaseRow;
    @FXML private Label schematronPhaseLabel;
    @FXML private ComboBox<String> schematronPhase;
    /** The Schematron the phase box was filled for. */
    private File phaseSchematron;
    /** The schema's own default phase (null = all patterns), for the "Default (…)" item. */
    private String phaseDefault;
    /** True while the phase box is filled in code: its onAction must not store or validate. */
    private boolean fillingPhases;
    @FXML private SourceRow jsonSchemaRow;
    private final MenuButton jsonSchemaFavoritesMenu;

    /** Loads the layout from {@code /pages/panels/ValidationPanel.fxml} and wires the data-driven parts. */
    public ValidationPanel(EditorHost editorHost) {
        this.editorHost = editorHost;
        FxmlViews.load(this, "/pages/panels/ValidationPanel.fxml");
        schematronAiButton.visibleProperty().bind(org.fxt.freexmltoolkit.controls.shell.editor.ai.AiState.availableProperty());
        schematronAiButton.managedProperty().bind(schematronAiButton.visibleProperty());
        installStandardsRow();

        // --- SOURCES ------------------------------------------------------
        xsdFavoritesMenu = FavoritesMenu.create(
                org.fxt.freexmltoolkit.domain.FileFavorite.FileType.XSD,
                I18n.t("ValidationPanel.xsdFavorites"), this::pickXsd);
        xsdFavoritesMenu.setId("validation-xsd-favorites");
        xsdRow.addExtras(xsdFavoritesMenu);
        org.fxt.freexmltoolkit.controls.shell.FileDropSupport.install(xsdRow,
                org.fxt.freexmltoolkit.service.DragDropService.GRAMMAR_EXTENSIONS, this::pickXsd);
        // Schemas picked from the favorites or dropped are bound to the active document and
        // loaded into the editor behind it (pick*).
        schematronFavoritesMenu = FavoritesMenu.create(
                org.fxt.freexmltoolkit.domain.FileFavorite.FileType.SCHEMATRON,
                I18n.t("ValidationPanel.schematronFavorites"), this::pickSchematron);
        schematronFavoritesMenu.setId("validation-schematron-favorites");
        schematronRow.addExtras(schematronFavoritesMenu);
        org.fxt.freexmltoolkit.controls.shell.FileDropSupport.install(schematronRow,
                org.fxt.freexmltoolkit.service.DragDropService.SCHEMATRON_EXTENSIONS, this::pickSchematron);
        // Favorites are typed by extension, so this lists all favorited .json files —
        // schemas and data documents are indistinguishable there.
        jsonSchemaFavoritesMenu = FavoritesMenu.create(
                org.fxt.freexmltoolkit.domain.FileFavorite.FileType.JSON,
                I18n.t("ValidationPanel.jsonSchemaFavorites"), this::pickJsonSchema);
        jsonSchemaRow.addExtras(jsonSchemaFavoritesMenu);
        org.fxt.freexmltoolkit.controls.shell.FileDropSupport.install(jsonSchemaRow,
                org.fxt.freexmltoolkit.service.DragDropService.JSON_SCHEMA_EXTENSIONS, this::pickJsonSchema);
        // One click on a bound source opens it in the editor for direct editing.
        makeSourceNameOpenable(xsdName, () -> editorHost.activeSchemaProperty().get());
        makeSourceNameOpenable(schematronName, editorHost::getActiveSchematron);
        makeSourceNameOpenable(jsonSchemaName, () -> editorHost.activeSchemaProperty().get());
        schematronPhaseLabel.setLabelFor(schematronPhase);
        schematronPhase.setCellFactory(list -> new PhaseCell());
        schematronPhase.setButtonCell(new PhaseCell());
        refreshSchematronStatus();
        refreshXsdStatus();
        refreshJsonSchemaStatus();
        updateSourceRowVisibility();
        // Opening the panel binds the schema referenced inside the XML (xsi:schemaLocation /
        // xsi:noNamespaceSchemaLocation) when none is bound yet; an explicit Change or
        // favorite choice still wins because a bound schema is never overridden.
        editorHost.redetectSchemaForActiveDocument();

        // A segmented control always has exactly one active segment.
        modeGroup.selectedToggleProperty().addListener((obs, oldV, newV) -> {
            if (newV == null) {
                modeGroup.selectToggle(oldV);
            }
        });

        // --- TOOLS ---------------------------------------------------------
        exportProblems.disableProperty().bind(javafx.beans.binding.Bindings.createBooleanBinding(
                () -> !exportsBatch() && problems.isEmpty(), problems, batchResults, batchMode.selectedProperty()));
        batchReportButton.disableProperty().bind(batchReportMissing);

        // --- RESULTS (batch) -----------------------------------------------
        resultsHeaderLabel.setId("validation-results-header");
        batchList.setId("validation-results-list");
        batchList.getStyleClass().add("fxt-vp-results");
        batchList.setCellFactory(lv -> new BatchResultCell());
        batchList.setVisible(false);
        batchList.setManaged(false);
        batchList.setFixedCellSize(31);
        // Depend on the list itself (not Bindings.size(...)): a lazy size binding
        // that is never read stops firing after its first invalidation.
        batchList.prefHeightProperty().bind(javafx.beans.binding.Bindings.createDoubleBinding(
                () -> Math.min(180.0, batchResults.size() * 31.0 + 2), batchResults));
        batchList.getSelectionModel().selectedItemProperty().addListener((obs, oldV, newV) -> {
            if (newV != null) {
                setProblems(newV.problems());
            }
        });
        batchList.setOnMouseClicked(e -> {
            var selected = batchList.getSelectionModel().getSelectedItem();
            if (e.getClickCount() == 2 && selected != null && selected.file().exists()) {
                editorHost.openFile(selected.file().toPath());
            }
        });

        // --- RESULTS section (collapsible; natural height) -----------------
        // batchList keeps its own data-driven visibility inside this wrapper, so the
        // section's collapse state and the "has results" state compose cleanly.
        VBox resultsBody = new VBox(batchList);
        CollapsibleSection resultsSection = new CollapsibleSection(resultsHeaderLabel, resultsBody, false);
        resultsSection.setId("validation-results-section");

        // --- PROBLEMS -------------------------------------------------------
        problemsList.setId("validation-problems-list");
        problemsList.getStyleClass().add("fxt-vp-problems");
        // A small min height lets the surrounding VBox shrink the list to the available
        // space (instead of the list forcing the panel taller than the viewport), so the
        // list's own vertical scrollbar appears when there are more problems than fit.
        problemsList.setMinHeight(0);
        VBox.setVgrow(problemsList, Priority.ALWAYS);
        problemsList.setPlaceholder(new Label(I18n.t("ValidationPanel.no-problems")));
        problemsList.setCellFactory(lv -> new ProblemCell());
        problemsList.getSelectionModel().selectedItemProperty().addListener((obs, oldV, newV) -> {
            if (newV != null && newV.line() > 0) {
                editorHost.revealProblem(newV.line(), newV.column(), newV.message());
            }
        });

        Label problemsLabel = new Label(I18n.t("ValidationPanel.problems"));
        CollapsibleSection problemsSection = new CollapsibleSection(problemsLabel, problemsList, true);
        problemsSection.setId("validation-problems-section");

        // Continuous (debounced) validation: re-validate shortly after the active
        // document changes (typing / tab switch / schema binding), when enabled.
        debounce.setOnFinished(e -> {
            if (liveValidation.isSelected()) {
                revalidate(true);
            }
        });
        editorHost.activeCaretProperty().addListener((obs, oldV, newV) -> scheduleRevalidation());
        editorHost.activeTabProperty().addListener((obs, oldV, newV) -> {
            refreshSchematronStatus();
            refreshXsdStatus();
            refreshJsonSchemaStatus();
            updateSourceRowVisibility();
            editorHost.redetectSchemaForActiveDocument();
            scheduleRevalidation();
        });
        editorHost.activeSchemaProperty().addListener((obs, oldV, newV) -> {
            refreshXsdStatus();
            refreshJsonSchemaStatus();
            scheduleRevalidation();
        });
        // After a quick fix is applied, re-validate immediately (even with live
        // validation off) so the fixed problem disappears from every list.
        editorHost.getQuickFixController().setOnFixApplied(this::revalidate);

        // RESULTS and the per-file PROBLEMS list only exist for batch runs; a single-file run
        // lists its problems in the PROBLEMS dock below the editor, and the panel only shows
        // the count with a jump there (UX plan 2.4).
        for (CollapsibleSection batchOnly : new CollapsibleSection[]{resultsSection, problemsSection}) {
            batchOnly.visibleProperty().bind(batchMode.selectedProperty());
            batchOnly.managedProperty().bind(batchMode.selectedProperty());
        }
        problemsJump.setId("validation-show-problems");
        problemsJump.getStyleClass().add("fxt-vp-problems-jump");
        Runnable syncJump = () -> {
            boolean show = !isBatchMode() && !problems.isEmpty();
            problemsJump.setText(I18n.t("ValidationPanel.show-below", EditorActions.problemCount(problems.size())));
            problemsJump.setVisible(show);
            problemsJump.setManaged(show);
        };
        problems.addListener((javafx.collections.ListChangeListener<ValidationProblem>) c -> syncJump.run());
        batchMode.selectedProperty().addListener((obs, oldV, newV) -> syncJump.run());
        syncJump.run();
        getChildren().add(getChildren().indexOf(status) + 1, problemsJump);
        // Results belong to the run above them.
        getChildren().addAll(getChildren().indexOf(status) + 2, java.util.List.of(resultsSection, problemsSection));
    }

    @FXML
    public void onLiveValidationToggled() {
        scheduleRevalidation();
    }

    /** Batch mode asks for the files or folder first; single mode validates the active document. */
    @FXML
    public void onRun() {
        if (isBatchMode()) {
            batchSourceMenu.show(run, Side.BOTTOM, 0, 0);
        } else {
            revalidate();
        }
    }

    @FXML
    public void onOpenBatchReport() {
        if (lastBatchReport != null) {
            editorHost.openGeneratedDocument(lastBatchReport, EditorFileType.OTHER, "BatchReport.txt");
        }
    }

    /**
     * Opens the detailed Schematron report of the last validation run as a tool tab
     * (findings with rule/test and XPath context; savable as HTML or raw SVRL).
     */
    @FXML
    public void openSchematronReport() {
        if (lastSchematronReport == null) {
            PanelStatus.precondition(status,
                    I18n.t("ValidationPanel.no-schematron-report-yet-bind"));
            return;
        }
        editorHost.openToolTab(I18n.t("ValidationPanel.schematron-report"), "bi-journal-check",
                new SchematronReportView(lastSchematronReport, editorHost));
    }

    /** Opens the Schematron rule-template library as a tool tab; inserts into the active editor. */
    @FXML
    public void openSchematronTemplates() {
        var library = new org.fxt.freexmltoolkit.controls.SchematronTemplateLibrary();
        library.setTemplateInsertCallback(editorHost::insertTextAtCaret);
        editorHost.openToolTab(I18n.t("ValidationPanel.schematron-templates"), "bi-collection", library);
    }

    /** Opens the Schematron tester as a tool tab, pre-loading the bound Schematron if any. */
    @FXML
    public void openSchematronTester() {
        var tester = new org.fxt.freexmltoolkit.controls.SchematronTester();
        File schematron = editorHost.getActiveSchematron();
        if (schematron != null) {
            tester.setSchematronFile(schematron);
        }
        editorHost.openToolTab(I18n.t("ValidationPanel.schematron-tester"), "bi-play-circle", tester);
    }

    /** A Schematron rule from a description (AI). */
    @FXML
    public void onSchematronRuleWithAi() {
        org.fxt.freexmltoolkit.controls.shell.editor.ai.AiActions.askForSchematronRule(editorHost);
    }

    /** Opens the visual Schematron rule builder as a tool tab. */
    @FXML
    public void openSchematronBuilder() {
        editorHost.openToolTab(I18n.t("ValidationPanel.schematron-builder"), "bi-tools",
                new org.fxt.freexmltoolkit.controls.SchematronVisualBuilder());
    }

    /**
     * Runs the Schematron error detector over the active document (off-thread) and shows the
     * categorised issues (XML-syntax / structural / XPath / semantic / best-practice) in a tool tab.
     */
    @FXML
    public void openSchematronCheck() {
        String text = editorHost.getActiveText().orElse("");
        org.fxt.freexmltoolkit.FxtGui.executorService.submit(() -> {
            long t0 = System.nanoTime();
            var run = SchematronCheckRunner.checkResult(text);
            var issues = run.issues();
            UsageEvents.schematronChecked(issues.size(), t0, run.failure());
            javafx.application.Platform.runLater(() -> {
                editorHost.openToolTab(I18n.t("ValidationPanel.schematron-check"), "bi-bug", new SchematronCheckResultView(issues));
                if (run.failed()) {
                    // schematron_check carries the failure; the dialog explains it
                    org.fxt.freexmltoolkit.util.DialogHelper.showActionError(I18n.t("ValidationPanel.schematron-check"),
                            I18n.t("ValidationPanel.the-check-could-not-run"), I18n.t("ValidationPanel.check-that-the-document-is"),
                            run.error(), false);
                }
            });
        });
    }

    /** Opens the Schematron documentation generator as a tool tab. */
    @FXML
    public void openSchematronDocumentation() {
        editorHost.openToolTab(I18n.t("ValidationPanel.schematron-documentation"), "bi-file-earmark-text",
                new org.fxt.freexmltoolkit.controls.SchematronDocumentationGenerator());
    }

    /** Schedules a debounced re-validation if live validation is on and the active doc is validatable. */
    private void scheduleRevalidation() {
        if (liveValidation.isSelected() && (isXmlFamilyActive() || isJsonActive())) {
            debounce.playFromStart();
        }
    }

    /** @return {@code true} if the active document is XML-family (not JSON / other). */
    private boolean isXmlFamilyActive() {
        return editorHost.getActiveDocument().map(d -> switch (d.getFileType()) {
            case XML, XSD, XSLT, SCHEMATRON, XPROC -> true;
            default -> false;
        }).orElse(false);
    }

    /** @return {@code true} if the active document is JSON or YAML (validated against a JSON Schema). */
    private boolean isJsonActive() {
        return editorHost.getActiveDocument()
                .map(d -> d.getFileType().usesJsonSchema()).orElse(false);
    }

    /**
     * Shows the SOURCES rows matching the active document's type: the JSON Schema row
     * for JSON documents, the XSD + Schematron rows for everything else (both
     * {@code visible} and {@code managed}, so hidden rows collapse out of the layout).
     */
    private void updateSourceRowVisibility() {
        boolean json = isJsonActive();
        xsdRow.setVisible(!json);
        xsdRow.setManaged(!json);
        schematronRow.setVisible(!json);
        schematronRow.setManaged(!json);
        if (json) {
            showPhaseRow(false);
        }
        jsonSchemaRow.setVisible(json);
        jsonSchemaRow.setManaged(json);
    }

    /** Runs validation of the active document (XSD + optional Schematron), async. */
    public void revalidate() {
        revalidate(false);
    }

    /**
     * @param live {@code true} when triggered by continuous (typing) validation rather than an
     *             explicit user action — only affects usage statistics (throttled)
     */
    private void revalidate(boolean live) {
        if (editorHost.getActiveDocument().isEmpty()) {
            PanelStatus.precondition(status, I18n.t("ValidationPanel.no-document-open"));
            setProblems(List.of());
            editorHost.setValidationStatus(EditorHost.ValidationState.NOT_VALIDATED, 0, I18n.t("ValidationPanel.status.text"));
            return;
        }
        // Re-check the type at run time: the debounce timer may fire after the user
        // switched to a non-XML tab (e.g. an XQuery document) — validating that as
        // XML would report bogus "not well-formed" problems.
        boolean validatable = isXmlFamilyActive() || isJsonActive();
        if (!validatable) {
            PanelStatus.precondition(status, I18n.t("ValidationPanel.not-a-validatable-document-type"));
            setProblems(List.of());
            editorHost.setValidationStatus(EditorHost.ValidationState.NOT_VALIDATED, 0, I18n.t("ValidationPanel.status.text"));
            return;
        }
        EditorHost.ValidationTarget runTarget = editorHost.validationTarget();
        RunInput input = runTarget == null ? null
                : new RunInput(runTarget, editorHost.activeSchemaProperty().get(), editorHost.getActiveSchematron(),
                        SchematronPhaseChoice.get(editorHost.getActiveSchematron()));
        if (input != null && input.equals(running)) {
            explicitJoined |= !live;
            return; // the same text is being validated right now; its result is on the way
        }
        if (running != null) {
            // one run at a time: a large document must never be validated twice in parallel
            pendingLive = pendingLive == null ? live : pendingLive && live;
            return;
        }
        if (live && input != null && input.equals(runTarget.tab().getProperties().get(lastRun)) && showKeptResult(runTarget)) {
            return; // nothing changed since the last run (caret move, tab switch): its result stands
        }
        // Deferred grid edits of a large XML document: write them into the text off the FX thread first and
        // validate then (reading the text would write them back here - seconds for millions of lines; the
        // Transform panel waits the same way). The write-back moves the text revision, so the run goes ahead.
        var textCurrent = editorHost.whenDocumentTextCurrent(editorHost.getActiveDocument().orElse(null));
        if (!textCurrent.isDone()) {
            textCurrent.thenRun(() -> revalidate(live));
            return;
        }
        String content = editorHost.getActiveText().orElse("");
        if (content.isBlank()) {
            // Nothing to validate (e.g. a document still loading) — avoid parsing empty text.
            PanelStatus.precondition(status, I18n.t("ValidationPanel.empty-document"));
            setProblems(List.of());
            editorHost.setValidationStatus(EditorHost.ValidationState.NOT_VALIDATED, 0, I18n.t("ValidationPanel.status.text"));
            return;
        }
        boolean json = isJsonActive();
        boolean yaml = editorHost.getActiveDocument().map(d -> d.getFileType() == EditorFileType.YAML).orElse(false);
        // Resolved on the worker thread: reconciles the binding with the schema location
        // declared in the buffer (added/changed/removed references take effect this run) —
        // the xsi:* declarations for the XML family, a top-level "$schema" for JSON.
        var schemaSupplier = editorHost.schemaForValidation(content);
        File schematron = editorHost.getActiveSchematron();
        String documentName = editorHost.getActiveDocument()
                .map(OpenDocument::getDisplayName).orElse(null);
        java.nio.file.Path documentPath = editorHost.getActiveDocument().map(OpenDocument::getPath).orElse(null);
        var docKind = editorHost.getActiveDocument().map(d -> d.getFileType().docKind()).orElse(null);
        PanelStatus.info(status, I18n.t("ValidationPanel.validating"));
        EditorHost.ValidationTarget target = runTarget; // the result belongs to this document
        running = input;
        runsStarted++;
        // the online stage (GLEIF / FIRDS / OpenFIGI "on every validation") can take minutes: show it, with Cancel
        PanelJobs.Job onlineJob = !json && ValidationRunner.onlineStageOn() && !progress.isRunning()
                ? onlineJobs().start("validate", I18n.t("ValidationPanel.validating"), true) : null;
        FxtGui.executorService.submit(() -> {
            try {
                long t0 = System.nanoTime();
                var probe = org.fxt.freexmltoolkit.service.ExecutionStatsService.getInstance().begin(
                        org.fxt.freexmltoolkit.service.ExecutionStats.OperationType.VALIDATION,
                        documentName != null ? documentName : "document");
                ValidationRunner.RunResult[] ran = new ValidationRunner.RunResult[1];
                File[] bound = new File[1];
                // remote imports that could not be fetched during the run explain a slow validation (telemetry)
                int remoteFailed = org.fxt.freexmltoolkit.service.UnreachableSchemas.track(() -> {
                    File s = schemaSupplier.get();
                    bound[0] = s;
                    return json
                            ? new ValidationRunner.RunResult(yaml ? ValidationRunner.validateYaml(content, s)
                                    : ValidationRunner.validateJson(content, s), null)
                            : onlineJob == null
                            ? ValidationRunner.runWithReport(content, s, schematron, documentName, documentPath, true,
                                    standardsFor(documentPath), SchematronPhaseChoice.optionsFor(schematron))
                            : ValidationRunner.withOnlineProgress(onlineJob, () -> ValidationRunner.runWithReport(
                                    content, s, schematron, documentName, documentPath, true,
                                    standardsFor(documentPath), SchematronPhaseChoice.optionsFor(schematron)));
                }, r -> ran[0] = r);
                File schema = bound[0];
                ValidationRunner.RunResult runResult = ran[0];
                List<ValidationProblem> result = runResult.problems();
                UsageEvents.validated(UsageEvents.schemaKind(json, schema != null, !json && schematron != null),
                        docKind, content, result.size(), t0, runResult.failure(), live, remoteFailed);
                probe.phase("XSD", runResult.xsdMillis());
                probe.phase("Schematron", runResult.schematronMillis());
                long elapsedMs = probe.finish(content.length(), -1, result.isEmpty(),
                        result.isEmpty() ? "" : result.get(0).message());
                boolean showStats = org.fxt.freexmltoolkit.service.ExecutionStatsService.getInstance().isEnabled();
                Platform.runLater(() -> {
                    boolean hasSchema = json ? schema != null : (schema != null || schematron != null);
                    // a schema the document refers to but that was not found: said so, not "no schema bound"
                    MissingSchema missing = schema == null && target != null ? target.tab().missingSchema : null;
                    String summary = (result.isEmpty()
                            ? (missing != null ? missing.summary()
                                    : hasSchema ? I18n.t("ValidationPanel.valid") : EditorActions.WELL_FORMED_NO_SCHEMA)
                            : EditorActions.problemCount(result.size()))
                            + (showStats ? " · " + elapsedMs + " ms" : "");
                    var state = result.isEmpty() ? EditorHost.ValidationState.VALID : EditorHost.ValidationState.INVALID;
                    if (input != null && !runResult.failed()) {
                        input.target().tab().getProperties().put(lastRun, input);
                    }
                    java.util.function.Consumer<ExplicitResult> resultHook = onExplicitResult;
                    if (resultHook != null && !runResult.failed() && (!live || explicitJoined)) {
                        // a validation the user asked for (F8, toolbar, a panel's Validate): told where it is shown
                        resultHook.accept(new ExplicitResult(state, result, hasSchema));
                    }
                    if (target != null && !editorHost.isActive(target)) {
                        // the user switched documents meanwhile: keep the result with the one validated
                        editorHost.publishValidation(target, state, result.size(), summary, result);
                        return;
                    }
                    setProblems(result);
                    lastSchematronReport = runResult.schematronReport();
                    schematronReportButton.setDisable(lastSchematronReport == null);
                    if (result.isEmpty() && missing != null) {
                        PanelStatus.warning(status, summary);
                    } else if (result.isEmpty() && hasSchema) {
                        PanelStatus.success(status, summary);
                    } else {
                        // Problems, or only well-formedness was checked: neutral (in the latter case the
                        // SOURCES slot above — "No XSD bound — choose or drop a file" — is the next step).
                        PanelStatus.info(status, summary);
                    }
                    editorHost.publishValidation(target, state, result.size(), summary, result);
                    if (runResult.failed() && (!live || explicitJoined)) {
                        // the validate event already carries the failure; the dialog explains it
                        PanelStatus.failure(status, I18n.t("ValidationPanel.validation"), I18n.t("ValidationPanel.validation-could-not-run"),
                                I18n.t("ValidationPanel.check-that-the-bound-schema"),
                                runResult.error(), false);
                    }
                });
            } finally {
                if (onlineJob != null) {
                    onlineJob.finish();
                }
                Platform.runLater(this::runFinished); // after the result, which was posted first
            }
        });
    }

    /** @return the jobs shown in the panel's progress block for single validations (created on first use) */
    private PanelJobs onlineJobs() {
        if (onlineJobs == null) {
            onlineJobs = new PanelJobs(progress);
        }
        return onlineJobs;
    }

    /** The run in progress ended (FX thread): a request that came in meanwhile runs now. */
    private void runFinished() {
        running = null;
        explicitJoined = false;
        Boolean pending = pendingLive;
        pendingLive = null;
        if (pending != null) {
            revalidate(pending);
        }
    }

    /**
     * Shows the result kept with the document for its current text (FX thread).
     *
     * @return {@code false} when there is none to show - then the document is validated again
     */
    private boolean showKeptResult(EditorHost.ValidationTarget target) {
        EditorHost.ValidationResult kept = target.tab().lastValidation;
        if (kept == null || kept.revision() != target.revision() || kept.problems() == null) {
            return false;
        }
        if (!problems.equals(kept.problems())) {
            setProblems(kept.problems());
        }
        if (kept.status().state() == EditorHost.ValidationState.VALID) {
            PanelStatus.success(status, kept.status().summary());
        } else {
            PanelStatus.info(status, kept.status().summary());
        }
        return true;
    }

    /** What a run reads: the document's text revision, the bound schema and the Schematron. */
    private record RunInput(EditorHost.ValidationTarget target, File schema, File schematron, String phase) {
    }

    /**
     * Replaces the problems list, clearing the ListView selection first. This
     * avoids a JavaFX {@code ListViewBehavior} {@code IndexOutOfBoundsException}
     * that can occur when {@code items.setAll(...)} runs (e.g. on every keystroke
     * via continuous validation) while a row is selected. Also publishes the
     * problems to the host so the PROBLEMS panel below the editor mirrors them.
     */
    private void setProblems(List<ValidationProblem> result) {
        problemsList.getSelectionModel().clearSelection();
        problems.setAll(result);
        editorHost.setActiveProblems(result);
    }

    /**
     * The result of a validation the user asked for (not "while typing").
     *
     * @param problems  the problems found
     * @param hasSchema whether a schema or Schematron was checked (else well-formedness only)
     */
    public record ExplicitResult(EditorHost.ValidationState state, List<ValidationProblem> problems, boolean hasSchema) {
    }

    private java.util.function.Consumer<ExplicitResult> onExplicitResult;

    /** Is told the result of every validation the user asked for (the shell shows it where the user works). */
    public void setOnExplicitResult(java.util.function.Consumer<ExplicitResult> handler) {
        this.onExplicitResult = handler;
    }

    /** @return how many validation runs were started (for tests). */
    int runsStartedForTesting() {
        return runsStarted;
    }

    /** @return whether a run is in progress (for tests). */
    boolean isRunningForTesting() {
        return running != null;
    }

    /** @return the number of problems currently shown (for tests/observers). */
    public int getProblemCount() {
        return problems.size();
    }

    /** @return the current validation status text (e.g. "Well-formed · no schema bound", "Valid", "N problems"). */
    public String getStatusText() {
        return status.getText();
    }

    /** @return {@code true} while the "Validate while typing" toggle is on (for tests/observers). */
    public boolean isLiveValidationEnabled() {
        return liveValidation.isSelected();
    }

    private void revealProblemsDock() {
        editorHost.revealProblems();
    }

    /** @return the TOOLS rows' labels in display order (for tests/observers). */
    public List<String> toolLabels() {
        List<String> labels = new java.util.ArrayList<>(tools.labels());
        labels.addAll(authoringTools.labels());
        return labels;
    }

    /** @return all ⋮-menu item texts, flattened including submenu entries (for tests/observers). */
    public List<String> overflowMenuItemTexts() {
        List<String> texts = new ArrayList<>();
        collectMenuTexts(overflowMenu.getItems(), texts);
        return texts;
    }

    private static void collectMenuTexts(List<MenuItem> items, List<String> into) {
        for (MenuItem item : items) {
            if (item instanceof SeparatorMenuItem) {
                continue;
            }
            if (item.getText() != null) {
                into.add(item.getText());
            }
            if (item instanceof Menu menu) {
                collectMenuTexts(menu.getItems(), into);
            }
        }
    }

    /** Switches between Single-file and Batch mode (the segmented toggle). */
    public void setBatchMode(boolean batch) {
        (batch ? batchMode : singleMode).setSelected(true);
    }

    /** @return {@code true} while the Batch segment is active. */
    public boolean isBatchMode() {
        return batchMode.isSelected();
    }

    /** @return the number of per-file batch results currently shown (for tests/observers). */
    public int batchResultCount() {
        return batchResults.size();
    }

    /** @return how many of the shown batch results failed (for tests/observers). */
    public long batchFailedCount() {
        return batchResults.stream().filter(ValidationRunner.FileValidationResult::failed).count();
    }

    /** Validates the given files against the bound XSD/Schematron and fills the RESULTS list (async). */
    public void runBatch(java.util.List<File> files) {
        runBatch(files, editorHost.getActiveSchematron());
    }

    /**
     * Validates the given files against the bound XSD and the given Schematron and
     * fills the RESULTS list (async). Used by the Explorer's one-click Schematron
     * validation, where files may be validated without any open document to bind
     * the Schematron to.
     *
     * @param files      the XML files to validate
     * @param schematron the Schematron to validate against (may be {@code null})
     */
    public void runBatch(java.util.List<File> files, File schematron) {
        if (files == null || files.isEmpty()) {
            return;
        }
        setBatchMode(true); // RESULTS is only shown in batch mode
        File xsd = editorHost.activeSchemaProperty().get();
        int total = files.size();
        java.util.concurrent.atomic.AtomicBoolean cancelled = new java.util.concurrent.atomic.AtomicBoolean(false);
        PanelStatus.info(status, I18n.t("ValidationPanel.validating-file-s", total));
        progress.beginDeterminate(total, () -> {
            cancelled.set(true);
            PanelStatus.info(status, I18n.t("ValidationPanel.cancelling"));
        });
        FxtGui.executorService.submit(() -> {
            long t0 = System.nanoTime();
            List<ValidationRunner.FileValidationResult> results = ValidationRunner.batch(files, xsd, schematron,
                    done -> javafx.application.Platform.runLater(() -> progress.setProgress(done)),
                    cancelled::get, standardsFor(null), SchematronPhaseChoice.optionsFor(schematron));
            UsageEvents.batchValidated(UsageEvents.schemaKind(false, xsd != null, schematron != null),
                    results.size(), (int) results.stream().mapToLong(ValidationRunner.FileValidationResult::errorCount).sum(), t0,
                    cancelled.get());
            String report = ValidationRunner.report(results, xsd, schematron);
            javafx.application.Platform.runLater(() -> {
                progress.finish();
                showBatchResults(results, report);
                if (cancelled.get()) {
                    // showBatchResults set a "N valid/failed" status; correct it for a partial run.
                    PanelStatus.info(status,
                            I18n.t("ValidationPanel.cancelled-validated-of-file-s", results.size(), total));
                }
            });
        });
    }

    /**
     * Validates the open project's files (those a binding gives a schema or Schematron), each with its
     * own schema and Schematron, and shows them in RESULTS (async).
     */
    public void runProjectBatch() {
        var open = org.fxt.freexmltoolkit.service.project.ProjectService.getInstance().current();
        if (open.isEmpty()) {
            return;
        }
        var project = open.get();
        setBatchMode(true);
        PanelStatus.info(status, I18n.t("ValidationPanel.collecting-project-files"));
        FxtGui.executorService.submit(() -> {
            List<File> files = project.validatedFiles(MAX_PROJECT_FILES).stream().map(java.nio.file.Path::toFile).toList();
            javafx.application.Platform.runLater(() -> {
                if (files.isEmpty()) {
                    PanelStatus.info(status, I18n.t("ValidationPanel.no-project-files"));
                    return;
                }
                runProjectFiles(project, files);
            });
        });
    }

    /** At most this many files are checked by "Validate Project". */
    static final int MAX_PROJECT_FILES = 10_000;

    private void runProjectFiles(org.fxt.freexmltoolkit.service.project.FxtProject project, List<File> files) {
        int total = files.size();
        java.util.concurrent.atomic.AtomicBoolean cancelled = new java.util.concurrent.atomic.AtomicBoolean(false);
        PanelStatus.info(status, I18n.t("ValidationPanel.validating-file-s", total));
        progress.beginDeterminate(total, () -> {
            cancelled.set(true);
            PanelStatus.info(status, I18n.t("ValidationPanel.cancelling"));
        });
        FxtGui.executorService.submit(() -> {
            List<ValidationRunner.FileValidationResult> results = ValidationRunner.batchProject(project, files,
                    done -> javafx.application.Platform.runLater(() -> progress.setProgress(done)), cancelled::get,
                    file -> standardsFor(file.toPath()));
            String report = ValidationRunner.report(results, null, null)
                    .replaceFirst("Batch Validation Report\n=======================",
                            "Project Validation Report: " + java.util.regex.Matcher.quoteReplacement(project.name())
                                    + "\n=======================");
            javafx.application.Platform.runLater(() -> {
                progress.finish();
                showBatchResults(results, report);
                if (cancelled.get()) {
                    PanelStatus.info(status,
                            I18n.t("ValidationPanel.cancelled-validated-of-file-s", results.size(), total));
                }
            });
        });
    }

    /** Publishes a finished batch run: RESULTS header + list and the TOOLS report row. */
    void showBatchResults(List<ValidationRunner.FileValidationResult> results, String report) {
        batchList.getSelectionModel().clearSelection();
        batchResults.setAll(results);
        lastBatchReport = report;
        batchReportMissing.set(false);
        long failed = batchFailedCount();
        resultsHeaderLabel.setText(failed > 0
                ? I18n.t("ValidationPanel.results-failed", String.valueOf(failed), String.valueOf(results.size()))
                : I18n.t("ValidationPanel.results-ok", String.valueOf(results.size())));
        batchList.setVisible(!results.isEmpty());
        batchList.setManaged(!results.isEmpty());
        if (failed > 0) {
            PanelStatus.info(status, I18n.t("ValidationPanel.batch-failed", String.valueOf(failed), String.valueOf(results.size())));
        } else {
            PanelStatus.success(status, I18n.t("ValidationPanel.batch-valid", String.valueOf(results.size())));
        }
    }

    @FXML
    public void onChooseBatch() {
        javafx.stage.FileChooser chooser = new javafx.stage.FileChooser();
        chooser.setTitle(I18n.t("ValidationPanel.select-xml-files-to-validate"));
        chooser.getExtensionFilters().add(new javafx.stage.FileChooser.ExtensionFilter("XML", "*.xml"));
        java.util.List<File> files = org.fxt.freexmltoolkit.util.FileChooserHelper.showOpenMultipleDialog(chooser, 
                getScene() != null ? getScene().getWindow() : null);
        runBatch(files);
    }

    @FXML
    public void onChooseBatchFolder() {
        DirectoryChooser chooser = new DirectoryChooser();
        chooser.setTitle(I18n.t("ValidationPanel.select-folder-with-xml-files"));
        File dir = org.fxt.freexmltoolkit.util.FileChooserHelper.showDialog(chooser, getScene() != null ? getScene().getWindow() : null);
        if (dir != null) {
            runBatchForDirectory(dir);
        }
    }

    /**
     * Recursively collects every {@code *.xml} file under {@code dir} (async) and
     * validates the result like {@link #runBatch(java.util.List)}.
     */
    public void runBatchForDirectory(File dir) {
        if (dir == null || !dir.isDirectory()) {
            return;
        }
        PanelStatus.info(status, I18n.t("ValidationPanel.scanning", dir.getName()));
        FxtGui.executorService.submit(() -> {
            List<File> files;
            try (var paths = java.nio.file.Files.walk(dir.toPath())) {
                files = paths.filter(java.nio.file.Files::isRegularFile)
                        .filter(p -> p.getFileName().toString().toLowerCase().endsWith(".xml"))
                        .map(java.nio.file.Path::toFile)
                        .sorted()
                        .toList();
            } catch (java.io.IOException ex) {
                Platform.runLater(() -> PanelStatus.failure(status, I18n.t("ValidationPanel.validation-failed"),
                        I18n.t("ValidationPanel.could-not-scan", dir.getName(), ex.getMessage())));
                return;
            }
            Platform.runLater(() -> {
                if (files.isEmpty()) {
                    PanelStatus.info(status, I18n.t("ValidationPanel.no-xml-files-found-in", dir.getName()));
                } else {
                    runBatch(files);
                }
            });
        });
    }

    /** Lets the user pick an XSD to validate the active XML document against. */
    @FXML
    public void onChooseXsd() {
        FileChooser chooser = new FileChooser();
        chooser.setTitle(I18n.t("ValidationPanel.select-xsd-schema"));
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter(I18n.t("Shell.schemaFiles"), "*.xsd", "*.dtd", "*.rng", "*.rnc"));
        File file = org.fxt.freexmltoolkit.util.FileChooserHelper.showOpenDialog(chooser, getScene() != null ? getScene().getWindow() : null);
        if (file != null) {
            pickXsd(file);
        }
    }

    /** Rebuilds the XSD-favorites quick-select menu from the favorites store (type XSD). */
    public void refreshXsdFavoritesMenu() {
        FavoritesMenu.populate(xsdFavoritesMenu,
                org.fxt.freexmltoolkit.domain.FileFavorite.FileType.XSD, this::pickXsd);
    }

    /** @return the favorite-XSD names currently in the quick-select menu (for tests/observers). */
    public java.util.List<String> xsdFavoriteNames() {
        return FavoritesMenu.leafNames(xsdFavoritesMenu);
    }

    /**
     * Binds {@code xsd} to the active document (for validation and IntelliSense) and
     * re-validates against it. No-op if the active editor does not support schemas.
     *
     * @param xsd the schema file to validate against
     */
    /** A schema picked from the favorites or dropped: bound to the active document and opened behind it. */
    void pickXsd(File xsd) {
        useXsd(xsd);
        editorHost.openFile(xsd.toPath(), false);
    }

    void pickSchematron(File schematron) {
        useSchematron(schematron);
        editorHost.openFile(schematron.toPath(), false);
    }

    void pickJsonSchema(File schema) {
        useJsonSchema(schema);
        editorHost.openFile(schema.toPath(), false);
    }

    public void useXsd(File xsd) {
        // The schema is parsed off the FX thread; the future completes back on it.
        editorHost.setSchemaForActiveDocument(xsd).thenAccept(bound -> {
            if (bound) {
                refreshXsdStatus();
                revalidate();
            }
        });
    }

    private void refreshXsdStatus() {
        File xsd = editorHost.activeSchemaProperty().get();
        showOpenableSource(xsdRow, xsd);
    }

    private void refreshJsonSchemaStatus() {
        // activeSchema carries whichever schema kind the active tab holds (XSD for the
        // XML family, JSON Schema for JSON) — the visible row decides the interpretation.
        File schema = editorHost.activeSchemaProperty().get();
        jsonSchemaRow.showFile(schema);
    }

    private void refreshSchematronStatus() {
        File schematron = editorHost.getActiveSchematron();
        showOpenableSource(schematronRow, schematron);
        refreshSchematronPhases(schematron);
    }

    /**
     * Fills the phase box for {@code schematron} (its phases are read off the FX thread) and shows it when the
     * schema declares phases; the choice remembered for the file is selected.
     */
    private void refreshSchematronPhases(File schematron) {
        if (schematron == null || isJsonActive()) {
            phaseSchematron = null;
            showPhaseRow(false);
            return;
        }
        FxtGui.executorService.submit(() -> {
            org.fxt.freexmltoolkit.service.SchematronDeclarations declarations =
                    org.fxt.freexmltoolkit.service.SchematronDeclarations.of(schematron);
            String chosen = SchematronPhaseChoice.get(schematron);
            Platform.runLater(() -> {
                if (!schematron.equals(editorHost.getActiveSchematron())) {
                    return; // another Schematron was bound meanwhile; its own refresh fills the box
                }
                phaseSchematron = schematron;
                phaseDefault = declarations.defaultPhase();
                List<String> items = new java.util.ArrayList<>();
                items.add("");
                items.add(org.fxt.freexmltoolkit.service.SchematronOptions.ALL_PHASES);
                items.addAll(declarations.phases());
                fillingPhases = true;
                try {
                    schematronPhase.getItems().setAll(items);
                    schematronPhase.getSelectionModel().select(chosen != null && items.contains(chosen) ? chosen : "");
                } finally {
                    fillingPhases = false;
                }
                showPhaseRow(!declarations.phases().isEmpty());
            });
        });
    }

    private void showPhaseRow(boolean show) {
        schematronPhaseRow.setVisible(show);
        schematronPhaseRow.setManaged(show);
    }

    /** The text of a phase item: the default (with the schema's default phase), all patterns, or the phase id. */
    private String phaseText(String item) {
        if (item.isEmpty()) {
            return phaseDefault == null ? I18n.t("ValidationPanel.phase-default-all")
                    : I18n.t("ValidationPanel.phase-default", phaseDefault);
        }
        return org.fxt.freexmltoolkit.service.SchematronOptions.ALL_PHASES.equals(item)
                ? I18n.t("ValidationPanel.phase-all") : item;
    }

    /** A row of the phase box. */
    private final class PhaseCell extends ListCell<String> {
        @Override
        protected void updateItem(String item, boolean empty) {
            super.updateItem(item, empty);
            setText(empty || item == null ? null : phaseText(item));
        }
    }

    /** A phase was picked: remembered for the bound Schematron, and the document is validated with it. */
    @FXML
    public void onSchematronPhaseChosen() {
        String value = schematronPhase.getValue();
        if (fillingPhases || phaseSchematron == null || value == null) {
            return;
        }
        SchematronPhaseChoice.set(phaseSchematron, value.isEmpty() ? null : value);
        revalidate();
    }

    /** @return the phase items of the box ("" = default, "#ALL", phase ids), for tests */
    List<String> schematronPhaseItems() {
        return List.copyOf(schematronPhase.getItems());
    }

    /** @return whether the phase box is shown, for tests */
    boolean isSchematronPhaseShown() {
        return schematronPhaseRow.isVisible();
    }

    /** Picks a phase item as the user would, for tests. */
    void chooseSchematronPhase(String item) {
        schematronPhase.setValue(item);
    }

    /**
     * Makes a source-row file name clickable: one click opens the currently bound
     * file in the editor for direct editing (no-op while the source is unset).
     */
    private void makeSourceNameOpenable(Label label, java.util.function.Supplier<File> file) {
        label.getStyleClass().add("fxt-vp-source-open");
        label.setOnMouseClicked(e -> {
            File bound = file.get();
            if (bound != null && bound.exists()) {
                editorHost.openFile(bound.toPath());
            }
        });
    }

    /** Shows a bound file whose name opens it in the editor (path + hint as tooltip). */
    private static void showOpenableSource(SourceRow row, File file) {
        row.showName(file != null ? file.getName() : null,
                file != null ? file.getAbsolutePath() + "\n" + I18n.t("ValidationPanel.click-to-open") : null);
    }

    @FXML
    public void onChooseSchematron() {
        FileChooser chooser = new FileChooser();
        chooser.setTitle(I18n.t("ValidationPanel.select-schematron"));
        chooser.getExtensionFilters().add(
                new FileChooser.ExtensionFilter("Schematron", "*.sch", "*.schematron"));
        File file = org.fxt.freexmltoolkit.util.FileChooserHelper.showOpenDialog(chooser, getScene() != null ? getScene().getWindow() : null);
        if (file != null) {
            pickSchematron(file);
        }
    }

    /** Binds {@code schematron} to the active document (from the chooser or a favorite). */
    private void useSchematron(File schematron) {
        editorHost.setActiveSchematron(schematron);
        refreshSchematronStatus();
    }

    /** @return the favorite-Schematron names currently in the quick-select menu (for tests). */
    public java.util.List<String> schematronFavoriteNames() {
        FavoritesMenu.populate(schematronFavoritesMenu,
                org.fxt.freexmltoolkit.domain.FileFavorite.FileType.SCHEMATRON, this::pickSchematron);
        return FavoritesMenu.leafNames(schematronFavoritesMenu);
    }

    /** @return the favorite-JSON names currently in the JSON Schema quick-select menu (for tests). */
    public java.util.List<String> jsonSchemaFavoriteNames() {
        FavoritesMenu.populate(jsonSchemaFavoritesMenu,
                org.fxt.freexmltoolkit.domain.FileFavorite.FileType.JSON, this::pickJsonSchema);
        return FavoritesMenu.leafNames(jsonSchemaFavoritesMenu);
    }

    @FXML
    public void onChooseJsonSchema() {
        FileChooser chooser = new FileChooser();
        chooser.setTitle(I18n.t("ValidationPanel.select-json-schema"));
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("JSON Schema", "*.json"));
        File file = org.fxt.freexmltoolkit.util.FileChooserHelper.showOpenDialog(chooser, getScene() != null ? getScene().getWindow() : null);
        if (file != null) {
            pickJsonSchema(file);
        }
    }

    /**
     * Binds {@code schema} to the active JSON document (from the chooser, a favorite,
     * or a drop) and re-validates against it. No-op if the active editor does not
     * support schemas.
     *
     * @param schema the JSON Schema file to validate against
     */
    public void useJsonSchema(File schema) {
        editorHost.setSchemaForActiveDocument(schema).thenAccept(bound -> {
            if (bound) {
                refreshJsonSchemaStatus();
                revalidate();
            }
        });
    }

    /** Binds the JSON Schema used when validating a JSON document (for tests/observers). */
    public void setJsonSchema(File schema) {
        useJsonSchema(schema);
    }

    private static IconifyIcon icon(String literal, int size) {
        IconifyIcon icon = new IconifyIcon(literal);
        icon.setIconSize(size);
        return icon;
    }

    /** @return whether an export takes the whole batch run: batch mode, and the run found something */
    private boolean exportsBatch() {
        return batchMode.isSelected()
                && batchResults.stream().anyMatch(r -> r.readError() != null || !r.problems().isEmpty());
    }

    /**
     * Exports to a user-chosen .xlsx file (off-thread): in batch mode the problems of every file of the
     * run, else the currently shown problems. No-op when there are no problems.
     */
    @FXML
    public void exportProblemsToExcel() {
        boolean batch = exportsBatch();
        if (!batch && problems.isEmpty()) {
            return;
        }
        String sourceName = batch ? null : editorHost.getActiveDocument()
                .map(OpenDocument::getPath)
                .map(p -> p.getFileName().toString())
                .orElse(null);
        FileChooser chooser = new FileChooser();
        chooser.setTitle(I18n.t("ValidationPanel.export-problems-to-excel"));
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter(I18n.t("ValidationPanel.excel-workbook"), "*.xlsx"));
        chooser.setInitialFileName((batch ? "batch" : sourceName != null ? stripExtension(sourceName) : "validation")
                + "-problems.xlsx");
        File target = org.fxt.freexmltoolkit.util.FileChooserHelper.showSaveDialog(chooser, getScene() != null ? getScene().getWindow() : null);
        if (target != null) {
            exportProblemsTo(target.getName().toLowerCase(java.util.Locale.ROOT).endsWith(".xlsx")
                    ? target : new File(target.getParentFile(), target.getName() + ".xlsx"), sourceName);
        }
    }

    /** Writes the export to {@code output} (async); also used by tests. */
    void exportProblemsTo(File output, String sourceName) {
        boolean batch = exportsBatch();
        List<ValidationRunner.FileValidationResult> results = List.copyOf(batchResults);
        List<ValidationProblem> snapshot = List.copyOf(problems);
        int count = batch ? results.stream().mapToInt(r -> r.readError() != null ? 1 : r.problems().size()).sum()
                : snapshot.size();
        PanelStatus.info(status, I18n.t("ValidationPanel.exporting", EditorActions.problemCount(count)));
        FxtGui.executorService.submit(() -> {
            try {
                if (batch) {
                    ValidationExcelExporter.exportBatch(results, output.toPath());
                } else {
                    ValidationExcelExporter.export(snapshot, sourceName, output.toPath());
                }
                Platform.runLater(() -> {
                    PanelStatus.success(status, I18n.t("ValidationPanel.exported", EditorActions.problemCount(count)));
                    ExportResult.saved(getScene() != null ? getScene().getWindow() : null,
                            I18n.t("ProblemsPanel.exported-what", count), output);
                });
            } catch (Exception ex) {
                Platform.runLater(() -> PanelStatus.failure(status, I18n.t("ValidationPanel.export-problems"),
                        I18n.t("ValidationPanel.could-not-write-the-excel"),
                        org.fxt.freexmltoolkit.util.DialogHelper.Remedies.EXPORT, ex));
            }
        });
    }

    private static String stripExtension(String name) {
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }

    /**
     * A side-panel section with a clickable header (chevron + title + optional trailing
     * controls) that collapses/expands its body. Collapsing also drops the section's
     * {@code Vgrow} so a collapsed section no longer reserves vertical space.
     */
    private static final class CollapsibleSection extends VBox {
        private final Region body;
        private final IconifyIcon chevron;
        private final boolean growWhenExpanded;
        private boolean expanded = true;

        CollapsibleSection(Label titleLabel, Region body, boolean growWhenExpanded) {
            this.body = body;
            this.growWhenExpanded = growWhenExpanded;
            getStyleClass().add("fxt-vp-section");

            chevron = new IconifyIcon("bi-chevron-down");
            chevron.setIconSize(11);
            Region spacer = new Region();
            HBox.setHgrow(spacer, Priority.ALWAYS);
            HBox clickable = new HBox(6, chevron, titleLabel, spacer);
            clickable.getStyleClass().add("fxt-vp-section-header");
            clickable.setAlignment(Pos.CENTER_LEFT);
            clickable.setMaxWidth(Double.MAX_VALUE);
            HBox.setHgrow(clickable, Priority.ALWAYS);
            clickable.setOnMouseClicked(e -> toggle());

            HBox header = new HBox(4, clickable);
            header.setAlignment(Pos.CENTER_LEFT);

            if (growWhenExpanded) {
                VBox.setVgrow(body, Priority.ALWAYS);
                VBox.setVgrow(this, Priority.ALWAYS);
            }
            getChildren().addAll(header, body);
        }

        private void toggle() {
            setExpanded(!expanded);
        }

        private void setExpanded(boolean expand) {
            expanded = expand;
            body.setVisible(expand);
            body.setManaged(expand);
            chevron.setIconLiteral(expand ? "bi-chevron-down" : "bi-chevron-right");
            // A collapsed grow-section must release its vertical space; a non-grow
            // section never grabs space either way.
            VBox.setVgrow(this, (expand && growWhenExpanded) ? Priority.ALWAYS : Priority.NEVER);
        }
    }

    /** Renders a problem as "[source] Ln N: message" with a colored severity icon. */
    private final class ProblemCell extends ListCell<ValidationProblem> {
        private ProblemCell() {
            // Follow the ListView width (ellipsize) instead of forcing a horizontal scrollbar.
            setPrefWidth(0);
        }

        @Override
        protected void updateItem(ValidationProblem item, boolean empty) {
            super.updateItem(item, empty);
            if (empty || item == null) {
                setText(null);
                setGraphic(null);
                setContextMenu(null);
                return;
            }
            String line = item.line() > 0 ? I18n.t("ValidationPanel.line-prefix", String.valueOf(item.line())) + " " : "";
            setText("[" + item.source() + "] " + line + item.message());
            setGraphic(ProblemsPanel.levelIcon(item.level(), 13));
            javafx.scene.control.ContextMenu menu = new javafx.scene.control.ContextMenu();
            if (item.hasFixes()) {
                menu.getItems().add(org.fxt.freexmltoolkit.controls.shell.editor.quickfix.QuickFixMenuFactory
                        .buildQuickFixMenu(item, fix -> editorHost.getQuickFixController().applyFix(item, fix)));
            }
            if (item.hasLink()) {
                menu.getItems().add(ProblemsPanel.openLinkItem("validation-ctx-open-link", item));
            }
            var ai = org.fxt.freexmltoolkit.controls.shell.editor.ai.AiActions.problemItems(editorHost, item);
            // the separator AiActions puts first is only needed after the quick fixes
            menu.getItems().addAll(menu.getItems().isEmpty() && !ai.isEmpty() ? ai.subList(1, ai.size()) : ai);
            setContextMenu(menu.getItems().isEmpty() ? null : menu);
        }
    }

    /** A batch result row: severity icon · file name · error/warning count badge. */
    private static final class BatchResultCell extends ListCell<ValidationRunner.FileValidationResult> {
        private BatchResultCell() {
            // Follow the ListView width (ellipsize) instead of forcing a horizontal scrollbar.
            setPrefWidth(0);
        }

        @Override
        protected void updateItem(ValidationRunner.FileValidationResult item, boolean empty) {
            super.updateItem(item, empty);
            getStyleClass().remove("failed");
            if (empty || item == null) {
                setText(null);
                setGraphic(null);
                setTooltip(null);
                return;
            }
            boolean failed = item.failed();
            boolean warningsOnly = !failed && item.warningCount() > 0;
            IconifyIcon icon = icon(failed ? "bi-x-circle"
                    : warningsOnly ? "bi-exclamation-triangle-fill" : "bi-check-circle-fill", 15);
            icon.getStyleClass().add(failed ? "sev-error" : warningsOnly ? "sev-warning" : "sev-ok");

            Label name = new Label(item.file().getName());
            name.getStyleClass().add(failed ? "fxt-vp-result-name-failed" : "fxt-vp-result-name");
            setTooltip(new javafx.scene.control.Tooltip(item.file().getAbsolutePath()));
            Region spacer = new Region();
            HBox.setHgrow(spacer, Priority.ALWAYS);

            HBox row = new HBox(8, icon, name, spacer);
            long badgeCount = failed ? item.errorCount() : item.warningCount();
            if (badgeCount > 0) {
                Label badge = new Label(String.valueOf(badgeCount));
                badge.getStyleClass().add(failed ? "fxt-badge-danger" : "fxt-badge-warning");
                row.getChildren().add(badge);
            }
            row.setAlignment(Pos.CENTER_LEFT);
            if (failed) {
                getStyleClass().add("failed");
            }
            setText(null);
            setGraphic(row);
        }
    }

    /**
     * The STANDARDS row under the sources: XSD version, XML version and Schematron binding of this panel's
     * runs (expert mode only).
     */
    private void installStandardsRow() {
        String tool = org.fxt.freexmltoolkit.service.standards.StandardsSettings.TOOL_VALIDATION;
        var xsd = new org.fxt.freexmltoolkit.controls.shell.editor.standards.VersionChoice(tool,
                org.fxt.freexmltoolkit.service.standards.XsdVersionMode.class, "xsd",
                () -> org.fxt.freexmltoolkit.service.standards.StandardsSettings.current().global().xsd());
        var xml = new org.fxt.freexmltoolkit.controls.shell.editor.standards.VersionChoice(tool,
                org.fxt.freexmltoolkit.service.standards.XmlVersionMode.class, "xml",
                () -> org.fxt.freexmltoolkit.service.standards.StandardsSettings.current().global().xml());
        var sch = new org.fxt.freexmltoolkit.controls.shell.editor.standards.VersionChoice(tool,
                org.fxt.freexmltoolkit.service.standards.SchematronBinding.class, "schematron",
                () -> org.fxt.freexmltoolkit.service.standards.StandardsSettings.current().global().schematron());
        xsd.setId("validation-xsd-version");
        xml.setId("validation-xml-version");
        sch.setId("validation-schematron-binding");
        for (var choice : List.of(xsd, xml, sch)) {
            choice.setMaxWidth(Double.MAX_VALUE);
        }
        javafx.scene.control.Label title = new javafx.scene.control.Label(I18n.t("ValidationPanel.standards.title"));
        title.getStyleClass().add("fxt-sp-section-label");
        javafx.scene.layout.VBox box = new javafx.scene.layout.VBox(4, title, xsd, xml, sch);
        box.setId("validation-standards");
        org.fxt.freexmltoolkit.controls.shell.editor.standards.StandardsUi.showInExpertMode(box);
        if (jsonSchemaRow.getParent() instanceof javafx.scene.layout.Pane parent) {
            parent.getChildren().add(parent.getChildren().indexOf(jsonSchemaRow) + 1, box);
        }
    }

    /**
     * The standards a validation of {@code file} uses: global default, the open project's binding for the file,
     * this panel's choice; today's behaviour while the expert mode is off.
     */
    static org.fxt.freexmltoolkit.service.standards.ValidationStandards standardsFor(java.nio.file.Path file) {
        var settings = org.fxt.freexmltoolkit.service.standards.StandardsSettings.current();
        if (!settings.expertMode()) {
            return org.fxt.freexmltoolkit.service.standards.ValidationStandards.DEFAULT;
        }
        var project = file == null ? null : org.fxt.freexmltoolkit.service.project.ProjectService.getInstance()
                .current().map(p -> p.standardsFor(file)).orElse(null);
        return org.fxt.freexmltoolkit.service.standards.ValidationStandards.of(
                org.fxt.freexmltoolkit.service.standards.StandardsProfile.resolve(settings.global(), project,
                        settings.toolChoice(org.fxt.freexmltoolkit.service.standards.StandardsSettings.TOOL_VALIDATION),
                        null));
    }
}
