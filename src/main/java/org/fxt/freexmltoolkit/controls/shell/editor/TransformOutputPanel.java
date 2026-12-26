package org.fxt.freexmltoolkit.controls.shell.editor;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;

import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.fxml.FXML;
import javafx.scene.control.Label;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextArea;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;

import org.fxmisc.flowless.VirtualizedScrollPane;
import org.fxmisc.richtext.CodeArea;
import org.fxmisc.richtext.LineNumberFactory;
import org.fxt.freexmltoolkit.controls.icons.IconifyIcon;
import org.fxt.freexmltoolkit.controls.shared.CodeAreaFontZoom;
import org.fxt.freexmltoolkit.controls.shared.PlainTextCodeArea;
import org.fxt.freexmltoolkit.controls.shell.FileWork;
import org.fxt.freexmltoolkit.controls.shell.FxmlViews;
import org.fxt.freexmltoolkit.i18n.I18n;
import org.fxt.freexmltoolkit.service.XsltTransformationEngine.OutputFormat;
import org.fxt.freexmltoolkit.service.XsltTransformationResult;

/**
 * The OUTPUT panel docked below the editor tabs (Figma mockup "Redesign · Unified —
 * Transform (XSLT)", node 47:3): source on top, transformation result underneath.
 * Shows the result of XSLT transforms, XPath/JSONPath and XQuery runs triggered from
 * the {@link TransformPanel} — a format badge, a status line ("Transformed · 42 ms"),
 * and the result as rendered HTML preview (WebView), source text, or an XQuery table,
 * switched by a Preview/Text/Table segmented toggle. The Text view is a read-only
 * {@link CodeArea} like the main text editor: line numbers, XML/JSON syntax
 * highlighting matching the result format, and Ctrl+wheel / Ctrl+0 font zoom.
 * <p>
 * The panel is long-lived and owned by the {@link EditorHost}, so results survive
 * switching activities. It hides itself via the ✕ button and re-appears on the next run.
 */
public class TransformOutputPanel extends VBox {

    private final EditorHost editorHost;
    // The Text view is a read-only CodeArea (not a TextArea) so results get line
    // numbers, syntax highlighting and font zoom like the main text editor.
    private final CodeArea output = new PlainTextCodeArea();
    private final VirtualizedScrollPane<CodeArea> outputScroll = new VirtualizedScrollPane<>(output);
    @FXML private ToggleGroup viewGroup;
    @FXML private StackPane content;
    @FXML private TableView<List<String>> resultTable;
    @FXML private StackPane previewHolder;
    @FXML private Label titleLabel;
    @FXML private Label badge;
    @FXML private IconifyIcon statusIcon;
    @FXML private Label statusLabel;
    /** Shown after a compatibility check blocked a run: runs it once without the check. */
    @FXML private javafx.scene.control.Button runAnywayButton;
    private Runnable runAnyway;
    @FXML private ToggleButton previewToggle;
    @FXML private ToggleButton textToggle;
    @FXML private ToggleButton tableToggle;
    /** xsl:message / fn:trace lines of the last run, below the result. */
    @FXML private VBox messagesBox;
    @FXML private ToggleButton messagesToggle;
    @FXML private javafx.scene.control.ListView<XsltTransformationResult.TransformationMessage> messagesList;
    /** Opens the stylesheet/query line of a message ({@code location}, line); {@code null} = no navigation. */
    private java.util.function.BiConsumer<String, Integer> messageJump;
    /** Lazily created WebView updater (or a text fallback in stripped runtimes). */
    private java.util.function.Consumer<String> htmlPreviewUpdater;
    /** The raw "N ms · M chars" stats of the latest run ("error" for a failed one). */
    private String statsText = "";
    /** The output format of the most recent successful run (for the Editor/Save actions). */
    private OutputFormat lastResultFormat = OutputFormat.XML;
    /**
     * HTML results longer than this are not rendered on their own: WebKit lays out and paints on the FX
     * thread, and an HTML report from a large document froze the application for seconds after every run
     * (telemetry, 3.5.0). The Preview shows a note with "Show anyway" / "Open in browser" instead.
     */
    static final int PREVIEW_AUTO_LIMIT_CHARS = 1024 * 1024;
    /** The WebView (or its text fallback) once created. */
    private javafx.scene.Node previewView;
    /** A large HTML result that waits for "Show anyway", or {@code null}. */
    private String pendingPreview;
    /** Results longer than this show only their start in the output area. */
    static final int SHOWN_LIMIT_CHARS = 2 * 1024 * 1024;
    /** The last result as a whole (the output area may show only its start). */
    private String fullText = "";
    /** The (re-used) editor tab holding the latest opened result, if still open. */
    private OpenDocument resultDocument;

    /**
     * Where a transform result came from, so its own tab can get a schema: relative schema
     * locations in the result resolve against {@code inputPath}'s folder, and a result without a
     * reachable schema inherits {@code inputSchema} when that declares the result's root element.
     *
     * @param inputPath   the transform's input file ({@code null} for unsaved input)
     * @param inputSchema the XSD bound to / declared by the input, or {@code null}
     */
    public record ResultSource(java.nio.file.Path inputPath, java.io.File inputSchema) {
    }

    /** Origin of the result currently shown ({@code null} = unknown, e.g. a query result). */
    private ResultSource resultSource;

    private void updateTitleShown() {
        boolean shown = !getStyleClass().contains(EditorPanelZone.IN_EDITOR_AREA);
        titleLabel.setVisible(shown);
        titleLabel.setManaged(shown);
    }

    /** Test seam: whether the header shows the panel's own "OUTPUT" title. */
    boolean isTitleShown() {
        return titleLabel.isManaged();
    }

    /** Loads the layout from {@code /pages/panels/TransformOutputPanel.fxml} and adds the Text view. */
    public TransformOutputPanel(EditorHost editorHost) {
        this.editorHost = editorHost;
        FxmlViews.load(this, "/pages/panels/TransformOutputPanel.fxml");
        // in an editor zone the zone header names the panel: no own title (CSS makes the actions icon-only there)
        getStyleClass().addListener((javafx.collections.ListChangeListener<String>) c -> updateTitleShown());
        updateTitleShown();

        // Preview/Text/Table view toggles: exactly one stays selected; Preview only
        // appears for HTML results, Table only for tabular XQuery results.
        viewGroup.selectedToggleProperty().addListener((obs, oldT, newT) -> {
            if (newT == null) {
                oldT.setSelected(true); // a segmented control always has one active segment
            } else {
                updateContentView();
            }
        });

        output.setEditable(false);
        output.setWrapText(false);
        output.setPlaceholder(new Label(I18n.t("TransformOutputPanel.run-a-transform-or-query")));
        output.getStyleClass().addAll("fxt-transform-output", "fxt-query-results");
        output.setParagraphGraphicFactory(LineNumberFactory.get(output));
        CodeAreaFontZoom.install(output);
        content.getChildren().add(0, outputScroll);
        updateContentView();
        initMessages();
    }

    // ----- messages of the run (xsl:message, fn:trace) ----------------------

    private void initMessages() {
        messagesList.setCellFactory(list -> new javafx.scene.control.ListCell<>() {
            @Override
            protected void updateItem(XsltTransformationResult.TransformationMessage m, boolean empty) {
                super.updateItem(m, empty);
                getStyleClass().removeAll("sev-error", "sev-trace");
                if (empty || m == null) {
                    setText(null);
                    return;
                }
                setText(messageLine(m));
                String level = m.getLevel() == null ? "" : m.getLevel();
                if (level.startsWith("ERROR") || level.startsWith("TERMINATE")) {
                    getStyleClass().add("sev-error");
                } else if (level.startsWith(org.fxt.freexmltoolkit.service.XsltDebugMessageListener.TRACE_LEVEL)) {
                    getStyleClass().add("sev-trace");
                }
            }
        });
        messagesList.setOnMouseClicked(e -> {
            if (e.getClickCount() == 2) {
                jumpToMessage(messagesList.getSelectionModel().getSelectedItem());
            }
        });
        messagesList.setOnKeyPressed(e -> {
            if (e.getCode() == javafx.scene.input.KeyCode.ENTER) {
                jumpToMessage(messagesList.getSelectionModel().getSelectedItem());
            }
        });
    }

    /** One message as a list line: {@code [LEVEL] location  text}. */
    static String messageLine(XsltTransformationResult.TransformationMessage m) {
        StringBuilder sb = new StringBuilder();
        if (m.getLevel() != null && !m.getLevel().isBlank()) {
            sb.append('[').append(m.getLevel()).append("] ");
        }
        if (m.getLocation() != null && !m.getLocation().isBlank() && !"unknown location".equals(m.getLocation())) {
            sb.append(m.getLocation()).append("  ");
        }
        sb.append(m.getMessage() == null ? "" : m.getMessage().strip());
        return sb.toString();
    }

    private void jumpToMessage(XsltTransformationResult.TransformationMessage m) {
        if (m != null && m.getLineNumber() > 0 && messageJump != null) {
            messageJump.accept(m.getLocation(), m.getLineNumber());
        }
    }

    /**
     * Shows the {@code xsl:message} and {@code fn:trace()} lines of the run just shown (call it after the
     * {@code show…} method of the run, which clears the previous run's lines). Hidden when there are none.
     *
     * @param jump opens a message's line: (location as {@code file.xsl:12:5}, line); {@code null} for none
     */
    public void setRunMessages(List<XsltTransformationResult.TransformationMessage> messages,
                               java.util.function.BiConsumer<String, Integer> jump) {
        List<XsltTransformationResult.TransformationMessage> shown = messages == null ? List.of() : messages;
        messageJump = jump;
        messagesList.getItems().setAll(shown);
        messagesToggle.setText(I18n.t("TransformOutputPanel.messages", shown.size()));
        boolean any = !shown.isEmpty();
        messagesBox.setVisible(any);
        messagesBox.setManaged(any);
        onToggleMessages();
    }

    /** Opens or closes the message list under its header. */
    @FXML
    public void onToggleMessages() {
        boolean open = messagesToggle.isSelected() && !messagesList.getItems().isEmpty();
        messagesList.setVisible(open);
        messagesList.setManaged(open);
    }

    private void clearRunMessages() {
        if (messagesList != null) {
            setRunMessages(List.of(), null);
        }
    }

    /** @return the message lines shown for the last run (tests) */
    public List<String> getRunMessages() {
        return messagesList.getItems().stream().map(TransformOutputPanel::messageLine).toList();
    }

    // ----- result display (called on the FX thread by TransformPanel) ------

    /** Shows a progress message ("Transforming…" / "Running…") while a run is in flight. */
    public void showPending(String message) {
        hideRunAnyway();
        clearRunMessages();
        reveal();
        statusIcon.setVisible(false);
        statusLabel.setText(message);
        textToggle.setSelected(true);
        // Last on purpose: observers (tests) wait on the output text, so every other
        // state change of this update must already be applied when the text appears.
        setOutputText(message, OutputFormat.TEXT);
    }

    /** Shows a finished XSLT transform result (success or "ERROR: …"). */
    public void showTransformResult(String text, OutputFormat format, long elapsedMs) {
        showTransformResult(text, format, elapsedMs, null);
    }

    /**
     * Shows a transform result together with its origin, which {@link #openResultInEditor()} uses
     * to give the result's tab a schema.
     *
     * @param source the transform's input and its schema, or {@code null}
     */
    public void showTransformResult(String text, OutputFormat format, long elapsedMs, ResultSource source) {
        showRun(I18n.t("TransformOutputPanel.transformed"), text, format, elapsedMs, null);
        resultSource = text != null && text.startsWith("ERROR") ? null : source;
    }

    /** Shows an XPath/JSONPath query result. */
    public void showQueryResult(String text, long elapsedMs) {
        showRun(I18n.t("TransformOutputPanel.query"), text, null, elapsedMs, null);
    }

    /** Shows an XPath query result with its tabular projection (Table view selected). */
    public void showXPathResult(String text, XQueryTableRunner.XQueryTable table, long elapsedMs) {
        showRun(I18n.t("TransformOutputPanel.query"), text, null, elapsedMs, table);
    }

    /** Shows an XQuery result, with its tabular projection when available. */
    public void showXQueryResult(String text, XQueryTableRunner.XQueryTable table,
                                 OutputFormat format, long elapsedMs) {
        showRun(I18n.t("TransformOutputPanel.xquery"), text, format, elapsedMs, table);
    }

    /**
     * Shows a real failure: the message appears red in the output panel (as
     * {@link #showError}) <b>and</b> an unmistakable modal error dialog is raised.
     * Use this for actions that could not be performed (transform/query errors,
     * unreadable files); use {@link #showError} for mild guards that should not pop
     * a dialog.
     */
    public void showFailure(String message) {
        showFailure(message, true);
    }

    /**
     * Like {@link #showFailure(String)}.
     *
     * @param reportError {@code false} for a failed run result — the run itself is already
     *                    recorded as a usage event, so it must not count as an app error too
     */
    private void showFailure(String message, boolean reportError) {
        showError(message);
        org.fxt.freexmltoolkit.util.DialogHelper.notifyActionFailure(
                I18n.t("TransformOutputPanel.transform-failed"), PanelStatus.strip(message), reportError);
    }

    /**
     * Shows a plain-text report (e.g. the messages and FOP events of a PDF generation)
     * under {@code title} — neither a result nor an error, so no badge and no dialog.
     */
    public void showMessages(String title, String text) {
        hideRunAnyway();
        clearRunMessages();
        reveal();
        statsText = "";
        statusIcon.setIconLiteral("bi-info-circle");
        statusIcon.getStyleClass().removeAll("sev-ok", "sev-error");
        statusIcon.setVisible(true);
        statusLabel.setText(title);
        badge.setVisible(false);
        lastResultFormat = OutputFormat.TEXT;
        setToggleAvailable(previewToggle, false);
        setToggleAvailable(tableToggle, false);
        textToggle.setSelected(true);
        updateContentView();
        setOutputText(text, OutputFormat.TEXT);
    }

    /**
     * Shows a run the language-version check refused (code {@code FXT-COMPAT}): the issues as an error, without a
     * modal dialog, and a "Run anyway" button that calls {@code runAnyway} (the same run without the check).
     */
    public void showIncompatible(String message, Runnable runAnyway) {
        showError(message);
        this.runAnyway = runAnyway;
        runAnywayButton.setVisible(runAnyway != null);
        runAnywayButton.setManaged(runAnyway != null);
    }

    /** "Run anyway": the refused run once more, without the compatibility check. */
    @FXML
    public void onRunAnyway() {
        Runnable action = runAnyway;
        hideRunAnyway();
        if (action != null) {
            action.run();
        }
    }

    private void hideRunAnyway() {
        runAnyway = null;
        if (runAnywayButton != null) {
            runAnywayButton.setVisible(false);
            runAnywayButton.setManaged(false);
        }
    }

    /** Shows an error or guard message (e.g. "No document open."). */
    public void showError(String message) {
        hideRunAnyway();
        clearRunMessages();
        reveal();
        statsText = "error";
        statusIcon.setIconLiteral("bi-x-circle");
        statusIcon.getStyleClass().removeAll("sev-ok", "sev-error");
        statusIcon.getStyleClass().add("sev-error");
        statusIcon.setVisible(true);
        statusLabel.setText(I18n.t("TransformOutputPanel.error"));
        badge.setVisible(false);
        setToggleAvailable(previewToggle, false);
        setToggleAvailable(tableToggle, false);
        textToggle.setSelected(true);
        updateContentView();
        // Last on purpose: observers (tests) wait on the output text, so every other
        // state change of this update must already be applied when the text appears.
        setOutputText(message, OutputFormat.TEXT);
    }

    private void showRun(String verb, String text, OutputFormat format, long elapsedMs,
                         XQueryTableRunner.XQueryTable table) {
        hideRunAnyway();
        clearRunMessages();
        if (text != null && text.startsWith("ERROR")) {
            showFailure(text, false);
            return;
        }
        reveal();
        resultSource = null; // set again by showTransformResult for a transform with a known input
        if (format != null) {
            lastResultFormat = format;
            badge.setText(format.name());
            badge.setVisible(true);
        } else {
            badge.setVisible(false);
        }
        statsText = statsText(text, elapsedMs);
        statusIcon.setIconLiteral("bi-check-circle-fill");
        statusIcon.getStyleClass().removeAll("sev-ok", "sev-error");
        statusIcon.getStyleClass().add("sev-ok");
        statusIcon.setVisible(true);
        statusLabel.setText(verb + " · " + statsText);

        boolean html = format == OutputFormat.HTML || format == OutputFormat.XHTML;
        setToggleAvailable(previewToggle, html);
        boolean largeHtml = html && text.length() > PREVIEW_AUTO_LIMIT_CHARS;
        if (largeHtml) {
            showLargePreviewNote(text);
        } else if (html) {
            updateHtmlPreview(text);
        }
        boolean tabular = table != null && !table.isError() && !table.isEmpty();
        setToggleAvailable(tableToggle, tabular);
        // Auto-select the best view: rendered preview for HTML (the text of a large one), the table for a
        // tabular XQuery sequence, plain text otherwise.
        (html && !largeHtml ? previewToggle : tabular ? tableToggle : textToggle).setSelected(true);
        updateContentView();
        // Last on purpose: observers (tests) wait on the output text / table rows, so
        // every other state change of this run must already be applied when they appear.
        populateResultTable(table);
        setOutputText(text, format);
    }

    /**
     * Replaces the output text and syntax-highlights it to match the result format
     * (XML/HTML/XHTML → XML highlighting, JSON → JSON highlighting, TEXT → none).
     * XPath/JSONPath results arrive without a format ({@code null}) and are sniffed
     * by their first non-blank character instead. Status/error messages are shown
     * as TEXT, and very large results stay plain to keep the FX thread responsive.
     */
    private void setOutputText(String text, OutputFormat format) {
        String value = text == null ? "" : text;
        fullText = value;
        if (value.length() > SHOWN_LIMIT_CHARS) {
            // splitting 165 MB into paragraphs blocked the FX thread for seconds: show the start;
            // Open in Editor (prepared off the FX thread), Save and the browser get all of it
            output.replaceText(shownPart(value));
            output.moveTo(0);
            return;
        }
        output.replaceText(value);
        output.moveTo(0);
        output.requestFollowCaret();
        if (value.isEmpty() || value.length() > ResultHighlighter.HIGHLIGHT_LIMIT_CHARS) {
            return;
        }
        boolean xml;
        boolean json;
        if (format != null) {
            xml = format == OutputFormat.XML || format == OutputFormat.HTML
                    || format == OutputFormat.XHTML;
            json = format == OutputFormat.JSON;
        } else {
            String trimmed = value.stripLeading();
            xml = trimmed.startsWith("<");
            json = trimmed.startsWith("{") || trimmed.startsWith("[");
        }
        ResultHighlighter.highlight(output, value, xml, json);
    }

    /** The start of a long result, cut at a line end, and a note that the rest is not shown. */
    static String shownPart(String value) {
        int end = value.lastIndexOf('\n', SHOWN_LIMIT_CHARS);
        if (end < SHOWN_LIMIT_CHARS / 2) {
            end = SHOWN_LIMIT_CHARS;
        }
        return value.substring(0, end) + "\n\n"
                + I18n.t("TransformOutputPanel.result-shown-in-part", value.length(), end);
    }

    /** @return a compact "N ms · M chars" stat, or "error" for a failed run. */
    private static String statsText(String result, long elapsedMs) {
        if (result == null || result.startsWith("ERROR")) {
            return "error";
        }
        return I18n.t("TransformOutputPanel.stats", String.valueOf(elapsedMs), String.valueOf(result.length()));
    }

    // ----- header actions ---------------------------------------------------

    /** Opens (or refreshes) the current result text as an untitled editor tab. */
    @FXML
    public void openResultInEditor() {
        String result = resultText();
        if (result == null || result.isBlank() || result.startsWith("ERROR")
                || I18n.t("TransformPanel.transforming").equals(result) || I18n.t("EditorHost.transforming").equals(result)
                || I18n.t("QueryConsole.running").equals(result)) {
            setOutputText(result != null && result.startsWith("ERROR") ? result
                    : I18n.t("TransformOutputPanel.run-first"), OutputFormat.TEXT);
            return;
        }
        EditorFileType type = switch (lastResultFormat) {
            case JSON -> EditorFileType.JSON;
            case TEXT -> EditorFileType.OTHER;
            case HTML, XHTML -> EditorFileType.HTML;
            default -> EditorFileType.XML;
        };
        String name = "Transform-Result." + extension(lastResultFormat);
        boolean sameTab = resultDocument != null && name.equals(resultDocument.getDisplayName());
        if (!sameTab || !editorHost.updateGeneratedDocument(resultDocument, result, resultSource)) {
            resultDocument = editorHost.openGeneratedDocument(result, type, name, resultSource);
        }
        // HTML results open rendered, matching the OUTPUT dock's Preview toggle (a large one as text: see
        // PREVIEW_AUTO_LIMIT_CHARS).
        if (type == EditorFileType.HTML && result.length() <= PREVIEW_AUTO_LIMIT_CHARS) {
            editorHost.setViewModeFor(resultDocument, ViewMode.PREVIEW);
        }
    }

    /** Opens the current result in the system browser (renders HTML output). */
    @FXML
    public void openInBrowser() {
        String html = resultText();
        // Writing the preview file and asking the OS to open it both run off the FX thread
        org.fxt.freexmltoolkit.FxtGui.executorService.submit(() -> {
            try {
                File file = writeHtmlPreview(html);
                org.fxt.freexmltoolkit.util.DesktopActions.browseFile(file,
                        e -> statusLabel.setText(I18n.t("TransformOutputPanel.browser-error", e.getMessage())));
            } catch (Exception e) {
                javafx.application.Platform.runLater(() -> statusLabel.setText(
                        I18n.t("TransformOutputPanel.browser-error", e.getMessage())));
            }
        });
    }

    /** Saves the current result to a file chosen by the user (extension per format). */
    @FXML
    public void saveResult() {
        String result = resultText();
        if (result == null || result.isBlank()) {
            return;
        }
        String extension = extension(lastResultFormat);
        FileChooser chooser = new FileChooser();
        chooser.setTitle(I18n.t("TransformOutputPanel.save-transform-result"));
        chooser.setInitialFileName("transform-result." + extension);
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter(
                extension.toUpperCase(java.util.Locale.ROOT), "*." + extension));
        File file = org.fxt.freexmltoolkit.util.FileChooserHelper.showSaveDialog(chooser, getScene() != null ? getScene().getWindow() : null);
        if (file != null) {
            saveResultTo(file).thenAccept(saved -> {
                if (saved) {
                    ExportResult.saved(getScene() != null ? getScene().getWindow() : null,
                            I18n.t("TransformOutputPanel.what"), file);
                }
            });
        }
    }

    /**
     * Writes the current result text to {@code file} (UTF-8) on a worker thread; also used by tests.
     *
     * @return completes on the FX thread with whether it was written
     */
    public java.util.concurrent.CompletableFuture<Boolean> saveResultTo(File file) {
        String text = resultText();
        return FileWork.write(null, file.toPath(), p -> Files.writeString(p, text, StandardCharsets.UTF_8), () -> { },
                e -> statusLabel.setText(I18n.t("TransformOutputPanel.save-error", e.getMessage())));
    }

    /** Writes {@code html} to a temporary {@code .html} file (for the browser preview). */
    public static File writeHtmlPreview(String html) throws java.io.IOException {
        File file = Files.createTempFile("fxt-transform-", ".html").toFile();
        file.deleteOnExit();
        Files.writeString(file.toPath(), html == null ? "" : html, StandardCharsets.UTF_8);
        return file;
    }

    private static String extension(OutputFormat format) {
        return switch (format) {
            case JSON -> "json";
            case TEXT -> "txt";
            case HTML, XHTML -> "html";
            default -> "xml";
        };
    }

    // ----- content switching -------------------------------------------------

    /** Shows the content view matching the selected toggle (Preview / Text / Table). */
    private void updateContentView() {
        boolean preview = previewToggle.isSelected();
        boolean table = tableToggle.isSelected();
        previewHolder.setVisible(preview);
        previewHolder.setManaged(preview);
        resultTable.setVisible(table);
        resultTable.setManaged(table);
        outputScroll.setVisible(!preview && !table);
        outputScroll.setManaged(!preview && !table);
    }

    /**
     * Loads {@code html} into the rendered preview, creating it lazily on first use:
     * a WebView when available, otherwise a read-only text fallback (e.g. in
     * stripped-down runtimes).
     */
    private void updateHtmlPreview(String html) {
        pendingPreview = null;
        if (htmlPreviewUpdater == null) {
            try {
                // no JavaScript, no remote content unless allowed in Settings (SafeWebView)
                javafx.scene.web.WebView view = org.fxt.freexmltoolkit.controls.shell.SafeWebView.create();
                htmlPreviewUpdater = content -> org.fxt.freexmltoolkit.controls.shell.SafeWebView.load(view, content);
                previewView = view;
            } catch (Throwable t) {
                TextArea fallback = new TextArea();
                fallback.setEditable(false);
                fallback.getStyleClass().add("fxt-transform-output");
                htmlPreviewUpdater = fallback::setText;
                previewView = fallback;
            }
        }
        previewHolder.getChildren().setAll(previewView);
        htmlPreviewUpdater.accept(html);
    }

    /**
     * A large HTML result: the Preview shows a note instead of rendering it (the old page is dropped, it
     * would keep the previous run's result), "Show anyway" renders it, "Open in browser" hands it on.
     */
    private void showLargePreviewNote(String html) {
        pendingPreview = html;
        if (htmlPreviewUpdater != null) {
            htmlPreviewUpdater.accept("");
        }
        Label note = new Label(I18n.t("TransformOutputPanel.large-html",
                String.format(java.util.Locale.ROOT, "%.1f", html.length() / (1024.0 * 1024.0))));
        note.setWrapText(true);
        note.getStyleClass().add("fxt-placeholder-text");
        javafx.scene.control.Button render = new javafx.scene.control.Button(I18n.t("TransformOutputPanel.render-anyway"));
        render.setId("transform-output-render-anyway");
        render.setOnAction(e -> {
            String pending = pendingPreview;
            if (pending != null) {
                updateHtmlPreview(pending);
            }
        });
        javafx.scene.control.Button browser = new javafx.scene.control.Button(I18n.t("TransformOutputPanel.open-in-browser.text"));
        browser.setId("transform-output-large-browser");
        browser.setOnAction(e -> openInBrowser());
        javafx.scene.layout.HBox buttons = new javafx.scene.layout.HBox(8, render, browser);
        javafx.scene.layout.VBox box = new javafx.scene.layout.VBox(10, note, buttons);
        box.setId("transform-output-large-html");
        box.setPadding(new javafx.geometry.Insets(16));
        box.setMaxWidth(560);
        StackPane.setAlignment(box, javafx.geometry.Pos.TOP_LEFT);
        previewHolder.getChildren().setAll(box);
    }

    /** @return whether the Preview waits for "Show anyway" (a large HTML result) */
    boolean isLargePreviewPending() {
        return pendingPreview != null;
    }

    /** Rebuilds the result table from a tabular XQuery result (columns + string rows). */
    private void populateResultTable(XQueryTableRunner.XQueryTable table) {
        resultTable.getColumns().clear();
        resultTable.getItems().clear();
        if (table == null || table.isError()) {
            return;
        }
        List<String> columns = table.columns();
        for (int i = 0; i < columns.size(); i++) {
            final int index = i;
            TableColumn<List<String>, String> column = new TableColumn<>(columns.get(i));
            column.setCellValueFactory(cell -> new ReadOnlyStringWrapper(
                    index < cell.getValue().size() ? cell.getValue().get(index) : ""));
            resultTable.getColumns().add(column);
        }
        resultTable.getItems().setAll(table.rows());
    }

    private void setToggleAvailable(ToggleButton toggle, boolean available) {
        toggle.setVisible(available);
        toggle.setManaged(available);
    }

    // ----- visibility ---------------------------------------------------------

    /** Key of this panel in the editor's bottom dock. */
    public static final String DOCK_KEY = "output";

    /** Un-hides the panel (every run re-shows it after a ✕) and brings it to the front of the dock. */
    private void reveal() {
        editorHost.bottomDock().show(DOCK_KEY);
    }

    /**
     * Hides the dock (the ✕ header action); the next run re-shows it. Shown in the editor area, the
     * panel goes back to the dock first (the XSLT Workbench closes).
     */
    @FXML
    public void hide() {
        if (editorHost.isXsltWorkbenchOpen()) {
            editorHost.xsltWorkbench().close();
        }
        editorHost.bottomDock().moveToDock(DOCK_KEY);
        editorHost.bottomDock().hide();
    }

    /** @return {@code true} while the panel is docked visible below the editor (and in front). */
    public boolean isShowing() {
        return editorHost.bottomDock().isShowing(DOCK_KEY);
    }

    // ----- accessors (TransformPanel delegates / tests) -----------------------

    /** @return the editor tab document holding the last opened result, or {@code null}. */
    public OpenDocument getResultDocument() {
        return resultDocument;
    }

    /** @return the current output text, complete also when only its start is shown (tests/observers) */
    public String getOutputText() {
        return resultText();
    }

    /** @return the text the output area shows (tests) */
    String shownText() {
        return output.getText();
    }

    /** @return the whole result, also when the output area shows only its start */
    private String resultText() {
        return fullText;
    }

    /** Test seam: the distinct highlight style classes currently applied to the output. */
    java.util.Set<String> outputStyleClassesForTest() {
        java.util.Set<String> classes = new java.util.HashSet<>();
        for (org.fxmisc.richtext.model.StyleSpan<java.util.Collection<String>> span
                : output.getStyleSpans(0, output.getLength())) {
            classes.addAll(span.getStyle());
        }
        return classes;
    }

    /** @return the raw "N ms · M chars" stats of the latest run (for tests/observers). */
    public String getStatsText() {
        return statsText;
    }

    /** @return {@code true} if the Table view is currently shown. */
    public boolean isResultTableShown() {
        return tableToggle.isSelected();
    }

    /** @return {@code true} if the rendered HTML preview is currently shown. */
    public boolean isHtmlPreviewShown() {
        return previewToggle.isSelected() && isShowing();
    }

    /** @return the current result-table column headers (for tests/observers). */
    public List<String> getResultColumns() {
        return resultTable.getColumns().stream().map(TableColumn::getText).toList();
    }

    /** @return the current result-table row count (for tests/observers). */
    public int getResultRowCount() {
        return resultTable.getItems().size();
    }
}
