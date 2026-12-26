package org.fxt.freexmltoolkit.controls.shell.editor;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import java.util.Map;

import javafx.application.Platform;
import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TextInputDialog;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;

import org.fxmisc.flowless.VirtualizedScrollPane;
import org.fxmisc.richtext.CodeArea;
import org.fxmisc.richtext.LineNumberFactory;
import org.fxt.freexmltoolkit.FxtGui;
import org.fxt.freexmltoolkit.controls.icons.IconifyIcon;
import org.fxt.freexmltoolkit.controls.shared.CodeAreaFontZoom;
import org.fxt.freexmltoolkit.controls.shared.PlainTextCodeArea;
import org.fxt.freexmltoolkit.controls.shell.FileWork;
import org.fxt.freexmltoolkit.controls.shell.FxmlViews;
import org.fxt.freexmltoolkit.controls.v2.editor.intellisense.XPathIntelliSenseEngine;
import org.fxt.freexmltoolkit.domain.XPathSnippet;
import org.fxt.freexmltoolkit.i18n.I18n;
import org.fxt.freexmltoolkit.service.FavoritesService;
import org.fxt.freexmltoolkit.service.XPathSnippetRepository;
import org.fxt.freexmltoolkit.service.XsltTransformationEngine.OutputFormat;
import org.fxt.freexmltoolkit.service.fundsxml.FundsXmlPostDownloadRegistrar;
import org.fxt.freexmltoolkit.service.query.DocumentNamespaces;
import org.fxt.freexmltoolkit.service.query.QueryError;
import org.fxt.freexmltoolkit.service.query.QueryErrors;
import org.fxt.freexmltoolkit.service.query.QueryLanguage;
import org.fxt.freexmltoolkit.service.telemetry.UsageEvents;
import org.fxt.freexmltoolkit.util.DialogHelper;

/**
 * A bottom "Query Console" pane that runs XPath/XQuery against the active
 * document of an {@link EditorHost} and shows copyable results.
 * <p>
 * Internally a horizontal {@link SplitPane}: the left side hosts the query input
 * (an XPath single-line field or an XQuery multi-line area, switched by a mode
 * toggle) and a Run button; the right side hosts a read-only, selectable results
 * area plus a Copy button.
 * <p>
 * Execution mirrors {@link TransformPanel}: the active document text is read on
 * the FX thread, the engine ({@link TransformRunner}) runs off the FX thread via
 * {@link FxtGui#executorService}, and the result is published back with
 * {@link Platform#runLater(Runnable)}. When no document is open, Run is disabled
 * and the results pane reports "No document open.".
 */
public class QueryConsole extends Region {

    private final EditorHost editorHost;

    @FXML private ToggleGroup modeGroup;
    @FXML private ToggleButton xpathToggle;
    @FXML private ToggleButton xqueryToggle;
    /** Fields for the external variables the XQuery declares. */
    @FXML private javafx.scene.layout.FlowPane variablesBox;
    /** The external variables of the current XQuery (from its last compile). */
    private List<org.fxt.freexmltoolkit.service.XsltTransformationEngine.DeclaredParameter> declaredVariables =
            List.of();
    private final javafx.animation.PauseTransition variablesScan =
            new javafx.animation.PauseTransition(javafx.util.Duration.millis(600));
    private int variablesGeneration;

    /** Show Execution Plan of the XQuery (XQuery mode only). */
    @FXML private Button planButton;
    @FXML private Label target;
    /** XPath / XQuery version of the console (expert mode only). */
    private final org.fxt.freexmltoolkit.controls.shell.editor.standards.VersionChoice versionChoice =
            new org.fxt.freexmltoolkit.controls.shell.editor.standards.VersionChoice(
                    org.fxt.freexmltoolkit.service.standards.StandardsSettings.TOOL_QUERY_CONSOLE,
                    org.fxt.freexmltoolkit.service.standards.XPathVersion.class, "xpath",
                    () -> org.fxt.freexmltoolkit.service.standards.StandardsSettings.current().global().xpath());
    // RichTextFX CodeAreas so the XPath/XQuery IntelliSense engine can attach (autocomplete).
    private final CodeArea xpathField = new PlainTextCodeArea();
    private final CodeArea xqueryArea = new PlainTextCodeArea();
    @FXML private StackPane inputStack;
    @FXML private VBox resultsBox;
    // Results are a read-only CodeArea (not a TextArea) so XML/JSON output can be
    // syntax-highlighted like the main text editor.
    private final CodeArea resultsArea = new PlainTextCodeArea();

    /**
     * Results longer than this are shown cut at a line end with a note: putting tens of megabytes into the
     * text area blocks the FX thread for seconds. Copy and Save still take the whole result.
     */
    static final int DISPLAY_LIMIT_CHARS = 1_000_000;

    /** The whole result while the area shows a shortened one ({@link #DISPLAY_LIMIT_CHARS}), else {@code null}. */
    private String fullResult;

    /** Per-run statistics ("42 ms · 1234 chars"), shown only when execution statistics are enabled. */
    @FXML private Label statsLabel;
    /** The fn:trace() lines of the last run (a click copies one). */
    @FXML private javafx.scene.control.MenuButton traceMenu;
    /** Empty-input hint of the path field; its text follows XPath / JSONPath. */
    private final Label xpathPlaceholder = placeholder("");
    /** Below the input: names the active mode and how to run it. */
    @FXML private Label runHint;
    /** Below the input: the check while typing (first error / warning) or why a run matched nothing. */
    @FXML private Label checkLabel;
    /** Syntax highlighting + error marks of the two inputs. */
    private QueryInputMarks xpathMarks;
    private QueryInputMarks xqueryMarks;
    /** A failed run, shown in place of the results text. */
    private final QueryErrorView errorView = new QueryErrorView();
    private VirtualizedScrollPane<CodeArea> resultsScroll;
    /** The head of the active document (its root element's namespaces), cached per revision. */
    private String documentHeadRevision;
    private String documentHead;

    // XPath/XQuery autocompletion engines, one per input (created in buildInput()).
    private XPathIntelliSenseEngine xpathIntelliSense;
    private XPathIntelliSenseEngine xqueryIntelliSense;

    @FXML private Button runButton;
    @FXML private ToggleButton defaultNsToggle;
    @FXML private javafx.scene.control.Tooltip defaultNsTooltip;
    @FXML private Button askButton;

    /** Monotonic run id; a late async result is dropped if a newer run has started (FX-thread only). */
    private int runGeneration;

    // The snippets menu, refreshed from FavoritesService on showing.
    @FXML private MenuButton snippetsMenu;
    @FXML private MenuButton examplesMenu;
    @FXML private Button tableButton;
    /** The last XPath/XQuery run's text, tabular projection and duration (for "Table"). */
    private String lastXQueryResult;
    private XQueryTableRunner.XQueryTable lastXQueryTable;
    private long lastXQueryElapsedMs;
    private boolean lastTableFromXPath;
    /** The run's result items that are nodes of the document: list, navigation, highlights. */
    private QueryHits hits;

    /** Called by the close button; the shell removes the console from its split. */
    private Runnable onCloseRequest = () -> { };

    public QueryConsole(EditorHost editorHost) {
        this.editorHost = editorHost;
        getStyleClass().add("fxt-query-console");

        SplitPane split = FxmlViews.loadContent(this, "/pages/views/QueryConsole.fxml");
        askButton.visibleProperty().bind(org.fxt.freexmltoolkit.controls.shell.editor.ai.AiState.availableProperty());
        askButton.managedProperty().bind(askButton.visibleProperty());
        initInput();
        initResults();

        // Fill this Region with the SplitPane.
        getChildren().add(split);
        split.prefWidthProperty().bind(widthProperty());
        split.prefHeightProperty().bind(heightProperty());

        updateRunDisabled();
        editorHost.activeTabProperty().addListener((obs, oldV, newV) -> {
            updateRunDisabled();
            updatePathLabel();
            updateChecks();
        });
        updatePathLabel();
        updateDefaultNamespaceChip(); // the console opens on a document that is already active
        fillExamplesMenu();
    }

    /** Sets what the close button does; {@code null} resets it to nothing. */
    public void setOnCloseRequest(Runnable handler) {
        this.onCloseRequest = handler != null ? handler : () -> { };
    }

    /** Close button at the top right of the console. */
    @FXML
    public void onClose() {
        hits.clear();
        onCloseRequest.run();
    }

    private void initInput() {
        QuerySettings.install();
        TransformOutputSettings.apply(); // results are serialized like the Transform panel's
        // Make explicit which document the query runs against (always the active editor tab).
        target.textProperty().bind(javafx.beans.binding.Bindings.createStringBinding(
                () -> editorHost.getActiveDocument()
                        .map(d -> "→ " + d.getDisplayName()).orElse(I18n.t("QueryConsole.no-target")),
                editorHost.activeTabProperty()));

        modeGroup.selectedToggleProperty().addListener((obs, oldT, newT) -> {
            if (newT == null) {
                oldT.setSelected(true); // keep one mode always selected
            } else {
                updateMode();
                configureVersionChoice();
            }
        });
        versionChoice.setId("query-version");
        if (target.getParent() instanceof javafx.scene.layout.Pane row) {
            row.getChildren().add(row.getChildren().indexOf(target), versionChoice);
        }
        configureVersionChoice();

        inputStack.getChildren().addAll(xpathField, xqueryArea);
        xpathField.setPlaceholder(xpathPlaceholder);
        xqueryArea.setPlaceholder(placeholder(I18n.t("QueryConsole.xquery-placeholder")));
        xpathField.getStyleClass().addAll("fxt-xpath-field", "fxt-query-input");
        xpathField.setWrapText(true);
        xpathField.setPrefHeight(96);

        xqueryArea.getStyleClass().addAll("fxt-xpath-field", "fxt-query-input");
        xqueryArea.setWrapText(false);
        xqueryArea.setPrefHeight(96);

        // Real-editor affordances: line numbers (RichTextFX gutter) and lightweight
        // XPath/XQuery syntax highlighting. IntelliSense/autocomplete is wired below.
        xpathField.setParagraphGraphicFactory(LineNumberFactory.get(xpathField));
        xqueryArea.setParagraphGraphicFactory(LineNumberFactory.get(xqueryArea));
        xpathMarks = new QueryInputMarks(xpathField, () -> QueryLanguage.XPATH, this::xpathVersion,
                this::documentHead, this::showCheck);
        xqueryMarks = new QueryInputMarks(xqueryArea, () -> QueryLanguage.XQUERY,
                () -> xqueryVersion().xpathVersion(), this::documentHead, this::showCheck);
        xqueryMarks.setXQueryVersion(this::xqueryVersion);
        xpathMarks.setPreview(query -> preview(QueryLanguage.XPATH, query));
        xqueryMarks.setPreview(query -> preview(QueryLanguage.XQUERY, query));
        showCheck(QueryInputMarks.Status.NONE);
        // Editor-style zoom: Ctrl+MouseWheel changes the font size, Ctrl+0 resets.
        CodeAreaFontZoom.install(xpathField);
        CodeAreaFontZoom.install(xqueryArea);

        // Restore XPath/XQuery IntelliSense (autocomplete): context-aware element/attribute,
        // function, axis and (XQuery) keyword completion. Triggers on '/', '@', '[', '(', '$',
        // '::' and Ctrl+Space; the document text feeds element/attribute suggestions.
        xpathIntelliSense = new XPathIntelliSenseEngine(xpathField, false);
        xqueryIntelliSense = new XPathIntelliSenseEngine(xqueryArea, true);
        variablesScan.setOnFinished(e -> scanVariables());
        xqueryArea.textProperty().addListener((obs, oldText, newText) -> variablesScan.playFromStart());
        xpathIntelliSense.setVersion(this::xpathVersion); // the functions of the chosen version
        xqueryIntelliSense.setVersion(() -> xqueryVersion().xpathVersion());
        java.util.function.Supplier<String> activeXml = () -> editorHost.getActiveText().orElse("");
        xpathIntelliSense.setXmlContentSupplier(activeXml);
        xqueryIntelliSense.setXmlContentSupplier(activeXml);

        // Both fields are full multi-line editors: Enter inserts a newline (or accepts a
        // suggestion while the completion popup is open), Ctrl+Enter runs the query. While the
        // popup is open the engine consumes the keys first, so these filters — added after the
        // engine's — only fire when no popup is showing.
        xpathField.addEventFilter(KeyEvent.KEY_PRESSED, e -> {
            if (e.getCode() == KeyCode.ENTER && e.isShortcutDown()
                    && !xpathIntelliSense.isPopupShowing()) {
                run();
                e.consume();
            }
        });
        xqueryArea.addEventFilter(KeyEvent.KEY_PRESSED, e -> {
            if (e.getCode() == KeyCode.ENTER && e.isShortcutDown()
                    && !xqueryIntelliSense.isPopupShowing()) {
                run();
                e.consume();
            }
        });

        updateMode();
    }

    @FXML
    public void onSnippetsShowing() {
        refreshSnippetsMenu();
    }

    @FXML
    public void onCopyResults() {
        copyResults();
    }

    private void initResults() {
        resultsArea.setEditable(false);
        resultsArea.setWrapText(false);
        resultsArea.setPlaceholder(new Label(I18n.t("QueryConsole.run-a-query-to-see")));
        resultsArea.getStyleClass().addAll("fxt-transform-output", "fxt-query-results");
        resultsArea.setParagraphGraphicFactory(LineNumberFactory.get(resultsArea));
        CodeAreaFontZoom.install(resultsArea);
        resultsScroll = new VirtualizedScrollPane<>(resultsArea);
        VBox.setVgrow(resultsScroll, Priority.ALWAYS);
        resultsBox.getChildren().add(errorView);
        resultsBox.getChildren().add(resultsScroll);
        errorView.setOnGoTo(this::goToError);
        errorView.setOnApply(this::applySuggestion);
        errorView.setOnAskAi(this::askAiToFix);
        hits = new QueryHits(editorHost, resultsScroll);
        VBox.setVgrow(hits.list(), Priority.ALWAYS);
        resultsBox.getChildren().add(hits.list());
        if (resultsBox.getChildren().getFirst() instanceof javafx.scene.layout.HBox header) {
            header.getChildren().add(2, hits.bar()); // after RESULTS and the statistics
        }
        // F3 / Shift+F3 step through the hits while the console has the focus
        addEventFilter(KeyEvent.KEY_PRESSED, e -> {
            if (e.getCode() == KeyCode.F3) {
                hits.step(e.isShiftDown() ? -1 : 1);
                e.consume();
            }
        });
    }

    /** @return the hits of the last run (tests) */
    QueryHits hits() {
        return hits;
    }

    /** The XPath toggle reads "JSONPath" while a JSON document is active (it then runs JSONPath). */
    private void updatePathLabel() {
        xpathToggle.setText(isJsonActive() ? "JSONPath" : "XPath");
        updateModeTexts();
    }

    /** Fills the Examples menu with the built-in XQuery examples (formerly in the Transform panel). */
    private void fillExamplesMenu() {
        String[][] examples = {{I18n.t("QueryConsole.example-simple"), "simple"}, {"FLWOR", "flwor"},
                {I18n.t("QueryConsole.example-html"), "html"}, {I18n.t("QueryConsole.example-dq"), "dq"}};
        for (String[] example : examples) {
            MenuItem item = new MenuItem(example[0], snippetIcon(true));
            item.setOnAction(e -> {
                setXQuery(xqueryExample(example[1]));
                focusInput();
            });
            examplesMenu.getItems().add(item);
        }
    }

    /** @return the built-in XQuery example for {@code key} (simple, flwor, html, dq) */
    static String xqueryExample(String key) {
        return switch (key) {
            case "flwor" -> "for $x in //item\norder by $x\nreturn <row>{string($x)}</row>";
            case "html" -> "<html><body><ul>{\n  for $x in //item return <li>{string($x)}</li>\n}</ul></body></html>";
            case "dq" -> "(: data-quality: items missing a value :)\nfor $x in //item[not(normalize-space())]\n"
                    + "return <missing>{name($x)}</missing>";
            default -> "for $x in //item return string($x)";
        };
    }

    /** "Table": shows the last XPath/XQuery result with its tabular projection in the OUTPUT panel. */
    @FXML
    public void onShowTable() {
        if (lastXQueryTable == null || lastXQueryTable.isEmpty()) {
            return;
        }
        if (lastTableFromXPath) {
            editorHost.transformOutputPanel().showXPathResult(lastXQueryResult, lastXQueryTable, lastXQueryElapsedMs);
        } else {
            editorHost.transformOutputPanel().showXQueryResult(lastXQueryResult, lastXQueryTable,
                    OutputFormat.XML, lastXQueryElapsedMs);
        }
    }

    /** Remembers a run's result for "Table" and enables it when the result has rows. */
    private void rememberTable(String result, XQueryTableRunner.XQueryTable table, long elapsedMs, boolean xpath) {
        lastXQueryResult = result;
        lastXQueryTable = table;
        lastXQueryElapsedMs = elapsedMs;
        lastTableFromXPath = xpath;
        tableButton.setDisable(table == null || table.isError() || table.isEmpty());
    }

    /** Shows the XPath field in XPath mode and the XQuery area in XQuery mode. */
    private void updateMode() {
        boolean xquery = xqueryToggle.isSelected();
        planButton.setVisible(xquery); // XPath expressions have no plan to show
        planButton.setManaged(xquery);
        xqueryArea.setVisible(xquery);
        xqueryArea.setManaged(xquery);
        xpathField.setVisible(!xquery);
        xpathField.setManaged(!xquery);
        updateModeTexts();
        updateChecks();
    }

    /** The check while typing runs for the visible input only, and not for JSONPath. */
    private void updateChecks() {
        if (xpathMarks == null) {
            return;
        }
        boolean xquery = xqueryToggle.isSelected();
        boolean json = isJsonActive();
        updateDefaultNamespaceChip();
        xpathMarks.setEnabled(!xquery && !json);
        xqueryMarks.setEnabled(xquery && !json);
        showCheck(QueryInputMarks.Status.NONE);
        (xquery ? xqueryMarks : xpathMarks).recheck();
    }

    /** The active mode as the user reads it: XPath, JSONPath (JSON document) or XQuery. */
    String modeName() {
        if (xqueryToggle.isSelected()) {
            return "XQuery";
        }
        return isJsonActive() ? "JSONPath" : "XPath";
    }

    /** Names the active mode on the Run button and in the hint, so the mode is never a guess. */
    private void updateModeTexts() {
        String mode = modeName();
        runButton.setText(I18n.t("QueryConsole.run", mode));
        runHint.setText(I18n.t("QueryConsole.mode-hint", mode));
        xpathPlaceholder.setText(isJsonActive()
                ? I18n.t("QueryConsole.jsonpath-placeholder")
                : I18n.t("QueryConsole.xpath-placeholder"));
    }

    private static Label placeholder(String text) {
        Label label = new Label(text);
        label.getStyleClass().add("fxt-placeholder-text");
        return label;
    }

    /** Enables/disables Run based on whether a document is currently open. */
    private void updateRunDisabled() {
        boolean noDoc = editorHost.getActiveDocument().isEmpty();
        if (runButton != null) {
            runButton.setDisable(noDoc);
        }
        if (noDoc) {
            // Only hint when nothing has been shown yet — never clobber a real result.
            if (resultsArea.getText() == null || resultsArea.getText().isBlank()) {
                setResultsText(I18n.t("QueryConsole.no-document"));
            }
        } else if (I18n.t("QueryConsole.no-document").equals(resultsArea.getText())) {
            // A document is now open — clear the stale startup hint.
            setResultsText("");
        }
    }

    /** Requests focus on the active mode's query input (XPath field or XQuery area). */
    public void focusInput() {
        if (isXQueryMode()) {
            xqueryArea.requestFocus();
        } else {
            xpathField.requestFocus();
        }
    }

    /**
     * Show Execution Plan: Saxon's plan of the XQuery in a tool tab, compiled with the document's prefixes and default
     * namespace as a run is.
     */
    @FXML
    public void onShowPlan() {
        String query = xqueryArea.getText();
        if (!isXQueryMode() || query == null || query.isBlank()) {
            return;
        }
        String xml = editorHost.getActiveText().orElse("");
        String baseUri = activeBaseUri();
        var version = xqueryVersion();
        startWorker(() -> {
            String plan;
            String failure = null;
            try {
                var bindings = DocumentNamespaces.forQueries(xml);
                plan = org.fxt.freexmltoolkit.service.XsltTransformationEngine.getInstance().explainXQuery(query,
                        baseUri, bindings.prefixes(), QuerySettings.defaultNamespace(bindings, version.xpathVersion()));
            } catch (net.sf.saxon.s9api.SaxonApiException | RuntimeException e) {
                plan = null;
                failure = e.getMessage();
            }
            String shown = plan;
            String error = failure;
            Platform.runLater(() -> {
                if (shown == null) {
                    setResultsText("ERROR: " + I18n.t("EditorActions.plan-failed", error));
                } else {
                    editorHost.openToolTab(I18n.t("QueryConsole.plan.title"), "bi-diagram-3", new PlanView(shown));
                }
            });
        });
    }

    /**
     * Ask AI: a question in the user's words becomes an XPath expression (or an XQuery query in XQuery mode), verified
     * against the active document, and is placed into the input — Run stays the user's action.
     */
    @FXML
    public void onAskAi() {
        if (isJsonActive()) {
            org.fxt.freexmltoolkit.util.DialogHelper.showInformation(org.fxt.freexmltoolkit.i18n.I18n.t(
                    "QueryConsole.ask.title"), org.fxt.freexmltoolkit.i18n.I18n.t("QueryConsole.ask.json"), "");
            return;
        }
        boolean xquery = isXQueryMode();
        CodeArea input = xquery ? xqueryArea : xpathField;
        String current = input.getText();
        boolean refine = current != null && !current.isBlank();
        String header = org.fxt.freexmltoolkit.i18n.I18n.t(xquery ? "QueryConsole.ask.headerXQuery"
                : "QueryConsole.ask.headerXPath");
        if (refine) {
            header = header + "\n" + org.fxt.freexmltoolkit.i18n.I18n.t(xquery ? "QueryConsole.ask.refineXQuery"
                    : "QueryConsole.ask.refineXPath");
        }
        org.fxt.freexmltoolkit.util.DialogHelper.promptText(org.fxt.freexmltoolkit.i18n.I18n.t("QueryConsole.ask.title"),
                header, org.fxt.freexmltoolkit.i18n.I18n.t("QueryConsole.ask.label"), "").filter(q -> !q.isBlank())
                .ifPresent(question -> org.fxt.freexmltoolkit.controls.shell.editor.ai.AiActions.askQuery(editorHost,
                        question.strip(), xquery, refine ? current : null, input::getText,
                        expression -> setText(input, expression)));
    }

    /** Points the version picker at XPath or XQuery, following the mode switch. */
    private void configureVersionChoice() {
        if (xqueryToggle.isSelected()) {
            versionChoice.configure(org.fxt.freexmltoolkit.service.standards.XQueryVersion.class, "xquery",
                    () -> org.fxt.freexmltoolkit.service.standards.StandardsSettings.current().global().xquery());
        } else {
            versionChoice.configure(org.fxt.freexmltoolkit.service.standards.XPathVersion.class, "xpath",
                    () -> org.fxt.freexmltoolkit.service.standards.StandardsSettings.current().global().xpath());
        }
    }

    /** The XPath version a console run uses (tool choice, else the global default; 3.1 without expert mode). */
    org.fxt.freexmltoolkit.service.standards.XPathVersion xpathVersion() {
        var tool = org.fxt.freexmltoolkit.service.standards.StandardsSettings.current().forTool(
                org.fxt.freexmltoolkit.service.standards.StandardsSettings.TOOL_QUERY_CONSOLE, null);
        return tool.xpath();
    }

    /** The XQuery version a console run uses. */
    org.fxt.freexmltoolkit.service.standards.XQueryVersion xqueryVersion() {
        var tool = org.fxt.freexmltoolkit.service.standards.StandardsSettings.current().forTool(
                org.fxt.freexmltoolkit.service.standards.StandardsSettings.TOOL_QUERY_CONSOLE, null);
        return tool.xquery();
    }

    /** Runs the current query (XPath or XQuery) against the active document. */
    @FXML
    public void run() {
        if (running != null) {
            cancelRun(false); // the button reads "Cancel" while a run is going
            return;
        }
        updateDefaultNamespaceChip(); // the document may have changed since
        if (xqueryToggle.isSelected()) {
            runXQuery();
        } else {
            runXPath();
        }
    }

    /**
     * Evaluates the XPath field against the active document (async), mirroring
     * {@link TransformPanel#runXPath()}. Uses JSONPath for JSON documents.
     */
    private void runXPath() {
        if (editorHost.getActiveDocument().isEmpty()) {
            setResultsText(I18n.t("QueryConsole.no-document"));
            return;
        }
        String content = editorHost.getActiveText().orElse("");
        String path = xpathField.getText();
        if (path == null || path.isBlank()) {
            return;
        }
        boolean json = isJsonActive();
        boolean yaml = isYamlActive();
        var version = xpathVersion();
        String baseUri = activeBaseUri();
        setResultsText(I18n.t("QueryConsole.running"));
        hits.clear();
        String revision = editorHost.activeRevisionKey();
        final int gen = ++runGeneration;
        QueryEvaluation.Cancel cancel = startRunning(gen);
        startWorker(() -> {
            long t0 = System.nanoTime();
            // the document's prefixes are declared, and unprefixed names match its default namespace (setting)
            var bindings = yaml || json ? DocumentNamespaces.Bindings.NONE : DocumentNamespaces.forQueries(content);
            String defaultNs = QuerySettings.defaultNamespace(bindings, version);
            var probe = org.fxt.freexmltoolkit.service.ExecutionStatsService.getInstance().begin(
                    json ? org.fxt.freexmltoolkit.service.ExecutionStats.OperationType.JSONPATH
                            : org.fxt.freexmltoolkit.service.ExecutionStats.OperationType.XPATH,
                    path.length() > 60 ? path.substring(0, 57) + "…" : path);
            QueryEvaluation.Result evaluation = yaml || json ? null
                    : QueryEvaluation.run(new QueryEvaluation.Request(QueryLanguage.XPATH, version, null, content,
                            path, baseUri, baseUri, bindings.prefixes(), defaultNs, cancel, 0));
            TransformRunner.QueryRun run = yaml ? TransformRunner.yamlPath(content, path)
                    : json ? TransformRunner.jsonPath(content, path)
                    : cancel.isCancelled() ? cancelledRun() : evaluation.run();
            String result = run.text();
            boolean ok = !result.startsWith("ERROR");
            if (json) {
                UsageEvents.jsonPathExecuted(t0, run.failure());
            } else {
                UsageEvents.xpathExecuted(t0, run.failure());
            }
            long elapsedMs = probe.finish(content.length(), ok ? result.length() : -1, ok,
                    org.fxt.freexmltoolkit.service.ExecutionStats.firstLine(result));
            // one evaluation gave the text, the hits and the table (XML only)
            List<org.fxt.freexmltoolkit.service.xmledit.XPathMatchLocator.ResultItem> items = ok && evaluation != null
                    ? evaluation.items() : List.of();
            XQueryTableRunner.XQueryTable table = ok && evaluation != null ? evaluation.table() : null;
            String emptyHint = ok && !json && result.isBlank() && defaultNs == null
                    ? QueryErrors.emptyResultHint(path, content) : null;
            Platform.runLater(() -> {
                if (gen == runGeneration) {
                    stopRunning();
                    setResultsText(result);
                    updateStatsLabel(result, elapsedMs);
                    hits.setItems(items, revision);
                    showRunError(run.error(), xpathMarks); // after the hits, which show the results text
                    xpathMarks.showInfo(emptyHint);
                    rememberTable(result, table, elapsedMs, true);
                }
            });
        });
    }

    // ----- a run that can be cancelled -------------------------------------------------------------

    /** The run going on, or {@code null}. */
    private QueryEvaluation.Cancel running;
    /** Counts the seconds of the run going on on the Run button and stops it at the time limit. */
    private javafx.animation.Timeline runClock;

    /** Runs a query off the FX thread on a thread of its own, so a cancelled XPath never blocks the next run. */
    private static void startWorker(Runnable work) {
        Thread.ofPlatform().daemon().name("query-console-run").start(work);
    }

    /** Marks a run as going on: after half a second Run turns into Cancel, at the time limit the run stops. */
    private QueryEvaluation.Cancel startRunning(int gen) {
        QueryEvaluation.Cancel cancel = new QueryEvaluation.Cancel();
        running = cancel;
        showTrace(List.of()); // the previous run's trace lines do not belong to this one
        stopClock();
        long started = System.nanoTime();
        int limit = QuerySettings.timeoutSeconds();
        runClock = new javafx.animation.Timeline(new javafx.animation.KeyFrame(javafx.util.Duration.millis(500),
                e -> {
                    long seconds = (System.nanoTime() - started) / 1_000_000_000L;
                    if (running != cancel || gen != runGeneration) {
                        stopClock();
                        return;
                    }
                    if (limit > 0 && seconds >= limit) {
                        cancelRun(true);
                        return;
                    }
                    runButton.setText(I18n.t("QueryConsole.cancel-run", seconds));
                }));
        runClock.setCycleCount(javafx.animation.Animation.INDEFINITE);
        runClock.play();
        return cancel;
    }

    /** The run ended: Run is Run again. */
    private void stopRunning() {
        running = null;
        stopClock();
        updateModeTexts();
    }

    private void stopClock() {
        if (runClock != null) {
            runClock.stop();
            runClock = null;
        }
    }

    /**
     * Stops the run going on: an XQuery stops at once, an XPath runs to its end in the background and its result
     * is dropped.
     *
     * @param timedOut whether the time limit stopped it (else the user)
     */
    void cancelRun(boolean timedOut) {
        QueryEvaluation.Cancel cancel = running;
        if (cancel == null) {
            return;
        }
        cancel.cancel();
        runGeneration++;
        stopRunning();
        setResultsText(timedOut ? I18n.t("QueryConsole.timed-out", QuerySettings.timeoutSeconds())
                : I18n.t("QueryConsole.cancelled"));
    }

    /** @return whether a run is going on (tests) */
    boolean isRunning() {
        return running != null;
    }

    private static TransformRunner.QueryRun cancelledRun() {
        return new TransformRunner.QueryRun("", new org.fxt.freexmltoolkit.service.telemetry.QueryFailure(
                "cancelled", org.fxt.freexmltoolkit.service.telemetry.TelemetryEvent.Status.CANCELLED, null));
    }

    /**
     * Shows the default-namespace chip for a document whose root element is in a namespace without a prefix: on,
     * unprefixed names in a query match that namespace ({@code //Fund} finds the FundsXML funds); off, they match
     * only elements in no namespace, as the standard says.
     */
    void updateDefaultNamespaceChip() {
        if (defaultNsToggle == null) {
            return;
        }
        String head = isJsonActive() ? null : documentHead();
        String uri = head == null ? null : DocumentNamespaces.forQueries(head).defaultNamespace();
        boolean show = uri != null && !(xpathVersion() == org.fxt.freexmltoolkit.service.standards.XPathVersion.V1_0
                && !xqueryToggle.isSelected());
        defaultNsToggle.setVisible(show);
        defaultNsToggle.setManaged(show);
        if (show) {
            boolean on = QuerySettings.useDocumentDefaultNamespace();
            defaultNsToggle.setSelected(on);
            defaultNsTooltip.setText(I18n.t(on ? "QueryConsole.default-namespace-on" : "QueryConsole.default-namespace-off",
                    uri));
        }
    }

    /** The chip was clicked: store the choice and check the query again under it. */
    @FXML
    public void onToggleDefaultNamespace() {
        QuerySettings.setUseDocumentDefaultNamespace(defaultNsToggle.isSelected());
        updateChecks();
    }

    // ----- the hit count while typing ---------------------------------------------------------------

    /** Time limit of a preview run. */
    static final long PREVIEW_MILLIS = 1_500;
    /** Larger documents get no preview (parsing alone would take too long while typing). */
    static final int PREVIEW_MAX_CHARS = 5_000_000;
    /** Calls that read files: not run while typing. */
    private static final java.util.regex.Pattern FILE_ACCESS = java.util.regex.Pattern.compile(
            "(?<![\\w.:-])(?:fn:)?(doc|doc-available|collection|uri-collection|unparsed-text|unparsed-text-lines"
                    + "|unparsed-text-available|json-doc)\\s*\\(");

    /**
     * The preview of a query that checked clean (FX thread: takes what it needs), or {@code null} when the setting is
     * off, there is no XML document, it is too large or the query reads files.
     */
    private java.util.function.Supplier<String> preview(QueryLanguage language, String query) {
        if (!QuerySettings.livePreview() || isJsonActive() || FILE_ACCESS.matcher(query).find()) {
            return null;
        }
        String xml = editorHost.getActiveText().orElse(null);
        if (xml == null || xml.isBlank() || xml.length() > PREVIEW_MAX_CHARS) {
            return null;
        }
        var xpathVersion = language == QueryLanguage.XQUERY ? xqueryVersion().xpathVersion() : xpathVersion();
        var xqVersion = language == QueryLanguage.XQUERY ? xqueryVersion() : null;
        String baseUri = activeBaseUri();
        Map<String, String> variables = language == QueryLanguage.XQUERY ? variableValues() : Map.of();
        if (declaredVariables.stream().anyMatch(v -> v.required() && !variables.containsKey(v.name()))) {
            return null; // a run needs the variable's value first
        }
        return () -> previewText(QueryEvaluation.run(previewRequest(language, xpathVersion, xqVersion, xml, query,
                baseUri).withVariables(variables).countOnly()), query, xml);
    }

    private static QueryEvaluation.Request previewRequest(QueryLanguage language,
                                                          org.fxt.freexmltoolkit.service.standards.XPathVersion xpathVersion,
                                                          org.fxt.freexmltoolkit.service.standards.XQueryVersion xqVersion,
                                                          String xml, String query, String baseUri) {
        var bindings = DocumentNamespaces.forQueries(xml);
        QueryEvaluation.Cancel cancel = new QueryEvaluation.Cancel();
        return new QueryEvaluation.Request(language, xpathVersion, xqVersion, xml, query, baseUri, baseUri,
                bindings.prefixes(), QuerySettings.defaultNamespace(bindings, xpathVersion), cancel, PREVIEW_MILLIS);
    }

    /** "12 hits", "Result: 42", "No hit" (+ namespace hint), or the time limit; {@code null} after a failure. */
    static String previewText(QueryEvaluation.Result r, String query, String xml) {
        if (r.timedOut() || r.cancelled()) {
            return I18n.t("QueryConsole.preview-stopped", PREVIEW_MILLIS / 1000.0);
        }
        if (!r.ok()) {
            return null; // Run shows the error with everything that belongs to it
        }
        if (r.count() == 0) {
            String hint = QuerySettings.defaultNamespace(DocumentNamespaces.forQueries(xml), null) == null
                    ? QueryErrors.emptyResultHint(query, xml) : null;
            return hint == null ? I18n.t("QueryConsole.preview-none") : I18n.t("QueryConsole.preview-none") + " " + hint;
        }
        if (r.nodeCount() == 0 && r.count() == 1) {
            String value = r.text().replaceFirst("^<\\?xml[^>]*\\?>", "").strip();
            return I18n.t("QueryConsole.preview-value", value.length() > 80 ? value.substring(0, 80) + "…" : value);
        }
        String count = String.format("%,d", r.count());
        if (r.nodeCount() == r.count()) {
            return r.count() == 1 ? I18n.t("QueryConsole.preview-hit") : I18n.t("QueryConsole.preview-hits", count);
        }
        return I18n.t("QueryConsole.preview-items", count);
    }

    /** @return the saved active document's {@code file:} URI, or {@code null} for an unsaved one */
    private String activeBaseUri() {
        return editorHost.getActiveDocument().filter(d -> !d.isUntitled() && d.getPath() != null)
                .map(d -> d.getPath().toUri().toString()).orElse(null);
    }

    /**
     * Executes the XQuery area against the active document (async), mirroring
     * {@link TransformPanel#runXQuery()}: an empty external-variables map and the
     * default XML output format.
     */
    private void runXQuery() {
        if (editorHost.getActiveDocument().isEmpty()) {
            setResultsText(I18n.t("QueryConsole.no-document"));
            return;
        }
        String xquery = xqueryArea.getText();
        if (xquery == null || xquery.isBlank()) {
            return;
        }
        String xml = editorHost.getActiveText().orElse("");
        // A saved document's location is the query's base URI: relative doc() / unparsed-text() resolve
        // next to it (without one, Saxon fails with FODC0005 / XTDE1162)
        String baseUri = activeBaseUri();
        var version = xqueryVersion();
        Map<String, String> variables = variableValues();
        List<String> missing = declaredVariables.stream().filter(v -> v.required() && !variables.containsKey(v.name()))
                .map(v -> "$" + v.name()).toList();
        if (!missing.isEmpty()) {
            setResultsText("ERROR: " + I18n.t("QueryConsole.variables.missing", String.join(", ", missing)));
            return;
        }
        setResultsText(I18n.t("QueryConsole.running"));
        hits.clear();
        String revision = editorHost.activeRevisionKey();
        final int gen = ++runGeneration;
        QueryEvaluation.Cancel cancel = startRunning(gen);
        long timeoutMillis = QuerySettings.timeoutSeconds() * 1000L;
        startWorker(() -> {
            long t0 = System.nanoTime();
            var bindings = DocumentNamespaces.forQueries(xml);
            String defaultNs = QuerySettings.defaultNamespace(bindings, version.xpathVersion());
            var probe = org.fxt.freexmltoolkit.service.ExecutionStatsService.getInstance().begin(
                    org.fxt.freexmltoolkit.service.ExecutionStats.OperationType.XQUERY, "Query console");
            QueryEvaluation.Result evaluation = QueryEvaluation.run(new QueryEvaluation.Request(
                    QueryLanguage.XQUERY, version.xpathVersion(), version, xml, xquery, baseUri, baseUri,
                    bindings.prefixes(), defaultNs, cancel, timeoutMillis).withVariables(variables));
            TransformRunner.QueryRun run = evaluation.cancelled() || cancel.isCancelled() ? cancelledRun()
                    : evaluation.run();
            String result = run.text();
            boolean ok = !result.startsWith("ERROR");
            UsageEvents.xqueryExecuted(t0, run.failure());
            long elapsedMs = probe.finish(xml.length(), ok ? result.length() : -1, ok,
                    org.fxt.freexmltoolkit.service.ExecutionStats.firstLine(result));
            XQueryTableRunner.XQueryTable table = ok ? evaluation.table() : null;
            List<org.fxt.freexmltoolkit.service.xmledit.XPathMatchLocator.ResultItem> items = ok
                    ? evaluation.items() : List.of();
            String emptyHint = ok && result.isBlank() && defaultNs == null
                    ? QueryErrors.emptyResultHint(xquery, xml) : null;
            boolean timedOut = evaluation.timedOut();
            List<String> traceLines = evaluation.messages().stream()
                    .map(org.fxt.freexmltoolkit.service.XsltTransformationResult.TransformationMessage::getMessage)
                    .toList();
            Platform.runLater(() -> {
                if (gen == runGeneration && timedOut) {
                    stopRunning();
                    setResultsText(I18n.t("QueryConsole.timed-out", timeoutMillis / 1000));
                    return;
                }
                if (gen == runGeneration) {
                    stopRunning();
                    setResultsText(result);
                    hits.setItems(items, revision);
                    showRunError(run.error(), xqueryMarks); // after the hits, which show the results text
                    xqueryMarks.showInfo(emptyHint);
                    updateStatsLabel(result, elapsedMs);
                    showTrace(traceLines);
                    rememberTable(result, table, elapsedMs, false);
                }
            });
        });
    }

    /** Reads the external variables of the XQuery off the FX thread and shows a field for each. */
    private void scanVariables() {
        String query = xqueryArea.getText();
        int gen = ++variablesGeneration;
        if (query == null || !query.contains("external")) {
            showVariables(List.of(), gen);
            return;
        }
        String baseUri = activeBaseUri();
        startWorker(() -> {
            var found = org.fxt.freexmltoolkit.service.XsltTransformationEngine.getInstance()
                    .queryVariables(query, baseUri);
            Platform.runLater(() -> showVariables(found, gen));
        });
    }

    private void showVariables(List<org.fxt.freexmltoolkit.service.XsltTransformationEngine.DeclaredParameter> found,
                               int gen) {
        if (gen != variablesGeneration || found.equals(declaredVariables)) {
            return;
        }
        Map<String, String> values = variableValues();
        declaredVariables = found;
        variablesBox.getChildren().clear();
        for (var v : found) {
            Label name = new Label("$" + v.name());
            name.getStyleClass().add("fxt-text-sm");
            if (v.required()) {
                name.getStyleClass().add("fxt-param-required");
            }
            javafx.scene.control.TextField field = new javafx.scene.control.TextField(values.getOrDefault(v.name(), ""));
            field.setUserData(v.name());
            field.setPromptText(v.required() ? I18n.t("TransformPanel.param.required", v.type()) : v.type());
            field.setAccessibleText("$" + v.name());
            field.setPrefColumnCount(10);
            variablesBox.getChildren().add(new HBox(4, name, field));
        }
        boolean any = !found.isEmpty();
        variablesBox.setVisible(any);
        variablesBox.setManaged(any);
    }

    /** @return the values typed for the external variables, by name (empty fields left out) */
    Map<String, String> variableValues() {
        Map<String, String> values = new java.util.LinkedHashMap<>();
        for (var node : variablesBox.getChildren()) {
            if (node instanceof HBox row) {
                for (var child : row.getChildren()) {
                    if (child instanceof javafx.scene.control.TextField field && field.getText() != null
                            && !field.getText().isEmpty()) {
                        values.put((String) field.getUserData(), field.getText());
                    }
                }
            }
        }
        return values;
    }

    /** Sets the value of the external variable {@code name} (tests). */
    void setVariable(String name, String value) {
        for (var node : variablesBox.getChildren()) {
            if (node instanceof HBox row) {
                for (var child : row.getChildren()) {
                    if (child instanceof javafx.scene.control.TextField field && name.equals(field.getUserData())) {
                        field.setText(value);
                    }
                }
            }
        }
    }

    /** @return the names of the variable fields shown (tests) */
    List<String> variableNames() {
        return declaredVariables.stream().map(org.fxt.freexmltoolkit.service.XsltTransformationEngine
                .DeclaredParameter::name).toList();
    }

    /** Most trace lines listed in the Trace menu. */
    static final int MAX_TRACE_ITEMS = 200;

    /** Shows the run's fn:trace() lines in the Trace menu, hidden when there are none. */
    private void showTrace(List<String> lines) {
        traceMenu.getItems().clear();
        for (String line : lines.subList(0, Math.min(lines.size(), MAX_TRACE_ITEMS))) {
            javafx.scene.control.MenuItem item = new javafx.scene.control.MenuItem(
                    line.length() > 160 ? line.substring(0, 159) + "…" : line);
            item.setGraphic(new org.fxt.freexmltoolkit.controls.icons.IconifyIcon("bi-clipboard"));
            item.setOnAction(e -> {
                ClipboardContent content = new ClipboardContent();
                content.putString(line);
                Clipboard.getSystemClipboard().setContent(content);
            });
            traceMenu.getItems().add(item);
        }
        traceMenu.setText(I18n.t("QueryConsole.trace", lines.size()));
        traceMenu.setVisible(!lines.isEmpty());
        traceMenu.setManaged(!lines.isEmpty());
    }

    /** @return the trace lines of the last run (tests) */
    public List<String> getTraceLines() {
        return traceMenu.getItems().stream().map(javafx.scene.control.MenuItem::getText).toList();
    }

    /** @return whether the active document is JSON or YAML (queried with JSONPath) */
    private boolean isJsonActive() {
        return editorHost.getActiveDocument()
                .map(d -> d.getFileType().usesJsonSchema()).orElse(false);
    }

    private boolean isYamlActive() {
        return editorHost.getActiveDocument()
                .map(d -> d.getFileType() == EditorFileType.YAML).orElse(false);
    }

    /**
     * Updates the per-run statistics label in the RESULTS header — only when the
     * execution-statistics developer feature is enabled; cleared otherwise.
     */
    private void updateStatsLabel(String result, long elapsedMs) {
        if (!org.fxt.freexmltoolkit.service.ExecutionStatsService.getInstance().isEnabled()) {
            statsLabel.setText("");
            return;
        }
        statsLabel.setText(result != null && result.startsWith("ERROR")
                ? I18n.t("QueryConsole.stats-error", String.valueOf(elapsedMs))
                : I18n.t("QueryConsole.stats", String.valueOf(elapsedMs), String.valueOf(result == null ? 0 : result.length())));
    }

    /** @return the RESULTS header statistics text (for tests/observers). */
    public String getStatsText() {
        return statsLabel.getText();
    }

    /** Copies the full results text to the system clipboard. */
    private void copyResults() {
        ClipboardContent content = new ClipboardContent();
        content.putString(fullResultsText());
        Clipboard.getSystemClipboard().setContent(content);
    }

    /**
     * Prompts for a target file and writes the current results text to it. Offers
     * Text (*.txt), XML (*.xml) and All-files filters. Blank results are rejected
     * with a hint and no dialog; I/O failures degrade to a message in the results
     * pane.
     */
    @FXML
    public void saveResults() {
        String text = fullResultsText();
        if (text == null || text.isBlank()) {
            setResultsText(I18n.t("QueryConsole.nothing-to-save"));
            return;
        }
        FileChooser chooser = new FileChooser();
        chooser.setTitle(I18n.t("QueryConsole.save-results"));
        chooser.getExtensionFilters().addAll(
                new FileChooser.ExtensionFilter(I18n.t("QueryConsole.filter-text"), "*.txt"),
                new FileChooser.ExtensionFilter("XML (*.xml)", "*.xml"),
                new FileChooser.ExtensionFilter(I18n.t("QueryConsole.filter-all"), "*.*"));
        File file = org.fxt.freexmltoolkit.util.FileChooserHelper.showSaveDialog(chooser, getScene() == null ? null : getScene().getWindow());
        if (file != null) {
            saveResultsToFile(file).thenAccept(saved -> {
                if (saved) {
                    ExportResult.saved(getScene() == null ? null : getScene().getWindow(), I18n.t("QueryConsole.what"), file);
                }
            });
        }
    }

    /**
     * Writes the current results text to {@code file} (UTF-8) on a worker thread. Used by
     * {@link #saveResults()} and tests.
     *
     * @param file the destination file
     * @return completes on the FX thread with {@code true} on success, {@code false} when the write failed
     */
    java.util.concurrent.CompletableFuture<Boolean> saveResultsToFile(File file) {
        String text = fullResultsText();
        return FileWork.write(null, file.toPath(), p -> Files.writeString(p, text, StandardCharsets.UTF_8), () -> { },
                e -> setResultsText(I18n.t("QueryConsole.save-failed", e.getMessage())));
    }

    /** The first {@link #DISPLAY_LIMIT_CHARS} characters of {@code value}, cut at a line end, and a note. */
    static String shortened(String value) {
        int cut = value.lastIndexOf('\n', DISPLAY_LIMIT_CHARS);
        if (cut < DISPLAY_LIMIT_CHARS / 2) {
            cut = DISPLAY_LIMIT_CHARS;
        }
        java.text.NumberFormat numbers = java.text.NumberFormat.getIntegerInstance(I18n.locale());
        return value.substring(0, cut) + "\n\n" + I18n.t("QueryConsole.results-shortened",
                numbers.format(cut), numbers.format(value.length()));
    }

    /** The whole results text: what Copy and Save take, also when the area shows a shortened one. */
    private String fullResultsText() {
        if (fullResult != null) {
            return fullResult;
        }
        return resultsArea.getText() == null ? "" : resultsArea.getText();
    }

    /**
     * Replaces the results text and syntax-highlights it when it looks like XML
     * (first non-blank char {@code <}) or JSON ({@code '{'} / {@code '['} — e.g.
     * JSONPath results). Status/error messages stay unstyled. Very large results
     * are shown plain to keep the FX thread responsive.
     */
    private void setResultsText(String text) {
        String value = text == null ? "" : text;
        fullResult = null;
        if (value.length() > DISPLAY_LIMIT_CHARS) {
            fullResult = value;
            value = shortened(value);
        }
        resultsArea.replaceText(value);
        if (value.isEmpty() || value.length() > ResultHighlighter.HIGHLIGHT_LIMIT_CHARS) {
            return;
        }
        String trimmed = value.stripLeading();
        ResultHighlighter.highlight(resultsArea, value, trimmed.startsWith("<"),
                trimmed.startsWith("{") || trimmed.startsWith("["));
    }

    /**
     * Shows a failed run: the error view in place of the results text and a mark in the input until the
     * next edit; {@code null} (a successful run or a JSONPath error) shows the results text.
     */
    private void showRunError(QueryError error, QueryInputMarks marks) {
        errorView.show(error);
        resultsScroll.setVisible(error == null);
        resultsScroll.setManaged(error == null);
        if (error != null) {
            marks.showError(error);
        }
    }

    /** Puts the caret at the error and selects what it marks. */
    private void goToError(QueryError error) {
        if (error.hasDocumentPosition()) {
            // the document is not well-formed: the place to fix is in the document, not in the query
            editorHost.goToLine(error.documentLine(), error.documentColumn());
            return;
        }
        CodeArea input = isXQueryMode() ? xqueryArea : xpathField;
        int offset = error.offset();
        if (offset < 0 || !error.query().equals(input.getText())) {
            return;
        }
        int end = Math.min(input.getLength(), offset + Math.max(1, error.length()));
        input.selectRange(Math.min(offset, end), end);
        input.requestFollowCaret();
        input.requestFocus();
    }

    /** Applies a "Did you mean" correction to the query it was made for. */
    private void applySuggestion(QueryError.Suggestion suggestion) {
        CodeArea input = isXQueryMode() ? xqueryArea : xpathField;
        QueryError error = errorView.error();
        if (error == null || !error.query().equals(input.getText())) {
            return;
        }
        input.replaceText(suggestion.start(), suggestion.end(), suggestion.replacement());
        input.moveTo(suggestion.start() + suggestion.replacement().length());
        input.requestFocus();
    }

    /** "Ask AI to fix": the error goes to the assistant with the current query, which it refines. */
    private void askAiToFix(QueryError error) {
        boolean xquery = isXQueryMode();
        CodeArea input = xquery ? xqueryArea : xpathField;
        org.fxt.freexmltoolkit.controls.shell.editor.ai.AiActions.askQuery(editorHost,
                I18n.t("QueryErrorView.ask.question", error.format()), xquery, input.getText(), input::getText,
                expression -> setText(input, expression));
    }

    /** Shows the check's first finding (or a run's information) under the input. */
    private void showCheck(QueryInputMarks.Status status) {
        boolean shown = status != null && status.severity() != QueryInputMarks.Severity.NONE;
        checkLabel.setVisible(shown);
        checkLabel.setManaged(shown);
        checkLabel.getStyleClass().removeAll("fxt-query-check-error", "fxt-query-check-warning", "fxt-query-check-info");
        if (!shown) {
            checkLabel.setText("");
            return;
        }
        checkLabel.setText(status.text());
        String icon = switch (status.severity()) {
            case ERROR -> "bi-x-octagon-fill";
            case WARNING -> "bi-exclamation-triangle";
            default -> "bi-info-circle";
        };
        checkLabel.getStyleClass().add("fxt-query-check-" + status.severity().name().toLowerCase(java.util.Locale.ROOT));
        IconifyIcon graphic = new IconifyIcon(icon);
        graphic.setIconSize(14);
        checkLabel.setGraphic(graphic);
    }

    /** The first 16 KB of the active document (enough for its root element), cached per revision. */
    private String documentHead() {
        String revision = editorHost.activeRevisionKey();
        if (!revision.equals(documentHeadRevision)) {
            // the root start tag only: never write pending grid edits into a large document for that (telemetry
            // 3.9.0: getActiveText here rewrote a 4-million-line text on the FX thread at every check, 10-18 s)
            documentHead = editorHost.getActiveTextHead(16_384).orElse(null);
            documentHeadRevision = revision;
        }
        return documentHead;
    }

    /** Test seam: the error view of the last failed run. */
    QueryErrorView errorView() {
        return errorView;
    }

    /** Test seam: the marks of the active mode's input. */
    QueryInputMarks activeMarks() {
        return isXQueryMode() ? xqueryMarks : xpathMarks;
    }

    /** Test seam: the XPath input. */
    ToggleButton defaultNsToggle() {
        return defaultNsToggle;
    }

    CodeArea xpathInput() {
        return xpathField;
    }

    /** Test seam: the line under the input. */
    Label checkLabel() {
        return checkLabel;
    }

    // ---------------------------------------------------------------------
    // Snippet save/load (XPath + XQuery), backed by FavoritesService.
    // ---------------------------------------------------------------------

    /** Whether the XQuery mode is currently active (otherwise XPath). */
    private boolean isXQueryMode() {
        return xqueryToggle.isSelected();
    }

    /** The current mode's expression text (XPath field or XQuery area). */
    private String currentExpression() {
        return isXQueryMode() ? xqueryArea.getText() : xpathField.getText();
    }

    /**
     * Prompts for a name and saves the current mode's expression via
     * {@link FavoritesService} (XPath snippets as {@code .xpath}, XQuery as
     * {@code .xquery}). Blank expressions are rejected with a hint in the results
     * pane and no prompt.
     */
    @FXML
    public void saveSnippet() {
        String expression = currentExpression();
        if (expression == null || expression.isBlank()) {
            setResultsText(I18n.t("QueryConsole.enter-query"));
            return;
        }
        TextInputDialog dialog = DialogHelper.createTextInputDialog("");
        dialog.setTitle(I18n.t("QueryConsole.save-snippet"));
        dialog.setHeaderText(dialog.getTitle());
        dialog.setContentText(I18n.t("QueryConsole.snippet-name"));
        dialog.showAndWait().ifPresent(name -> {
            if (name.isBlank()) {
                return;
            }
            saveSnippetForTest(name.trim());
        });
    }

    /**
     * Saves the current mode's expression under {@code name} (no prompt), used by
     * {@link #saveSnippet()} and tests. XPath mode persists an {@code .xpath}
     * snippet; XQuery mode persists an {@code .xquery} snippet.
     *
     * @param name the snippet name (without extension)
     * @return the saved file, or {@code null} when the save failed
     */
    File saveSnippetForTest(String name) {
        FavoritesService favorites = FavoritesService.getInstance();
        File saved = isXQueryMode()
                ? favorites.saveXQueryQuery(name, xqueryArea.getText())
                : favorites.saveXPathQuery(name, xpathField.getText());
        setResultsText(saved != null ? I18n.t("QueryConsole.snippet-saved", saved.getName())
                : I18n.t("QueryConsole.snippet-save-failed"));
        return saved;
    }

    /** Asks for confirmation, then deletes the snippet file. */
    private void deleteSnippet(File file, boolean xquery) {
        if (DialogHelper.showConfirmation(I18n.t("QueryConsole.delete-snippet"),
                I18n.t("QueryConsole.delete-snippet-2", snippetDisplayName(file, xquery)),
                I18n.t("QueryConsole.the-file-will-be-deleted", file.getName()))) {
            deleteSnippetForTest(file);
        }
    }

    /**
     * Deletes {@code file} via {@link FavoritesService} (no prompt), used by the
     * menu and tests.
     *
     * @param file the snippet file to delete
     * @return whether the file was deleted
     */
    boolean deleteSnippetForTest(File file) {
        boolean deleted = FavoritesService.getInstance().deleteQuery(file);
        setResultsText(deleted ? I18n.t("QueryConsole.snippet-deleted", file.getName())
                : I18n.t("QueryConsole.snippet-delete-failed", file.getName()));
        return deleted;
    }

    /** Prompts for a new name (prefilled with the current one) and renames the snippet file. */
    private void renameSnippet(File file, boolean xquery) {
        TextInputDialog dialog = DialogHelper.createTextInputDialog(snippetDisplayName(file, xquery));
        dialog.setTitle(I18n.t("QueryConsole.rename-snippet"));
        dialog.setHeaderText(dialog.getTitle());
        dialog.setContentText(I18n.t("QueryConsole.new-name"));
        dialog.showAndWait().ifPresent(name -> {
            if (!name.isBlank()) {
                renameSnippetForTest(file, name.trim());
            }
        });
    }

    /**
     * Renames the snippet (no prompt), rejecting a collision with an existing
     * snippet. Used by the menu and tests.
     *
     * @param file    the snippet file to rename
     * @param newName the new name (without extension; sanitized like a save)
     * @return the renamed file, or {@code null} when rejected or failed
     */
    File renameSnippetForTest(File file, String newName) {
        String extension = file.getName().toLowerCase().endsWith(".xquery") ? ".xquery" : ".xpath";
        File target = new File(file.getParentFile(),
                FavoritesService.sanitizeQueryFileName(newName, extension));
        if (target.exists() && !target.equals(file)) {
            setResultsText(I18n.t("QueryConsole.snippet-exists", target.getName()));
            return null;
        }
        File renamed = FavoritesService.getInstance().renameQuery(file, newName);
        setResultsText(renamed != null ? I18n.t("QueryConsole.snippet-renamed", renamed.getName())
                : I18n.t("QueryConsole.snippet-rename-failed", file.getName()));
        return renamed;
    }

    /** Asks for confirmation, then overwrites the snippet with the matching input's text. */
    private void overwriteSnippet(File file, boolean xquery) {
        String expression = xquery ? xqueryArea.getText() : xpathField.getText();
        if (expression == null || expression.isBlank()) {
            setResultsText(I18n.t("QueryConsole.input-empty", xquery ? "XQuery" : "XPath"));
            return;
        }
        if (DialogHelper.showConfirmation(I18n.t("QueryConsole.overwrite-snippet"),
                I18n.t("QueryConsole.overwrite-snippet-2", snippetDisplayName(file, xquery)),
                I18n.t("QueryConsole.the-saved-will-be-replaced", (xquery ? "XQuery" : "XPath")))) {
            overwriteSnippetForTest(file, xquery);
        }
    }

    /**
     * Overwrites {@code file} with the current text of the input matching the
     * snippet's kind — not the currently visible mode, so an .xpath snippet can
     * never be overwritten with XQuery text (no prompt). Used by the menu and tests.
     *
     * @param file   the snippet file to overwrite
     * @param xquery whether the snippet is an XQuery (otherwise XPath)
     * @return the saved file, or {@code null} when the input is blank or the save failed
     */
    File overwriteSnippetForTest(File file, boolean xquery) {
        String expression = xquery ? xqueryArea.getText() : xpathField.getText();
        if (expression == null || expression.isBlank()) {
            setResultsText(I18n.t("QueryConsole.input-empty", xquery ? "XQuery" : "XPath"));
            return null;
        }
        String name = snippetDisplayName(file, xquery);
        FavoritesService favorites = FavoritesService.getInstance();
        File saved = xquery ? favorites.saveXQueryQuery(name, expression)
                : favorites.saveXPathQuery(name, expression);
        setResultsText(saved != null ? I18n.t("QueryConsole.snippet-overwritten", saved.getName())
                : I18n.t("QueryConsole.snippet-overwrite-failed"));
        return saved;
    }

    /**
     * Rebuilds the snippets menu from both XPath and XQuery saved queries, plus a
     * grouped FundsXML section sourced from the {@link XPathSnippetRepository}
     * (snippets tagged {@code fundsxml}, seeded from the FundsXML content cache).
     * Each item is labelled with its name and prefixed with its kind
     * ("XPath" / "XQuery"). A disabled placeholder is shown when nothing is
     * available from either source.
     */
    private void refreshSnippetsMenu() {
        snippetsMenu.getItems().clear();
        List<File> xpathFiles = FavoritesService.getInstance().getSavedXPathQueries();
        List<File> xqueryFiles = FavoritesService.getInstance().getSavedXQueryQueries();
        List<XPathSnippet> fundsXmlSnippets = XPathSnippetRepository.getInstance()
                .getSnippetsByTag(FundsXmlPostDownloadRegistrar.SNIPPET_TAG);

        if (xpathFiles.isEmpty() && xqueryFiles.isEmpty() && fundsXmlSnippets.isEmpty()) {
            MenuItem empty = new MenuItem(I18n.t("QueryConsole.no-saved-snippets"));
            empty.setDisable(true);
            snippetsMenu.getItems().add(empty);
            return;
        }

        for (File file : xpathFiles) {
            snippetsMenu.getItems().add(snippetItem(file, false));
        }
        for (File file : xqueryFiles) {
            snippetsMenu.getItems().add(snippetItem(file, true));
        }

        if (!fundsXmlSnippets.isEmpty()) {
            if (!xpathFiles.isEmpty() || !xqueryFiles.isEmpty()) {
                snippetsMenu.getItems().add(new SeparatorMenuItem());
            }
            MenuItem header = new MenuItem(I18n.t("QueryConsole.fundsxml"));
            header.setDisable(true);
            snippetsMenu.getItems().add(header);
            fundsXmlSnippets.stream()
                    .sorted(java.util.Comparator.comparing(XPathSnippet::getName,
                            String.CASE_INSENSITIVE_ORDER))
                    .forEach(snippet -> snippetsMenu.getItems().add(snippetItem(snippet)));
        }
    }

    /** Builds a submenu that loads a repository snippet (FundsXML section) or opens it in the editor. */
    private MenuItem snippetItem(XPathSnippet snippet) {
        boolean xquery = isXQueryType(snippet.getType());
        String label = (xquery ? "XQuery: " : "XPath: ") + snippet.getName();
        Menu menu = new Menu(label, snippetIcon(xquery));

        MenuItem load = new MenuItem(I18n.t("QueryConsole.load-into-console"), snippetIcon(xquery));
        load.setOnAction(e -> loadSnippet(snippet));

        // Repository snippets have no backing file — open the query text as an
        // untitled document of the matching type (query editor + Run button).
        MenuItem open = new MenuItem(I18n.t("QueryConsole.open-in-editor"), menuIcon("bi-pencil-square"));
        open.setOnAction(e -> {
            EditorFileType type = xquery ? EditorFileType.XQUERY : EditorFileType.XPATH;
            editorHost.openGeneratedDocument(
                    snippet.getQuery() == null ? "" : snippet.getQuery().strip(),
                    type, snippet.getName() + "." + type.primaryExtension());
        });

        menu.getItems().addAll(load, open);
        return menu;
    }

    /**
     * Loads a repository snippet into the matching input, switching the mode to
     * match the snippet kind — same behaviour as the file-based
     * {@link #loadSnippet(File, boolean)}.
     */
    void loadSnippet(XPathSnippet snippet) {
        String query = snippet.getQuery() == null ? "" : snippet.getQuery().strip();
        if (isXQueryType(snippet.getType())) {
            xqueryToggle.setSelected(true);
            updateMode();
            setText(xqueryArea, query);
        } else {
            xpathToggle.setSelected(true);
            updateMode();
            setText(xpathField, query);
        }
    }

    private static boolean isXQueryType(XPathSnippet.SnippetType type) {
        return type == XPathSnippet.SnippetType.XQUERY
                || type == XPathSnippet.SnippetType.XQUERY_MODULE
                || type == XPathSnippet.SnippetType.FLWOR;
    }

    /**
     * Builds a submenu that loads {@code file} into the console, opens it as an
     * editor tab, or manages it (overwrite / rename / delete).
     */
    private MenuItem snippetItem(File file, boolean xquery) {
        String label = (xquery ? "XQuery: " : "XPath: ") + snippetDisplayName(file, xquery);
        Menu menu = new Menu(label, snippetIcon(xquery));

        MenuItem load = new MenuItem(I18n.t("QueryConsole.load-into-console"), snippetIcon(xquery));
        load.setOnAction(e -> loadSnippet(file, xquery));

        MenuItem open = new MenuItem(I18n.t("QueryConsole.open-in-editor"), menuIcon("bi-pencil-square"));
        open.setOnAction(e -> editorHost.openFile(file));

        MenuItem overwrite = new MenuItem(I18n.t("QueryConsole.overwrite-with-current-query"), menuIcon("bi-save"));
        overwrite.setOnAction(e -> overwriteSnippet(file, xquery));

        MenuItem rename = new MenuItem(I18n.t("QueryConsole.rename"), menuIcon("bi-pencil"));
        rename.setOnAction(e -> renameSnippet(file, xquery));

        MenuItem delete = new MenuItem(I18n.t("QueryConsole.delete"), menuIcon("bi-trash"));
        delete.setOnAction(e -> deleteSnippet(file, xquery));

        menu.getItems().addAll(load, open, new SeparatorMenuItem(), overwrite, rename, delete);
        return menu;
    }

    /** The snippet's display name: the file name without its .xpath/.xquery extension. */
    private static String snippetDisplayName(File file, boolean xquery) {
        return file.getName().replaceFirst(xquery ? "\\.xquery$" : "\\.xpath$", "");
    }

    /** The per-kind snippet icon (XQuery / XPath), sized for menu items. */
    private static IconifyIcon snippetIcon(boolean xquery) {
        return menuIcon(xquery ? "bi-code-square" : "bi-slash-square");
    }

    private static IconifyIcon menuIcon(String literal) {
        IconifyIcon icon = new IconifyIcon(literal);
        icon.setIconSize(16);
        return icon;
    }

    /**
     * Loads {@code file}'s text into the matching input, switching the mode to
     * match the snippet kind. Mirrors {@link TransformPanel#loadQueryFromFile(File)}.
     *
     * @param file    the saved snippet file
     * @param xquery  {@code true} to load into XQuery mode, {@code false} for XPath
     * @return completes on the FX thread once the text is in the input (read on a worker thread)
     */
    java.util.concurrent.CompletableFuture<Boolean> loadSnippet(File file, boolean xquery) {
        return FileWork.run(null, () -> Files.readString(file.toPath(), StandardCharsets.UTF_8).strip(), content -> {
            if (xquery) {
                xqueryToggle.setSelected(true);
                updateMode();
                setText(xqueryArea, content);
            } else {
                xpathToggle.setSelected(true);
                updateMode();
                setText(xpathField, content);
            }
        }, e -> setResultsText(I18n.t("QueryConsole.snippet-load-failed", e.getMessage())));
    }

    // ---------------------------------------------------------------------
    // Test seams (package-private): minimal accessors so the TestFX test can
    // drive the console and read its state without exposing internals publicly.
    // ---------------------------------------------------------------------

    /** Test seam: sets the XPath expression (switches to XPath mode). */
    void setXPath(String expression) {
        xpathToggle.setSelected(true);
        updateMode();
        setText(xpathField, expression);
    }

    /** Test seam: sets the XQuery expression (switches to XQuery mode). */
    void setXQuery(String expression) {
        xqueryToggle.setSelected(true);
        updateMode();
        setText(xqueryArea, expression);
    }

    /** Replaces the entire text of a query {@link CodeArea} (null-safe). */
    private static void setText(CodeArea area, String text) {
        area.replaceText(text == null ? "" : text);
    }

    /** Test seam: whether the last XPath/XQuery result can be shown as a table. */
    boolean isTableAvailableForTest() {
        return !tableButton.isDisable();
    }

    /** Test seam: the labels of the Examples menu. */
    java.util.List<String> exampleNamesForTest() {
        return examplesMenu.getItems().stream().map(MenuItem::getText).toList();
    }

    /** Test seam: the XPath/JSONPath toggle text. */
    String pathModeLabelForTest() {
        return xpathToggle.getText();
    }

    /** Test seam: runs the current query (same as the Run button / Enter). */
    void runForTest() {
        run();
    }

    /** Test seam: shows {@code text} as the result of a run. */
    void showResultsForTest(String text) {
        setResultsText(text);
    }

    /** Test seam: the current results text. */
    String getResultsText() {
        return resultsArea.getText();
    }

    /** Test seam: the distinct highlight style classes currently applied to the results. */
    java.util.Set<String> resultsStyleClassesForTest() {
        java.util.Set<String> classes = new java.util.HashSet<>();
        for (org.fxmisc.richtext.model.StyleSpan<java.util.Collection<String>> span
                : resultsArea.getStyleSpans(0, resultsArea.getLength())) {
            classes.addAll(span.getStyle());
        }
        return classes;
    }

    /** Test seam: whether the Run button is currently disabled. */
    boolean isRunDisabledForTest() {
        return runButton != null && runButton.isDisable();
    }

    /** Test seam: whether XQuery mode is currently active. */
    boolean isXQueryModeForTest() {
        return isXQueryMode();
    }

    /** Test seam: the current XPath field text. */
    String getXPathTextForTest() {
        return xpathField.getText();
    }

    /** Test seam: the current XQuery area text. */
    String getXQueryTextForTest() {
        return xqueryArea.getText();
    }

    /** Test seam: rebuilds the snippets menu (as opening it would) and returns its items. */
    java.util.List<MenuItem> snippetsMenuItemsForTest() {
        refreshSnippetsMenu();
        return snippetsMenu.getItems();
    }

    /** Test seam: the XPath-mode IntelliSense engine (autocomplete). */
    XPathIntelliSenseEngine xpathIntelliSenseForTest() {
        return xpathIntelliSense;
    }

    /** Test seam: the XQuery-mode IntelliSense engine (autocomplete). */
    XPathIntelliSenseEngine xqueryIntelliSenseForTest() {
        return xqueryIntelliSense;
    }
}
