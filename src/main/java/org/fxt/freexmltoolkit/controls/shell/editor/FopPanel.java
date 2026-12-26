package org.fxt.freexmltoolkit.controls.shell.editor;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import javafx.application.Platform;
import javafx.fxml.FXML;
import javafx.geometry.Side;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;

import org.fxt.freexmltoolkit.controls.shell.FileWork;
import org.fxt.freexmltoolkit.FxtGui;
import org.fxt.freexmltoolkit.controls.shell.FxmlViews;
import org.fxt.freexmltoolkit.i18n.I18n;
import org.fxt.freexmltoolkit.service.fo.FoProcessorConfig;
import org.fxt.freexmltoolkit.service.fo.FoProcessorStore;
import org.fxt.freexmltoolkit.util.DialogHelper;

/**
 * The PDF/FOP activity side panel, laid out after the Figma mockup
 * "Redesign · Unified — PDF · FOP" (node 49:2): an INPUT section (XML following
 * the active editor or a fixed override, plus the XSL-FO stylesheet), a METADATA
 * section (PDF title/author/subject), an OPTIONS section (PDF/A-1b conformance,
 * page size passed to the stylesheet), and a primary "Generate PDF" button.
 * Generation runs off the UI thread via {@link FopRunner}; the generated PDF
 * opens in the in-app preview.
 */
public class FopPanel extends VBox {

    private final EditorHost editorHost;
    @FXML private ContextMenu xmlMenu;
    @FXML private SourceRow xmlRow;
    @FXML private SourceRow xslRow;
    @FXML private Label xmlName;
    @FXML private Label xslName;
    @FXML private TextField titleField;
    @FXML private TextField authorField;
    @FXML private TextField subjectField;
    @FXML private CheckBox pdfACompliant;
    @FXML private ComboBox<String> pageSize;
    @FXML private VBox processorBox;
    @FXML private ComboBox<String> processorChoice;
    @FXML private Label status;
    @FXML private PanelProgress progress;
    @FXML private Button generateButton;
    @FXML private Button openButton;
    @FXML private Button previewButton;
    @FXML private Button showFoButton;
    @FXML private Button messagesButton;
    @FXML private Button renderFoButton;
    private final javafx.scene.control.MenuButton xmlFavoritesMenu;
    private final javafx.scene.control.MenuButton xslFavoritesMenu;
    private File xmlOverride;
    private File xslFile;
    private File lastPdf;
    /** Outcome of the latest generation (intermediate FO, messages, FOP events). */
    private FopRunner.FopResult lastResult;
    /** The editor tab showing the latest intermediate FO, if still open. */
    private OpenDocument foDocument;

    /** Loads the layout from {@code /pages/panels/FopPanel.fxml} and wires the data-driven parts. */
    public FopPanel(EditorHost editorHost) {
        this.editorHost = editorHost;
        FxmlViews.load(this, "/pages/panels/FopPanel.fxml");

        xmlFavoritesMenu = FavoritesMenu.create(
                org.fxt.freexmltoolkit.domain.FileFavorite.FileType.XML,
                I18n.t("FopPanel.xml-favorites"), this::pickXml);
        xmlRow.addExtras(xmlFavoritesMenu);
        org.fxt.freexmltoolkit.controls.shell.FileDropSupport.install(xmlRow,
                org.fxt.freexmltoolkit.service.DragDropService.XML_EXTENSIONS, this::pickXml);
        refreshXmlName();
        editorHost.activeTabProperty().addListener((obs, oldV, newV) -> refreshXmlName());

        xslFavoritesMenu = FavoritesMenu.create(
                org.fxt.freexmltoolkit.domain.FileFavorite.FileType.XSLT,
                I18n.t("FopPanel.xslt-favorites"), this::pickXsl);
        xslRow.addExtras(xslFavoritesMenu);
        org.fxt.freexmltoolkit.controls.shell.FileDropSupport.install(xslRow,
                org.fxt.freexmltoolkit.service.DragDropService.XSLT_EXTENSIONS, this::pickXsl);

        prefillAuthor();
        pageSize.getSelectionModel().selectFirst();
        setUpProcessorChoice();
        // the XSLT stage: Saxon HE or an external XSLT processor (starts at the default of the settings)
        if (processorBox.getParent() instanceof javafx.scene.layout.Pane parentBox) {
            parentBox.getChildren().add(parentBox.getChildren().indexOf(processorBox), xsltProcessorChoice);
        }
        sceneProperty().addListener((obs, o, scene) -> {
            if (scene != null) {
                xsltProcessorChoice.refresh();
            }
        });
    }

    /** The processor of the XSLT stage (XML + stylesheet → XSL-FO). */
    private final XsltProcessorChoice xsltProcessorChoice = new XsltProcessorChoice("fop-xslt-processor", false,
            "XsltProcessorChoice.label.xslt");

    // ----- XSL-FO processor --------------------------------------------------

    /** Ids in the processor combo → display names. */
    private final java.util.Map<String, String> processorNames = new java.util.LinkedHashMap<>();
    private boolean fillingProcessors;

    private void setUpProcessorChoice() {
        processorChoice.setConverter(new javafx.util.StringConverter<>() {
            @Override
            public String toString(String id) {
                return id == null ? "" : processorNames.getOrDefault(id, id);
            }

            @Override
            public String fromString(String text) {
                return text;
            }
        });
        processorChoice.valueProperty().addListener((obs, o, id) -> {
            if (!fillingProcessors && id != null) {
                try {
                    FoProcessorStore.settings().setLastId(id);
                } catch (RuntimeException e) {
                    // no settings available: the choice is not remembered
                }
            }
            updateOptionsForProcessor();
        });
        refreshProcessors();
    }

    /** Fills the processor combo from the settings and selects the last choice (or the default). */
    void refreshProcessors() {
        fillingProcessors = true;
        try {
            FoProcessorStore store = FoProcessorStore.settings();
            processorNames.clear();
            processorNames.put(FoProcessorStore.BUILTIN_ID, I18n.t("FoProcessorsSettings.builtin"));
            store.list().forEach(p -> processorNames.put(p.id(), p.name()));
            processorChoice.getItems().setAll(processorNames.keySet());
            String last = store.lastId();
            processorChoice.setValue(processorNames.containsKey(last) ? last : FoProcessorStore.BUILTIN_ID);
            boolean allowed = store.externalAllowed();
            processorBox.setVisible(allowed);
            processorBox.setManaged(allowed);
        } catch (RuntimeException e) {
            processorChoice.getItems().setAll(FoProcessorStore.BUILTIN_ID);
            processorChoice.setValue(FoProcessorStore.BUILTIN_ID);
        } finally {
            fillingProcessors = false;
        }
        updateOptionsForProcessor();
    }

    /** An external processor gets metadata and PDF/A only when its arguments pass them on. */
    private void updateOptionsForProcessor() {
        FoProcessorConfig external = selectedExternalProcessor();
        boolean metadata = external == null || external.supportsMetadata();
        boolean pdfA = external == null || external.supportsPdfA();
        titleField.setDisable(!metadata);
        authorField.setDisable(!metadata);
        subjectField.setDisable(!metadata);
        pdfACompliant.setDisable(!pdfA);
    }

    private FoProcessorConfig selectedExternalProcessor() {
        String id = processorChoice.getValue();
        if (FopRunner.isBuiltin(id)) {
            return null;
        }
        try {
            return FoProcessorStore.settings().list().stream().filter(p -> p.id().equals(id)).findFirst().orElse(null);
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** Opens the processor list (the same as Settings → XSL-FO Processors) in a dialog. */
    @FXML
    public void onManageProcessors() {
        javafx.scene.control.Dialog<Void> dialog = DialogHelper.createDialog(I18n.t("FopPanel.processors.title"),
                I18n.t("FopPanel.processors.header"), "bi-printer");
        dialog.getDialogPane().setContent(new FoProcessorsSettings());
        dialog.getDialogPane().getButtonTypes().setAll(javafx.scene.control.ButtonType.CLOSE);
        dialog.getDialogPane().setPrefWidth(560);
        dialog.showAndWait();
        refreshProcessors();
    }

    @FXML
    public void onChangeXml() {
        xmlMenu.show(xmlName, Side.BOTTOM, 0, 0);
    }

    @FXML
    public void onSelectXmlFile() {
        chooseXmlOverride();
    }

    @FXML
    public void onUseActiveEditor() {
        setXmlOverride(null);
    }

    @FXML
    public void onChooseXsl() {
        chooseXsl();
    }

    @FXML
    public void onGenerate() {
        chooseTargetAndGenerate();
    }

    @FXML
    public void onPreviewPdf() {
        previewPdf();
    }

    @FXML
    public void onOpenPdf() {
        openPdf();
    }

    /** Opens the intermediate XSL-FO of the latest generation as an editor tab. */
    @FXML
    public void onShowFo() {
        showIntermediateFo();
    }

    /** Shows the stylesheet's messages and FOP's events of the latest generation in OUTPUT. */
    @FXML
    public void onShowMessages() {
        showMessages();
    }

    /** Starts the XSLT debugger on the XSL-FO stylesheet (the FO result lands in OUTPUT). */
    @FXML
    public void onDebug() {
        startDebug();
    }

    /** @return {@code true} once an XSL-FO stylesheet is selected. */
    public boolean hasStylesheet() {
        return xslFile != null;
    }

    /**
     * Debugs the XSL-FO stylesheet against the XML input with the shared XSLT debugger:
     * breakpoints, stepping and variables in the stylesheet; the produced FO is shown in the
     * OUTPUT panel when the run ends. The page-size / orientation parameters are passed on.
     */
    public void startDebug() {
        if (xslFile == null) {
            PanelStatus.precondition(status, I18n.t("FopPanel.select-an-xsl-fo-stylesheet"));
            return;
        }
        java.util.concurrent.Callable<File> input = inputXml();
        if (input == null) {
            PanelStatus.precondition(status, I18n.t("FopPanel.no-document-open"));
            return;
        }
        File xsl = xslFile;
        java.util.Map<String, Object> parameters = new java.util.HashMap<>(currentOptions().stylesheetParameters());
        record Input(File file, String xml) {
        }
        FileWork.run(null, () -> {
            File file = input.call();
            return new Input(file, org.fxt.freexmltoolkit.controls.shell.editor.search.EncodingSniffer.load(file.toPath()).text());
        }, read -> {
            editorHost.setDebugInputFile(read.file().toPath()); // the paused context node is shown in it
            editorHost.startXsltDebug(xsl, read.xml(), parameters,
                    org.fxt.freexmltoolkit.service.XsltTransformationEngine.OutputFormat.XML, this::onDebugRunFinished);
        }, this::showInputUnreadable);
    }

    private void showInputUnreadable(Exception e) {
        PanelStatus.failure(status, I18n.t("FopPanel.could-not-read-xml"), I18n.t("FopPanel.could-not-read-the-xml", e.getMessage()));
    }

    /** A debugged run produced its FO: keep it for "Show intermediate FO" / "Render PDF from FO…". */
    private void onDebugRunFinished(org.fxt.freexmltoolkit.service.XsltTransformationResult result) {
        if (result == null || !result.isSuccess()) {
            return;
        }
        lastResult = new FopRunner.FopResult(false, null, result.getOutputContent(), result.getMessages(),
                java.util.List.of(), null);
        showFoButton.setDisable(false);
        messagesButton.setDisable(false);
        messagesButton.setText(lastResult.hasNotes()
                ? I18n.t("FopPanel.messages-and-events-count", lastResult.messages().size())
                : I18n.t("FopPanel.messagesButton.text"));
        renderFoButton.setDisable(false);
        PanelStatus.info(status, I18n.t("FopPanel.debug-run-finished-fo-in", result.getExecutionTime()));
    }

    /** Renders the FO of the latest (debug) run to a PDF chosen by the user. */
    @FXML
    public void onRenderFo() {
        if (lastResult == null || lastResult.foXml() == null) {
            return;
        }
        FileChooser chooser = new FileChooser();
        chooser.setTitle(I18n.t("FopPanel.save-pdf"));
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("PDF", "*.pdf"));
        File file = org.fxt.freexmltoolkit.util.FileChooserHelper.showSaveDialog(chooser, getScene() != null ? getScene().getWindow() : null);
        if (file != null) {
            renderFoTo(file);
        }
    }

    /** Renders the FO of the latest run into {@code pdfOutput} (async); also used by tests. */
    public void renderFoTo(File pdfOutput) {
        if (lastResult == null || lastResult.foXml() == null) {
            PanelStatus.precondition(status, I18n.t("FopPanel.debug-or-generate-first-there"));
            return;
        }
        String fo = lastResult.foXml();
        FopRunner.PdfOptions options = currentOptions();
        java.util.concurrent.Callable<File> input = inputXml();
        java.nio.file.Path xsl = xslFile == null ? null : xslFile.toPath();
        PanelStatus.info(status, I18n.t("FopPanel.rendering"));
        FxtGui.executorService.submit(() -> {
            File contextXml = null;
            try {
                contextXml = input == null ? null : input.call();
            } catch (Exception e) {
                // only the base for relative paths is missing
                org.apache.logging.log4j.LogManager.getLogger(FopPanel.class)
                        .warn("Could not write the unsaved document to a temp file for FOP", e);
            }
            FopRunner.RenderContext context = new FopRunner.RenderContext(
                    contextXml == null ? null : contextXml.toPath(), xsl, null);
            long t0 = System.nanoTime();
            FopRunner.FopResult outcome = FopRunner.renderFo(fo, pdfOutput, options, context);
            org.fxt.freexmltoolkit.service.telemetry.UsageEvents.pdfGenerated(t0, outcome.stage(), outcome.failure());
            Platform.runLater(() -> {
                lastResult = new FopRunner.FopResult(outcome.ok(), outcome.pdf(), fo,
                        lastResult != null ? lastResult.messages() : java.util.List.of(), outcome.events(), outcome.error(),
                        outcome.stage(), outcome.failure());
                messagesButton.setDisable(false);
                if (outcome.ok()) {
                    PanelStatus.success(status, I18n.t("FopPanel.generated", pdfOutput.getName()));
                    lastPdf = pdfOutput;
                    openButton.setDisable(false);
                    previewButton.setDisable(false);
                    previewPdf();
                } else {
                    // fop_pdf already carries the failure; the dialog must not report it a second time.
                    PanelStatus.failure(status, I18n.t("FopPanel.pdf-generation-failed"), I18n.t("FopPanel.pdf-generation-failed-2"),
                            I18n.t("FopPanel.fop-rejected-the-fo-document"), PanelStatus.strip(outcome.asText()), false);
                    editorHost.transformOutputPanel().showMessages(I18n.t("FopPanel.pdf-fop-rendering-failed"),
                            PanelStatus.strip(outcome.asText()) + "\n\n" + lastResult.notesText());
                }
            });
        });
    }

    private void showIntermediateFo() {
        if (lastResult == null || lastResult.foXml() == null) {
            return;
        }
        String name = (xslFile != null ? stripExtension(xslFile.getName()) : "document") + ".fo";
        boolean sameTab = foDocument != null && name.equals(foDocument.getDisplayName());
        if (!sameTab || !editorHost.updateGeneratedDocument(foDocument, lastResult.foXml())) {
            foDocument = editorHost.openGeneratedDocument(lastResult.foXml(), EditorFileType.XML, name);
        }
    }

    private void showMessages() {
        if (lastResult == null) {
            return;
        }
        String messages = lastResult.messages().size() == 1 ? I18n.t("FopPanel.one-message")
                : I18n.t("FopPanel.messages-count", lastResult.messages().size());
        String events = lastResult.events().size() == 1 ? I18n.t("FopPanel.one-fop-event")
                : I18n.t("FopPanel.fop-events-count", lastResult.events().size());
        String title = I18n.t("FopPanel.messages-title", messages, events);
        editorHost.transformOutputPanel().showMessages(title, lastResult.notesText());
    }

    private static String stripExtension(String name) {
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }

    /** @return the outcome of the latest generation (for tests/observers), or {@code null}. */
    public FopRunner.FopResult getLastResult() {
        return lastResult;
    }

    /** Sets the XSL(-FO) stylesheet (also from the file chooser). */
    public void setXslFile(File file) {
        this.xslFile = file;
        xslRow.showFile(file);
    }

    /** An XML input picked from the favorites or dropped on the row: set it and show it in the editor (it is the input either way). */
    void pickXml(File file) {
        setXmlOverride(file);
        editorHost.openFile(file.toPath(), true);
    }

    /**
     * A stylesheet picked from the favorites or dropped on the row: set it and load it into the
     * editor. Its tab only comes to the front while the XML input is a fixed file — otherwise the
     * input follows the active document.
     */
    void pickXsl(File file) {
        editorHost.openFile(file.toPath(), xmlOverride != null);
        setXslFile(file);
    }

    /** Fixes the XML input to a file, or {@code null} to follow the active editor again. */
    public void setXmlOverride(File file) {
        this.xmlOverride = file;
        refreshXmlName();
    }

    /** Generates a PDF from the XML input + the selected XSL into {@code pdfOutput} (async). */
    public void generateTo(File pdfOutput) {
        if (xslFile == null) {
            PanelStatus.precondition(status, I18n.t("FopPanel.select-an-xsl-fo-stylesheet"));
            return;
        }
        java.util.concurrent.Callable<File> input = inputXml();
        if (input == null) {
            PanelStatus.precondition(status, I18n.t("FopPanel.no-document-open"));
            return;
        }
        File xsl = xslFile;
        FopRunner.PdfOptions options = currentOptions();
        PanelStatus.info(status, I18n.t("FopPanel.generating"));
        openButton.setDisable(true);
        generateButton.setDisable(true);
        // PDF rendering is a single opaque call, so cancellation frees the UI and
        // abandons the result (best-effort interrupt); it may not stop FOP mid-render.
        java.util.concurrent.atomic.AtomicBoolean abandoned = new java.util.concurrent.atomic.AtomicBoolean(false);
        java.util.concurrent.Future<?>[] task = new java.util.concurrent.Future<?>[1];
        progress.beginIndeterminate(() -> {
            abandoned.set(true);
            if (task[0] != null) {
                task[0].cancel(true);
            }
            progress.finish();
            generateButton.setDisable(false);
            PanelStatus.info(status, I18n.t("FopPanel.cancelled"));
        });
        task[0] = FxtGui.executorService.submit(() -> {
            File xmlFile;
            try {
                xmlFile = input.call();
            } catch (Exception e) {
                Platform.runLater(() -> {
                    if (!abandoned.get()) {
                        progress.finish();
                        generateButton.setDisable(false);
                        showInputUnreadable(e);
                    }
                });
                return;
            }
            long t0 = System.nanoTime();
            var probe = org.fxt.freexmltoolkit.service.ExecutionStatsService.getInstance().begin(
                    org.fxt.freexmltoolkit.service.ExecutionStats.OperationType.FOP_PDF, pdfOutput.getName());
            FopRunner.FopResult outcome = FopRunner.generateResult(xmlFile, xsl, pdfOutput, options);
            String result = outcome.asText();
            boolean generated = outcome.ok();
            org.fxt.freexmltoolkit.service.telemetry.UsageEvents.pdfGenerated(t0, outcome.stage(), outcome.failure());
            long elapsedMs = probe.finish(xmlFile.length(), generated ? pdfOutput.length() : -1, generated,
                    org.fxt.freexmltoolkit.service.ExecutionStats.firstLine(result));
            boolean showStats = org.fxt.freexmltoolkit.service.ExecutionStatsService.getInstance().isEnabled();
            Platform.runLater(() -> {
                if (abandoned.get()) {
                    return; // user cancelled — ignore the (possibly still-produced) result
                }
                progress.finish();
                generateButton.setDisable(false);
                lastResult = outcome;
                showFoButton.setDisable(outcome.foXml() == null);
                renderFoButton.setDisable(outcome.foXml() == null);
                messagesButton.setDisable(false);
                messagesButton.setText(outcome.hasNotes()
                        ? I18n.t("FopPanel.messages-and-events-count", outcome.messages().size() + outcome.events().size())
                        : I18n.t("FopPanel.messagesButton.text"));
                if (outcome.ok()) {
                    long warnings = outcome.warningCount();
                    PanelStatus.success(status, I18n.t("FopPanel.generated-2", pdfOutput.getName(), (showStats ? " · " + elapsedMs + " ms" : ""), (warnings > 0 ? " · " + (warnings == 1 ? I18n.t("FopPanel.one-fop-warning") : I18n.t("FopPanel.fop-warnings-count", warnings)) : "")));
                    lastPdf = pdfOutput;
                    openButton.setDisable(false);
                    previewButton.setDisable(false);
                    previewPdf(); // show the result in-app immediately
                } else {
                    // fop_pdf already carries the failure; the dialog must not report it a second time.
                    PanelStatus.failure(status, I18n.t("FopPanel.pdf-generation-failed"),
                            I18n.t("FopPanel.pdf-generation-failed-2"),
                            I18n.t("FopPanel.check-that-the-xml-and"),
                            PanelStatus.strip(result), false);
                    // The details (stylesheet error with its location, FOP's reason) go to OUTPUT.
                    editorHost.transformOutputPanel().showMessages(I18n.t("FopPanel.pdf-fop-generation-failed"),
                            PanelStatus.strip(result) + "\n\n" + outcome.notesText());
                }
            });
        });
    }

    /** @return the metadata + options currently configured in the panel. */
    FopRunner.PdfOptions currentOptions() {
        String size = pageSize.getValue() != null ? pageSize.getValue() : "";
        String[] parts = size.split(" · ", 2);
        return new FopRunner.PdfOptions(titleField.getText(), authorField.getText(), subjectField.getText(),
                pdfACompliant.isSelected() && !pdfACompliant.isDisabled(),
                parts.length > 0 ? parts[0] : "", parts.length > 1 ? parts[1] : "",
                processorChoice.getValue())
                .withXsltProcessor(xsltProcessorChoice.selected() == null
                        ? org.fxt.freexmltoolkit.service.xsltproc.XsltProcessorStore.BUILTIN_ID
                        : xsltProcessorChoice.selected().id());
    }

    /** Sets the PDF metadata fields (for tests/observers). */
    public void setMetadata(String title, String author, String subject) {
        titleField.setText(title);
        authorField.setText(author);
        subjectField.setText(subject);
    }

    /** @return the current status text (for tests/observers). */
    public String getStatusText() {
        return status.getText();
    }

    /**
     * @return the XML input, taken now and to be called on a worker thread: the override file, or the active document
     *         (written to a temporary file there if untitled); {@code null} when no document is open
     */
    private java.util.concurrent.Callable<File> inputXml() {
        if (xmlOverride != null) {
            File override = xmlOverride;
            return () -> override;
        }
        var doc = editorHost.getActiveDocument();
        if (doc.isEmpty()) {
            return null;
        }
        if (doc.get().getPath() != null) {
            File file = doc.get().getPath().toFile();
            return () -> file;
        }
        java.util.function.Supplier<String> text = editorHost.getActiveTextSupplier().orElse(() -> "");
        return () -> {
            // off the FX thread: the caller's worker
            File temp = Files.createTempFile("fxt-fop-", ".xml").toFile();
            temp.deleteOnExit();
            Files.writeString(temp.toPath(), text.get(), StandardCharsets.UTF_8);
            return temp;
        };
    }

    /** Pre-fills the author from the configured user name (best-effort). */
    private void prefillAuthor() {
        try {
            var metadata = org.fxt.freexmltoolkit.di.ServiceRegistry
                    .get(org.fxt.freexmltoolkit.service.ExportMetadataService.class);
            String userName = metadata.getUserName();
            if (userName != null && !userName.isBlank()) {
                authorField.setText(userName);
            }
        } catch (Throwable ignored) {
            // no registry (tests) or no configured user - leave empty
        }
    }

    /** Updates the INPUT row label: the override file, or the active document (live). */
    private void refreshXmlName() {
        if (xmlOverride != null) {
            xmlRow.showFile(xmlOverride);
            return;
        }
        var active = editorHost.getActiveDocument();
        xmlRow.showName(active.map(OpenDocument::getDisplayName).orElse(null),
                active.map(d -> d.getPath() != null ? I18n.t("FopPanel.active-document-path", d.getPath().toString())
                                : I18n.t("FopPanel.active-document-unsaved"))
                        .orElse(null));
    }

    private void chooseXsl() {
        FileChooser chooser = new FileChooser();
        chooser.setTitle(I18n.t("FopPanel.select-xsl-fo-stylesheet"));
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("XSL", "*.xsl", "*.xslt"));
        File file = org.fxt.freexmltoolkit.util.FileChooserHelper.showOpenDialog(chooser, getScene() != null ? getScene().getWindow() : null);
        if (file != null) {
            pickXsl(file);
        }
    }

    private void chooseXmlOverride() {
        FileChooser chooser = new FileChooser();
        chooser.setTitle(I18n.t("FopPanel.select-xml-file"));
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("XML", "*.xml"));
        File file = org.fxt.freexmltoolkit.util.FileChooserHelper.showOpenDialog(chooser, getScene() != null ? getScene().getWindow() : null);
        if (file != null) {
            pickXml(file);
        }
    }

    /** @return the favorite-XSLT names currently in the stylesheet star menu (for tests). */
    public java.util.List<String> xslFavoriteNames() {
        FavoritesMenu.populate(xslFavoritesMenu,
                org.fxt.freexmltoolkit.domain.FileFavorite.FileType.XSLT, this::setXslFile);
        return FavoritesMenu.leafNames(xslFavoritesMenu);
    }

    /** @return the favorite-XML names currently in the input star menu (for tests). */
    public java.util.List<String> xmlFavoriteNames() {
        FavoritesMenu.populate(xmlFavoritesMenu,
                org.fxt.freexmltoolkit.domain.FileFavorite.FileType.XML, this::setXmlOverride);
        return FavoritesMenu.leafNames(xmlFavoritesMenu);
    }

    private void chooseTargetAndGenerate() {
        FileChooser chooser = new FileChooser();
        chooser.setTitle(I18n.t("FopPanel.save-pdf"));
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("PDF", "*.pdf"));
        File file = org.fxt.freexmltoolkit.util.FileChooserHelper.showSaveDialog(chooser, getScene() != null ? getScene().getWindow() : null);
        if (file != null) {
            generateTo(file);
        }
    }

    /** Opens the last generated PDF in an in-app preview tab. */
    public void previewPdf() {
        if (lastPdf != null && lastPdf.exists()) {
            editorHost.openPdfPreview(lastPdf);
        }
    }

    private void openPdf() {
        if (lastPdf == null || !lastPdf.exists()) {
            return;
        }
        org.fxt.freexmltoolkit.util.DesktopActions.open(lastPdf, e ->
                PanelStatus.failure(status, I18n.t("FopPanel.could-not-open-pdf"), I18n.t("FopPanel.could-not-open-pdf-no")));
    }

    // ----- shared mockup-language helpers ------------------------------------

}
