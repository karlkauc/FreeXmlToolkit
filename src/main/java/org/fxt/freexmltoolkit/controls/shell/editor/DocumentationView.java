package org.fxt.freexmltoolkit.controls.shell.editor;

import java.io.File;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.concurrent.Future;

import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.fxml.FXML;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.FlowPane;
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
import org.fxt.freexmltoolkit.controls.theme.DesignTokens;
import org.fxt.freexmltoolkit.domain.PdfDocumentationConfig;
import org.fxt.freexmltoolkit.domain.WordDocumentationConfig;
import org.fxt.freexmltoolkit.i18n.I18n;
import org.fxt.freexmltoolkit.service.DocumentationOutputFolder;
import org.fxt.freexmltoolkit.service.TaskProgressListener;
import org.fxt.freexmltoolkit.service.XsdDocumentationService;

/**
 * The XSD documentation generator as a main-area tool tab ("the big editing
 * happens in the editor area"): the full option set of the legacy Documentation
 * tab — source/output, HTML/PDF/Word format, the HTML rendering options
 * (Markdown, type definitions, SVG documentation/overview, metadata, image
 * format), documentation languages (scan + filter + fallback), open-after —
 * plus a live PROGRESS log fed by the pipeline's {@link TaskProgressListener}.
 * Generation runs off the UI thread and can be cancelled.
 */
public class DocumentationView extends BorderPane {

    /** All generation options (captured from the form; also built directly by tests). */
    record DocOptions(File xsd, File output, String format,
                      XsdDocumentationService.MarkdownMode markdown,
                      boolean includeTypeDefs, boolean showDocInSvg, boolean showConstraintsInSvg,
                      boolean showRootConstraintsInSvg, boolean showConstraintTargets,
                      boolean svgOverview, boolean addMetadata, boolean deduplicateDataDictionaryByType,
                      String imageFormat,
                      Set<String> languages, String fallbackLanguage, boolean openAfter,
                      File favicon, FormatOptions formatOptions, String siteUrl,
                      XsdDocumentationService.ElementScope elementScope) {

        /** The options without a site address (no sitemap.xml) and with the automatic element scope. */
        DocOptions(File xsd, File output, String format, XsdDocumentationService.MarkdownMode markdown,
                   boolean includeTypeDefs, boolean showDocInSvg, boolean showConstraintsInSvg,
                   boolean showRootConstraintsInSvg, boolean showConstraintTargets,
                   boolean svgOverview, boolean addMetadata, boolean deduplicateDataDictionaryByType,
                   String imageFormat, Set<String> languages, String fallbackLanguage, boolean openAfter,
                   File favicon, FormatOptions formatOptions) {
            this(xsd, output, format, markdown, includeTypeDefs, showDocInSvg, showConstraintsInSvg,
                    showRootConstraintsInSvg, showConstraintTargets, svgOverview, addMetadata,
                    deduplicateDataDictionaryByType, imageFormat, languages, fallbackLanguage, openAfter, favicon,
                    formatOptions, null, XsdDocumentationService.ElementScope.AUTOMATIC);
        }

        /** @return the same options with another output */
        DocOptions withOutput(File other) {
            return new DocOptions(xsd, other, format, markdown, includeTypeDefs, showDocInSvg, showConstraintsInSvg,
                    showRootConstraintsInSvg, showConstraintTargets, svgOverview, addMetadata,
                    deduplicateDataDictionaryByType, imageFormat, languages, fallbackLanguage, openAfter, favicon,
                    formatOptions, siteUrl, elementScope);
        }
    }

    /**
     * The PDF/Word detail options (display names; the {@code colorScheme}/
     * {@code watermark}/{@code pageNumbers}/{@code bookmarks} parts apply to PDF only).
     */
    record FormatOptions(String pageSize, boolean landscape, boolean coverPage, boolean toc,
                         boolean dataDictionary, boolean schemaDiagram, boolean elementDiagrams,
                         String colorScheme, String watermark, boolean pageNumbers, boolean bookmarks,
                         String elementReference, boolean sourceCode) {

        static FormatOptions defaults() {
            return new FormatOptions("A4", false, false, true, true, true, true,
                    "Blue", "None", true, true,
                    PdfDocumentationConfig.ElementReference.DECLARATIONS.getDisplayName(), false);
        }
    }

    private final EditorHost editorHost;
    @FXML private Label xsdName;
    @FXML private Label outputName;
    @FXML private ToggleButton html;
    @FXML private ToggleButton pdf;
    @FXML private ToggleButton word;
    /** The three labels of the Markdown rendering choice. */
    static final String MARKDOWN_ALL = I18n.t("DocumentationView.markdown-all-documentation");
    static final String MARKDOWN_PER_NODE = I18n.t("DocumentationView.markdown-per-node");
    static final String MARKDOWN_OFF = I18n.t("DocumentationView.markdown-off");

    /** The labels of the element scope choice, the default first. */
    private enum ElementScopeChoice {
        AUTOMATIC(XsdDocumentationService.ElementScope.AUTOMATIC, "DocumentationView.scope-automatic"),
        EVERY_PATH(XsdDocumentationService.ElementScope.EVERY_PATH, "DocumentationView.scope-every-path"),
        DECLARATIONS(XsdDocumentationService.ElementScope.DECLARATIONS, "DocumentationView.scope-declarations");

        private final XsdDocumentationService.ElementScope scope;
        private final String label;

        ElementScopeChoice(XsdDocumentationService.ElementScope scope, String key) {
            this.scope = scope;
            this.label = I18n.t(key);
        }

        private static ElementScopeChoice of(String label) {
            return java.util.Arrays.stream(values()).filter(c -> c.label.equals(label)).findFirst().orElse(AUTOMATIC);
        }
    }

    @FXML private ComboBox<String> elementScope;
    @FXML private ComboBox<String> markdownMode;
    @FXML private CheckBox includeTypeDefs;
    @FXML private CheckBox showDocInSvg;
    @FXML private CheckBox showConstraintsInSvg;
    @FXML private CheckBox showRootConstraintsInSvg;
    @FXML private CheckBox showConstraintTargetsInSvg;
    @FXML private CheckBox svgOverview;
    @FXML private CheckBox addMetadata;
    @FXML private CheckBox dedupDataDictionary;
    @FXML private ComboBox<String> imageFormat;
    @FXML private FlowPane languagesPane;
    @FXML private ComboBox<String> fallbackLanguage;
    @FXML private Label languagesStatus;
    @FXML private Label faviconName;
    @FXML private TextField siteUrl;
    // PDF/Word detail options (the section shows only for those formats).
    @FXML private Label formatOptionsLabel;
    @FXML private VBox formatOptionsBox;
    @FXML private VBox pdfOnlyBox;
    @FXML private ComboBox<String> docPageSize;
    @FXML private ToggleButton portrait;
    @FXML private ToggleButton landscape;
    @FXML private CheckBox coverPage;
    @FXML private CheckBox tableOfContents;
    @FXML private CheckBox dataDictionary;
    @FXML private CheckBox schemaDiagram;
    @FXML private CheckBox elementDiagrams;
    @FXML private ComboBox<String> pdfColorScheme;
    @FXML private ComboBox<String> pdfWatermark;
    @FXML private ComboBox<String> pdfElementReference;
    @FXML private CheckBox pdfSourceCode;
    @FXML private CheckBox pageNumbers;
    @FXML private CheckBox pdfBookmarks;
    @FXML private CheckBox openAfter;
    @FXML private Button generate;
    @FXML private Button cancel;
    @FXML private ToggleGroup formatGroup;
    @FXML private ToggleGroup orientationGroup;
    private final ObservableList<StepRow> progressItems = FXCollections.observableArrayList();
    @FXML private ListView<StepRow> progressList;
    /** Maps a task name to its row index in {@link #progressItems} so a step's row is updated in place. */
    private final java.util.Map<String, Integer> stepIndex = new java.util.HashMap<>();
    @FXML private Label status;
    /** Spinner shown in the PROGRESS header while a generation is running. */
    @FXML private ProgressIndicator spinner;
    /** Live elapsed-time label shown next to the spinner while running. */
    @FXML private Label elapsedLabel;
    /** Drives {@link #elapsedLabel} (~5 Hz) while a generation is running. */
    private Timeline elapsedTimer;
    private File xsdFile;
    private File outputTarget;
    private File faviconFile;
    private Future<?> running;

    /** One row in the PROGRESS list: a pipeline step with its current status and (when done) its duration. */
    private record StepRow(String name, TaskProgressListener.ProgressUpdate.Status status, long durationMillis) {
    }

    /** Loads the layout from {@code /pages/views/DocumentationView.fxml} and fills the choices. */
    public DocumentationView(EditorHost editorHost) {
        this.editorHost = editorHost;
        FxmlViews.load(this, "/pages/views/DocumentationView.fxml");

        formatGroup.selectedToggleProperty().addListener((obs, oldV, newV) -> {
            if (newV == null) {
                formatGroup.selectToggle(oldV);
            } else {
                outputTarget = null; // folder vs. file depends on the format
                refreshNames();
                refreshFormatOptions();
            }
        });
        orientationGroup.selectedToggleProperty().addListener((obs, oldV, newV) -> {
            if (newV == null) {
                orientationGroup.selectToggle(oldV);
            }
        });

        for (PdfDocumentationConfig.ColorScheme scheme : PdfDocumentationConfig.ColorScheme.values()) {
            pdfColorScheme.getItems().add(scheme.getDisplayName());
        }
        pdfColorScheme.getSelectionModel().selectFirst();
        for (PdfDocumentationConfig.Watermark mark : PdfDocumentationConfig.Watermark.values()) {
            pdfWatermark.getItems().add(mark.getDisplayName());
        }
        pdfWatermark.getSelectionModel().selectFirst();
        for (PdfDocumentationConfig.ElementReference scope : PdfDocumentationConfig.ElementReference.values()) {
            pdfElementReference.getItems().add(scope.getDisplayName());
        }
        pdfElementReference.getSelectionModel().selectFirst();
        // the items stay the configuration's display names; the boxes show them in the interface language
        pdfColorScheme.setConverter(translated("DocumentationView.color.", PdfDocumentationConfig.ColorScheme.values(),
                PdfDocumentationConfig.ColorScheme::getDisplayName));
        pdfWatermark.setConverter(translated("DocumentationView.watermark.", PdfDocumentationConfig.Watermark.values(),
                PdfDocumentationConfig.Watermark::getDisplayName));
        pdfElementReference.setConverter(translated("DocumentationView.reference.",
                PdfDocumentationConfig.ElementReference.values(), PdfDocumentationConfig.ElementReference::getDisplayName));
        refreshFormatOptions();

        // Where the constraints go only matters while they are shown at all
        showRootConstraintsInSvg.disableProperty().bind(showConstraintsInSvg.selectedProperty().not());

        for (ElementScopeChoice choice : ElementScopeChoice.values()) {
            elementScope.getItems().add(choice.label);
        }
        elementScope.getSelectionModel().selectFirst();
        markdownMode.getItems().addAll(MARKDOWN_ALL, MARKDOWN_PER_NODE, MARKDOWN_OFF);
        markdownMode.getSelectionModel().selectFirst();
        imageFormat.getSelectionModel().selectFirst();

        progressList.setItems(progressItems);
        progressList.setCellFactory(lv -> new StepCell());

        prefillFromActiveDocument();
    }

    @FXML
    public void onClearFavicon() {
        setFavicon(null);
    }

    @FXML
    public void onScanLanguages() {
        scanLanguages();
    }

    @FXML
    public void onGenerate() {
        // The generator reads the XSD from disk: offer to save editor changes first.
        if (xsdFile != null && !editorHost.ensureSavedBeforeTool(xsdFile.toPath(), I18n.t("DocumentationView.generate-documentation"))) {
            return;
        }
        generate(currentOptions());
    }

    // ----- option capture --------------------------------------------------------

    /** @return the options currently configured in the form. */
    DocOptions currentOptions() {
        Set<String> languages = new LinkedHashSet<>();
        for (var node : languagesPane.getChildren()) {
            if (node instanceof CheckBox box && box.isSelected()) {
                languages.add(box.getText());
            }
        }
        FormatOptions format = new FormatOptions(
                docPageSize.getValue() != null ? docPageSize.getValue() : "A4",
                landscape.isSelected(), coverPage.isSelected(), tableOfContents.isSelected(),
                dataDictionary.isSelected(), schemaDiagram.isSelected(), elementDiagrams.isSelected(),
                pdfColorScheme.getValue(), pdfWatermark.getValue(),
                pageNumbers.isSelected(), pdfBookmarks.isSelected(), pdfElementReference.getValue(),
                pdfSourceCode.isSelected());
        return new DocOptions(xsdFile, outputTarget, selectedFormat(),
                selectedMarkdownMode(), includeTypeDefs.isSelected(), showDocInSvg.isSelected(),
                showConstraintsInSvg.isSelected(), showRootConstraintsInSvg.isSelected(),
                showConstraintTargetsInSvg.isSelected(),
                svgOverview.isSelected(), addMetadata.isSelected(), dedupDataDictionary.isSelected(),
                imageFormat.getValue(),
                languages, fallbackLanguage.getValue(), openAfter.isSelected(), faviconFile, format,
                siteUrl.getText(), ElementScopeChoice.of(elementScope.getValue()).scope);
    }

    /** @return the Markdown mode currently selected in the form. */
    XsdDocumentationService.MarkdownMode selectedMarkdownMode() {
        String mode = markdownMode.getValue() == null ? MARKDOWN_ALL : markdownMode.getValue();
        if (MARKDOWN_PER_NODE.equals(mode)) {
            return XsdDocumentationService.MarkdownMode.PER_NODE;
        }
        if (MARKDOWN_OFF.equals(mode)) {
            return XsdDocumentationService.MarkdownMode.OFF;
        }
        return XsdDocumentationService.MarkdownMode.ALL;
    }

    String selectedFormat() {
        if (pdf.isSelected()) {
            return "PDF";
        }
        if (word.isSelected()) {
            return "Word";
        }
        return "HTML";
    }

    /** Sets source + output programmatically (also used by tests). */
    void setFiles(File xsd, File output) {
        this.xsdFile = xsd;
        this.outputTarget = output;
        refreshNames();
    }

    /** @return the PROGRESS log lines (for tests/observers). */
    java.util.List<String> progressMessages() {
        return progressItems.stream().map(r -> {
            String line = "[" + r.status() + "] " + r.name();
            if (r.status() == TaskProgressListener.ProgressUpdate.Status.FINISHED
                    || r.status() == TaskProgressListener.ProgressUpdate.Status.FAILED) {
                line += " (" + r.durationMillis() + " ms)";
            }
            return line;
        }).toList();
    }

    // ----- progress rendering ---------------------------------------------------------

    /**
     * Records or updates one pipeline step. A step's {@code RUNNING}/{@code STARTED} update creates
     * its row; the matching {@code FINISHED}/{@code FAILED} update replaces that same row in place so
     * each step appears exactly once, transitioning from "running" to "done" with its duration.
     */
    private void recordProgress(TaskProgressListener.ProgressUpdate update) {
        StepRow row = new StepRow(update.taskName(), update.status(), update.durationMillis());
        Integer idx = stepIndex.get(update.taskName());
        if (idx == null) {
            stepIndex.put(update.taskName(), progressItems.size());
            progressItems.add(row);
        } else {
            progressItems.set(idx, row);
        }
        progressList.scrollTo(progressItems.size() - 1);
    }

    /** Shows the spinner and starts a ~5 Hz timer updating the elapsed-time label. */
    private void startElapsedTimer(long startMillis) {
        spinner.setVisible(true);
        spinner.setManaged(true);
        elapsedLabel.setVisible(true);
        elapsedLabel.setManaged(true);
        elapsedLabel.setText("0.0 s");
        if (elapsedTimer != null) {
            elapsedTimer.stop();
        }
        elapsedTimer = new Timeline(new KeyFrame(Duration.millis(200),
                e -> elapsedLabel.setText(humanDuration(System.currentTimeMillis() - startMillis))));
        elapsedTimer.setCycleCount(Animation.INDEFINITE);
        elapsedTimer.play();
    }

    /** Stops the elapsed timer and hides the spinner. */
    private void stopElapsedTimer() {
        if (elapsedTimer != null) {
            elapsedTimer.stop();
            elapsedTimer = null;
        }
        spinner.setVisible(false);
        spinner.setManaged(false);
        elapsedLabel.setVisible(false);
        elapsedLabel.setManaged(false);
    }

    /** Formats a millisecond duration in a compact, human-readable form (e.g. {@code "2 min 14 s"}). */
    private static String humanDuration(long ms) {
        if (ms < 1000) {
            return ms + " ms";
        }
        long totalSeconds = ms / 1000;
        if (totalSeconds < 60) {
            return String.format(java.util.Locale.ROOT, "%.1f s", ms / 1000.0);
        }
        long minutes = totalSeconds / 60;
        long seconds = totalSeconds % 60;
        return minutes + " min " + seconds + " s";
    }

    /** A PROGRESS list cell: status icon + step name on the left, duration right-aligned. */
    private static final class StepCell extends ListCell<StepRow> {
        @Override
        protected void updateItem(StepRow item, boolean empty) {
            super.updateItem(item, empty);
            if (empty || item == null) {
                setText(null);
                setGraphic(null);
                return;
            }
            IconifyIcon glyph;
            String time;
            switch (item.status()) {
                case FINISHED -> {
                    glyph = org.fxt.freexmltoolkit.controls.theme.SemanticIcon.paint(
                            icon("bi-check-circle-fill", 13), DesignTokens.ColorToken.SUCCESS);
                    time = String.format(java.util.Locale.ROOT, "%,d ms", item.durationMillis());
                }
                case FAILED -> {
                    glyph = org.fxt.freexmltoolkit.controls.theme.SemanticIcon.paint(
                            icon("bi-x-circle-fill", 13), DesignTokens.ColorToken.DANGER);
                    time = "failed";
                }
                default -> {
                    glyph = org.fxt.freexmltoolkit.controls.theme.SemanticIcon.paint(
                            icon("bi-hourglass-split", 13), DesignTokens.ColorToken.INFO);
                    time = "…";
                }
            }
            Label name = new Label(item.name());
            name.getStyleClass().add("fxt-docgen-step-name");
            Region spacer = new Region();
            HBox.setHgrow(spacer, Priority.ALWAYS);
            Label duration = new Label(time);
            duration.getStyleClass().add("fxt-docgen-step-time");
            HBox box = new HBox(8, glyph, name, spacer, duration);
            box.setAlignment(Pos.CENTER_LEFT);
            setText(null);
            setGraphic(box);
        }
    }

    /** @return the status line (for tests/observers). */
    public String getStatusText() {
        return status.getText();
    }

    // ----- generation ---------------------------------------------------------------

    /** Runs the generation with {@code options} off the UI thread (cancellable). */
    void generate(DocOptions options) {
        if (options.xsd() == null || !options.xsd().isFile()) {
            status.setText(I18n.t("DocumentationView.select-an-xsd-schema-first"));
            return;
        }
        if (options.output() == null) {
            status.setText(I18n.t("DocumentationView.choose-the-output-first", ("HTML".equals(options.format()) ? I18n.t("DocumentationView.outputFolder") : I18n.t("DocumentationView.outputFile"))));
            return;
        }
        boolean allowNonEmpty = false;
        if ("HTML".equals(options.format())
                && DocumentationOutputFolder.stateOf(options.output().toPath()) == DocumentationOutputFolder.State.FOREIGN) {
            // the folder holds other files: never write there unasked (GitHub issue #61)
            File subfolder = DocumentationOutputFolder.subfolderFor(options.output().toPath(), options.xsd().getName()).toFile();
            switch (folderPrompt.apply(options.output(), subfolder)) {
                case SUBFOLDER -> {
                    outputTarget = subfolder;
                    refreshNames();
                    options = options.withOutput(subfolder);
                }
                case WRITE_HERE -> allowNonEmpty = true;
                default -> {
                    status.setText(I18n.t("DocumentationView.folder-not-used"));
                    return;
                }
            }
        }
        start(options, allowNonEmpty);
    }

    /** What to do with an HTML output folder that holds other files. */
    enum FolderChoice { SUBFOLDER, WRITE_HERE, CANCEL }

    /** Asks about a folder that holds other files: (folder, suggested subfolder) → choice. Replaced by tests. */
    static java.util.function.BiFunction<File, File, FolderChoice> folderPrompt = DocumentationView::askAboutFolder;

    private static FolderChoice askAboutFolder(File folder, File subfolder) {
        javafx.scene.control.Alert alert = org.fxt.freexmltoolkit.util.DialogHelper.createStyledAlert(
                javafx.scene.control.Alert.AlertType.CONFIRMATION, I18n.t("DocumentationView.folder-title"),
                I18n.t("DocumentationView.folder-header", folder.getName()),
                I18n.t("DocumentationView.folder-content", folder.getAbsolutePath(), subfolder.getName()));
        javafx.scene.control.ButtonType sub = new javafx.scene.control.ButtonType(
                I18n.t("DocumentationView.folder-subfolder", subfolder.getName()), javafx.scene.control.ButtonBar.ButtonData.OK_DONE);
        javafx.scene.control.ButtonType here = new javafx.scene.control.ButtonType(
                I18n.t("DocumentationView.folder-here"), javafx.scene.control.ButtonBar.ButtonData.OTHER);
        alert.getButtonTypes().setAll(sub, here, javafx.scene.control.ButtonType.CANCEL);
        var answer = alert.showAndWait().orElse(javafx.scene.control.ButtonType.CANCEL);
        return answer == sub ? FolderChoice.SUBFOLDER : answer == here ? FolderChoice.WRITE_HERE : FolderChoice.CANCEL;
    }

    /** Runs the generation off the FX thread; {@code allowNonEmpty} = the user chose a folder with other files. */
    private void start(DocOptions options, boolean allowNonEmpty) {
        progressItems.clear();
        stepIndex.clear();
        status.setText(I18n.t("DocumentationView.generating", options.format()));
        generate.setDisable(true);
        cancel.setDisable(false);
        long start = System.currentTimeMillis();
        startElapsedTimer(start);
        running = FxtGui.executorService.submit(() -> {
            long t0 = System.nanoTime();
            String result;
            boolean generated = false;
            boolean cancelled = false;
            org.fxt.freexmltoolkit.service.telemetry.QueryFailure failure = null;
            try {
                boolean byDeclaration = runGeneration(options, allowNonEmpty);
                result = I18n.t("DocumentationView.generated-in", options.format(),
                        humanDuration(System.currentTimeMillis() - start), options.output().getAbsolutePath());
                if (byDeclaration && options.elementScope() == XsdDocumentationService.ElementScope.AUTOMATIC) {
                    result += " " + I18n.t("DocumentationView.scope-switched");
                }
                generated = true;
            } catch (InterruptedException | java.util.concurrent.CancellationException e) {
                result = I18n.t("DocumentationView.cancelled");
                cancelled = true;
            } catch (Throwable t) {
                result = "ERROR: " + (t.getMessage() != null ? t.getMessage() : t.toString());
                // A schema that does not parse is the user's input (invalid_input); anything else
                // keeps its exception class and stack signature.
                failure = org.fxt.freexmltoolkit.service.telemetry.QueryFailure.of(t);
            }
            if (cancelled) {
                org.fxt.freexmltoolkit.service.telemetry.UsageEvents.schemaDocCancelled(options.format(), t0);
            } else {
                org.fxt.freexmltoolkit.service.telemetry.UsageEvents.schemaDocGenerated(options.format(), t0, failure);
            }
            String finalResult = result;
            boolean finalGenerated = generated;
            Platform.runLater(() -> {
                stopElapsedTimer();
                status.setText(finalResult);
                generate.setDisable(false);
                cancel.setDisable(true);
                running = null;
                if (finalGenerated && options.openAfter()) {
                    File target = options.output().isDirectory()
                            ? new File(options.output(), "index.html") : options.output();
                    openInDesktop(target);
                } else if (finalGenerated) {
                    // not opened: confirm where it is, with Open / Show in Folder
                    javafx.stage.Window window = getScene() != null ? getScene().getWindow() : null;
                    File index = new File(options.output(), "index.html");
                    if (options.output().isDirectory() && index.isFile()) {
                        ExportResult.saved(window, I18n.t("DocumentationView.what"), index); // Open = the start page
                    } else if (options.output().isDirectory()) {
                        String[] files = options.output().list();
                        ExportResult.savedFolder(window, I18n.t("DocumentationView.what"), options.output().toPath(),
                                files == null ? 0 : files.length);
                    } else {
                        ExportResult.saved(window, I18n.t("DocumentationView.what"), options.output());
                    }
                }
            });
        });
    }

    /** Runs the shared pipeline ({@link DocumentationRunner#generate}) with the form's options. */
    private boolean runGeneration(DocOptions options, boolean allowNonEmpty) throws Exception {
        TaskProgressListener listener = update -> Platform.runLater(() -> recordProgress(update));
        return DocumentationRunner.generate(options.xsd(), options.output(),
                toRunnerOptions(options).allowNonEmptyFolder(allowNonEmpty), listener);
    }

    /** Translates the form's options (display names) into the generator options. */
    static DocumentationOptions toRunnerOptions(DocOptions options) {
        DocumentationOptions result = new DocumentationOptions()
                .format(switch (options.format()) {
                    case "PDF" -> DocumentationOptions.Format.PDF;
                    case "Word" -> DocumentationOptions.Format.DOCX;
                    default -> DocumentationOptions.Format.HTML;
                })
                .elementScope(options.elementScope())
                .markdown(options.markdown())
                .typeDefinitionsInSource(options.includeTypeDefs())
                .diagramDocumentation(options.showDocInSvg())
                .diagramConstraints(options.showConstraintsInSvg())
                .rootConstraints(options.showRootConstraintsInSvg())
                .constraintTargets(options.showConstraintTargets())
                .svgOverview(options.svgOverview())
                .metadata(options.addMetadata())
                .deduplicateDataDictionary(options.deduplicateDataDictionaryByType())
                .languages(options.languages())
                .fallbackLanguage(options.fallbackLanguage())
                .favicon(options.favicon() != null && options.favicon().isFile() ? options.favicon() : null)
                .siteUrl(options.siteUrl())
                .imageFormat(switch (options.imageFormat() != null ? options.imageFormat() : "SVG") {
                    case "PNG" -> XsdDocumentationService.ImageOutputMethod.PNG;
                    case "JPG" -> XsdDocumentationService.ImageOutputMethod.JPG;
                    default -> XsdDocumentationService.ImageOutputMethod.SVG;
                });
        FormatOptions format = options.formatOptions();
        if (format == null) {
            return result;
        }
        result.pageSize(switch (format.pageSize() != null ? format.pageSize() : "A4") {
                    case "Letter" -> PdfDocumentationConfig.PageSize.LETTER;
                    case "Legal" -> PdfDocumentationConfig.PageSize.LEGAL;
                    case "A3" -> PdfDocumentationConfig.PageSize.A3;
                    default -> PdfDocumentationConfig.PageSize.A4;
                })
                .landscape(format.landscape())
                .coverPage(format.coverPage())
                .toc(format.toc())
                .dataDictionary(format.dataDictionary())
                .schemaDiagram(format.schemaDiagram())
                .elementDiagrams(format.elementDiagrams())
                .sourceCode(format.sourceCode());
        for (PdfDocumentationConfig.ElementReference scope : PdfDocumentationConfig.ElementReference.values()) {
            if (scope.getDisplayName().equals(format.elementReference())) {
                result.elementReference(scope);
            }
        }
        for (PdfDocumentationConfig.ColorScheme scheme : PdfDocumentationConfig.ColorScheme.values()) {
            if (scheme.getDisplayName().equals(format.colorScheme())) {
                result.pdf().setColorScheme(scheme);
            }
        }
        for (PdfDocumentationConfig.Watermark mark : PdfDocumentationConfig.Watermark.values()) {
            if (mark.getDisplayName().equals(format.watermark())) {
                result.pdf().setWatermark(mark);
            }
        }
        result.pdf().setIncludePageNumbers(format.pageNumbers());
        result.pdf().setGenerateBookmarks(format.bookmarks());
        return result;
    }

    /** Selects a format programmatically (also used by tests). */
    void selectFormat(String format) {
        switch (format) {
            case "PDF" -> pdf.setSelected(true);
            case "Word" -> word.setSelected(true);
            default -> html.setSelected(true);
        }
    }

    /** @return the PDF/Word options section (visibility checks in tests). */
    VBox formatOptionsBoxForTests() {
        return formatOptionsBox;
    }

    /** @return the page-size choices currently offered (for tests). */
    java.util.List<String> pageSizeChoices() {
        return java.util.List.copyOf(docPageSize.getItems());
    }

    @FXML
    public void onCancel() {
        Future<?> current = running;
        if (current != null) {
            current.cancel(true);
            status.setText(I18n.t("DocumentationView.cancelling"));
        }
    }

    // ----- languages ------------------------------------------------------------------

    /** Scans the XSD's documentation languages off the UI thread and shows them as checkboxes. */
    void scanLanguages() {
        if (xsdFile == null || !xsdFile.isFile()) {
            status.setText(I18n.t("DocumentationView.select-an-xsd-schema-first"));
            return;
        }
        languagesStatus.setText(I18n.t("DocumentationView.scanning"));
        File xsd = xsdFile;
        FxtGui.executorService.submit(() -> {
            Set<String> found;
            try {
                found = DocumentationRunner.discoverLanguages(xsd);
            } catch (Exception e) {
                found = Set.of();
            }
            Set<String> languages = found;
            Platform.runLater(() -> {
                languagesPane.getChildren().clear();
                fallbackLanguage.getItems().clear();
                if (languages.isEmpty()) {
                    languagesStatus.setText(I18n.t("DocumentationView.no-languages-found-all-documentation"));
                    return;
                }
                languagesStatus.setText(I18n.t("DocumentationView.languages-found", languages.size()));
                for (String language : languages) {
                    CheckBox box = new CheckBox(language);
                    box.setSelected(true);
                    languagesPane.getChildren().add(box);
                }
                fallbackLanguage.getItems().addAll(languages);
                fallbackLanguage.getSelectionModel().selectFirst();
            });
        });
    }

    // ----- helpers --------------------------------------------------------------------

    /**
     * A converter that shows an option's display name in the interface language: key {@code prefix + NAME}
     * of the enum constant whose display name it is; anything else is shown as it is.
     */
    static <E extends Enum<E>> javafx.util.StringConverter<String> translated(String prefix, E[] values,
                                                                              java.util.function.Function<E, String> name) {
        return new javafx.util.StringConverter<>() {
            @Override
            public String toString(String displayName) {
                for (E value : values) {
                    if (name.apply(value).equals(displayName)) {
                        return I18n.t(prefix + value.name());
                    }
                }
                return displayName;
            }

            @Override
            public String fromString(String text) {
                for (E value : values) {
                    if (I18n.t(prefix + value.name()).equals(text)) {
                        return name.apply(value);
                    }
                }
                return text;
            }
        };
    }

    private void prefillFromActiveDocument() {
        editorHost.getActiveDocument()
                .filter(doc -> doc.getFileType() == EditorFileType.XSD && doc.getPath() != null)
                .ifPresent(doc -> {
                    xsdFile = doc.getPath().toFile();
                    refreshNames();
                });
    }

    /** Sets the HTML favicon file (or {@code null} to clear; also used by tests). */
    void setFavicon(File file) {
        this.faviconFile = file;
        setSourceName(faviconName, file != null ? file.getName() : null);
    }

    @FXML
    public void onChooseFavicon() {
        FileChooser chooser = new FileChooser();
        chooser.setTitle(I18n.t("DocumentationView.select-favicon"));
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter(
                "Favicon", "*.ico", "*.png", "*.svg", "*.gif"));
        File file = org.fxt.freexmltoolkit.util.FileChooserHelper.showOpenDialog(chooser, getScene() != null ? getScene().getWindow() : null);
        if (file != null) {
            setFavicon(file);
        }
    }

    @FXML
    public void onChooseXsd() {
        FileChooser chooser = new FileChooser();
        chooser.setTitle(I18n.t("DocumentationView.select-xsd-schema"));
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("XSD", "*.xsd"));
        File file = org.fxt.freexmltoolkit.util.FileChooserHelper.showOpenDialog(chooser, getScene() != null ? getScene().getWindow() : null);
        if (file != null) {
            xsdFile = file;
            refreshNames();
        }
    }

    @FXML
    public void onChooseOutput() {
        var window = getScene() != null ? getScene().getWindow() : null;
        String baseName = xsdFile != null ? xsdFile.getName().replaceFirst("\\.[^.]+$", "") : "documentation";
        switch (selectedFormat()) {
            case "PDF" -> outputTarget = chooseFile(window, baseName + ".pdf", "PDF", "*.pdf");
            case "Word" -> outputTarget = chooseFile(window, baseName + ".docx", "Word", "*.docx");
            default -> {
                DirectoryChooser chooser = new DirectoryChooser();
                chooser.setTitle(I18n.t("DocumentationView.choose-output-directory-for-html"));
                File dir = org.fxt.freexmltoolkit.util.FileChooserHelper.showDialog(chooser, window);
                if (dir != null) {
                    outputTarget = dir;
                }
            }
        }
        refreshNames();
    }

    private File chooseFile(javafx.stage.Window window, String initialName, String label, String glob) {
        FileChooser chooser = new FileChooser();
        chooser.setTitle(I18n.t("DocumentationView.save-documentation-as", label));
        chooser.setInitialFileName(initialName);
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter(label, glob));
        return org.fxt.freexmltoolkit.util.FileChooserHelper.showSaveDialog(chooser, window);
    }

    private void refreshNames() {
        setSourceName(xsdName, xsdFile != null ? xsdFile.getName() : null);
        setSourceName(outputName, outputTarget != null ? outputTarget.getName() : null);
    }

    private static void openInDesktop(File file) {
        // best-effort preview, off the FX thread; never fail the action because the OS can't open it
        org.fxt.freexmltoolkit.util.DesktopActions.open(file, ignored -> { });
    }

    private static void setSourceName(Label label, String name) {
        label.setText(name != null ? name : I18n.t("DocumentationView.xsdName.text"));
        label.getStyleClass().remove("fxt-vp-source-none");
        if (name == null) {
            label.getStyleClass().add("fxt-vp-source-none");
        }
    }

    /**
     * Shows/hides the PDF/WORD detail-options section for the selected format and
     * swaps the page-size choices (Word has no A3). The selection survives the
     * swap when the size exists in both sets.
     */
    private void refreshFormatOptions() {
        String format = selectedFormat();
        boolean show = !"HTML".equals(format);
        formatOptionsBox.setVisible(show);
        formatOptionsBox.setManaged(show);
        if (!show) {
            return;
        }
        formatOptionsLabel.setText("PDF".equals(format) ? I18n.t("DocumentationView.formatOptionsLabel.text")
                : I18n.t("DocumentationView.word-options"));
        pdfOnlyBox.setVisible("PDF".equals(format));
        pdfOnlyBox.setManaged("PDF".equals(format));
        String keep = docPageSize.getValue();
        docPageSize.getItems().clear();
        if ("PDF".equals(format)) {
            for (PdfDocumentationConfig.PageSize size : PdfDocumentationConfig.PageSize.values()) {
                docPageSize.getItems().add(size.getDisplayName());
            }
        } else {
            for (WordDocumentationConfig.PageSize size : WordDocumentationConfig.PageSize.values()) {
                docPageSize.getItems().add(size.getDisplayName());
            }
        }
        docPageSize.getSelectionModel().select(
                keep != null && docPageSize.getItems().contains(keep) ? keep : "A4");
    }

    private static IconifyIcon icon(String literal, int size) {
        IconifyIcon icon = new IconifyIcon(literal);
        icon.setIconSize(size);
        return icon;
    }
}
