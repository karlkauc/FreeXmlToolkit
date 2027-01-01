package org.fxt.freexmltoolkit.controls.shell.editor;

import java.io.File;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;

import javafx.application.Platform;
import javafx.beans.binding.Bindings;
import javafx.scene.control.Tab;

import org.fxt.freexmltoolkit.controls.icons.IconifyIcon;
import org.fxt.freexmltoolkit.controls.shell.editor.EditorHost.BoundSchemaWatch;
import org.fxt.freexmltoolkit.controls.shell.editor.EditorHost.SchemaSource;
import org.fxt.freexmltoolkit.controls.shell.editor.EditorHost.SchemaStatus;
import org.fxt.freexmltoolkit.controls.v2.model.XsdNode;
import org.fxt.freexmltoolkit.controls.v2.xmleditor.serialization.XmlIndentDetector;
import org.fxt.freexmltoolkit.i18n.I18n;

/** A tab bound to one {@link OpenDocument}, its editor view, and Text/Tree/Graphic modes. */
final class EditorTab extends Tab {
    final OpenDocument document;
    final EditorView view;
    private final Runnable selectionCallback;
    /** Run when the tab creates its XML or JSON grid (the host's status bar follows the grid's figures). */
    Runnable onGridCreated;
    /** Opens the shell's type-editor tab for a named type (Graphic-view "Open in Type Editor"). */
    private final java.util.function.Consumer<String> openTypeEditorCallback;
    /** Navigates an XML-instance element to its XSD definition (Graphic/Tree "Go to Definition"). */
    private final java.util.function.Consumer<org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlNode> goToDefinitionCallback;
    /** Shared shell clipboard (passed in: EditorTab holds no reference to its host). */
    private final org.fxt.freexmltoolkit.controls.v2.editor.clipboard.XsdClipboard clipboard;
    private final javafx.scene.layout.StackPane contentStack = new javafx.scene.layout.StackPane();
    org.fxt.freexmltoolkit.controls.shell.schema.XsdTreeView treeView;
    org.fxt.freexmltoolkit.controls.v2.view.XsdGraphView xsdGraphView;

    /**
     * The type frame the Graphic view's selection lies in: such a node belongs to a named type and
     * is read-only in place (it is changed in the type's editor).
     *
     * @return the frame, or null when the selection can be edited here
     */
    org.fxt.freexmltoolkit.controls.v2.view.TypeFrame selectionTypeFrame() {
        return viewMode == ViewMode.GRAPHIC && xsdGraphView != null && currentSelection != null
                ? xsdGraphView.lockingFrameOfSelection() : null;
    }

    /**
     * The type frame that keeps content from being added under the Graphic view's selection: an
     * element whose content is a named type's frame adds new children to that type.
     *
     * @return the frame, or null when content can be added here
     */
    org.fxt.freexmltoolkit.controls.v2.view.TypeFrame selectionContentTypeFrame() {
        return viewMode == ViewMode.GRAPHIC && xsdGraphView != null && currentSelection != null
                ? xsdGraphView.contentLockingFrameOfSelection() : null;
    }
    org.fxt.freexmltoolkit.controls.jsoneditor.view.JsonTreeView jsonTreeView;
    org.fxt.freexmltoolkit.controls.shell.schema.XmlInstanceTreeView xmlInstanceTreeView;
    XmlGridView xmlGridView;
    JsonGridView jsonGridView;
    /** The Graphic view of a CSV document: the table over the text ({@link CsvGridView}). */
    CsvGridView csvGridView;
    /** Text revision the CSV grid shows, -1 = none yet. */
    private long csvGridRevision = -1;
    /** From this size on, the CSV grid reads the text off the FX thread. */
    static final int CSV_GRID_BACKGROUND_CHARS = 2_000_000;
    /** The Graphic view of a stylesheet as blocks, the other choice beside the grid. */
    XsltBlockView xsltBlockView;
    /** Whether the user wants the blocks in this tab; read from the settings when the Graphic view opens. */
    private boolean xsltBlocksChosen;
    /** Whether the Graphic view shown is the blocks, not the grid. */
    private boolean xsltBlocksShown;
    /** Text revision the blocks show, -1 = none yet. */
    private long xsltBlocksRevision = -1;
    /** The place to select once the blocks are there (scanned in the background). */
    private ViewAnchor pendingBlockAnchor;
    /** Larger stylesheets open in the grid: the limit of the live check. */
    static int xsltBlocksMaxChars = 2_000_000; // not final: tests lower it
    /** From this size on, the stylesheet is scanned off the FX thread. */
    static final int XSLT_BLOCKS_BACKGROUND_CHARS = 256 * 1024;
    /** Shows a line of the text in the Text view (set by the host). */
    java.util.function.IntConsumer goToLineCallback = line -> { };
    /** The XML a stylesheet is probably written for: its names are offered in expressions of the block view. */
    java.util.function.Supplier<String> transformInputXml = () -> "";
    /** The input a transformation of this stylesheet started now would have. */
    java.util.function.Supplier<java.util.Optional<XsltBlockValues.Input>> exampleInput = java.util.Optional::empty;
    Runnable chooseExampleInput = () -> { };
    /** The example values of the selected block changed. */
    Runnable examplesShownCallback = () -> { };
    /** Runs the stylesheet for the example values of its blocks; {@code null} until the blocks were shown. */
    XsltBlockValues xsltBlockValues;
    /** The read-only HTML Preview (a WebView, or a text fallback without javafx.scene.web). */
    private javafx.scene.Node htmlPreviewNode;
    /** The bar above the preview of a large HTML document ("open in the browser"), or {@code null}. */
    private javafx.scene.layout.HBox htmlPreviewHint;
    /**
     * From this size on, the HTML preview suggests the browser: WebView renders large reports slowly, and with
     * hardware rendering a page with thousands of styled elements can exhaust the graphics card's texture pool.
     */
    static final int LARGE_PREVIEW_CHARS = 1_000_000;
    private java.util.function.Consumer<String> htmlPreviewUpdater;
    /** Text the preview last rendered — skips redundant {@code loadContent} calls. */
    String lastPreviewedText;
    org.fxt.freexmltoolkit.controls.v2.editor.XsdEditorContext editorContext;
    XsdNode currentSelection;
    org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlNode currentXmlSelection;
    org.fxt.freexmltoolkit.controls.jsoneditor.model.JsonNode currentJsonSelection;
    ViewMode viewMode = ViewMode.TEXT;
    private boolean dirtyTrackingAttached;
    /** True while the file is being (re)read; the external-change check skips the tab. */
    boolean loading;
    /** The user chose to open this binary file as text: a reload does not ask again. */
    boolean binaryConfirmed;
    /** {@code meta.source} of the next {@code file_open} report ({@code os} for files from the system). */
    String openSource = org.fxt.freexmltoolkit.service.telemetry.UsageEvents.SOURCE_FILE;
    /** Writes in flight ({@link EditorFileSync#writeAsync}); the external-change check skips the tab meanwhile. */
    int saving;
    /** The last write started for this tab: the next one waits for it, so writes land in order. */
    CompletableFuture<?> pendingWrite = CompletableFuture.completedFuture(null);
    /** Editor text the current {@link #editorContext} was parsed from (P2: avoid needless re-parse). */
    String lastParsedText;
    /**
     * Counts the editor's text changes. The {@code last*Revision} fields record which revision a model
     * was parsed from, so "is the model current?" is a number comparison instead of building and
     * comparing the whole document text on every caret move.
     */
    long textRevision;
    /** The last validation result published for this document, kept across tab switches. */
    EditorHost.ValidationResult lastValidation;
    private long lastParsedRevision = -1;
    private long lastParsedXmlRevision = -1;
    private long lastParsedJsonRevision = -1;
    private long caretMapRevision = -1;
    /** Revision a background XSD/XML model parse is running for (-1 = none), and who waits for it. */
    private long pendingXsdParseRevision = -1;
    private java.util.List<Runnable> pendingXsdParseCallbacks;
    private long pendingXmlParseRevision = -1;
    private java.util.List<Runnable> pendingXmlParseCallbacks;
    /** Revision whose XSD parse failed: not retried until the text changes. */
    private long failedXsdParseRevision = -1;
    private long failedXmlParseRevision = -1;
    private long failedJsonParseRevision = -1;
    /** Whether the last model parse left out remote imports that were not in the schema cache. */
    boolean remoteImportsMissing;
    /** Host callback for remote imports that became available after a background download. */
    Runnable remoteImportsCallback;
    /** Host callback after a background parse installed a fresh model (FX thread). */
    Runnable modelInstalledCallback = () -> { };
    /** The files the current XSD model pulls in and their state when it read them. */
    java.util.Map<Path, DiskStamp> dependencyStamps = new java.util.LinkedHashMap<>();
    /** The content checksums of those files, to tell a touched file from a changed one. */
    java.util.Map<Path, Long> dependencyChecksums = new java.util.HashMap<>();
    /** For an XML document: the bound schema's files as its schema facts were read. */
    BoundSchemaWatch boundSchemaWatch;
    /** Host callback after a view switch that waited for a background parse has been applied. */
    Runnable viewModeAppliedCallback = () -> { };
    /** Shared XML-instance model+command context across Text/Tree/Grid (mirrors {@link #editorContext}). */
    org.fxt.freexmltoolkit.controls.v2.xmleditor.editor.XmlEditorContext xmlEditorContext;
    /** Shared JSON model+command context across Text/Tree/Grid (mirrors {@link #xmlEditorContext}). */
    org.fxt.freexmltoolkit.controls.jsoneditor.editor.JsonEditorContext jsonEditorContext;
    /** Parser message of the last failed JSON parse (shown by the grid placeholder). */
    private String lastJsonParseError;
    /** Coalesces bursts of model-change events into a single round-trip (P1). */
    private final javafx.animation.PauseTransition roundTripDebounce =
            new javafx.animation.PauseTransition(javafx.util.Duration.millis(150));
    /** Coalesces caret movement into a single Text-view caret&rarr;node resolution. */
    final javafx.animation.PauseTransition xmlCaretDebounce =
            new javafx.animation.PauseTransition(javafx.util.Duration.millis(120));

    /**
     * Typing pause after which a large document edited in the text is parsed again in the
     * background, so the Inspector follows the caret (see {@link #resolveCaretXmlNode()}).
     */
    final javafx.animation.PauseTransition largeXmlCaretParse =
            new javafx.animation.PauseTransition(javafx.util.Duration.millis(1500));
    /** Read on validation worker threads (schema reconcile) — hence volatile. */
    volatile File schemaFile;
    /** V2 model of {@link #schemaFile} for an XML tab (read-only cache; edits go to the XSD's tab). */
    org.fxt.freexmltoolkit.controls.v2.model.XsdSchema boundSchemaModel;
    /** Runs once after the async file load has put the text into the editor (background tabs). */
    Runnable afterLoad;
    /** How {@link #schemaFile} was bound; MANUAL bindings survive auto-redetection. */
    volatile SchemaRebindPolicy.SchemaBindingOrigin schemaOrigin =
            SchemaRebindPolicy.SchemaBindingOrigin.NONE;
    /**
     * Raw declared location the last auto-detection saw ({@code null} = none declared).
     * Recorded on failures too, so an unresolvable URL is not re-attempted on every
     * validation/debounce cycle — only when the declared value actually changes.
     */
    volatile String lastDetectedSchemaLocation;
    /**
     * Stand-in location of an unsaved generated document (e.g. a transform result: next to the
     * transform's input), against which relative schema locations resolve; {@code null} = none.
     * The document's own path, once saved, takes precedence ({@link EditorSchemaBinding#schemaPath}).
     */
    volatile java.nio.file.Path schemaBasePath;
    /** Written on the loader thread, read on the FX thread (tab switch) — hence volatile. */
    volatile SchemaStatus schemaStatus = SchemaStatus.NONE;
    /** How {@link #schemaFile} was resolved (declared/catalog/library/manual); status-bar detail. */
    volatile SchemaSource schemaSource = SchemaSource.NONE;
    /** Tooltip detail for {@link #schemaSource} — catalog target, or matched namespace/root element. */
    volatile String schemaSourceDetail;
    File schematronFile;
    /** Composes the debugger's and the quick-fix feature's gutter contributions. */
    final CompositeGutterFactory gutter = new CompositeGutterFactory();
    /**
     * Guards against CONCURRENT schema detections for this tab (open-time
     * detection vs. the Validation panel's redetect): the schema pipeline
     * (Xerces deferred DOM in XsdDocumentationService) is not thread-safe.
     */
    final java.util.concurrent.atomic.AtomicBoolean schemaDetecting =
            new java.util.concurrent.atomic.AtomicBoolean(false);
    /**
     * Set once the tab has been closed. Background schema work polls it so a detection that
     * is already running stops before its next stage and never applies its result to a tab
     * nobody can see - which would otherwise go on to parse the whole schema
     * ({@link EditorSchemaBinding#loadXmlSchemaProviderAsync}) for a discarded document.
     */
    final java.util.concurrent.atomic.AtomicBoolean closed =
            new java.util.concurrent.atomic.AtomicBoolean(false);
    /**
     * Generation of the schema binding, bumped on the FX thread by every entry point
     * that establishes newer truth (file open, redetect, manual bind, validation
     * reconcile). A queued validation task whose buffer snapshot has been superseded
     * observes a newer generation and must not rebind/clear — without this, a stale
     * task could revert a binding that a fresher detection just established.
     */
    final java.util.concurrent.atomic.AtomicLong schemaBindingGen =
            new java.util.concurrent.atomic.AtomicLong();
    /**
     * Counts explicit binds ({@link EditorSchemaBinding#bindSchemaToActiveDocument}). Unlike
     * {@link #schemaBindingGen}, validation reconciles do not bump it, so a bind whose schema
     * is still parsing is only superseded by a newer bind, never by a validation run.
     */
    final java.util.concurrent.atomic.AtomicLong schemaBindRequest =
            new java.util.concurrent.atomic.AtomicLong();
    /** XSD-derived, read-only schema info for XML-instance nodes (lazily built off-thread). */
    org.fxt.freexmltoolkit.controls.v2.xmleditor.schema.XmlSchemaProvider xmlSchemaProvider;
    /** Spinner overlay shown over the editor while the file is being read/schema-detected. */
    private final javafx.scene.layout.StackPane loadingOverlay = buildLoadingOverlay();
    /**
     * Delays showing {@link #loadingOverlay} until loading takes longer than this, so small
     * files that load near-instantly never flash the spinner.
     */
    private final javafx.animation.PauseTransition loadDelay =
            new javafx.animation.PauseTransition(javafx.util.Duration.millis(150));

    EditorTab(OpenDocument document, Runnable selectionCallback,
            org.fxt.freexmltoolkit.controls.v2.editor.clipboard.XsdClipboard clipboard,
            java.util.function.Consumer<String> openTypeEditorCallback,
            java.util.function.Consumer<org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlNode> goToDefinitionCallback) {
        this.document = document;
        this.selectionCallback = selectionCallback;
        this.clipboard = clipboard;
        this.openTypeEditorCallback = openTypeEditorCallback;
        this.goToDefinitionCallback = goToDefinitionCallback;
        this.view = EditorViews.create(document.getFileType());
        org.fxt.freexmltoolkit.controls.v2.editor.TextEdits.of(view.getCodeArea()).subscribe(change -> {
            textRevision++;
            // A text replaced from outside (reload from disk) wins over grid edits not yet written:
            // the model is re-parsed from it, never serialized over it.
            markXmlTextCurrent();
            markXsdTextCurrent();
            if (viewMode.isStructured() && !structuredRefreshQueued) {
                // edits of the text while Tree/Graphic shows (text edits of panel actions, quick fixes,
                // editor undo): rebuild the view once the change is complete
                structuredRefreshQueued = true;
                Platform.runLater(this::refreshStructuredFromText);
            }
        });
        contentStack.getChildren().add(view.getNode());
        // Overlay sits ABOVE contentStack (not inside it) so showOnly() — which toggles
        // visibility of every contentStack child — never touches the spinner.
        contentRoot = new javafx.scene.layout.StackPane(contentStack, loadingOverlay);
        // a frame around it: a bar about the document (LongLineBar) goes on top
        contentFrame = new javafx.scene.layout.BorderPane(contentRoot);
        setContent(contentFrame);
        loadDelay.setOnFinished(e -> {
            loadingOverlay.setVisible(true);
            loadingOverlay.setManaged(true);
        });
        textProperty().bind(Bindings.createStringBinding(
                () -> (document.isDirty() ? "● " : "") + document.getDisplayName(),
                document.dirtyProperty(), document.displayNameProperty()));
        roundTripDebounce.setOnFinished(e -> roundTripModelToText());
        largeXmlCaretParse.setOnFinished(e -> parseLargeXmlForCaret());
        xmlCaretDebounce.setOnFinished(e -> {
            if (document.getFileType().usesJsonSchema()) {
                resolveCaretJsonNode();
            } else if (document.getFileType() == EditorFileType.XSD) {
                resolveCaretXsdNode();
            } else {
                resolveCaretXmlNode();
            }
        });
        refreshIcon();
    }

    /** XSD-backed structured views (Tree/Graphic with the V2 model + commands). */
    boolean supportsStructuredViews() {
        return document.getFileType() == EditorFileType.XSD;
    }

    /**
     * Which view modes this document offers: every recognized type has a Tree
     * (XSD schema tree / JSON tree / XML-instance DOM tree); Graphic covers the
     * XSD diagram for schemas and the instance grid for XML-family instances.
     */
    boolean supportsView(ViewMode mode) {
        return switch (mode) {
            case TEXT -> true;
            case PREVIEW -> document.getFileType() == EditorFileType.HTML || markdown();
            case OVERVIEW -> document.getFileType() == EditorFileType.XSD;
            case TREE -> switch (document.getFileType()) {
                // Query documents are not XML — the DOM tree view cannot parse them.
                // HTML output is often not well-formed XML (unclosed <br>, &nbsp;) either.
                case OTHER, XQUERY, XPATH, HTML -> false;
                default -> true;
            };
            case GRAPHIC -> document.isCsv() || switch (document.getFileType()) {
                case XSD, XML, XSLT, SCHEMATRON, JSON, YAML -> true;
                default -> false;
            };
        };
    }

    /**
     * Length of the line that made this document open in the Tree view ({@link LongLines}), 0 when none. A switch
     * to the Text view checks it again (the text may have been formatted meanwhile).
     */
    int longLineLength;
    /** Told the longest line when a switch to the Text view was refused because the line is too long. */
    java.util.function.IntConsumer onLongLineRefused;

    /** @return whether the Text view must not be shown: a line is longer than {@link LongLines#TEXT_VIEW_LIMIT} */
    private boolean textViewRefused() {
        var area = view.getCodeArea();
        int longest = 0;
        for (int i = 0, n = area.getParagraphs().size(); i < n; i++) {
            longest = Math.max(longest, area.getParagraphLength(i));
        }
        longLineLength = longest >= LongLines.THRESHOLD ? longest : 0;
        if (LongLines.textViewAllowed(longest)) {
            return false;
        }
        if (onLongLineRefused != null) {
            onLongLineRefused.accept(longest);
        }
        return true;
    }

    /** The editor text as last copied, softly held: the GC may drop it when memory runs short. */
    private java.lang.ref.SoftReference<String> viewTextCache;
    private long viewTextCacheRevision = -1;

    /**
     * @return the editor's text, copied once per text revision: the Inspector reads it several times per
     *         refresh, and every copy of a 150 MB document took a second on the FX thread
     */
    String viewText() {
        String text = viewTextCache != null && viewTextCacheRevision == textRevision ? viewTextCache.get() : null;
        if (text == null || text.length() != view.getCodeArea().getLength()) {
            text = view.getText();
            viewTextCache = new java.lang.ref.SoftReference<>(text);
            viewTextCacheRevision = textRevision;
        }
        return text;
    }

    /** The longest line measured when the file was read, and the text revision it belongs to (telemetry). */
    int loadedLongestLine = -1;
    long loadedLongestRevision = -1;

    /** Why the last parse of the XML model failed, or null (shown by the Graphic view instead of "no content"). */
    String lastXmlParseError;

    void setViewMode(ViewMode mode) {
        if (mode == ViewMode.TEXT && viewMode != null && viewMode != ViewMode.TEXT && longLineLength > 0
                && textViewRefused()) {
            return; // laying out a multi-MB line hangs the window: the bar offers Format and the viewer instead
        }
        // Persist any pending (debounced) graphical edit before switching, so the
        // text we read below — and the new view — see the latest model state. Deferred
        // grid edits of a large document stay deferred for structured views (the model is
        // current) and are written back off the FX thread when the text is shown.
        flushPendingDiagramRoundTrip();
        if (xmlTextBehindModel && (supportsView(mode) ? mode : ViewMode.TEXT) == ViewMode.TEXT) {
            writeBackXmlModelAsync();
        }
        if (xsdWriteBackRunning && (supportsView(mode) ? mode : ViewMode.TEXT) == ViewMode.TEXT) {
            lockTextUntilWrittenBack();
        }
        ViewMode target = supportsView(mode) ? mode : ViewMode.TEXT;
        if (target == ViewMode.GRAPHIC && viewMode != ViewMode.GRAPHIC) {
            xsltBlocksChosen = XsltGraphicPreferences.blocksChosen();
        }
        boolean blocks = target == ViewMode.GRAPHIC && xsltBlocksWanted();
        if (blocks && xmlTextBehindModel) {
            writeBackXmlModelAsync(); // the blocks read the text; it triggers a refresh when written
        }
        pendingViewMode = null;
        if (needsBackgroundParse(target)) {
            // A large document whose model is stale: parse it off the FX thread (parsing multi-MB
            // documents here froze the UI for seconds) and finish the switch once the model is there.
            // The loading overlay shows meanwhile; a newer switch request supersedes this one.
            pendingViewMode = target;
            beginLoading();
            Runnable finish = () -> {
                endLoading();
                if (pendingViewMode == target && !isAbandoned(this)) {
                    pendingViewMode = null;
                    setViewMode(target);
                    viewModeAppliedCallback.run();
                }
            };
            switch (document.getFileType()) {
                case XSD -> ensureModelParsedAsync(finish);
                case JSON, YAML -> ensureJsonModelParsedAsync(finish);
                default -> ensureXmlModelParsedAsync(finish);
            }
            return;
        }
        // Where the user is working in the view they leave: the new view continues there.
        ViewAnchor anchor = target != viewMode || blocks != xsltBlocksShown ? captureAnchor() : null;
        view.setLinkedNodeLines(-1, -1);
        showViewMode(target);
        if (anchor != null && viewMode == target) {
            restoreAnchor(anchor);
        }
    }

    /** Shows {@code target} (supported, its model current); the selection starts empty. */
    private void showViewMode(ViewMode target) {
        this.viewMode = target;
        this.currentSelection = null;
        this.currentXmlSelection = null;
        this.currentJsonSelection = null;
        this.xsltBlocksShown = target == ViewMode.GRAPHIC && xsltBlocksWanted();
        this.pendingBlockAnchor = null;
        if (target == ViewMode.TEXT) {
            showOnly(view.getNode());
            // The Tree/Graphic selection was just dropped: map the caret again, so the inspector
            // shows the node at the caret instead of nothing until the caret moves.
            xmlCaretDebounce.playFromStart();
            return;
        }
        // HTML renders read-only in a WebView; editing happens in Text mode.
        if (target == ViewMode.PREVIEW) {
            ensureHtmlPreview();
            refreshHtmlPreview();
            showOnly(htmlPreviewNode);
            return;
        }
        // CSV: the table over the text; edits go into the text, so the editor's undo covers them
        if (document.isCsv()) {
            ensureCsvGrid();
            refreshCsvGrid();
            showOnly(csvGridView);
            return;
        }
        // XSLT as blocks: a projection of the text; the caret stands for the selected block
        if (xsltBlocksShown) {
            ensureXsltBlocks();
            refreshXsltBlocks();
            showOnly(xsltBlockView);
            xmlCaretDebounce.playFromStart();
            return;
        }
        // JSON and YAML: Tree and Graphic share ONE JsonEditorContext (model + undo history),
        // exactly like the XML instance views below.
        if (usesJsonModel()) {
            ensureJsonModelParsed();
            if (target == ViewMode.GRAPHIC) {
                ensureJsonGrid();
                jsonGridView.setYaml(document.getFileType() == EditorFileType.YAML);
                if (jsonEditorContext != null) {
                    jsonGridView.setContext(jsonEditorContext);
                } else if (lastJsonParseError != null) {
                    jsonGridView.showParseError(lastJsonParseError);
                } else {
                    jsonGridView.setContext(null);
                }
                showOnly(jsonGridView);
            } else {
                ensureJsonTree();
                jsonTreeView.setContext(jsonEditorContext);
                showOnly(jsonTreeView);
            }
            return;
        }
        // For XML-family instances, Graphic is the editable grid
        // over the shared context (the XSD diagram below covers schemas).
        if (target == ViewMode.GRAPHIC && document.getFileType() != EditorFileType.XSD) {
            ensureXmlGrid();
            if (xmlGridView.getGraphicSwitch() != null) {
                xmlGridView.getGraphicSwitch().setTooLarge(view.getCodeArea().getLength() > xsltBlocksMaxChars);
            }
            ensureXmlModelParsed();
            if (xmlEditorContext == null && lastXmlParseError != null) {
                xmlGridView.showParseError(lastXmlParseError); // not "no content": say why
            } else {
                xmlGridView.setContext(xmlEditorContext);
            }
            showOnly(xmlGridView);
            return;
        }
        // XML instances (incl. XSLT/Schematron) get a selectable Tree over the shared model.
        if (document.getFileType() != EditorFileType.XSD) {
            ensureXmlInstanceTree();
            ensureXmlModelParsed();
            xmlInstanceTreeView.setModel(xmlEditorContext);
            showOnly(xmlInstanceTreeView);
            return;
        }
        // XSD structured views share one model+context across Tree/Graphic; it is
        // (re)parsed only when missing or when the text changed since the last parse
        // (P2), so undo history survives switching modes — even via a Text detour.
        ensureModelParsed();
        switch (target) {
            case TREE -> {
                ensureTree();
                renderStructured();
                showOnly(treeView);
            }
            case GRAPHIC -> {
                ensureCanvasGraphic();
                if (xsdGraphView != null) {
                    showOnly(xsdGraphView);
                } else {
                    // Model did not parse: fall back to Text.
                    viewMode = ViewMode.TEXT;
                    showOnly(view.getNode());
                }
            }
            case OVERVIEW -> {
                ensureOverview();
                if (schemaOverview != null && editorContext != null) {
                    showOnly(schemaOverview);
                } else {
                    // Model did not parse: fall back to Text.
                    viewMode = ViewMode.TEXT;
                    showOnly(view.getNode());
                }
            }
            default -> showOnly(view.getNode());
        }
    }

    /**
     * Where the user was working when leaving a view: the caret ({@code line} 1-based, {@code offset})
     * when leaving the Text view, otherwise the active model node as a child-index {@code path} from
     * the root (XML: child elements; XSD: structural children; JSON: members and items) plus the
     * attribute an XML grid row stood for. A path, not the node, so it also finds the node in a
     * model parsed again in between.
     */
    record ViewAnchor(int line, int offset, java.util.List<Integer> path, String attribute) {
        static ViewAnchor caret(int line, int offset) {
            return new ViewAnchor(line, offset, null, null);
        }

        static ViewAnchor node(java.util.List<Integer> path, String attribute) {
            return path == null ? null : new ViewAnchor(-1, -1, path, attribute);
        }
    }

    /** The anchor of the current view, or {@code null} when it has none to hand over. */
    ViewAnchor captureAnchor() {
        EditorFileType type = document.getFileType();
        if (viewMode == ViewMode.TEXT) {
            var area = view.getCodeArea();
            // A caret still at the very start marks no place (a freshly opened document).
            return area.getCaretPosition() == 0 ? null
                    : ViewAnchor.caret(area.getCurrentParagraph() + 1, area.getCaretPosition());
        }
        if (!viewMode.isStructured()) {
            return null;
        }
        if (document.isCsv()) {
            int offset = csvGridView == null ? -1 : csvGridView.focusedOffset();
            return offset < 0 ? null : ViewAnchor.caret(-1, offset);
        }
        if (xsltBlocksShown) {
            var block = xsltBlockView == null ? null : xsltBlockView.selectedBlock();
            if (block == null) {
                return null;
            }
            return block.isElement() ? ViewAnchor.node(xsltBlockView.tree().indexPath(block), null)
                    : ViewAnchor.caret(block.line(), block.content().start());
        }
        if (type == EditorFileType.XSD) {
            return ViewAnchor.node(xsdModelIndexPath(currentSelection), null);
        }
        if (usesJsonModel()) {
            return ViewAnchor.node(
                    org.fxt.freexmltoolkit.controls.jsoneditor.model.JsonTextLocator.pathOf(currentJsonSelection), null);
        }
        org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlNode node = currentXmlSelection;
        String attribute = null;
        if (node instanceof org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlAttribute a) {
            attribute = a.getName();
        }
        while (node != null && !(node instanceof org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlElement)) {
            node = node.getParent(); // an attribute, text or comment stands for its element
        }
        if (!(node instanceof org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlElement element)) {
            return null;
        }
        var root = element;
        while (root.getParent() instanceof org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlElement pe) {
            root = pe;
        }
        return ViewAnchor.node(indexPath(root, element), attribute);
    }

    /**
     * Continues in the view just shown where the previous one was: a structured view selects the
     * node at the old caret (or the old view's node), expanding the way to it; the Text view puts
     * the caret on the old view's node and tints its lines. Asynchronous where a model or line map
     * has to be parsed first; dropped when the view changed again meanwhile.
     */
    void restoreAnchor(ViewAnchor anchor) {
        if (anchor == null) {
            return;
        }
        if (viewMode == ViewMode.TEXT) {
            if (anchor.path() != null) {
                revealPathInText(anchor.path());
            } else if (anchor.line() < 0 && anchor.offset() >= 0 && document.isCsv()) {
                var area = view.getCodeArea();
                area.moveTo(Math.min(anchor.offset(), area.getLength()));
                area.requestFollowCaret();
            }
            return;
        }
        if (!viewMode.isStructured()) {
            return;
        }
        if (document.isCsv()) {
            if (csvGridView != null && anchor.offset() >= 0) {
                csvGridView.revealOffset(anchor.offset());
            }
            return;
        }
        if (xsltBlocksShown) {
            pendingBlockAnchor = anchor;
            revealPendingBlock();
            return;
        }
        ViewMode mode = viewMode;
        EditorFileType type = document.getFileType();
        if (usesJsonModel()) {
            if (anchor.path() != null) {
                revealJsonNode(org.fxt.freexmltoolkit.controls.jsoneditor.model.JsonTextLocator.nodeAt(
                        jsonEditorContext != null ? jsonEditorContext.getDocument() : null, anchor.path()));
            } else {
                revealJsonOffset(anchor.offset());
            }
            return;
        }
        if (anchor.path() == null) {
            revealLine(anchor.line(), null, false);
            return;
        }
        if (type == EditorFileType.XSD) {
            XsdNode node = editorContext != null ? navigateXsd(editorContext.getSchema(), anchor.path()) : null;
            if (node != null && !(node instanceof org.fxt.freexmltoolkit.controls.v2.model.XsdSchema)) {
                revealXsdNode(node);
            }
            return;
        }
        if (!type.isXmlFamily() || xmlEditorContext == null || xmlEditorContext.getDocument() == null
                || viewMode != mode) {
            return;
        }
        revealXmlElement(navigate(xmlEditorContext.getDocument().getRootElement(), anchor.path()),
                anchor.attribute());
    }

    /** Selects a model element in the XML Tree or grid, opening the way to it. */
    private void revealXmlElement(org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlElement element,
                                  String attribute) {
        if (element == null) {
            return;
        }
        if (xsltBlocksShown) {
            var root = element;
            while (root.getParent() instanceof org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlElement parent) {
                root = parent;
            }
            pendingBlockAnchor = ViewAnchor.node(indexPath(root, element), null);
            revealPendingBlock();
            return;
        }
        if (viewMode == ViewMode.TREE && xmlInstanceTreeView != null) {
            xmlInstanceTreeView.selectNode(element);
        } else if (viewMode == ViewMode.GRAPHIC && xmlGridView != null && xmlGridView.getCanvasView() != null) {
            xmlGridView.getCanvasView().revealProblem(element, attribute);
        } else {
            return;
        }
        currentXmlSelection = element;
        selectionCallback.run();
    }

    /**
     * Selects an element of this XML document in the current view: Tree and Graphic select the
     * node, the Text view puts the caret on its start tag (the caret then selects it).
     */
    void selectXmlElement(org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlElement element) {
        if (element == null) {
            return;
        }
        if (viewMode == ViewMode.TREE || viewMode == ViewMode.GRAPHIC) {
            revealXmlElement(element, null);
            return;
        }
        var root = element;
        while (root.getParent() instanceof org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlElement parent) {
            root = parent;
        }
        java.util.List<Integer> path = indexPath(root, element);
        if (path != null) {
            revealPathInText(path);
        }
    }

    /** Local names the XSD model does not count as structural children (see {@link #xsdModelIndexPath}). */
    private static final java.util.function.Predicate<String> XSD_TEXT_SKIP =
            n -> "annotation".equals(n) || "documentation".equals(n) || "appinfo".equals(n);

    /**
     * Selects an XSD model node in the current view (the Inspector's ancestor path): Tree, Graphic
     * and Overview select it, the Text view puts the caret on its start tag.
     */
    void selectXsdNode(XsdNode node) {
        if (node == null) {
            return;
        }
        if (viewMode == ViewMode.TREE || viewMode == ViewMode.GRAPHIC || viewMode == ViewMode.OVERVIEW) {
            revealXsdNode(node);
            return;
        }
        java.util.List<Integer> path = node instanceof org.fxt.freexmltoolkit.controls.v2.model.XsdSchema
                ? java.util.List.of() : xsdModelIndexPath(node);
        if (path != null) {
            revealPathInText(path);
        }
    }

    /**
     * @return the first and last line (1-based) of the whole element (start tag to end tag) in the
     * current text, or {@code null} when it is not found there
     */
    int[] xmlElementLines(org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlElement element) {
        String text = view.getText();
        if (element == null || text == null || text.length() > TEXT_RANGE_SCAN_LIMIT) {
            return null;
        }
        var root = element;
        while (root.getParent() instanceof org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlElement parent) {
            root = parent;
        }
        java.util.List<Integer> path = indexPath(root, element);
        var range = path == null ? java.util.Optional.<org.fxt.freexmltoolkit.controls.shared.utilities.XmlElementAtCaret.Range>empty()
                : org.fxt.freexmltoolkit.controls.shared.utilities.XmlElementAtCaret.rangeOf(text, path, null);
        return range.map(r -> new int[]{lineAt(text, r.start()), lineAt(text, Math.max(r.start(), r.end() - 1))}).orElse(null);
    }

    /**
     * @return the first and last line (1-based) of the element's start tag in the current text, or
     * {@code null} when it is not found there (the text too large, or behind the model)
     */
    int[] xmlElementStartTagLines(org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlElement element) {
        String text = view.getText();
        if (element == null || text == null || text.length() > TEXT_RANGE_SCAN_LIMIT) {
            return null;
        }
        var root = element;
        while (root.getParent() instanceof org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlElement parent) {
            root = parent;
        }
        java.util.List<Integer> path = indexPath(root, element);
        var range = path == null ? java.util.Optional.<org.fxt.freexmltoolkit.controls.shared.utilities.XmlElementAtCaret.Range>empty()
                : org.fxt.freexmltoolkit.controls.shared.utilities.XmlElementAtCaret.rangeOf(text, path, null);
        if (range.isEmpty()) {
            return null;
        }
        return new int[]{lineAt(text, range.get().start()), lineAt(text, Math.max(range.get().start(), range.get().startTagEnd()))};
    }

    /**
     * @return the first and last line (1-based) of the node's start tag in the current text, or
     * {@code null} when the node is not in this schema's own text (included, or the text too large)
     */
    int[] xsdNodeStartTagLines(XsdNode node) {
        String text = xsdTextBehindModel ? null : view.getText(); // behind: the model's places are not the text's
        if (node == null || text == null || text.length() > TEXT_RANGE_SCAN_LIMIT) {
            return null;
        }
        java.util.List<Integer> path = node instanceof org.fxt.freexmltoolkit.controls.v2.model.XsdSchema
                ? java.util.List.of() : xsdModelIndexPath(node);
        if (path == null) {
            return null;
        }
        var range = org.fxt.freexmltoolkit.controls.shared.utilities.XmlElementAtCaret.rangeOf(text, path, XSD_TEXT_SKIP);
        if (range.isEmpty()) {
            return null;
        }
        return new int[]{lineAt(text, range.get().start()), lineAt(text, Math.max(range.get().start(), range.get().startTagEnd() - 1))};
    }

    private static int lineAt(String text, int offset) {
        int line = 1;
        for (int i = 0; i < offset && i < text.length(); i++) {
            if (text.charAt(i) == '\n') {
                line++;
            }
        }
        return line;
    }

    /** Selects the JSON node at a text offset in the Tree or grid (JSON counterpart of {@link #revealLine}). */
    private void revealJsonOffset(int offset) {
        ensureJsonModelParsedAsync(() -> {
            if (jsonEditorContext == null || !viewMode.isStructured() || currentJsonSelection != null) {
                return; // no model, another view, or the user chose a node meanwhile
            }
            // finding the value means reading the whole text (a YAML parse): on a worker, not the FX thread
            long revision = textRevision;
            var snapshot = view.getCodeArea().getContent().snapshot();
            boolean yaml = document.getFileType() == EditorFileType.YAML;
            org.fxt.freexmltoolkit.FxtGui.executorService.submit(() -> {
                java.util.List<Integer> path = textPathAt(snapshot.getText(), offset, yaml);
                Platform.runLater(() -> {
                    if (isAbandoned(this) || textRevision != revision || jsonEditorContext == null
                            || jsonEditorContext.getDocument() == null || !viewMode.isStructured()
                            || currentJsonSelection != null) {
                        return;
                    }
                    revealJsonNode(path == null ? null : org.fxt.freexmltoolkit.controls.jsoneditor.model.JsonTextLocator
                            .nodeAt(jsonEditorContext.getDocument(), path));
                });
            });
        });
    }

    /** @return the child-index path of the JSON / YAML value at a text offset, or null */
    private static java.util.List<Integer> textPathAt(String text, int offset, boolean yaml) {
        if (yaml) {
            var parsed = org.fxt.freexmltoolkit.service.yaml.YamlDocument.parse(text);
            var segments = parsed.pathAt(offset);
            return segments == null ? null : parsed.indexesOf(segments);
        }
        var span = org.fxt.freexmltoolkit.controls.jsoneditor.model.JsonTextLocator.scan(text);
        return org.fxt.freexmltoolkit.controls.jsoneditor.model.JsonTextLocator.pathAt(span, offset);
    }

    /**
     * From this size on a YAML text is searched on a worker: finding a value means parsing the whole text (0.5 s per
     * MB; a JSON or XML text of 8 MB is scanned in 40 ms).
     */
    static final int YAML_BACKGROUND_SCAN = 64 * 1024;

    private boolean scansInBackground() {
        return document.getFileType() == EditorFileType.YAML && view.getCodeArea().getLength() >= YAML_BACKGROUND_SCAN;
    }

    /** @return the model node of the JSON / YAML value at a path of the text (the shared model must be current) */
    private org.fxt.freexmltoolkit.controls.jsoneditor.model.JsonNode jsonNodeAt(java.util.List<Integer> path) {
        return path == null || jsonEditorContext == null || jsonEditorContext.getDocument() == null ? null
                : org.fxt.freexmltoolkit.controls.jsoneditor.model.JsonTextLocator.nodeAt(jsonEditorContext.getDocument(), path);
    }

    /**
     * Text view of a JSON / YAML document: the value at the caret becomes the selection, so the
     * Inspector shows and edits it (the shared model is parsed in the background once per text).
     * Large documents ({@link #TEXT_RANGE_SCAN_LIMIT}) and malformed text select nothing.
     */
    void resolveCaretJsonNode() {
        if (viewMode != ViewMode.TEXT || !document.getFileType().usesJsonSchema()) {
            return;
        }
        if (view.getCodeArea().getLength() > TEXT_RANGE_SCAN_LIMIT) {
            if (currentJsonSelection != null) {
                currentJsonSelection = null;
                selectionCallback.run();
            }
            return;
        }
        ensureJsonModelParsedAsync(() -> {
            if (viewMode != ViewMode.TEXT) {
                return;
            }
            int caret = view.getCodeArea().getCaretPosition();
            boolean yaml = document.getFileType() == EditorFileType.YAML;
            if (failedJsonParseRevision == textRevision || !scansInBackground()) {
                currentJsonSelection = failedJsonParseRevision == textRevision ? null
                        : jsonNodeAt(textPathAt(view.getText(), caret, yaml));
                selectionCallback.run();
                return;
            }
            long revision = textRevision;
            var snapshot = view.getCodeArea().getContent().snapshot();
            org.fxt.freexmltoolkit.FxtGui.executorService.submit(() -> {
                java.util.List<Integer> path = textPathAt(snapshot.getText(), caret, yaml);
                Platform.runLater(() -> {
                    if (isAbandoned(this) || viewMode != ViewMode.TEXT || textRevision != revision
                            || view.getCodeArea().getCaretPosition() != caret) {
                        return; // the caret moved on: its own search answers
                    }
                    currentJsonSelection = jsonNodeAt(path);
                    selectionCallback.run();
                });
            });
        });
    }

    /**
     * Selects a JSON / YAML value in the current view (the Inspector's ancestor path): Tree and
     * Graphic select the node, the Text view puts the caret on it.
     */
    void selectJsonNode(org.fxt.freexmltoolkit.controls.jsoneditor.model.JsonNode node) {
        if (node == null) {
            return;
        }
        if (viewMode == ViewMode.TREE || viewMode == ViewMode.GRAPHIC) {
            revealJsonNode(node);
            return;
        }
        java.util.List<Integer> path = org.fxt.freexmltoolkit.controls.jsoneditor.model.JsonTextLocator.pathOf(node);
        if (path != null) {
            revealPathInText(path);
        }
    }

    /** @return the RFC 6901 pointer of a JSON value ({@code ""} = the root), as validation problems carry it */
    static String jsonPointer(org.fxt.freexmltoolkit.controls.jsoneditor.model.JsonNode node) {
        StringBuilder pointer = new StringBuilder();
        for (Object segment : org.fxt.freexmltoolkit.controls.jsoneditor.grid.JsonEntryHelperModel.instancePath(node)) {
            pointer.append('/').append(String.valueOf(segment).replace("~", "~0").replace("/", "~1"));
        }
        return pointer.toString();
    }

    /** Selects a JSON model node in the Tree or grid, opening the way to it. */
    private void revealJsonNode(org.fxt.freexmltoolkit.controls.jsoneditor.model.JsonNode node) {
        if (node == null) {
            return;
        }
        if (viewMode == ViewMode.TREE && jsonTreeView != null) {
            jsonTreeView.selectNode(node);
        } else if (viewMode == ViewMode.GRAPHIC && jsonGridView != null && jsonGridView.getCanvasView() != null) {
            jsonGridView.getCanvasView().revealProblem(node, null);
        } else {
            return;
        }
        currentJsonSelection = node;
        selectionCallback.run();
    }

    /** Above this size the Text view gets no element range for a handed-over node (one scan of the text). */
    private static final int TEXT_RANGE_SCAN_LIMIT = 8 * 1024 * 1024;

    /**
     * Puts the caret on the node at {@code path} in the current text and tints its lines. The text
     * is current here (pending diagram and grid edits were written back before the switch).
     */
    private void revealPathInText(java.util.List<Integer> path) {
        pendingTextReveal = null;
        EditorFileType type = document.getFileType();
        if (xsdTextBehindModel) {
            pendingTextReveal = path; // the write-back reveals it (xsdTextWritten)
            return;
        }
        if (view.getCodeArea().getLength() > TEXT_RANGE_SCAN_LIMIT) {
            if (type.isXmlFamily() && type != EditorFileType.XSD) {
                revealLargeXmlPath(path);
            }
            return;
        }
        if (scansInBackground()) {
            long revision = textRevision;
            var snapshot = view.getCodeArea().getContent().snapshot();
            org.fxt.freexmltoolkit.FxtGui.executorService.submit(() -> {
                int[] range = yamlRangeAt(snapshot.getText(), path);
                Platform.runLater(() -> {
                    if (range != null && !isAbandoned(this) && viewMode == ViewMode.TEXT && textRevision == revision) {
                        placeOnNode(range[0], range[1]);
                    }
                });
            });
            return;
        }
        String text = view.getText();
        if (text == null) {
            return;
        }
        int start;
        int end;
        if (type == EditorFileType.JSON) {
            var span = org.fxt.freexmltoolkit.controls.jsoneditor.model.JsonTextLocator.spanAt(
                    org.fxt.freexmltoolkit.controls.jsoneditor.model.JsonTextLocator.scan(text), path);
            if (span == null) {
                return;
            }
            start = span.start();
            end = span.end();
        } else if (type == EditorFileType.YAML) {
            int[] range = yamlRangeAt(text, path);
            if (range == null) {
                return;
            }
            start = range[0];
            end = range[1];
        } else if (type.isXmlFamily()) {
            java.util.function.Predicate<String> skip = type == EditorFileType.XSD
                    ? n -> "annotation".equals(n) || "documentation".equals(n) || "appinfo".equals(n)
                    : null;
            var range = org.fxt.freexmltoolkit.controls.shared.utilities.XmlElementAtCaret.rangeOf(text, path, skip);
            if (range.isEmpty()) {
                return;
            }
            start = range.get().start();
            end = range.get().end();
        } else {
            return;
        }
        placeOnNode(start, end);
    }

    /** @return start and end offset of the YAML value at a child-index path, or {@code null}; parses the text */
    private static int[] yamlRangeAt(String text, java.util.List<Integer> path) {
        var yaml = org.fxt.freexmltoolkit.service.yaml.YamlDocument.parse(text);
        var location = yaml.locationOf(java.util.Objects.requireNonNullElse(yaml.segmentsOf(path), java.util.List.of()));
        return location == null || path.isEmpty() ? null : new int[]{location.start(), location.valueEnd()};
    }

    /** Puts the caret on a node's start and tints its lines ({@code start}..{@code end} offsets). */
    private void placeOnNode(int start, int end) {
        var area = view.getCodeArea();
        area.moveTo(Math.min(start, area.getLength()));
        area.requestFollowCaret();
        int firstLine = area.offsetToPosition(start, org.fxmisc.richtext.model.TwoDimensional.Bias.Forward).getMajor() + 1;
        int lastLine = area.offsetToPosition(Math.max(start, end - 1),
                org.fxmisc.richtext.model.TwoDimensional.Bias.Forward).getMajor() + 1;
        view.setLinkedNodeLines(firstLine, lastLine);
    }

    /** How far {@link #revealLargeXmlPath} reads around a node (start tag back, element end forward). */
    private static final int LARGE_REVEAL_SCAN = 4 * 1024 * 1024;

    /**
     * A node path the Text view reveals once the model's lines describe the text again (a deferred
     * write-back of grid edits to a large document is still running), or {@code null}.
     */
    private java.util.List<Integer> pendingTextReveal;

    /**
     * {@link #revealPathInText} for a document too large to scan whole: the shared model knows the
     * node's source line, the start tag is found on it and the end read from there (up to
     * {@link #LARGE_REVEAL_SCAN} characters; beyond that only the start tag is tinted).
     */
    private void revealLargeXmlPath(java.util.List<Integer> path) {
        if (xmlEditorContext == null || xmlEditorContext.getDocument() == null || path == null) {
            return;
        }
        if (xmlModelLinesRevision != textRevision) {
            if (xmlTextBehindModel || xmlWriteBackRunning) {
                pendingTextReveal = path; // the write-back brings the lines (modelLinesFrom)
            }
            return;
        }
        var element = navigate(xmlEditorContext.getDocument().getRootElement(), path);
        if (element == null || element.getSourceLineNumber() <= 0) {
            return;
        }
        var area = view.getCodeArea();
        int paragraph = element.getSourceLineNumber() - 1;
        if (paragraph >= area.getParagraphs().size()) {
            return;
        }
        // Only a window around the node is read: the whole text of a 150-MB document is a copy of 300 MB
        int lineEnd = area.getAbsolutePosition(paragraph, area.getParagraphLength(paragraph));
        int before = Math.max(0, lineEnd - LARGE_REVEAL_SCAN);
        int found = org.fxt.freexmltoolkit.controls.shared.utilities.XmlElementAtCaret.startTagBefore(
                area.getText(before, lineEnd), lineEnd - before, element.getQualifiedName(), LARGE_REVEAL_SCAN);
        if (found < 0) {
            int lineStart = area.getAbsolutePosition(paragraph, 0);
            placeOnNode(lineStart, lineStart + 1);
            return;
        }
        int start = before + found;
        String after = area.getText(start, Math.min(area.getLength(), start + LARGE_REVEAL_SCAN));
        int end = org.fxt.freexmltoolkit.controls.shared.utilities.XmlElementAtCaret.elementEndFrom(
                after, 0, LARGE_REVEAL_SCAN);
        placeOnNode(start, end > 0 ? start + end : start + 1);
    }

    /**
     * The structural child-index path of an XSD model node from its schema (comments and
     * annotations are not counted, matching {@link #navigateXsd}), or {@code null}.
     */
    static java.util.List<Integer> xsdModelIndexPath(XsdNode node) {
        if (node == null || node instanceof org.fxt.freexmltoolkit.controls.v2.model.XsdSchema) {
            return null;
        }
        java.util.LinkedList<Integer> path = new java.util.LinkedList<>();
        XsdNode current = node;
        while (current != null && !(current instanceof org.fxt.freexmltoolkit.controls.v2.model.XsdSchema)) {
            XsdNode parent = current.getParent();
            if (parent == null || isNonStructuralXsd(current) || current.isFromInclude()) {
                return null; // not in this schema's own text
            }
            int index = 0;
            boolean found = false;
            for (XsdNode child : parent.getChildren()) {
                if (child == current) {
                    found = true;
                    break;
                }
                if (!isNonStructuralXsd(child)) {
                    index++;
                }
            }
            if (!found) {
                return null;
            }
            path.addFirst(index);
            current = parent;
        }
        return current == null ? null : path;
    }

    /** (Re)parses the model only when missing or when the text changed since the last parse (P2). */
    void ensureModelParsed() {
        if (!isModelCurrent()) {
            parseModel();
        }
    }

    /** Whether the XSD model matches the text, or the text is known not to parse (not parsed again). */
    boolean isModelCurrent() {
        return (editorContext != null && lastParsedRevision == textRevision)
                || failedXsdParseRevision == textRevision;
    }

    /** Above this size a structured view's stale model is parsed off the FX thread. */
    private static final int BACKGROUND_PARSE_THRESHOLD = 256 * 1024;

    /** An {@code xs:include}, {@code xs:import}, {@code xs:redefine} or {@code xs:override} start tag (any prefix). */
    private static final java.util.regex.Pattern SCHEMA_REFERENCE =
            java.util.regex.Pattern.compile("<(?:[\\w.-]+:)?(?:include|import|redefine|override)[\\s/>]");

    /**
     * Whether a schema text refers to other schema files (which parsing reads from disk). A match
     * inside a comment counts too: it only costs a background parse.
     */
    static boolean referencesOtherSchemas(String text) {
        return text != null && SCHEMA_REFERENCE.matcher(text).find();
    }

    /** The view mode a background parse will switch to, or {@code null}. */
    private ViewMode pendingViewMode;

    /** Whether switching to {@code target} has to parse a large document's model first. */
    private boolean needsBackgroundParse(ViewMode target) {
        if (target == ViewMode.TEXT || target == ViewMode.PREVIEW || document.isCsv()) {
            return false; // the CSV grid reads the text itself (refreshCsvGrid)
        }
        if (target == ViewMode.GRAPHIC && xsltBlocksWanted()) {
            return false; // so do the blocks (refreshXsltBlocks)
        }
        if (view.getCodeArea().getLength() < BACKGROUND_PARSE_THRESHOLD) {
            // A small schema that pulls in other files reads them while parsing; on a slow file
            // system (cloud folder, network share) that froze the UI for minutes (telemetry: 194 s
            // for a 1.8 KB XSD with nested includes on macOS). Parse it off the FX thread as well.
            return document.getFileType() == EditorFileType.XSD
                    && (editorContext == null || lastParsedRevision != textRevision)
                    && failedXsdParseRevision != textRevision
                    && referencesOtherSchemas(view.getText());
        }
        return switch (document.getFileType()) {
            case XSD -> (editorContext == null || lastParsedRevision != textRevision)
                    && failedXsdParseRevision != textRevision;
            case JSON, YAML -> (jsonEditorContext == null || lastParsedJsonRevision != textRevision)
                    && failedJsonParseRevision != textRevision;
            default -> (xmlEditorContext == null || lastParsedXmlRevision != textRevision)
                    && failedXmlParseRevision != textRevision;
        };
    }

    private void parseModel() {
        try {
            // Resolve xs:include / xs:import relative to the file's directory when on disk, so
            // the Type Library and facet/type resolution see externally defined types. The
            // included nodes are tagged isFromInclude (preserveIncludeStructure) and are
            // excluded again on round-trip so the include structure is never flattened.
            // Remote imports come from the schema cache only (this runs on the FX thread);
            // missing ones are downloaded in the background and trigger one re-parse.
            String parsedText = view.getText();
            XsdUiParser.Result parsed = XsdUiParser.parseDetailed(
                    parsedText, document.getPath(), remoteImportsCallback);
            editorContext = new org.fxt.freexmltoolkit.controls.v2.editor.XsdEditorContext(parsed.schema());
            lastParsedText = parsedText;
            lastParsedRevision = textRevision;
            remoteImportsMissing = parsed.remoteImportsMissing();
            dependencyStamps = new java.util.LinkedHashMap<>(parsed.dependencyStamps());
            dependencyChecksums = new java.util.HashMap<>(parsed.dependencyChecksums());
            // A new context means a new schema: ensureCanvasGraphic() rebuilds the
            // Graphic view (it compares getEditorContext() and discards the stale one).
        } catch (Exception e) {
            editorContext = null;
            lastParsedText = null;
            lastParsedRevision = -1;
            failedXsdParseRevision = textRevision; // the same text fails again: do not re-parse it
            remoteImportsMissing = false;
            dependencyStamps = new java.util.LinkedHashMap<>();
            dependencyChecksums = new java.util.HashMap<>();
        }
    }

    /**
     * Rebuilds the model because files it pulls in changed. The text is the same, so unlike a
     * reload of the document itself unsaved edits survive; pending diagram edits are written
     * to the text first. A large schema parses in the background through the usual path.
     */
    void reparseFromDependencies() {
        flushPendingRoundTrip();
        lastParsedText = null;
        lastParsedRevision = -1;
        failedXsdParseRevision = -1;
        if (viewMode == ViewMode.TEXT) {
            ensureModelParsedAsync(() -> { });
            return;
        }
        setViewMode(viewMode);
        if (isModelCurrent()) { // otherwise the background parse reports it when done
            modelInstalledCallback.run();
            viewModeAppliedCallback.run();
        }
    }

    /**
     * Re-parses the model once remote imports skipped by {@link #parseModel()} are in the
     * schema cache. Skipped when the text changed meanwhile (the next parse picks the cache
     * up anyway) or when there is undo history a re-parse would discard.
     */
    void onRemoteImportsAvailable(String parsedText) {
        if (xsdTextBehindModel || isAbandoned(this) || !java.util.Objects.equals(lastParsedText, parsedText)
                || !java.util.Objects.equals(view.getText(), parsedText)) {
            return;
        }
        if (editorContext != null && editorContext.getCommandManager().canUndo()) {
            return;
        }
        lastParsedText = null;
        lastParsedRevision = -1;
        if (viewMode != ViewMode.TEXT) {
            setViewMode(viewMode);
        } else {
            // Text view: re-parse in the background now, so the listings (Type Library, inspector)
            // pick the imported types up via activeModelRevision without waiting for a caret move.
            ensureModelParsedAsync(() -> { });
        }
    }

    /**
     * (Re)parses the shared XML-instance model, only when missing or when the text changed since
     * the last parse — so the model, its undo history and the current selection survive view
     * switches (the XML counterpart of {@link #ensureModelParsed()}).
     */
    private void ensureXmlModelParsed() {
        if ((xmlEditorContext == null || lastParsedXmlRevision != textRevision)
                && failedXmlParseRevision != textRevision) { // a known failure is not parsed again
            parseXmlModel();
        }
    }

    private void parseXmlModel() {
        String text = view.getText();
        if (text == null || text.isBlank()) {
            xmlEditorContext = null;
            lastParsedXmlRevision = -1;
            return;
        }
        try {
            installXmlModel(parseXmlDocument(text), textRevision, XmlIndentDetector.detect(text));
            lastXmlParseError = null;
        } catch (Exception e) {
            xmlEditorContext = null;
            lastParsedXmlRevision = -1;
            failedXmlParseRevision = textRevision; // the same text fails again: do not re-parse it
            lastXmlParseError = e.getMessage();
        }
    }

    /** Line-aware parse (XmlElement.getSourceLineNumber is set: the Text view maps the caret line to a node). */
    private static org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlDocument parseXmlDocument(String text)
            throws Exception {
        return new org.fxt.freexmltoolkit.controls.v2.xmleditor.serialization.StreamingXmlParser().parse(text);
    }

    /** Makes {@code doc} the shared XML model (fresh context: schema provider and Go to Definition wired). */
    /**
     * @param indent the indentation step of the parsed text ({@link XmlIndentDetector}), {@code -1}
     *               when unknown: edits written back keep the document's indentation
     */
    private void installXmlModel(org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlDocument doc,
                                 long revision, int indent) {
        var ctx = new org.fxt.freexmltoolkit.controls.v2.xmleditor.editor.XmlEditorContext(doc);
        if (indent > 0) {
            ctx.getSerializer().setIndentSize(indent);
        }
        if (xmlSchemaProvider != null) {
            ctx.setSchemaProvider(xmlSchemaProvider);
        }
        ctx.setGoToDefinitionHandler(goToDefinitionCallback);
        xmlEditorContext = ctx;
        lastParsedXmlRevision = revision;
        xmlModelLinesRevision = revision;
        if (caretMapRevision != revision) {
            caretMapDoc = null; // the model maps the caret now (see ensureCaretMapAsync)
            caretMapRevision = -1;
        }
    }

    /**
     * Text revision whose lines the shared XML model's source line numbers describe: the revision
     * it was parsed from, until a model edit or a text change. While current, the model itself maps
     * the caret, so no second, line-aware parse of the text is kept (a whole extra model of a
     * 150-MB document).
     */
    private long xmlModelLinesRevision = -1;

    /**
     * Brings the XSD model up to date with the text without blocking the FX thread: when it is stale, a
     * snapshot is parsed on a worker and installed on the FX thread if the text is still at that
     * revision; then {@code onCurrent} runs (on the FX thread). If the text moved on meanwhile, the
     * parse chases the newest revision. Runs {@code onCurrent} at once when the model is current or
     * the current text is known not to parse. Must be called on the FX thread.
     */
    void ensureModelParsedAsync(Runnable onCurrent) {
        if ((editorContext != null && lastParsedRevision == textRevision)
                || failedXsdParseRevision == textRevision) {
            onCurrent.run();
            return;
        }
        long revision = textRevision;
        if (pendingXsdParseRevision == revision) {
            pendingXsdParseCallbacks.add(onCurrent);
            return;
        }
        java.util.List<Runnable> waiting = new java.util.ArrayList<>();
        if (pendingXsdParseCallbacks != null) {
            waiting.addAll(pendingXsdParseCallbacks); // an older parse is superseded by this one
        }
        waiting.add(onCurrent);
        pendingXsdParseRevision = revision;
        pendingXsdParseCallbacks = waiting;
        var snapshot = view.getCodeArea().getContent().snapshot(); // immutable: its text is read on the worker
        java.nio.file.Path path = document.getPath();
        Runnable remoteCallback = remoteImportsCallback;
        org.fxt.freexmltoolkit.FxtGui.executorService.submit(() -> {
            String text = snapshot.getText(); // copying 150 MB took seconds on the FX thread
            XsdUiParser.Result parsed;
            try {
                parsed = XsdUiParser.parseDetailed(text, path, remoteCallback);
            } catch (Exception | LinkageError e) {
                parsed = null; // the Tree/Graphic view shows a placeholder; a parser bug is counted
                org.fxt.freexmltoolkit.service.telemetry.Telemetry.reportUnlessUserInput(e, "editor.parse_xsd");
            }
            XsdUiParser.Result result = parsed;
            Platform.runLater(() -> {
                if (pendingXsdParseRevision != revision) {
                    return; // superseded: the newer parse runs the callbacks
                }
                java.util.List<Runnable> callbacks = pendingXsdParseCallbacks;
                pendingXsdParseRevision = -1;
                pendingXsdParseCallbacks = null;
                if (isAbandoned(this)) {
                    return;
                }
                if (textRevision != revision) {
                    callbacks.forEach(this::ensureModelParsedAsync); // edited meanwhile: chase it
                    return;
                }
                if (!(editorContext != null && lastParsedRevision == revision)) { // not parsed sync meanwhile
                    if (result != null) {
                        editorContext = new org.fxt.freexmltoolkit.controls.v2.editor.XsdEditorContext(
                                result.schema());
                        lastParsedText = text;
                        lastParsedRevision = revision;
                        remoteImportsMissing = result.remoteImportsMissing();
                        dependencyStamps = new java.util.LinkedHashMap<>(result.dependencyStamps());
                        dependencyChecksums = new java.util.HashMap<>(result.dependencyChecksums());
                    } else {
                        failedXsdParseRevision = revision;
                    }
                    modelInstalledCallback.run();
                }
                callbacks.forEach(Runnable::run);
            });
        });
    }

    /** XML counterpart of {@link #ensureModelParsedAsync(Runnable)} for the shared instance model. */
    void ensureXmlModelParsedAsync(Runnable onCurrent) {
        if ((xmlEditorContext != null && lastParsedXmlRevision == textRevision)
                || failedXmlParseRevision == textRevision) {
            onCurrent.run();
            return;
        }
        long revision = textRevision;
        if (pendingXmlParseRevision == revision) {
            pendingXmlParseCallbacks.add(onCurrent);
            return;
        }
        java.util.List<Runnable> waiting = new java.util.ArrayList<>();
        if (pendingXmlParseCallbacks != null) {
            waiting.addAll(pendingXmlParseCallbacks);
        }
        waiting.add(onCurrent);
        pendingXmlParseRevision = revision;
        pendingXmlParseCallbacks = waiting;
        var snapshot = view.getCodeArea().getContent().snapshot(); // immutable: its text is read on the worker
        org.fxt.freexmltoolkit.FxtGui.executorService.submit(() -> {
            String text = snapshot.getText(); // copying 150 MB took seconds on the FX thread
            org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlDocument parsed;
            String error = null;
            try {
                parsed = text == null || text.isBlank() ? null : parseXmlDocument(text);
            } catch (Exception | LinkageError e) {
                parsed = null;
                error = e.getMessage();
                org.fxt.freexmltoolkit.service.telemetry.Telemetry.reportUnlessUserInput(e, "editor.parse_xml");
            }
            var doc = parsed;
            String parseError = error;
            int indent = XmlIndentDetector.detect(text);
            Platform.runLater(() -> {
                if (pendingXmlParseRevision != revision) {
                    return;
                }
                java.util.List<Runnable> callbacks = pendingXmlParseCallbacks;
                pendingXmlParseRevision = -1;
                pendingXmlParseCallbacks = null;
                if (isAbandoned(this)) {
                    return;
                }
                if (textRevision != revision) {
                    for (Runnable callback : callbacks) {
                        if (!(callback instanceof NoRetry)) {
                            ensureXmlModelParsedAsync(callback);
                        }
                    }
                    return;
                }
                if (!(xmlEditorContext != null && lastParsedXmlRevision == revision)) {
                    if (doc != null) {
                        installXmlModel(doc, revision, indent);
                    } else {
                        xmlEditorContext = null;
                        lastParsedXmlRevision = -1;
                        failedXmlParseRevision = revision;
                    }
                    lastXmlParseError = doc == null ? parseError : null;
                    if (doc == null && parseError != null && xmlGridView != null && viewMode == ViewMode.GRAPHIC) {
                        xmlGridView.showParseError(parseError);
                    }
                    modelInstalledCallback.run();
                }
                callbacks.forEach(Runnable::run);
            });
        });
    }

    /**
     * From this text length on, a grid edit does not write the model back into the text at once:
     * serializing, diffing and restyling a 170-MB document took seconds per edit on the FX thread
     * (telemetry). The text follows on the next {@link #text()} read or switch to the Text view.
     */
    static int deferredXmlRoundTripChars = 8 * 1024 * 1024; // not final: tests lower it

    /** True while grid edits of a large document are not yet written into the text. */
    private boolean xmlTextBehindModel;

    /** Counts edits of the shared XML model (grid, Inspector, undo/redo); see {@link #writeBackXmlModelAsync()}. */
    private long xmlModelRevision;

    /** True while {@link #writeBackXmlModelAsync()} works on a worker. */
    private boolean xmlWriteBackRunning;

    /** Completes once deferred grid edits are in the text (see {@link #xmlTextCurrentAsync()}). */
    private CompletableFuture<Void> xmlTextCurrent;

    /** The text no longer lags behind the model: written back, or replaced (the text then wins). */
    private void markXmlTextCurrent() {
        xmlTextBehindModel = false;
        if (xmlTextCurrent != null) {
            CompletableFuture<Void> done = xmlTextCurrent;
            xmlTextCurrent = null;
            // Not inline: this runs inside the area's text-change notification, where its text is
            // not yet the new one; a save chained on the future read the text before the edit.
            Platform.runLater(() -> done.complete(null));
        }
    }

    /**
     * Writes deferred grid edits into the text off the FX thread (save from the Graphic view).
     *
     * @return completes on the FX thread once the text holds every model edit (at once when it does)
     */
    CompletableFuture<Void> xmlTextCurrentAsync() {
        if (!xmlTextBehindModel) {
            return CompletableFuture.completedFuture(null);
        }
        if (xmlTextCurrent == null) {
            xmlTextCurrent = new CompletableFuture<>();
        }
        CompletableFuture<Void> done = xmlTextCurrent;
        if (!writeBackXmlModelAsync()) {
            roundTripXmlModelToText(); // no model to write back: completes the future
        }
        return done;
    }

    /** An edit (grid, Inspector, undo/redo) changed the shared XML model: write it into the text now, or later for a large document. */
    private void onXmlModelChanged() {
        xmlModelRevision++;
        xmlModelLinesRevision = -1; // edited: its line numbers no longer match the text
        if (xmlEditorContext != null && caretMapDoc == xmlEditorContext.getDocument()) {
            caretMapDoc = null;
            caretMapRevision = -1;
        }
        if (view.getCodeArea().getLength() >= deferredXmlRoundTripChars) {
            xmlTextBehindModel = true;
            document.setDirty(true);
            return;
        }
        roundTripXmlModelToText();
    }

    /** @return whether grid edits are waiting to be written into the text (tests) */
    boolean isXmlTextBehindModel() {
        return xmlTextBehindModel;
    }

    /**
     * The document's text with deferred grid edits of a large XML document written into it first.
     * Every reader outside the editor view goes through here. A debounced diagram edit is left to
     * its debounce (save, view switch and the debugger flush it themselves).
     */
    String text() {
        if (xmlTextBehindModel) {
            roundTripXmlModelToText();
        }
        if (xsdTextBehindModel) {
            writeXsdModelNow();
        }
        return view.getText();
    }

    /**
     * @return the text as a supplier that may be called on any thread: the editor's content is captured here as an
     *         immutable snapshot (cheap at any size) and turned into a string only when called - for work that
     *         reads the whole document on a worker (telemetry 3.10.0: 2.5 s on the FX thread for 133 MB when the
     *         Spreadsheet Converter opened). Deferred grid edits are written into the text first, as for
     *         {@link #text()}.
     */
    java.util.function.Supplier<String> textSupplier() {
        if (xmlTextBehindModel || xsdTextBehindModel) {
            String text = text(); // rare: only after model edits of a large document
            return () -> text;
        }
        var snapshot = view.getCodeArea().getContent().snapshot();
        return snapshot::getText;
    }

    /**
     * @return at most the first {@code maxChars} characters of the text as the editor holds it - without writing
     *         deferred grid edits of a large document into it first (that rewrites the whole text on the FX thread:
     *         telemetry 3.9.0, 10-18 s for 4 million lines per keystroke in the Query Console). For hints that read
     *         only the root start tag (default namespace, plugin badges), which grid edits leave alone.
     */
    String textHead(int maxChars) {
        var area = view.getCodeArea();
        int length = area.getLength();
        return length <= maxChars ? area.getText() : area.getText(0, maxChars);
    }

    /**
     * Writes deferred grid edits of a large document into the text without blocking the FX thread
     * (Text view switch: serializing, diffing and splitting 150 MB into paragraphs took most of a
     * minute there). The worker only reads the model; any model edit or text change meanwhile is
     * seen through the revision counters on the FX thread, and the result is then dropped (and the
     * write-back started again for a newer model). A synchronous {@link #text()} meanwhile simply
     * wins. The loading overlay shows while it runs.
     *
     * @return whether a write-back runs now (false: nothing deferred or no model)
     */
    private boolean writeBackXmlModelAsync() {
        if (xmlWriteBackRunning) {
            return true;
        }
        if (!xmlTextBehindModel || xmlEditorContext == null) {
            return false;
        }
        var ctx = xmlEditorContext;
        long modelRevision = xmlModelRevision;
        long revision = textRevision;
        var snapshot = view.getCodeArea().getContent().snapshot(); // immutable: readable off the FX thread
        xmlWriteBackRunning = true;
        beginLoading();
        // typing now would make the text win over the grid edits: read-only until written back
        boolean editable = view.getCodeArea().isEditable();
        view.getCodeArea().setEditable(false);
        var lines = new org.fxt.freexmltoolkit.controls.v2.xmleditor.model.LineRecorder();
        Runnable work = () -> {
            int[] region = null;
            String replacement = null;
            org.fxt.freexmltoolkit.controls.v2.editor.XmlCodeEditorV2.PreparedText prepared = null;
            try {
                String xml = ctx.serializeToString(lines);
                String current = snapshot.getText();
                region = TextDiff.minimalReplaceRegion(current, xml);
                replacement = xml.substring(region[0], region[2]);
                prepared = view.prepareText(replacement);
            } catch (RuntimeException e) {
                region = null; // a model edit raced the read: the revision check below redoes it
            }
            int[] r = region;
            String text = replacement;
            var doc = prepared;
            Platform.runLater(() -> {
                xmlWriteBackRunning = false;
                endLoading();
                view.getCodeArea().setEditable(editable);
                if (isAbandoned(this) || !xmlTextBehindModel) {
                    return; // closed, or written back synchronously / overwritten by a text change meanwhile
                }
                if (ctx != xmlEditorContext || modelRevision != xmlModelRevision || revision != textRevision) {
                    writeBackXmlModelAsync(); // edited meanwhile: once more with the newer model
                    return;
                }
                if (r == null) {
                    roundTripXmlModelToText();
                    return;
                }
                markXmlTextCurrent();
                if (r[0] != r[1] || r[0] != r[2]) {
                    if (doc != null) {
                        view.replaceTextRegion(r[0], r[1], doc);
                        // A replacement of many MB in the text's undo history kept a whole second copy
                        // of the document alive; the edits themselves stay undoable in the model (grid).
                        view.getCodeArea().getUndoManager().forgetHistory();
                    } else {
                        view.replaceTextRegion(r[0], r[1], text);
                    }
                    document.setDirty(true);
                }
                lastParsedXmlRevision = textRevision;
                modelLinesFrom(lines);
            });
        };
        try {
            org.fxt.freexmltoolkit.FxtGui.executorService.submit(work);
        } catch (java.util.concurrent.RejectedExecutionException e) {
            xmlWriteBackRunning = false;
            endLoading();
            view.getCodeArea().setEditable(editable);
            roundTripXmlModelToText();
        }
        return true;
    }

    /**
     * The text now is the model's serialization that recorded {@code lines}: the model takes over
     * those lines and maps the caret again (Inspector in the Text view) without a second parse.
     */
    private void modelLinesFrom(org.fxt.freexmltoolkit.controls.v2.xmleditor.model.LineRecorder lines) {
        lines.apply();
        xmlModelLinesRevision = textRevision;
        if (caretMapRevision != textRevision) {
            caretMapDoc = null; // the model maps the caret now (see ensureCaretMapAsync)
            caretMapRevision = -1;
        }
        java.util.List<Integer> reveal = pendingTextReveal;
        pendingTextReveal = null;
        if (reveal != null && viewMode == ViewMode.TEXT) {
            revealPathInText(reveal);
        }
    }

    /** Serializes the shared XML model back into the editor text via a minimal diff (caret/scroll preserved). */
    private void roundTripXmlModelToText() {
        markXmlTextCurrent();
        if (xmlEditorContext == null) {
            return;
        }
        var lines = new org.fxt.freexmltoolkit.controls.v2.xmleditor.model.LineRecorder();
        String xml = xmlEditorContext.serializeToString(lines);
        String current = view.getText();
        int[] region = TextDiff.minimalReplaceRegion(current, xml);
        if (region[0] == region[1] && region[0] == region[2]) {
            lastParsedXmlRevision = textRevision;
            modelLinesFrom(lines);
            return;
        }
        view.replaceTextRegion(region[0], region[1], xml.substring(region[0], region[2]));
        lastParsedXmlRevision = textRevision;
        modelLinesFrom(lines);
        document.setDirty(true);
    }

    /**
     * JSON counterpart of {@link #ensureXmlModelParsedAsync(Runnable)}: parses the text into a fresh
     * {@link org.fxt.freexmltoolkit.controls.jsoneditor.editor.JsonEditorContext} on a worker and installs
     * it on the FX thread if the text is unchanged, then runs {@code onCurrent}. FX thread.
     */
    void ensureJsonModelParsedAsync(Runnable onCurrent) {
        if (jsonEditorContext != null && lastParsedJsonRevision == textRevision) {
            onCurrent.run();
            return;
        }
        long revision = textRevision;
        var snapshot = view.getCodeArea().getContent().snapshot(); // immutable: its text is read on the worker
        org.fxt.freexmltoolkit.FxtGui.executorService.submit(() -> {
            String text = snapshot.getText(); // copying 150 MB took seconds on the FX thread
            org.fxt.freexmltoolkit.controls.jsoneditor.editor.JsonEditorContext ctx = null;
            String error = null;
            if (text != null && !text.isBlank()) {
                try {
                    ctx = newJsonContext(text);
                } catch (Exception e) {
                    ctx = null;
                    error = e.getMessage();
                }
            }
            var parsed = ctx;
            String parseError = error;
            Platform.runLater(() -> {
                if (isAbandoned(this)) {
                    return;
                }
                if (textRevision != revision) {
                    ensureJsonModelParsedAsync(onCurrent); // edited meanwhile: chase it
                    return;
                }
                if (!(jsonEditorContext != null && lastParsedJsonRevision == revision)) {
                    jsonEditorContext = parsed;
                    lastParsedJsonRevision = parsed != null ? revision : -1;
                    lastJsonParseError = parseError;
                    if (parsed == null) {
                        failedJsonParseRevision = revision;
                    }
                }
                onCurrent.run();
            });
        });
    }

    /** JSON counterpart of {@link #ensureXmlModelParsed()}: re-parses only when the text changed. */
    private void ensureJsonModelParsed() {
        if ((jsonEditorContext == null || lastParsedJsonRevision != textRevision)
                && failedJsonParseRevision != textRevision) { // a known failure is not parsed again
            parseJsonModel();
        }
    }

    private void parseJsonModel() {
        String text = view.getText();
        lastJsonParseError = null;
        if (text == null || text.isBlank()) {
            jsonEditorContext = null;
            return;
        }
        try {
            var ctx = newJsonContext(text);
            jsonEditorContext = ctx;
            lastParsedJsonRevision = textRevision;
        } catch (Exception e) {
            // Invalid JSON while typing is expected; the views show a placeholder.
            org.apache.logging.log4j.LogManager.getLogger(EditorHost.class)
                    .debug("JSON structured views: could not parse current text", e);
            jsonEditorContext = null;
            lastParsedJsonRevision = -1;
            failedJsonParseRevision = textRevision; // the same text fails again: do not re-parse it
            lastJsonParseError = e.getMessage();
        }
    }

    /** Whether this document's Tree and Graphic views work on a {@link #jsonEditorContext} (JSON, YAML). */
    boolean usesJsonModel() {
        return document.getFileType() == EditorFileType.JSON || document.getFileType() == EditorFileType.YAML;
    }

    /**
     * A context over the text's data: JSON as it is, YAML through its data (several documents are
     * an array). Any thread.
     *
     * @throws IllegalArgumentException when the text cannot be read
     */
    private org.fxt.freexmltoolkit.controls.jsoneditor.editor.JsonEditorContext newJsonContext(String text) {
        var ctx = new org.fxt.freexmltoolkit.controls.jsoneditor.editor.JsonEditorContext();
        if (document.getFileType() == EditorFileType.YAML) {
            var yaml = org.fxt.freexmltoolkit.service.yaml.YamlDocument.parse(text);
            if (!yaml.isValid()) {
                var problem = yaml.problem();
                throw new IllegalArgumentException(problem.line() > 0
                        ? I18n.t("EditorTab.line-column-message", problem.line(), problem.column(), problem.message())
                        : problem.message());
            }
            ctx.loadDocumentFromString(yaml.json().toString());
            if (yaml.documentCount() > 1 && ctx.getDocument() != null) {
                ctx.getDocument().setDocumentStream(true); // each document is an instance of the schema
            }
        } else {
            ctx.loadDocumentFromString(text);
        }
        return ctx;
    }

    /**
     * Asks whether a Tree/Grid edit of a YAML document may write the whole text again (it could not
     * be placed in the text as it is); test hook. Asked once per document.
     */
    static java.util.function.BooleanSupplier yamlRewriteConfirmer = () ->
            org.fxt.freexmltoolkit.util.DialogHelper.showConfirmation(I18n.t("EditorTab.yaml-rewrite"),
                    I18n.t("EditorTab.yaml-rewrite-header"), I18n.t("EditorTab.yaml-rewrite-detail"));

    /** The user allowed this document's YAML to be written again as a whole. */
    private boolean yamlRewriteAllowed;

    /**
     * Writes the shared model back into the YAML text: only what changed is replaced, so comments,
     * anchors and formatting stay ({@link org.fxt.freexmltoolkit.service.yaml.YamlTextPatcher}). When
     * that is not possible the whole text is written again - after asking, if it holds anything that
     * would be lost; a refusal takes the edit back.
     */
    private void roundTripYamlModelToText() {
        com.google.gson.JsonElement target = com.google.gson.JsonParser.parseString(jsonEditorContext.serializeToString());
        String current = view.getText();
        String next = org.fxt.freexmltoolkit.service.yaml.YamlTextPatcher.patch(current, target).orElse(null);
        if (next == null) {
            if (!yamlRewriteAllowed && org.fxt.freexmltoolkit.service.yaml.YamlFormatter.lostByFormatting(current) != null) {
                if (!yamlRewriteConfirmer.getAsBoolean()) {
                    if (jsonEditorContext.canUndo()) {
                        jsonEditorContext.undo(); // the text keeps its state, the views follow the model back
                    }
                    currentJsonSelection = null;
                    lastParsedJsonRevision = textRevision;
                    return;
                }
                yamlRewriteAllowed = true;
            }
            next = org.fxt.freexmltoolkit.service.yaml.YamlTextPatcher.rewrite(current, target,
                    org.fxt.freexmltoolkit.service.JsonService.configuredIndent());
        }
        int[] region = TextDiff.minimalReplaceRegion(current, next);
        if (region[0] == region[1] && region[0] == region[2]) {
            lastParsedJsonRevision = textRevision;
            return;
        }
        view.replaceTextRegion(region[0], region[1], next.substring(region[0], region[2]));
        lastParsedJsonRevision = textRevision;
        document.setDirty(true);
    }

    /** Serializes the shared JSON model back into the editor text via a minimal diff (caret/scroll preserved). */
    private void roundTripJsonModelToText() {
        if (jsonEditorContext == null) {
            return;
        }
        if (document.getFileType() == EditorFileType.YAML) {
            roundTripYamlModelToText();
            return;
        }
        String json = jsonEditorContext.serializeToString();
        String current = view.getText();
        int[] region = TextDiff.minimalReplaceRegion(current, json);
        if (region[0] == region[1] && region[0] == region[2]) {
            lastParsedJsonRevision = textRevision;
            return;
        }
        view.replaceTextRegion(region[0], region[1], json.substring(region[0], region[2]));
        lastParsedJsonRevision = textRevision;
        document.setDirty(true);
    }

    /** Transient line-aware parse of the text at {@link #caretMapRevision}, used only to map a caret line to a node path. */
    private org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlDocument caretMapDoc;

    /**
     * Resolves the model element at the current text caret and publishes it as the active XML
     * node, so the inspector shows it editable. The shared model's source line numbers go stale
     * after a round-trip reformats the text, so the caret line is mapped against a transient
     * line-aware parse of the CURRENT text (cached by text); the resulting structural index path
     * is then navigated in the shared model — which keeps node identity and undo history intact.
     * Falls back to no selection (the inspector's read-only caret/XPath view) when the document is
     * malformed or the caret is not inside an element. XML-instance files only.
     */
    void resolveCaretXmlNode() {
        EditorFileType type = document.getFileType();
        if (!followsCaret() || type == EditorFileType.XSD || !type.isXmlFamily()) {
            return; // plain text, HTML, XQuery, JSON …: not an XML instance, nothing to map
        }
        if (view.getCodeArea().getLength() >= deferredXmlRoundTripChars
                && !(xmlEditorContext != null && xmlModelLinesRevision == textRevision)) {
            // Large document edited in the text: not parsed after every caret pause (a 150-MB parse
            // takes seconds and builds a whole model), but once typing has paused. Until then the
            // Inspector shows no node.
            if (currentXmlSelection != null) {
                currentXmlSelection = null;
                selectionCallback.run();
            }
            largeXmlCaretParse.playFromStart();
            return;
        }
        // Both parses (shared model, caret map) run off the FX thread; the mapping below is cheap.
        ensureXmlModelParsedAsync(() -> {
            if (failedXmlParseRevision == textRevision) {
                applyCaretXmlNode(); // malformed: no node; a caret-map parse would only fail again
                return;
            }
            ensureCaretMapAsync(this::applyCaretXmlNode);
        });
    }

    /**
     * The typing pause of a large document is over: parse the text once in the background (the
     * model then maps the caret itself) and show the node at the caret. Text typed meanwhile drops
     * the result without starting the next parse at once; the next pause asks again.
     */
    private void parseLargeXmlForCaret() {
        if (!followsCaret() || isAbandoned(this)) {
            return;
        }
        ensureXmlModelParsedAsync(new NoRetry(() -> {
            if (xmlEditorContext != null && xmlModelLinesRevision == textRevision) {
                resolveCaretXmlNode();
            }
        }));
    }

    /** A parse callback that is dropped, not re-run, when the text changed during the parse. */
    private record NoRetry(Runnable action) implements Runnable {
        @Override
        public void run() {
            action.run();
        }
    }

    /**
     * Parses the line-aware {@link #caretMapDoc} for the current text on a worker and installs it on
     * the FX thread if the text is still unchanged, then runs {@code onCurrent}. Runs it at once when
     * the caret map is already current. FX thread.
     */
    private void ensureCaretMapAsync(Runnable onCurrent) {
        if (caretMapRevision == textRevision) {
            onCurrent.run();
            return;
        }
        if (xmlEditorContext != null && xmlModelLinesRevision == textRevision) {
            caretMapDoc = xmlEditorContext.getDocument(); // parsed from this very text: no second parse
            caretMapRevision = textRevision;
            onCurrent.run();
            return;
        }
        long revision = textRevision;
        var snapshot = view.getCodeArea().getContent().snapshot(); // immutable: its text is read on the worker
        org.fxt.freexmltoolkit.FxtGui.executorService.submit(() -> {
            String text = snapshot.getText(); // copying 150 MB took seconds on the FX thread
            org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlDocument parsed;
            try {
                parsed = parseXmlDocument(text);
            } catch (Exception | LinkageError e) {
                parsed = null;
                org.fxt.freexmltoolkit.service.telemetry.Telemetry.reportUnlessUserInput(e, "editor.parse_xml");
            }
            var doc = parsed;
            Platform.runLater(() -> {
                if (isAbandoned(this) || textRevision != revision) {
                    return; // edited meanwhile: the caret debounce asks again
                }
                caretMapDoc = doc;
                caretMapRevision = revision;
                onCurrent.run();
            });
        });
    }

    /** FX-thread half of {@link #resolveCaretXmlNode()}: maps the caret line with current models. */
    private void applyCaretXmlNode() {
        if (!followsCaret()) {
            return;
        }
        var atCaret = xmlElementAtCaret();
        currentXmlSelection = atCaret != null ? atCaret : xmlElementAtLine(view.getCodeArea().getCurrentParagraph() + 1);
        selectionCallback.run();
    }

    /**
     * The shared model's element the caret is in - by offset, so compact markup with several
     * elements on a line selects the one under the caret; in a line's leading whitespace the
     * element starting on that line. {@code null} when the model or the text do not allow it (the
     * caller then maps the caret line).
     */
    private org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlElement xmlElementAtCaret() {
        if (xmlEditorContext == null || xmlEditorContext.getDocument() == null
                || xmlEditorContext.getDocument().getRootElement() == null
                || view.getCodeArea().getLength() > TEXT_RANGE_SCAN_LIMIT) {
            return null;
        }
        String text = view.getText();
        int caret = view.getCodeArea().getCaretPosition();
        java.util.List<Integer> path = org.fxt.freexmltoolkit.controls.shared.utilities.XmlElementAtCaret.pathAt(text, caret);
        return path == null ? null : navigate(xmlEditorContext.getDocument().getRootElement(), path);
    }

    /**
     * The shared model's element of a source line (the deepest one starting on or before it),
     * mapped through the current {@link #caretMapDoc}; {@code null} when the maps are missing.
     */
    private org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlElement xmlElementAtLine(int line) {
        if (xmlEditorContext == null || xmlEditorContext.getDocument() == null
                || caretMapDoc == null || caretMapDoc.getRootElement() == null) {
            return null;
        }
        var target = findElementByLine(caretMapDoc.getRootElement(), line);
        java.util.List<Integer> path = indexPath(caretMapDoc.getRootElement(), target);
        return navigate(xmlEditorContext.getDocument().getRootElement(), path);
    }

    /** XSD counterpart of {@link #xmlElementAtLine(int)}. */
    private XsdNode xsdNodeAtLine(int line) {
        if (editorContext == null || editorContext.getSchema() == null
                || caretMapDoc == null || caretMapDoc.getRootElement() == null) {
            return null;
        }
        var target = findElementByLine(caretMapDoc.getRootElement(), line);
        java.util.List<Integer> path = xsdSourceIndexPath(caretMapDoc.getRootElement(), target);
        return navigateXsd(editorContext.getSchema(), path);
    }

    /** "attribute 'currency'" in a validator message names the attribute a problem is about. */
    private static final java.util.regex.Pattern PROBLEM_ATTRIBUTE =
            java.util.regex.Pattern.compile("[Aa]ttribute '([^']+)'");

    /**
     * Shows the node of a problem's line in the current structured view - the Tree selects it, the
     * Graphic view (grid) opens the way to its row or table cell and highlights it, an XSD view
     * selects the schema node - without switching to the Text view. Asynchronous: the model and
     * the line map are parsed first when needed.
     *
     * @param message the problem's message (an attribute it names is revealed in the grid)
     */
    void revealLine(int line, String message) {
        revealLine(line, message, true);
    }

    /**
     * {@link #revealLine(int, String)}; with {@code problem} false (a view switch) the node also
     * becomes the current selection, so the Inspector shows it.
     */
    private void revealLine(int line, String message, boolean problem) {
        EditorFileType type = document.getFileType();
        if (type == EditorFileType.XSD) {
            ensureModelParsedAsync(() -> ensureCaretMapAsync(() -> {
                XsdNode node = xsdNodeAtLine(line);
                if (node != null && (problem || currentSelection == null)) {
                    revealXsdNode(node);
                }
            }));
            return;
        }
        if (!type.isXmlFamily()) {
            return;
        }
        ensureXmlModelParsedAsync(() -> {
            if (failedXmlParseRevision == textRevision) {
                return;
            }
            ensureCaretMapAsync(() -> {
                var element = xmlElementAtLine(line);
                if (element == null) {
                    return;
                }
                java.util.regex.Matcher m = PROBLEM_ATTRIBUTE.matcher(message == null ? "" : message);
                String attribute = m.find() ? m.group(1) : null;
                if (!problem) {
                    if (currentXmlSelection == null) { // the user chose a node meanwhile: keep it
                        revealXmlElement(element, attribute);
                    }
                } else if (viewMode == ViewMode.TREE && xmlInstanceTreeView != null) {
                    xmlInstanceTreeView.selectNode(element);
                } else if (viewMode == ViewMode.GRAPHIC && xmlGridView != null
                        && xmlGridView.getCanvasView() != null) {
                    xmlGridView.getCanvasView().revealProblem(element, attribute);
                }
            });
        });
    }

    /** @return a key that changes with every text change and every model edit (query hits go stale) */
    String revisionKey() {
        return textRevision + ":" + xmlModelRevision;
    }

    /**
     * Shows the query hit {@code current} of {@code hits} in the current view without switching
     * it: the Text view highlights every hit and selects the current one, the Tree selects its
     * node, the grid keeps every hit highlighted (whole table rows for table members, cells for
     * nodes inside them) and reveals the current one.
     */
    void revealQueryHits(java.util.List<org.fxt.freexmltoolkit.service.xmledit.XPathMatchLocator.NodeMatch> hits,
                         int current) {
        if (hits.isEmpty() || current < 0 || current >= hits.size()) {
            return;
        }
        var hit = hits.get(current);
        if (viewMode == ViewMode.TEXT || !viewMode.isStructured()) {
            java.util.Map<Integer, Integer> ranges = new java.util.LinkedHashMap<>();
            for (var h : hits) {
                if (h.span() != null) {
                    ranges.put(h.span().start(), h.span().end() - h.span().start());
                }
            }
            view.setSearchMatchRanges(ranges);
            if (hit.span() != null) {
                var area = view.getCodeArea();
                int length = area.getLength();
                area.selectRange(Math.min(hit.span().start(), length), Math.min(hit.span().end(), length));
                area.requestFollowCaret();
            }
            return;
        }
        if (!document.getFileType().isXmlFamily() || document.getFileType() == EditorFileType.XSD) {
            return;
        }
        ensureXmlModelParsedAsync(() -> {
            if (xmlEditorContext == null || xmlEditorContext.getDocument() == null) {
                return;
            }
            var root = xmlEditorContext.getDocument().getRootElement();
            var target = resolveHit(root, hit);
            if (viewMode == ViewMode.TREE && xmlInstanceTreeView != null) {
                if (target != null) {
                    xmlInstanceTreeView.selectNode(target);
                }
            } else if (viewMode == ViewMode.GRAPHIC && xmlGridView != null) {
                var canvas = xmlGridView.getCanvasView();
                if (canvas == null) { // the model could not be shown (parse error, empty document)
                    return;
                }
                java.util.List<org.fxt.freexmltoolkit.controls.v2.xmleditor.view.GridCanvasView.Target<
                        org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlNode>> targets = new java.util.ArrayList<>();
                for (var h : hits) {
                    var node = resolveHit(root, h);
                    if (node != null) {
                        targets.add(new org.fxt.freexmltoolkit.controls.v2.xmleditor.view.GridCanvasView.Target<>(
                                node, attributeOf(h)));
                    }
                }
                canvas.setQueryHighlights(targets);
                if (target != null) {
                    canvas.revealProblem(target, attributeOf(hit));
                }
            }
        });
    }

    /** Removes the query hits' highlights from every view of this document. */
    void clearQueryHits() {
        view.clearSearchMatches();
        if (xmlGridView != null && xmlGridView.getCanvasView() != null) {
            xmlGridView.getCanvasView().setQueryHighlights(java.util.List.of());
        }
    }

    private static String attributeOf(org.fxt.freexmltoolkit.service.xmledit.XPathMatchLocator.NodeMatch hit) {
        return hit.kind() == net.sf.saxon.s9api.XdmNodeKind.ATTRIBUTE ? hit.attrName() : null;
    }

    /**
     * The model element of a query hit: its positional path (local names, 1-based positions among
     * same-named siblings) walked from the root; an attribute or text node stands for its element.
     */
    static org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlElement resolveHit(
            org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlElement root,
            org.fxt.freexmltoolkit.service.xmledit.XPathMatchLocator.NodeMatch hit) {
        if (root == null || hit == null || hit.path() == null || hit.path().isEmpty()) {
            return null;
        }
        var steps = hit.path();
        if (!localName(root).equals(steps.getFirst().localName())) {
            return null;
        }
        var current = root;
        for (int i = 1; i < steps.size(); i++) {
            var step = steps.get(i);
            int seen = 0;
            org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlElement next = null;
            for (var child : current.getChildElements()) {
                if (localName(child).equals(step.localName()) && ++seen == step.position()) {
                    next = child;
                    break;
                }
            }
            if (next == null) {
                return null;
            }
            current = next;
        }
        return current;
    }

    private static String localName(org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlElement element) {
        String name = element.getName();
        int colon = name.indexOf(':');
        return colon >= 0 ? name.substring(colon + 1) : name;
    }

    /** Selects an XSD node in the current view, expanding the way to it; the Overview selects its top-level component. */
    private void revealXsdNode(XsdNode node) {
        currentSelection = node;
        if (viewMode == ViewMode.TREE && treeView != null) {
            treeView.revealNode(node);
        } else if (viewMode == ViewMode.GRAPHIC && xsdGraphView != null) {
            java.util.LinkedList<XsdNode> path = new java.util.LinkedList<>();
            for (XsdNode n = node; n != null && !(n instanceof org.fxt.freexmltoolkit.controls.v2.model.XsdSchema);
                 n = n.getParent()) {
                path.addFirst(n);
            }
            if (!xsdGraphView.revealModelPath(path)) {
                xsdGraphView.selectModelNode(node);
            }
        } else if (viewMode == ViewMode.OVERVIEW && schemaOverview != null) {
            XsdNode top = node;
            while (top.getParent() != null && !(top.getParent() instanceof org.fxt.freexmltoolkit.controls.v2.model.XsdSchema)) {
                top = top.getParent();
            }
            schemaOverview.select(top);
        }
        selectionCallback.run();
    }

    /**
     * @return the child-element index path from {@code root} to {@code target} (empty list if
     * {@code target == root}), or {@code null} if {@code target} is null or not under {@code root}.
     */
    private static java.util.List<Integer> indexPath(
            org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlElement root,
            org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlElement target) {
        if (target == null || root == null) {
            return null;
        }
        java.util.LinkedList<Integer> path = new java.util.LinkedList<>();
        org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlElement cur = target;
        while (cur != null && cur != root) {
            if (!(cur.getParent() instanceof org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlElement pe)) {
                return null;
            }
            int idx = elementIndex(pe, cur);
            if (idx < 0) {
                return null;
            }
            path.addFirst(idx);
            cur = pe;
        }
        return cur == root ? path : null;
    }

    /** Navigates the child-element index {@code path} from {@code root}; {@code null} if out of range. */
    private static org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlElement navigate(
            org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlElement root,
            java.util.List<Integer> path) {
        if (root == null || path == null) {
            return null;
        }
        org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlElement cur = root;
        for (int idx : path) {
            cur = childElementAt(cur, idx);
            if (cur == null) {
                return null;
            }
        }
        return cur;
    }

    /**
     * @return the index of {@code child} among the child elements of {@code parent}, or -1 - without copying the
     *         children into a list (a 500 MB document's root has millions: a copy on every caret move)
     */
    private static int elementIndex(org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlElement parent,
                                    org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlElement child) {
        int index = 0;
        for (var node : parent.getChildren()) {
            if (node == child) {
                return index;
            }
            if (node instanceof org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlElement) {
                index++;
            }
        }
        return -1;
    }

    /** @return the {@code index}-th child element of {@code parent}, or null - without copying the children */
    private static org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlElement childElementAt(
            org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlElement parent, int index) {
        if (index < 0) {
            return null;
        }
        int seen = 0;
        for (var node : parent.getChildren()) {
            if (node instanceof org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlElement element) {
                if (seen == index) {
                    return element;
                }
                seen++;
            }
        }
        return null;
    }

    /**
     * XSD counterpart of {@link #resolveCaretXmlNode()}: resolves the {@link XsdNode} at the
     * current text caret and publishes it as the active selection, so the inspector shows it
     * editable in the Text view (Tree/Graphic already do). {@code XsdNode} carries no source line,
     * so the caret line is mapped against a transient line-aware parse of the CURRENT text (cached
     * by text), and the resulting structural index path is navigated in the shared XSD model —
     * keeping node identity and undo history intact. The XSD model is a 1:1 mirror of the
     * {@code xs:*} element tree except that {@code xs:annotation} is folded (no child node), so the
     * index path skips annotation elements on the source side and comment/annotation nodes on the
     * model side. Falls back to no selection (read-only caret/XPath) when malformed or off-element.
     */
    void resolveCaretXsdNode() {
        if (viewMode != ViewMode.TEXT || document.getFileType() != EditorFileType.XSD || xsdTextBehindModel) {
            return; // behind the model: the write-back maps the caret again
        }
        // Both parses (XSD model, caret map) run off the FX thread; the mapping below is cheap.
        ensureModelParsedAsync(() -> ensureCaretMapAsync(this::applyCaretXsdNode));
    }

    /** FX-thread half of {@link #resolveCaretXsdNode()}: maps the caret line with current models. */
    private void applyCaretXsdNode() {
        if (viewMode != ViewMode.TEXT) {
            return;
        }
        currentSelection = xsdNodeAtLine(view.getCodeArea().getCurrentParagraph() + 1);
        selectionCallback.run();
    }

    /**
     * Child-index path from {@code root} to {@code target} counting only structural {@code xs:*}
     * elements (skipping {@code xs:annotation}/{@code documentation}/{@code appinfo}), so it aligns
     * with the XSD model's children. {@code null} if target is null/not under root or is itself an
     * annotation-family element (which has no model node).
     */
    private static java.util.List<Integer> xsdSourceIndexPath(
            org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlElement root,
            org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlElement target) {
        if (target == null || root == null) {
            return null;
        }
        java.util.LinkedList<Integer> path = new java.util.LinkedList<>();
        org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlElement cur = target;
        while (cur != null && cur != root) {
            if (!(cur.getParent() instanceof org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlElement pe)) {
                return null;
            }
            int idx = -1;
            int i = 0;
            for (var child : pe.getChildElements()) {
                if (isXsdAnnotationLike(child)) {
                    continue;
                }
                if (child == cur) {
                    idx = i;
                    break;
                }
                i++;
            }
            if (idx < 0) {
                return null; // cur is an annotation-family element → no model node
            }
            path.addFirst(idx);
            cur = pe;
        }
        return cur == root ? path : null;
    }

    private static boolean isXsdAnnotationLike(
            org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlElement e) {
        String n = e.getName();
        return "annotation".equals(n) || "documentation".equals(n) || "appinfo".equals(n);
    }

    /** Navigates the structural-child index {@code path} from {@code root}; {@code null} if out of range. */
    private static XsdNode navigateXsd(XsdNode root, java.util.List<Integer> path) {
        if (root == null || path == null) {
            return null;
        }
        XsdNode cur = root;
        for (int idx : path) {
            XsdNode next = null;
            int i = 0;
            for (XsdNode child : cur.getChildren()) {
                if (isNonStructuralXsd(child)) {
                    continue;
                }
                if (i == idx) {
                    next = child;
                    break;
                }
                i++;
            }
            if (next == null) {
                return null;
            }
            cur = next;
        }
        return cur;
    }

    /** Comment/annotation-family nodes are not counted when index-aligning with the source tree. */
    private static boolean isNonStructuralXsd(XsdNode n) {
        org.fxt.freexmltoolkit.controls.v2.model.XsdNodeType t = n.getNodeType();
        return t == org.fxt.freexmltoolkit.controls.v2.model.XsdNodeType.COMMENT
                || t == org.fxt.freexmltoolkit.controls.v2.model.XsdNodeType.ANNOTATION
                || t == org.fxt.freexmltoolkit.controls.v2.model.XsdNodeType.DOCUMENTATION
                || t == org.fxt.freexmltoolkit.controls.v2.model.XsdNodeType.APPINFO;
    }

    /**
     * Finds the deepest element whose start tag begins on or before {@code line} (1-based) — the
     * element with the greatest {@code sourceLineNumber <= line}. Source line numbers are
     * populated by {@code StreamingXmlParser}. Returns {@code null} if none qualifies.
     */
    private static org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlElement findElementByLine(
            org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlElement root, int line) {
        if (root == null) {
            return null;
        }
        // Start lines grow in document order, so the answer lies under the last child that starts on
        // or before the line: descend there instead of visiting every element (a full walk over the
        // 4 million elements of a 150-MB document took a second on every caret move).
        org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlElement best =
                root.getSourceLineNumber() > 0 && root.getSourceLineNumber() <= line ? root : null;
        org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlElement current = root;
        while (current != null) {
            org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlElement next = null;
            java.util.List<org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlNode> children = current.getChildren();
            for (int i = children.size() - 1; i >= 0; i--) {
                if (children.get(i) instanceof org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlElement child) {
                    int childLine = child.getSourceLineNumber();
                    if (childLine <= 0) {
                        return findElementByLineFully(root, line); // no line numbers: visit everything
                    }
                    if (childLine <= line) {
                        next = child;
                        break;
                    }
                }
            }
            if (next != null) {
                best = next;
            }
            current = next;
        }
        return best;
    }

    /** {@link #findElementByLine} by visiting every element (for a tree without line numbers). */
    private static org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlElement findElementByLineFully(
            org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlElement root, int line) {
        org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlElement[] best =
                new org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlElement[1];
        collectBestByLine(root, line, best);
        return best[0];
    }

    private static void collectBestByLine(
            org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlElement element, int line,
            org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlElement[] best) {
        int elementLine = element.getSourceLineNumber();
        if (elementLine > 0 && elementLine <= line
                && (best[0] == null || elementLine >= best[0].getSourceLineNumber())) {
            best[0] = element;
        }
        for (org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlNode child : element.getChildren()) {
            if (child instanceof org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlElement childElement) {
                collectBestByLine(childElement, line, best);
            }
        }
    }

    private void renderStructured() {
        // The Graphic view (Canvas XsdGraphView) is bound to the model at build
        // time and redraws itself from PropertyChangeEvents, so only the Tree
        // needs an explicit refresh here.
        if (viewMode == ViewMode.OVERVIEW && schemaOverview != null) {
            schemaOverview.setContext(editorContext);
            return;
        }
        if (viewMode != ViewMode.TREE || treeView == null) {
            return;
        }
        if (editorContext != null) {
            treeView.setSchema(editorContext.getSchema());
        } else {
            treeView.setXsdFromText(view.getText(), document.getPath());
        }
    }

    boolean executeAndApply(
            org.fxt.freexmltoolkit.controls.v2.editor.commands.XsdCommand command) {
        if (editorContext == null) {
            return false;
        }
        boolean ok = editorContext.getCommandManager().executeCommand(command);
        if (ok) {
            applyModelChange();
        }
        return ok;
    }

    /** Deletes the node via the command stack and round-trips the model to text. */
    boolean deleteNode(XsdNode node) {
        if (node == null || node.getParent() == null) {
            return false;
        }
        // In the Tree the next shown sibling (else the previous one, else the parent) takes over the
        // selection, so Delete can be pressed again - as in the XML and JSON Trees
        XsdNode next = viewMode == ViewMode.TREE && treeView != null ? treeView.neighbourAfterDelete(node) : null;
        boolean ok = executeAndApply(
                new org.fxt.freexmltoolkit.controls.v2.editor.commands.DeleteNodeCommand(node));
        if (ok && next != null) {
            reselect(next);
        }
        return ok;
    }

    boolean addElement(XsdNode parent, String name) {
        if (parent == null || name == null || name.isBlank()
                || !permits(I18n.t("EditorTab.add-element"), org.fxt.freexmltoolkit.controls.v2.editor.commands.XsdEditRules.addElement(parent))) {
            return false;
        }
        return executeAndApply(
                new org.fxt.freexmltoolkit.controls.v2.editor.commands.AddElementCommand(parent, name.trim()));
    }

    /**
     * Declares a new top-level type and opens it in its type editor tab.
     *
     * @return whether the type was added
     */
    boolean addGlobalType(org.fxt.freexmltoolkit.controls.v2.editor.commands.AddGlobalTypeCommand.Kind kind,
                          String name) {
        ensureModelParsed();
        if (editorContext == null || editorContext.getSchema() == null || kind == null
                || !permits(I18n.t("EditorTab.new-type"), org.fxt.freexmltoolkit.controls.v2.editor.commands.XsdEditRules
                .addGlobalType(editorContext.getSchema(), name))) {
            return false;
        }
        String typeName = name.trim();
        boolean ok = executeAndApply(new org.fxt.freexmltoolkit.controls.v2.editor.commands.AddGlobalTypeCommand(
                editorContext.getSchema(), kind, typeName));
        if (ok && openTypeEditorCallback != null) {
            javafx.application.Platform.runLater(() -> openTypeEditorCallback.accept(typeName));
        }
        return ok;
    }

    /** Asks for kind and name of a new top-level type, then adds it ({@link #addGlobalType}). */
    boolean promptGlobalType(org.fxt.freexmltoolkit.controls.v2.editor.commands.AddGlobalTypeCommand.Kind kind) {
        ensureModelParsed();
        if (editorContext == null || editorContext.getSchema() == null) {
            return false;
        }
        return org.fxt.freexmltoolkit.controls.shell.schema.NewTypeDialog
                .ask(ruleWindow(), editorContext.getSchema(), kind)
                .map(answer -> addGlobalType(answer.kind(), answer.name()))
                .orElse(false);
    }

    boolean addComment(XsdNode parent, String content) {
        if (parent == null || content == null || content.isBlank()) {
            return false;
        }
        return executeAndApply(
                new org.fxt.freexmltoolkit.controls.v2.editor.commands.AddCommentCommand(parent, content.trim()));
    }

    boolean addContainerElement(XsdNode parent, String name) {
        if (parent == null || name == null || name.isBlank()
                || !permits(I18n.t("EditorTab.add-container-element"), org.fxt.freexmltoolkit.controls.v2.editor.commands.XsdEditRules.addElement(parent))) {
            return false;
        }
        return executeAndApply(
                new org.fxt.freexmltoolkit.controls.v2.editor.commands.AddContainerElementCommand(
                        parent, name.trim()));
    }

    boolean renameNode(XsdNode node, String newName) {
        if (node == null || newName == null || newName.isBlank()) {
            return false;
        }
        return executeAndApply(
                new org.fxt.freexmltoolkit.controls.v2.editor.commands.RenameNodeCommand(node, newName.trim()));
    }

    boolean changeCardinality(XsdNode node, int min, int max) {
        if (node == null || min < 0 || (max >= 0 && max < min)) {
            return false;
        }
        return executeAndApply(
                new org.fxt.freexmltoolkit.controls.v2.editor.commands.ChangeCardinalityCommand(node, min, max));
    }

    boolean addElement(XsdNode parent, org.fxt.freexmltoolkit.controls.v2.editor.commands.NewElementSpec spec) {
        if (parent == null || spec == null
                || !permits(I18n.t("EditorTab.add-element"), org.fxt.freexmltoolkit.controls.v2.editor.commands.XsdEditRules.newElement(parent, spec))) {
            return false;
        }
        return executeAndApply(org.fxt.freexmltoolkit.controls.v2.editor.commands.AddElementCommand.of(parent, spec));
    }

    boolean addAttribute(XsdNode parent, org.fxt.freexmltoolkit.controls.v2.editor.commands.NewAttributeSpec spec) {
        if (parent == null || spec == null
                || !permits(I18n.t("EditorTab.add-attribute"), org.fxt.freexmltoolkit.controls.v2.editor.commands.XsdEditRules.newAttribute(parent, spec))) {
            return false;
        }
        return executeAndApply(org.fxt.freexmltoolkit.controls.v2.editor.commands.AddAttributeCommand.of(parent, spec));
    }

    boolean addAttribute(XsdNode parent, String name) {
        if (parent == null || name == null || name.isBlank()
                || !permits(I18n.t("EditorTab.add-attribute"), org.fxt.freexmltoolkit.controls.v2.editor.commands.XsdEditRules.addAttribute(parent))) {
            return false;
        }
        return executeAndApply(
                new org.fxt.freexmltoolkit.controls.v2.editor.commands.AddAttributeCommand(parent, name.trim()));
    }

    boolean addSequence(XsdNode node) {
        return addCompositor(node, "sequence");
    }

    boolean addChoice(XsdNode node) {
        return addCompositor(node, "choice");
    }

    boolean addAll(XsdNode node) {
        return addCompositor(node, "all");
    }

    /** Adds a compositor after checking the rules; a typed element may drop its type (confirmed). */
    private boolean addCompositor(XsdNode node, String kind) {
        if (!(node instanceof org.fxt.freexmltoolkit.controls.v2.model.XsdElement element)) {
            return false;
        }
        var resolved = org.fxt.freexmltoolkit.controls.shell.schema.EditRuleDialogs.resolve(ruleWindow(), I18n.t("EditorTab.add-kind", capitalize(kind)),
                org.fxt.freexmltoolkit.controls.v2.editor.commands.XsdEditRules.addCompositor(element, kind));
        if (resolved.isEmpty()) {
            return false;
        }
        boolean replace = resolved.get();
        var command = switch (kind) {
            case "choice" -> org.fxt.freexmltoolkit.controls.v2.editor.commands.AddCompositorCommand.choice(element);
            case "all" -> org.fxt.freexmltoolkit.controls.v2.editor.commands.AddCompositorCommand.all(element);
            default -> org.fxt.freexmltoolkit.controls.v2.editor.commands.AddCompositorCommand.sequence(element);
        };
        return executeAndApply(replace ? command.replacingType() : command);
    }

    private static String capitalize(String s) {
        return s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    /** @return whether an edit with this verdict may run as is (shows the reason when blocked). */
    private boolean permits(String title, org.fxt.freexmltoolkit.controls.v2.editor.commands.EditCheck check) {
        if (check.isBlocked()) {
            org.fxt.freexmltoolkit.controls.shell.schema.EditRuleDialogs.showBlocked(ruleWindow(), title, check);
            return false;
        }
        return true;
    }

    private javafx.stage.Window ruleWindow() {
        return getTabPane() != null && getTabPane().getScene() != null
                ? getTabPane().getScene().getWindow() : null;
    }

    boolean duplicate(XsdNode node) {
        if (node == null || node.getParent() == null) {
            return false;
        }
        return executeAndApply(
                new org.fxt.freexmltoolkit.controls.v2.editor.commands.DuplicateNodeCommand(node));
    }

    /** Pastes the shell clipboard's node under {@code target} (cut originals are removed). */
    boolean pasteNode(XsdNode target) {
        if (target == null || !clipboard.hasContent()
                || !permits(I18n.t("EditorTab.paste"), org.fxt.freexmltoolkit.controls.v2.editor.commands.XsdEditRules.paste(target, clipboard.getClipboardNode()))) {
            return false;
        }
        return executeAndApply(
                new org.fxt.freexmltoolkit.controls.v2.editor.commands.PasteNodeCommand(clipboard, target));
    }

    /** Reorders a node among its siblings by {@code delta} (-1 = up, +1 = down). */
    boolean moveNode(XsdNode node, int delta) {
        if (node == null || node.getParent() == null) {
            return false;
        }
        XsdNode parent = node.getParent();
        int index = parent.getChildren().indexOf(node);
        int target = index + delta;
        if (index < 0 || target < 0 || target >= parent.getChildren().size()) {
            return false; // already at the boundary
        }
        return executeAndApply(
                new org.fxt.freexmltoolkit.controls.v2.editor.commands.MoveNodeCommand(node, parent, target));
    }

    boolean changeType(XsdNode node, String newType) {
        if (editorContext == null || node == null || newType == null || newType.isBlank()) {
            return false;
        }
        String type = newType.trim();
        var resolved = org.fxt.freexmltoolkit.controls.shell.schema.EditRuleDialogs.resolve(ruleWindow(), I18n.t("EditorTab.change-type"),
                org.fxt.freexmltoolkit.controls.v2.editor.commands.XsdEditRules.changeType(node, type));
        return resolved.isPresent() && executeAndApply(resolved.get()
                ? org.fxt.freexmltoolkit.controls.v2.editor.commands.ChangeTypeCommand.replacingInlineType(editorContext, node, type)
                : new org.fxt.freexmltoolkit.controls.v2.editor.commands.ChangeTypeCommand(editorContext, node, type));
    }

    /** @return whether {@code target} accepts the clipboard's node (for the context menu's Paste). */
    boolean canPasteInto(XsdNode target) {
        return clipboard.hasContent()
                && !org.fxt.freexmltoolkit.controls.v2.editor.commands.XsdEditRules.paste(target, clipboard.getClipboardNode()).isBlocked();
    }

    boolean changeUse(XsdNode node, String use) {
        if (editorContext == null || node == null || use == null) {
            return false;
        }
        return executeAndApply(new org.fxt.freexmltoolkit.controls.v2.editor.commands.ChangeUseCommand(
                editorContext, node, use));
    }

    boolean changeForm(XsdNode node, String form) {
        if (editorContext == null || node == null || form == null) {
            return false;
        }
        return executeAndApply(new org.fxt.freexmltoolkit.controls.v2.editor.commands.ChangeFormCommand(
                editorContext, node, form));
    }

    boolean changeConstraints(XsdNode node, boolean nillable, boolean abstractFlag, String fixed) {
        if (editorContext == null || node == null) {
            return false;
        }
        if (node instanceof org.fxt.freexmltoolkit.controls.v2.model.XsdAttribute attribute) {
            // The Inspector shows "fixed" for attributes too; nillable/abstract do not apply there.
            // Leaving the field unchanged must not add an undo step.
            return java.util.Objects.equals(attribute.getFixed(),
                    org.fxt.freexmltoolkit.controls.v2.editor.commands.ChangeFixedValueCommand.normalize(fixed))
                    || executeAndApply(new org.fxt.freexmltoolkit.controls.v2.editor.commands.ChangeFixedValueCommand(
                            editorContext, node, fixed));
        }
        return node instanceof org.fxt.freexmltoolkit.controls.v2.model.XsdElement
                && executeAndApply(new org.fxt.freexmltoolkit.controls.v2.editor.commands.ChangeConstraintsCommand(
                        editorContext, node, nillable, abstractFlag, fixed));
    }

    boolean changeSubstitutionGroup(XsdNode node, String substitutionGroup) {
        if (editorContext == null || node == null) {
            return false;
        }
        return executeAndApply(
                new org.fxt.freexmltoolkit.controls.v2.editor.commands.ChangeSubstitutionGroupCommand(
                        editorContext, node, substitutionGroup));
    }

    boolean changeDefaultValue(XsdNode node, String defaultValue) {
        if (editorContext == null || node == null) {
            return false;
        }
        return executeAndApply(new org.fxt.freexmltoolkit.controls.v2.editor.commands.ChangeDefaultValueCommand(
                editorContext, node, defaultValue));
    }

    boolean changeBlock(XsdNode node, String block) {
        if (editorContext == null || node == null) {
            return false;
        }
        return executeAndApply(new org.fxt.freexmltoolkit.controls.v2.editor.commands.ChangeBlockCommand(
                editorContext, node, block));
    }

    boolean changeFinal(XsdNode node, String finalValue) {
        if (editorContext == null || node == null) {
            return false;
        }
        return executeAndApply(new org.fxt.freexmltoolkit.controls.v2.editor.commands.ChangeFinalCommand(
                editorContext, node, finalValue));
    }

    boolean changeMixed(XsdNode node, boolean mixed) {
        if (editorContext == null || node == null) {
            return false;
        }
        return executeAndApply(new org.fxt.freexmltoolkit.controls.v2.editor.commands.ChangeMixedCommand(
                editorContext, node, mixed));
    }

    boolean changeRef(XsdNode node, String ref) {
        if (editorContext == null || node == null || !permits(I18n.t("EditorTab.change-reference"), org.fxt.freexmltoolkit.controls.v2.editor.commands.XsdEditRules.changeRef(node, ref))) {
            return false;
        }
        return executeAndApply(new org.fxt.freexmltoolkit.controls.v2.editor.commands.ChangeRefCommand(
                editorContext, node, ref));
    }

    boolean changeWildcard(XsdNode node, String namespace,
            org.fxt.freexmltoolkit.controls.v2.model.XsdAny.ProcessContents processContents) {
        if (editorContext == null || node == null) {
            return false;
        }
        return executeAndApply(new org.fxt.freexmltoolkit.controls.v2.editor.commands.ChangeWildcardCommand(
                editorContext, node, namespace, processContents));
    }

    boolean changeSchemaProperty(XsdNode node,
            org.fxt.freexmltoolkit.controls.v2.editor.commands.ChangeSchemaPropertyCommand.Property property,
            String value) {
        if (editorContext == null || node == null) {
            return false;
        }
        return executeAndApply(new org.fxt.freexmltoolkit.controls.v2.editor.commands.ChangeSchemaPropertyCommand(
                editorContext, node, property, value));
    }

    boolean addIdentityConstraint(XsdNode node,
            org.fxt.freexmltoolkit.controls.v2.editor.commands.AddIdentityConstraintCommand.Kind kind,
            String name, String selectorXpath, java.util.List<String> fieldXpaths, String refer) {
        if (editorContext == null || node == null) {
            return false;
        }
        try {
            return executeAndApply(
                    new org.fxt.freexmltoolkit.controls.v2.editor.commands.AddIdentityConstraintCommand(
                            editorContext, node, kind, name, selectorXpath, fieldXpaths, refer));
        } catch (IllegalArgumentException e) {
            return false; // invalid input (missing name/selector/field) — ignored
        }
    }

    boolean addSchemaReference(XsdNode node,
            org.fxt.freexmltoolkit.controls.v2.editor.commands.AddSchemaReferenceCommand.Kind kind,
            String namespace, String schemaLocation) {
        if (editorContext == null || node == null) {
            return false;
        }
        try {
            return executeAndApply(
                    new org.fxt.freexmltoolkit.controls.v2.editor.commands.AddSchemaReferenceCommand(
                            editorContext, node, kind, namespace, schemaLocation));
        } catch (IllegalArgumentException e) {
            return false; // invalid input (missing schema location) — ignored
        }
    }

    boolean changeDocumentation(XsdNode node, String documentation) {
        if (editorContext == null || node == null) {
            return false;
        }
        return executeAndApply(
                new org.fxt.freexmltoolkit.controls.v2.editor.commands.ChangeDocumentationCommand(
                        editorContext, node, documentation));
    }

    boolean changeAppinfo(XsdNode node, String appinfo) {
        if (editorContext == null || node == null) {
            return false;
        }
        return executeAndApply(
                new org.fxt.freexmltoolkit.controls.v2.editor.commands.ChangeAppinfoCommand(
                        editorContext, node, appinfo));
    }

    boolean changeAppinfo(XsdNode node, org.fxt.freexmltoolkit.controls.v2.model.XsdAppInfo appinfo) {
        if (editorContext == null || node == null) {
            return false;
        }
        return executeAndApply(
                new org.fxt.freexmltoolkit.controls.v2.editor.commands.ChangeAppinfoCommand(
                        editorContext, node, appinfo));
    }

    boolean changeDocumentations(XsdNode node,
            java.util.List<org.fxt.freexmltoolkit.controls.v2.model.XsdDocumentation> docs) {
        if (editorContext == null || node == null || docs == null) {
            return false;
        }
        return executeAndApply(
                new org.fxt.freexmltoolkit.controls.v2.editor.commands.ChangeDocumentationsCommand(
                        editorContext, node, docs));
    }

    boolean editComment(XsdNode node, String content) {
        if (editorContext == null
                || !(node instanceof org.fxt.freexmltoolkit.controls.v2.model.XsdComment comment)) {
            return false;
        }
        return executeAndApply(
                new org.fxt.freexmltoolkit.controls.v2.editor.commands.EditCommentCommand(comment, content));
    }


    boolean editFacet(org.fxt.freexmltoolkit.controls.v2.model.XsdFacet facet, String newValue) {
        if (editorContext == null || facet == null || newValue == null) {
            return false;
        }
        return executeAndApply(new org.fxt.freexmltoolkit.controls.v2.editor.commands.EditFacetCommand(
                facet, newValue));
    }

    boolean deleteFacet(org.fxt.freexmltoolkit.controls.v2.model.XsdFacet facet) {
        if (editorContext == null || facet == null
                || !(facet.getParent()
                        instanceof org.fxt.freexmltoolkit.controls.v2.model.XsdRestriction restriction)) {
            return false;
        }
        return executeAndApply(new org.fxt.freexmltoolkit.controls.v2.editor.commands.DeleteFacetCommand(
                restriction, facet));
    }

    boolean addFacet(org.fxt.freexmltoolkit.controls.v2.model.XsdFacetType type, String value) {
        return addFacet(currentSelection, type, value);
    }

    /** Adds a facet to {@code node}'s restriction (pattern/enumeration/assertion create one). */
    boolean addFacet(XsdNode node, org.fxt.freexmltoolkit.controls.v2.model.XsdFacetType type, String value) {
        if (editorContext == null || node == null || type == null || value == null) {
            return false;
        }
        XsdNode currentSelection = node;
        org.fxt.freexmltoolkit.controls.v2.model.XsdRestriction restriction =
                org.fxt.freexmltoolkit.controls.shell.schema.SchemaFacets.findRestriction(currentSelection);
        if (restriction != null) {
            return executeAndApply(new org.fxt.freexmltoolkit.controls.v2.editor.commands.AddFacetCommand(
                    restriction, type, value));
        }
        // No restriction yet: pattern/enumeration/assertion commands create one from the node.
        return switch (type) {
            case PATTERN -> executeAndApply(
                    new org.fxt.freexmltoolkit.controls.v2.editor.commands.AddPatternCommand(
                            editorContext, currentSelection, value));
            case ENUMERATION -> executeAndApply(
                    new org.fxt.freexmltoolkit.controls.v2.editor.commands.AddEnumerationCommand(
                            editorContext, currentSelection, value));
            case ASSERTION -> executeAndApply(
                    new org.fxt.freexmltoolkit.controls.v2.editor.commands.AddAssertionCommand(
                            editorContext, currentSelection, value));
            default -> false;
        };
    }

    /** Restores selection to {@code node} after a property edit (re-selects it in the view). */
    void reselect(XsdNode node) {
        currentSelection = node;
        if (viewMode == ViewMode.TREE && treeView != null) {
            treeView.selectNode(node);
        } else if (viewMode == ViewMode.GRAPHIC && xsdGraphView != null) {
            xsdGraphView.selectModelNode(node);
        } else if (viewMode == ViewMode.OVERVIEW && schemaOverview != null) {
            schemaOverview.select(node);
        } else if (viewMode == ViewMode.TEXT && document.getFileType() == EditorFileType.XSD) {
            placeCaretOnXsdNode(node);
        }
    }

    /**
     * Text view of a schema after a model edit: the text was written back from the model (with the
     * serializer's layout the edited region can be large), so the caret's old offset may now lie in
     * another node and the caret mapping would select that one. Put the caret on the start tag of
     * the edited node instead - the mapping then selects it again.
     *
     * @return whether the node was found in the text (else the caret is left where it is)
     */
    boolean placeCaretOnXsdNode(XsdNode node) {
        if (xsdTextBehindModel && node != null && inSchemaTree(node)) {
            pendingCaretNode = node; // placed once the text holds the edit
            currentSelection = node;
            return true;
        }
        String text = view.getText();
        if (node == null || text == null || text.length() > TEXT_RANGE_SCAN_LIMIT || !inSchemaTree(node)) {
            return false;
        }
        java.util.List<Integer> path = node instanceof org.fxt.freexmltoolkit.controls.v2.model.XsdSchema
                ? java.util.List.of() : xsdModelIndexPath(node);
        if (path == null) {
            return false;
        }
        var range = org.fxt.freexmltoolkit.controls.shared.utilities.XmlElementAtCaret.rangeOf(text, path, XSD_TEXT_SKIP);
        if (range.isEmpty()) {
            return false;
        }
        var area = view.getCodeArea();
        int target = Math.min(range.get().start(), area.getLength());
        if (area.getCaretPosition() != target) {
            area.moveTo(target);
            area.requestFollowCaret();
        }
        currentSelection = node;
        return true;
    }

    /** @return whether {@code node} is still part of the edited schema (not deleted by the edit) */
    private boolean inSchemaTree(XsdNode node) {
        XsdNode current = node;
        while (current.getParent() != null) {
            current = current.getParent();
        }
        return editorContext != null && current == editorContext.getSchema();
    }

    boolean undoStructured() {
        if (editorContext != null && editorContext.getCommandManager().undo()) {
            applyModelChange();
            return true;
        }
        return false;
    }

    /** Undo on the shared XML-instance context; round-trips the reverted model to text. */
    boolean undoXml() {
        if (xmlEditorContext != null && xmlEditorContext.undo()) {
            currentXmlSelection = null;
            onXmlModelChanged();
            refreshXmlTreeAfterHistoryStep();
            return true;
        }
        return false;
    }

    /** Redo on the shared XML-instance context; round-trips the re-applied model to text. */
    boolean redoXml() {
        if (xmlEditorContext != null && xmlEditorContext.redo()) {
            currentXmlSelection = null;
            onXmlModelChanged();
            refreshXmlTreeAfterHistoryStep();
            return true;
        }
        return false;
    }

    /** Undo on the shared JSON context; round-trips the reverted model to text. */
    boolean undoJson() {
        if (jsonEditorContext != null && jsonEditorContext.undo()) {
            currentJsonSelection = null;
            roundTripJsonModelToText();
            return true;
        }
        return false;
    }

    /** Redo on the shared JSON context; round-trips the re-applied model to text. */
    boolean redoJson() {
        if (jsonEditorContext != null && jsonEditorContext.redo()) {
            currentJsonSelection = null;
            roundTripJsonModelToText();
            return true;
        }
        return false;
    }

    /**
     * Delete in the JSON Tree: removes the property / item completely (one undo step, written into
     * the text) and selects its next sibling, else the previous one, else the parent. The root
     * value stays.
     */
    void deleteFromJsonTree(org.fxt.freexmltoolkit.controls.jsoneditor.model.JsonNode node) {
        var next = node == null ? null
                : org.fxt.freexmltoolkit.controls.jsoneditor.view.JsonTreeView.neighbourAfterDelete(node);
        if (next == null || !editJson(new org.fxt.freexmltoolkit.controls.jsoneditor.commands.DeleteNodeCommand(node))) {
            return; // no parent: the root value cannot go
        }
        currentJsonSelection = null;
        // the tree rebuilds from the context's modelChanged event on a later pulse: select after it
        javafx.application.Platform.runLater(() -> jsonTreeView.selectNode(next));
    }

    /** Executes a JSON command on the shared context and round-trips to text. */
    boolean editJson(org.fxt.freexmltoolkit.controls.jsoneditor.commands.JsonCommand command) {
        if (command == null) {
            return false;
        }
        ensureJsonModelParsed();
        if (jsonEditorContext == null || !jsonEditorContext.executeCommand(command)) {
            return false;
        }
        roundTripJsonModelToText();
        return true;
    }

    boolean redoStructured() {
        if (editorContext != null && editorContext.getCommandManager().redo()) {
            applyModelChange();
            return true;
        }
        return false;
    }

    private void applyModelChange() {
        roundTripModelToText();
        currentSelection = null;
        renderStructured();
    }

    /**
     * From this size on a schema edit is written into the text on a worker: serializing and merging took 0.4 s for
     * 5 MB and 2 s for 20 MB on the FX thread, for every single edit.
     */
    static int deferredXsdRoundTripChars = 1024 * 1024; // not final: tests lower it

    /** True while edits of a large schema's model are not yet written into the text. */
    private boolean xsdTextBehindModel;
    /** Counts the model changes handed to {@link #roundTripModelToText()}; a write-back of an older one is dropped. */
    private long xsdModelRevision;
    private boolean xsdWriteBackRunning;
    /** Whether the document was dirty before the edits now being written back. */
    private boolean dirtyBeforeXsdWriteBack;
    /** The Text view is read-only until the write-back ends: typing would make the text win over the model edits. */
    private boolean textLockedForWriteBack;
    /** Completes once the model edits are in the text (see {@link #textCurrentAsync()}). */
    private CompletableFuture<Void> xsdTextCurrent;
    /** The edited node the Text view puts the caret on once the text holds the edit. */
    private XsdNode pendingCaretNode;

    /** @return whether model edits (grid, diagram, Inspector) are waiting to be written into the text */
    boolean isTextBehindModel() {
        return xmlTextBehindModel || xsdTextBehindModel
                || roundTripDebounce.getStatus() == javafx.animation.Animation.Status.RUNNING;
    }

    /**
     * Writes waiting model edits into the text, off the FX thread for a large document.
     *
     * @return completes on the FX thread once the text holds every model edit (at once when it does)
     */
    CompletableFuture<Void> textCurrentAsync() {
        flushPendingDiagramRoundTrip();
        if (!xsdTextBehindModel) {
            return xmlTextCurrentAsync();
        }
        if (xsdTextCurrent == null) {
            xsdTextCurrent = new CompletableFuture<>();
        }
        return xsdTextCurrent;
    }

    /** The text no longer lags behind the schema model: written back, or replaced (the text then wins). */
    private void markXsdTextCurrent() {
        if (!xsdTextBehindModel) {
            return;
        }
        xsdTextBehindModel = false;
        if (xsdTextCurrent != null) {
            CompletableFuture<Void> done = xsdTextCurrent;
            xsdTextCurrent = null;
            Platform.runLater(() -> done.complete(null)); // not inline, see markXmlTextCurrent
        }
    }

    /** Writes the current model back into the editor text and marks it dirty: at once, or on a worker for a large schema. */
    private void roundTripModelToText() {
        roundTripDebounce.stop(); // we are doing the work now; cancel any pending run
        if (editorContext == null) {
            return;
        }
        xsdModelRevision++;
        if (view.getCodeArea().getLength() < deferredXsdRoundTripChars) {
            writeXsdModelNow();
            return;
        }
        if (!xsdTextBehindModel) {
            dirtyBeforeXsdWriteBack = document.isDirty();
            xsdTextBehindModel = true;
        }
        document.setDirty(true);
        writeBackXsdModelAsync();
    }

    /** Read-only with the loading overlay while the Text view waits for the model edits. */
    private void lockTextUntilWrittenBack() {
        if (!textLockedForWriteBack && view.getCodeArea().isEditable()) {
            textLockedForWriteBack = true;
            view.getCodeArea().setEditable(false);
            beginLoading();
        }
    }

    /**
     * {@link #writeXsdModelNow()} on a worker, one at a time. The worker only reads the model; an edit meanwhile is
     * seen through the revision counters on the FX thread, the result is then dropped and the newer model written.
     * A synchronous {@link #text()} meanwhile simply wins.
     */
    private void writeBackXsdModelAsync() {
        if (viewMode == ViewMode.TEXT) {
            lockTextUntilWrittenBack();
        }
        if (xsdWriteBackRunning) {
            return; // it sees the newer revision when it is done
        }
        xsdWriteBackRunning = true;
        var ctx = editorContext;
        long modelRevision = xsdModelRevision;
        long revision = textRevision;
        var snapshot = view.getCodeArea().getContent().snapshot(); // immutable: readable off the FX thread
        Runnable work = () -> {
            SchemaText result = null;
            org.fxt.freexmltoolkit.controls.v2.editor.XmlCodeEditorV2.PreparedText prepared = null;
            try {
                result = SchemaText.of(ctx.getSchema(), snapshot.getText());
                prepared = view.prepareText(result.replacement());
            } catch (RuntimeException | StackOverflowError e) {
                result = null; // a model edit raced the read: the revision check below redoes it
            }
            SchemaText written = result;
            var doc = prepared;
            Platform.runLater(() -> {
                xsdWriteBackRunning = false;
                if (xsdTextBehindModel && !isAbandoned(this) && ctx == editorContext
                        && (modelRevision != xsdModelRevision || revision != textRevision)) {
                    writeBackXsdModelAsync(); // edited meanwhile: once more with the newer model
                    return;
                }
                if (textLockedForWriteBack) {
                    textLockedForWriteBack = false;
                    view.getCodeArea().setEditable(true);
                    endLoading();
                }
                if (isAbandoned(this) || !xsdTextBehindModel) {
                    return; // closed, or written synchronously / overwritten by a text change meanwhile
                }
                if (ctx != editorContext) {
                    markXsdTextCurrent(); // the edited model is gone (parsed again)
                } else if (written == null) {
                    writeXsdModelNow();
                } else {
                    applySchemaText(written, doc);
                }
                xsdTextWritten();
            });
        };
        try {
            org.fxt.freexmltoolkit.FxtGui.executorService.submit(work);
        } catch (java.util.concurrent.RejectedExecutionException e) {
            xsdWriteBackRunning = false;
            writeXsdModelNow();
        }
    }

    /** The Text view catches up with what was asked for while the text was behind the model. */
    private void xsdTextWritten() {
        XsdNode node = pendingCaretNode;
        java.util.List<Integer> reveal = pendingTextReveal;
        pendingCaretNode = null;
        pendingTextReveal = null;
        if (viewMode != ViewMode.TEXT) {
            return;
        }
        if (reveal != null) {
            revealPathInText(reveal);
        } else if (node != null) {
            placeCaretOnXsdNode(node);
        }
        xmlCaretDebounce.playFromStart();
    }

    /** Serializes the current model back into the editor text and marks it dirty. */
    private void writeXsdModelNow() {
        if (editorContext == null) {
            markXsdTextCurrent();
            return;
        }
        applySchemaText(SchemaText.of(editorContext.getSchema(), view.getText()), null);
    }

    /** Writes a serialized schema into the text; {@code prepared} is the replacement built on a worker, or null. */
    private void applySchemaText(SchemaText schemaText,
            org.fxt.freexmltoolkit.controls.v2.editor.XmlCodeEditorV2.PreparedText prepared) {
        boolean deferred = xsdTextBehindModel;
        markXsdTextCurrent(); // before the replacement: its text change must not look like an overwritten model
        if (schemaText.unchanged()) {
            if (deferred && !dirtyBeforeXsdWriteBack) {
                document.setDirty(false);
            }
            lastParsedText = schemaText.xml(); // already in sync; nothing to write
            lastParsedRevision = textRevision;
            return;
        }
        if (prepared != null) {
            view.replaceTextRegion(schemaText.start(), schemaText.end(), prepared);
        } else {
            view.replaceTextRegion(schemaText.start(), schemaText.end(), schemaText.replacement());
        }
        // The text now mirrors the model, so it must not look like an external edit (P2).
        lastParsedText = view.getText();
        lastParsedRevision = textRevision;
        document.setDirty(true);
    }

    /**
     * A schema model as text, and the region of the current text it replaces.
     *
     * @param start       first offset to replace in the current text
     * @param end         end of that region
     * @param replacement what goes there
     */
    private record SchemaText(String xml, int start, int end, String replacement) {

        boolean unchanged() {
            return start == end && replacement.isEmpty();
        }

        /** Serializes {@code schema} for a document whose text is {@code current}; callable on any thread. */
        static SchemaText of(org.fxt.freexmltoolkit.controls.v2.model.XsdSchema schema, String current) {
            var serializer = new org.fxt.freexmltoolkit.controls.v2.editor.serialization.XsdSerializer();
            // Keep the xs:include/xs:import directives but never write back the inlined external
            // content, so editing the main schema does not flatten its includes.
            serializer.setExcludeIncludedNodes(true);
            // Keep the user's layout: new fragments use the file's indentation, and only what the edit
            // changed is written into the text (everything else keeps its formatting, attribute order,
            // quotes and comments). When that cannot be done safely, the serialized schema is used.
            boolean preserve = current != null && current.length() <= FORMAT_PRESERVING_LIMIT;
            String unit = preserve ? org.fxt.freexmltoolkit.service.xmledit.FormatPreservingMerge.indentUnit(current) : null;
            if (unit != null) {
                serializer.setIndentString(unit);
            }
            String xml = serializer.serialize(schema);
            if (preserve) {
                String merged = org.fxt.freexmltoolkit.service.xmledit.FormatPreservingMerge.merge(current, xml);
                if (merged != null) {
                    xml = merged;
                }
            }
            // Thin diff layer (P6): rewrite only the region that actually changed, instead of
            // replacing the whole document — preserves the editor caret/scroll and avoids
            // re-styling untouched text.
            int[] region = TextDiff.minimalReplaceRegion(current, xml);
            return new SchemaText(xml, region[0], region[1], xml.substring(region[0], region[2]));
        }
    }

    /** Up to this size a schema edit is merged into the text keeping its formatting (two scans of it). */
    static final int FORMAT_PRESERVING_LIMIT = 20 * 1024 * 1024;

    /** Coalesces a burst of model-change events into a single debounced round-trip (P1). */
    void scheduleRoundTrip() {
        roundTripDebounce.playFromStart();
    }

    /** Runs a pending debounced round-trip immediately, if one is scheduled (P1). */
    private void flushPendingRoundTrip() {
        flushPendingDiagramRoundTrip();
        if (xmlTextBehindModel) {
            roundTripXmlModelToText();
        }
        if (xsdTextBehindModel) {
            writeXsdModelNow();
        }
    }

    /** Runs a pending debounced diagram (XSD) round-trip immediately, if one is scheduled. */
    private void flushPendingDiagramRoundTrip() {
        if (roundTripDebounce.getStatus() == javafx.animation.Animation.Status.RUNNING) {
            roundTripModelToText();
        }
    }

    private void ensureTree() {
        if (treeView == null) {
            treeView = new org.fxt.freexmltoolkit.controls.shell.schema.XsdTreeView();
            treeView.getSelectionModel().selectedItemProperty().addListener((obs, oldV, newV) -> {
                currentSelection = newV != null ? newV.getValue() : null;
                selectionCallback.run();
            });
            treeView.setEditActions(createEditActions());
            contentStack.getChildren().add(treeView);
        }
    }

    /**
     * (Re)builds the Canvas-based {@link org.fxt.freexmltoolkit.controls.v2.view.XsdGraphView}
     * editor over the current {@link #editorContext}, sharing its command stack and
     * selection so graphical edits, inspector edits and undo/redo are unified. The view
     * is rebuilt whenever the model is re-parsed (a new context) and reused otherwise.
     */
    private void ensureCanvasGraphic() {
        if (editorContext == null) {
            return;
        }
        if (xsdGraphView != null && xsdGraphView.getEditorContext() == editorContext) {
            return; // already bound to the current model
        }
        org.fxt.freexmltoolkit.controls.v2.view.XsdGraphView previous = xsdGraphView;
        if (previous != null) {
            contentStack.getChildren().remove(previous);
        }
        editorContext.setEditMode(true);
        org.fxt.freexmltoolkit.controls.v2.view.XsdGraphView built =
                new org.fxt.freexmltoolkit.controls.v2.view.XsdGraphView(editorContext);
        // The shell owns the inspector (right dock), so suppress the view's own
        // embedded properties panel to avoid a duplicate, overlapping panel.
        built.hideEmbeddedPropertiesPanel();
        // Match the Figma "Schema (graphical)" frame: no bulky second toolbar — just a
        // breadcrumb top-left and a small zoom pill at the bottom (the shell provides
        // the editor toolbar above).
        built.useMinimalChrome();
        // Wire the graphic view's "Open in Type Editor" context-menu actions to the shell's
        // type-editor tabs (named types only; anonymous inline types have no tab target).
        built.setOpenComplexTypeEditorCallback(ct -> openTypeEditorCallback.accept(ct.getName()));
        built.setOpenSimpleTypeEditorCallback(st -> openTypeEditorCallback.accept(st.getName()));
        built.getSelectionModel().addSelectionListener((oldSel, newSel) -> {
            var primary = built.getSelectionModel().getPrimarySelection();
            currentSelection = primary != null
                    && primary.getModelObject() instanceof XsdNode node ? node : null;
            selectionCallback.run();
        });
        // Round-trip graphical/internal edits (drag, right-click, keyboard) to the
        // text, coalescing bursts of model events into a single debounced run (P1).
        editorContext.getSchema().addPropertyChangeListener(evt -> {
            if (viewMode == ViewMode.GRAPHIC) {
                scheduleRoundTrip();
            }
        });
        xsdGraphView = built;
        contentStack.getChildren().add(xsdGraphView);
        if (previous != null) {
            built.adoptViewState(previous);
        }
    }

    /** The XSD Overview view (component table), built on first use. */
    org.fxt.freexmltoolkit.controls.shell.schema.overview.SchemaOverviewView schemaOverview;
    /** Host callback: switch to the Graphic view and select the node there. */
    java.util.function.Consumer<XsdNode> showInGraphicCallback = node -> { };
    /** Host callback: open a file in its own tab. */
    java.util.function.Consumer<Path> openFileCallback = path -> { };

    /**
     * Builds the Overview view on first use and binds it to the current model. Its edits run on
     * the shared {@link #editorContext}, so undo history is shared with Tree and Graphic.
     */
    private void ensureOverview() {
        if (editorContext == null) {
            return;
        }
        if (schemaOverview == null) {
            schemaOverview = new org.fxt.freexmltoolkit.controls.shell.schema.overview.SchemaOverviewView(
                    new org.fxt.freexmltoolkit.controls.shell.schema.overview.SchemaOverviewHost() {
                        @Override
                        public boolean execute(org.fxt.freexmltoolkit.controls.v2.editor.commands.XsdCommand command) {
                            return executeAndApply(command);
                        }

                        @Override
                        public void selectionChanged(XsdNode node) {
                            currentSelection = node;
                            selectionCallback.run();
                        }

                        @Override
                        public void openTypeEditor(String typeName) {
                            if (typeName != null && !typeName.isBlank()) {
                                openTypeEditorCallback.accept(typeName);
                            }
                        }

                        @Override
                        public void showInGraphic(XsdNode node) {
                            showInGraphicCallback.accept(node);
                        }

                        @Override
                        public void openReferencedFile(
                                org.fxt.freexmltoolkit.controls.v2.model.XsdSchemaReference reference) {
                            Path target = referencedFile(reference);
                            if (target != null) {
                                openFileCallback.accept(target);
                            }
                        }

                        @Override
                        public Path documentPath() {
                            return document.getPath();
                        }

                        @Override
                        public javafx.stage.Window window() {
                            return ruleWindow();
                        }
                    });
            contentStack.getChildren().add(schemaOverview);
        }
        schemaOverview.setContext(editorContext);
    }

    /** @return the local file an import/include points to (resolved, or relative to this document), or null */
    private Path referencedFile(org.fxt.freexmltoolkit.controls.v2.model.XsdSchemaReference reference) {
        if (reference.getResolvedPath() != null) {
            return reference.getResolvedPath();
        }
        String location = reference.getSchemaLocation();
        if (location == null || location.isBlank() || location.matches("(?i)https?:.*")) {
            return null;
        }
        try {
            Path base = document.getPath() != null ? document.getPath().getParent() : null;
            Path target = location.startsWith("file:") ? Path.of(java.net.URI.create(location))
                    : base != null ? base.resolve(location).normalize() : Path.of(location);
            return java.nio.file.Files.isRegularFile(target) ? target : null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** Editing actions shared by the Tree and Graphic views: run a command, then refresh selection. */
    private org.fxt.freexmltoolkit.controls.shell.schema.NodeEditActions createEditActions() {
        return new org.fxt.freexmltoolkit.controls.shell.schema.NodeEditActions() {
            @Override
            public void addElement(XsdNode parent, String name) {
                if (EditorTab.this.addElement(parent, name)) {
                    selectionCallback.run();
                }
            }

            @Override
            public void newType(org.fxt.freexmltoolkit.controls.v2.editor.commands.AddGlobalTypeCommand.Kind kind) {
                if (EditorTab.this.promptGlobalType(kind)) {
                    selectionCallback.run();
                }
            }

            @Override
            public void addComment(XsdNode parent, String content) {
                if (EditorTab.this.addComment(parent, content)) {
                    selectionCallback.run();
                }
            }

            @Override
            public void addContainerElement(XsdNode parent, String name) {
                if (EditorTab.this.addContainerElement(parent, name)) {
                    selectionCallback.run();
                }
            }

            @Override
            public void addAttribute(XsdNode parent, String name) {
                if (EditorTab.this.addAttribute(parent, name)) {
                    selectionCallback.run();
                }
            }

            @Override
            public void addElement(XsdNode parent, org.fxt.freexmltoolkit.controls.v2.editor.commands.NewElementSpec spec) {
                if (EditorTab.this.addElement(parent, spec)) {
                    selectionCallback.run();
                }
            }

            @Override
            public void addAttribute(XsdNode parent, org.fxt.freexmltoolkit.controls.v2.editor.commands.NewAttributeSpec spec) {
                if (EditorTab.this.addAttribute(parent, spec)) {
                    selectionCallback.run();
                }
            }

            @Override
            public void addSequence(XsdNode element) {
                if (EditorTab.this.addSequence(element)) {
                    selectionCallback.run();
                }
            }

            @Override
            public void addChoice(XsdNode element) {
                if (EditorTab.this.addChoice(element)) {
                    selectionCallback.run();
                }
            }

            @Override
            public void addAll(XsdNode element) {
                if (EditorTab.this.addAll(element)) {
                    selectionCallback.run();
                }
            }

            @Override
            public void duplicate(XsdNode node) {
                if (EditorTab.this.duplicate(node)) {
                    selectionCallback.run();
                }
            }

            @Override
            public void moveUp(XsdNode node) {
                if (EditorTab.this.moveNode(node, -1)) {
                    selectionCallback.run();
                }
            }

            @Override
            public void moveDown(XsdNode node) {
                if (EditorTab.this.moveNode(node, 1)) {
                    selectionCallback.run();
                }
            }

            @Override
            public void copy(XsdNode node) {
                if (node != null) {
                    clipboard.copy(node);
                }
            }

            @Override
            public void cut(XsdNode node) {
                if (node != null) {
                    clipboard.cut(node);
                }
            }

            @Override
            public void paste(XsdNode target) {
                if (EditorTab.this.pasteNode(target)) {
                    selectionCallback.run();
                }
            }

            @Override
            public boolean canPaste() {
                return clipboard.hasContent();
            }

            @Override
            public boolean canPasteInto(XsdNode target) {
                return EditorTab.this.canPasteInto(target);
            }

            @Override
            public void rename(XsdNode node, String newName) {
                if (EditorTab.this.renameNode(node, newName)) {
                    selectionCallback.run();
                }
            }

            @Override
            public void changeType(XsdNode node, String newType) {
                if (EditorTab.this.changeType(node, newType)) {
                    selectionCallback.run();
                }
            }

            @Override
            public void changeCardinality(XsdNode node, int min, int max) {
                if (EditorTab.this.changeCardinality(node, min, max)) {
                    selectionCallback.run();
                }
            }

            @Override
            public void delete(XsdNode node) {
                if (EditorTab.this.deleteNode(node)) {
                    selectionCallback.run();
                }
            }
        };
    }

    private void ensureJsonTree() {
        if (jsonTreeView == null) {
            jsonTreeView = new org.fxt.freexmltoolkit.controls.jsoneditor.view.JsonTreeView();
            jsonTreeView.setOnSelectionChanged(node -> {
                currentJsonSelection = node;
                selectionCallback.run();
            });
            jsonTreeView.setOnDeleteRequested(this::deleteFromJsonTree);
            contentStack.getChildren().add(jsonTreeView);
        }
    }

    private void ensureXmlGrid() {
        if (xmlGridView == null) {
            xmlGridView = new XmlGridView();
            if (document.getFileType() == EditorFileType.XSLT) {
                xmlGridView.setGraphicSwitch(new XsltGraphicSwitch(false, this::chooseXsltBlocks));
            }
            if (onGridCreated != null) {
                javafx.application.Platform.runLater(onGridCreated);
            }
            // Grid edits mutate the shared context directly; round-trip it via a minimal diff.
            xmlGridView.setOnModelChanged(this::onXmlModelChanged);
            xmlGridView.setOnSelectionChanged(node -> {
                currentXmlSelection = node;
                selectionCallback.run();
            });
            contentStack.getChildren().add(xmlGridView);
        }
    }

    /** @return whether the selected node is the one at the caret: in the Text view and in the blocks of a stylesheet */
    boolean followsCaret() {
        return viewMode == ViewMode.TEXT || xsltBlocksShown;
    }

    /** @return whether the Graphic view shown is the blocks of a stylesheet, not the grid */
    boolean showsXsltBlocks() {
        return xsltBlocksShown;
    }

    private boolean xsltBlocksWanted() {
        return document.getFileType() == EditorFileType.XSLT && xsltBlocksChosen
                && view.getCodeArea().getLength() <= xsltBlocksMaxChars;
    }

    /** Switches the Graphic view of a stylesheet between blocks and grid, at the same place, and remembers the choice. */
    void chooseXsltBlocks(boolean blocks) {
        XsltGraphicPreferences.saveBlocksChosen(blocks);
        xsltBlocksChosen = blocks;
        if (viewMode == ViewMode.GRAPHIC) {
            showViewModeAfterTextChange(ViewMode.GRAPHIC);
            if (onGridCreated != null) {
                onGridCreated.run(); // the status bar follows the grid's selection only while it shows
            }
        }
    }

    private void ensureXsltBlocks() {
        if (xsltBlockView == null) {
            xsltBlockView = new XsltBlockView(this::chooseXsltBlocks);
            xsltBlockView.setOnBlockSelected(this::moveCaretTo);
            xsltBlockView.setOnShowLine(line -> goToLineCallback.accept(line));
            xsltBlockView.setTextEditor(this::editXsltBlocks, () -> xsltBlocksRevision == textRevision);
            xsltBlockView.setInputXml(() -> transformInputXml.get());
            xsltBlockValues = new XsltBlockValues(xsltBlockView, () -> exampleInput.get(),
                    () -> xsltBlocksShown && isSelected(), document::getPath);
            xsltBlockView.setExampleInput(() -> exampleInput.get(), document::getPath);
            xsltBlockView.setOnValues(xsltBlockValues::changed, () -> chooseExampleInput.run(),
                    () -> examplesShownCallback.run());
            selectedProperty().addListener((obs, before, now) -> followExampleValues());
            contentStack.getChildren().add(xsltBlockView);
        }
    }

    /** Example values are kept up to date only while the blocks are seen. */
    private void followExampleValues() {
        if (xsltBlockValues != null) {
            if (xsltBlocksShown && isSelected()) {
                xsltBlockValues.shown();
            } else {
                xsltBlockValues.hidden();
            }
        }
    }

    /** Writes an edit of the blocks as one undo step of its own and shows the result, unless it is read on a worker. */
    private void editXsltBlocks(org.fxt.freexmltoolkit.service.xmledit.EditPlan plan) {
        var undo = view.getCodeArea().getUndoManager();
        undo.preventMerge();
        view.replaceTextRegion(plan.minStart(), plan.maxEnd(), plan.mergedRegion(viewText()));
        undo.preventMerge();
        refreshXsltBlocks();
    }

    /** The caret follows the block: the Inspector shows its element, the Text view continues there. */
    private void moveCaretTo(org.fxt.freexmltoolkit.service.xslt.blocks.XsltBlock block) {
        var area = view.getCodeArea();
        int offset = block.isElement() ? block.startTag().start() + 1 : block.content().start(); // inside the tag
        area.moveTo(Math.min(offset, area.getLength()));
    }

    /** Shows the blocks of the current text (scanned off the FX thread when large); no-op while they are current. */
    void refreshXsltBlocks() {
        if (xsltBlockView == null || xsltBlocksRevision == textRevision) {
            return;
        }
        long revision = textRevision;
        if (view.getCodeArea().getLength() < XSLT_BLOCKS_BACKGROUND_CHARS) {
            xsltBlocksRevision = revision;
            xsltBlockView.show(org.fxt.freexmltoolkit.service.xslt.blocks.XsltBlockParser.parse(viewText()));
            xsltBlockValues.changed();
            return;
        }
        var snapshot = view.getCodeArea().getContent().snapshot(); // immutable: its text is read on the worker
        beginLoading();
        org.fxt.freexmltoolkit.FxtGui.executorService.submit(() -> {
            org.fxt.freexmltoolkit.service.xslt.blocks.XsltBlockTree tree = null;
            try {
                tree = org.fxt.freexmltoolkit.service.xslt.blocks.XsltBlockParser.parse(snapshot.getText());
            } finally {
                var parsed = tree;
                Platform.runLater(() -> {
                    endLoading();
                    if (parsed != null && !isAbandoned(this) && textRevision == revision) {
                        xsltBlocksRevision = revision;
                        xsltBlockView.show(parsed);
                        xsltBlockValues.changed();
                        revealPendingBlock();
                    }
                });
            }
        });
    }

    /** Selects the block at the anchor of the view shown before, once the blocks of the current text are there. */
    private void revealPendingBlock() {
        ViewAnchor anchor = pendingBlockAnchor;
        if (anchor == null || !xsltBlocksShown || xsltBlocksRevision != textRevision || xsltBlockView.tree() == null) {
            return;
        }
        pendingBlockAnchor = null;
        if (anchor.path() != null) {
            xsltBlockView.tree().element(anchor.path()).ifPresent(block -> {
                xsltBlockView.reveal(block);
                moveCaretTo(block);
            });
        } else if (anchor.offset() >= 0) {
            xsltBlockView.revealOffset(anchor.offset());
        } else {
            xsltBlockView.revealPlace(anchor.line(), 0);
        }
    }

    private void ensureCsvGrid() {
        if (csvGridView == null) {
            csvGridView = new CsvGridView();
            csvGridView.setTextEditor(edit -> {
                var area = view.getCodeArea();
                if (edit.end() <= area.getLength()) {
                    area.replaceText(edit.start(), edit.end(), edit.text());
                }
            });
            // the caret follows the grid's cell: the Inspector shows the cell, the Text view continues there
            csvGridView.setOnCellFocused(offset -> {
                var area = view.getCodeArea();
                area.moveTo(Math.max(0, Math.min(offset, area.getLength())));
            });
            contentStack.getChildren().add(csvGridView);
        }
    }

    /** Shows the current text in the CSV grid (read off the FX thread when large); no-op while it is current. */
    void refreshCsvGrid() {
        if (csvGridView == null || csvGridRevision == textRevision) {
            return;
        }
        long revision = textRevision;
        String text = viewText();
        java.nio.file.Path path = document.getPath();
        if (text.length() < CSV_GRID_BACKGROUND_CHARS) {
            csvGridRevision = revision;
            csvGridView.setIndex(org.fxt.freexmltoolkit.service.csv.CsvDocumentSettings.index(text, path));
            return;
        }
        beginLoading();
        org.fxt.freexmltoolkit.FxtGui.executorService.submit(() -> {
            var index = org.fxt.freexmltoolkit.service.csv.CsvDocumentSettings.index(text, path);
            Platform.runLater(() -> {
                endLoading();
                if (!isAbandoned(this) && textRevision == revision && csvGridView != null) {
                    csvGridRevision = revision;
                    csvGridView.setIndex(index);
                }
            });
        });
    }

    /** Reads the text into the CSV grid again (the delimiter or header setting changed). */
    void reindexCsvGrid() {
        csvGridRevision = -1;
        if (viewMode == ViewMode.GRAPHIC && csvGridView != null) {
            refreshCsvGrid();
        }
    }

    private void ensureJsonGrid() {
        if (jsonGridView == null) {
            jsonGridView = new JsonGridView();
            if (onGridCreated != null) {
                javafx.application.Platform.runLater(onGridCreated);
            }
            // Grid edits mutate the shared context directly; round-trip it via a minimal diff.
            jsonGridView.setOnModelChanged(this::roundTripJsonModelToText);
            jsonGridView.setOnSelectionChanged(node -> {
                currentJsonSelection = node;
                selectionCallback.run();
            });
            contentStack.getChildren().add(jsonGridView);
        }
    }

    /** Executes an XML-instance command on the shared context and round-trips to text. */
    boolean editXml(org.fxt.freexmltoolkit.controls.v2.xmleditor.commands.XmlCommand command) {
        if (command == null) {
            return false;
        }
        ensureXmlModelParsed();
        if (xmlEditorContext == null || !xmlEditorContext.executeCommand(command)) {
            return false;
        }
        onXmlModelChanged();
        return true;
    }

    private void ensureHtmlPreview() {
        if (htmlPreviewNode != null) {
            return;
        }
        try {
            // no JavaScript, no remote content unless allowed in Settings (SafeWebView); a report the application
            // itself made runs its own script, still without network access
            javafx.scene.web.WebView webView = org.fxt.freexmltoolkit.controls.shell.SafeWebView.create();
            htmlPreviewEngine = webView.getEngine();
            webView.getEngine().getLoadWorker().stateProperty().addListener((obs, was, state) -> {
                if (state == javafx.concurrent.Worker.State.SUCCEEDED) {
                    installPreviewClicks(webView.getEngine().getDocument());
                }
            });
            htmlPreviewUpdater = content -> {
                showLargePreviewHint(content);
                org.fxt.freexmltoolkit.controls.shell.SafeWebView.load(webView, content, document.isAppReport());
            };
            javafx.scene.control.Label note = new javafx.scene.control.Label();
            note.getStyleClass().addAll("fxt-preview-hint-text", "fxt-text-sm");
            note.setWrapText(true);
            note.setMaxWidth(Double.MAX_VALUE);
            javafx.scene.layout.HBox.setHgrow(note, javafx.scene.layout.Priority.ALWAYS);
            javafx.scene.control.Button open = new javafx.scene.control.Button(I18n.t("EditorTab.open-in-browser"));
            open.setId("preview-open-in-browser");
            open.setGraphic(new org.fxt.freexmltoolkit.controls.icons.IconifyIcon("bi-box-arrow-up-right"));
            open.setOnAction(e -> openPreviewInBrowser());
            htmlPreviewHint = new javafx.scene.layout.HBox(8, note, open);
            htmlPreviewHint.setId("preview-large-hint");
            htmlPreviewHint.getStyleClass().add("fxt-preview-hint");
            htmlPreviewHint.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
            htmlPreviewHint.setVisible(false);
            htmlPreviewHint.setManaged(false);
            javafx.scene.layout.VBox.setVgrow(webView, javafx.scene.layout.Priority.ALWAYS);
            htmlPreviewNode = new javafx.scene.layout.VBox(htmlPreviewHint, webView);
        } catch (Throwable t) {
            // javafx.scene.web missing from the runtime: degrade to read-only text
            // (same guard as TransformOutputPanel.updateHtmlPreview).
            javafx.scene.control.TextArea fallback = new javafx.scene.control.TextArea();
            fallback.setEditable(false);
            htmlPreviewUpdater = fallback::setText;
            htmlPreviewNode = fallback;
        }
        contentStack.getChildren().add(htmlPreviewNode);
    }

    /** The preview's engine, or {@code null} (no preview yet, or no javafx.scene.web). */
    private javafx.scene.web.WebEngine htmlPreviewEngine;

    /** @return the page shown in the preview, or {@code null} */
    org.w3c.dom.Document previewDocument() {
        return htmlPreviewEngine == null ? null : htmlPreviewEngine.getDocument();
    }

    /** The preview's click listener (held here: the page keeps only a weak reference). */
    private org.w3c.dom.events.EventListener previewClickListener;

    /**
     * A click in the preview selects the element in the text: its position among the elements below
     * {@code <body>} is looked up in the text as the browser reads it ({@link org.fxt.freexmltoolkit.service.html.HtmlIndex}),
     * and the caret moves into its start tag - so the Properties pane shows it. Works without
     * JavaScript (a DOM listener of the preview).
     */
    private void installPreviewClicks(org.w3c.dom.Document page) {
        if (!(page instanceof org.w3c.dom.events.EventTarget target)) {
            return;
        }
        // WebKit keeps the listener beyond the page's life; it must not keep the closed tab with it
        var tab = new java.lang.ref.WeakReference<>(this);
        previewClickListener = event -> {
            EditorTab shown = tab.get();
            if (shown != null && event.getTarget() instanceof org.w3c.dom.Node node) {
                shown.selectPreviewElement(node);
            }
        };
        target.addEventListener("click", previewClickListener, false);
    }

    /** Moves the caret to the element of the text that a clicked preview node belongs to. */
    void selectPreviewElement(org.w3c.dom.Node node) {
        if (markdown()) {
            // the rendered Markdown carries each block's source range (md-pos="start-end")
            for (org.w3c.dom.Node current = node; current != null; current = current.getParentNode()) {
                if (current instanceof org.w3c.dom.Element element && element.hasAttribute(
                        org.fxt.freexmltoolkit.service.markdown.MarkdownPreview.POSITION_ATTRIBUTE)) {
                    int start = org.fxt.freexmltoolkit.service.markdown.MarkdownPreview.startOf(element.getAttribute(
                            org.fxt.freexmltoolkit.service.markdown.MarkdownPreview.POSITION_ATTRIBUTE));
                    if (start >= 0) {
                        view.getCodeArea().moveTo(Math.min(start + 1, view.getCodeArea().getLength()));
                    }
                    return;
                }
            }
            return;
        }
        java.util.List<Integer> path = previewBodyPath(node);
        if (path == null) {
            return;
        }
        String text = view.getText();
        if (text == null || text.length() > org.fxt.freexmltoolkit.service.html.HtmlIndex.MAX_CHARS) {
            return;
        }
        var element = org.fxt.freexmltoolkit.service.html.HtmlIndex.of(text).byBodyPath(path);
        if (element != null && org.fxt.freexmltoolkit.service.html.HtmlIndex.written(element)) {
            view.getCodeArea().moveTo(Math.min(element.sourceRange().startPos() + 1, view.getCodeArea().getLength()));
        }
    }

    /** @return the element indices from {@code <body>} down to the node's element, or {@code null} outside the body */
    static java.util.List<Integer> previewBodyPath(org.w3c.dom.Node node) {
        org.w3c.dom.Node current = node;
        while (current != null && current.getNodeType() != org.w3c.dom.Node.ELEMENT_NODE) {
            current = current.getParentNode();
        }
        java.util.LinkedList<Integer> path = new java.util.LinkedList<>();
        while (current instanceof org.w3c.dom.Element element) {
            if ("body".equalsIgnoreCase(element.getTagName())) {
                return path;
            }
            int index = 0;
            for (org.w3c.dom.Node sibling = element.getPreviousSibling(); sibling != null; sibling = sibling.getPreviousSibling()) {
                if (sibling.getNodeType() == org.w3c.dom.Node.ELEMENT_NODE) {
                    index++;
                }
            }
            path.addFirst(index);
            current = element.getParentNode();
        }
        return null;
    }

    /** Shows the "open in the browser" bar above the preview of a large document. */
    private void showLargePreviewHint(String content) {
        if (htmlPreviewHint == null) {
            return;
        }
        boolean large = content != null && content.length() >= LARGE_PREVIEW_CHARS;
        if (large) {
            ((javafx.scene.control.Label) htmlPreviewHint.getChildren().getFirst()).setText(
                    I18n.t("EditorTab.large-preview", String.format(java.util.Locale.ROOT, "%.1f", content.length() / 1_048_576.0)));
        }
        htmlPreviewHint.setVisible(large);
        htmlPreviewHint.setManaged(large);
    }

    /** Opens the previewed HTML in the system browser: the saved file, else the text as a temporary file. */
    void openPreviewInBrowser() {
        java.util.function.Consumer<Exception> failed = e -> org.fxt.freexmltoolkit.util.DialogHelper.showError(
                I18n.t("EditorTab.open-in-browser"), I18n.t("EditorTab.open-in-browser-failed"), String.valueOf(e.getMessage()));
        java.nio.file.Path saved = document.getPath() == null || document.isDirty() || markdown() ? null : document.getPath();
        var text = textSupplier();
        org.fxt.freexmltoolkit.controls.shell.FileWork.run(null, () -> {
            if (saved != null) {
                return saved;
            }
            java.nio.file.Path file = java.nio.file.Files.createTempFile("fxt-preview-", ".html");
            file.toFile().deleteOnExit();
            java.nio.file.Files.writeString(file, previewPage(text.get()), java.nio.charset.StandardCharsets.UTF_8);
            return file;
        }, file -> org.fxt.freexmltoolkit.util.DesktopActions.browseFile(file.toFile(), failed), failed);
    }

    /** Re-renders the preview if the text changed since it was last rendered. */
    /** @return whether this document is Markdown (plain text named {@code .md} / {@code .markdown}) */
    boolean markdown() {
        return document.getFileType() == EditorFileType.OTHER
                && org.fxt.freexmltoolkit.service.markdown.MarkdownIndex.isMarkdown(document.getPath());
    }

    /** @return what the preview shows for a text: the HTML itself, or rendered Markdown */
    private String previewPage(String text) {
        if (!markdown()) {
            return text;
        }
        java.nio.file.Path dir = document.getPath() == null ? null : document.getPath().toAbsolutePath().getParent();
        return org.fxt.freexmltoolkit.service.markdown.MarkdownPreview.render(text, dir);
    }

    private void refreshHtmlPreview() {
        String text = view.getText();
        if (!java.util.Objects.equals(text, lastPreviewedText)) {
            htmlPreviewUpdater.accept(previewPage(text));
            lastPreviewedText = text;
        }
    }

    /** Re-renders the preview after an external text update (async load, re-run transform). */
    void refreshPreviewIfActive() {
        if (viewMode == ViewMode.PREVIEW && htmlPreviewNode != null) {
            refreshHtmlPreview();
        }
    }

    private void ensureXmlInstanceTree() {
        if (xmlInstanceTreeView == null) {
            xmlInstanceTreeView = new org.fxt.freexmltoolkit.controls.shell.schema.XmlInstanceTreeView();
            xmlInstanceTreeView.setOnSelectionChanged(node -> {
                currentXmlSelection = node;
                selectionCallback.run();
            });
            xmlInstanceTreeView.setOnGoToDefinition(goToDefinitionCallback);
            xmlInstanceTreeView.setOnDeleteRequested(this::deleteFromXmlTree);
            contentStack.getChildren().add(xmlInstanceTreeView);
        }
    }

    /**
     * Delete in the XML Tree: removes the node completely (one undo step, written into the text)
     * and selects its next sibling, else the previous one, else the parent. The root element stays.
     */
    void deleteFromXmlTree(org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlNode node) {
        var owner = xmlInstanceTreeView.ownerOf(node);
        if (owner != null) {
            deleteAttributeFromXmlTree(owner, ((org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlAttribute) node).getName());
            return;
        }
        if (node == null || !(node.getParent()
                instanceof org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlElement)) {
            return; // the root element (its parent is the document) cannot go
        }
        var next = org.fxt.freexmltoolkit.controls.shell.schema.XmlInstanceTreeView.neighbourAfterDelete(node);
        if (!editXml(new org.fxt.freexmltoolkit.controls.v2.xmleditor.commands.DeleteNodeCommand(node))) {
            return;
        }
        currentXmlSelection = null;
        xmlInstanceTreeView.rebuildPreservingState(xmlEditorContext);
        if (next != null) {
            xmlInstanceTreeView.selectNode(next);
        } else {
            selectionCallback.run();
        }
    }

    /**
     * Delete on an attribute row of the XML Tree: removes only that attribute (one undo step, written
     * into the text) and selects the next attribute of the element, else the previous one, else the element.
     */
    private void deleteAttributeFromXmlTree(org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlElement element,
                                            String name) {
        java.util.List<String> names = new java.util.ArrayList<>(element.getAttributes().keySet());
        int index = names.indexOf(name);
        String next = index + 1 < names.size() ? names.get(index + 1) : index > 0 ? names.get(index - 1) : null;
        if (!editXml(new org.fxt.freexmltoolkit.controls.v2.xmleditor.commands.RemoveAttributeCommand(element, name))) {
            return;
        }
        currentXmlSelection = null;
        xmlInstanceTreeView.rebuildPreservingState(xmlEditorContext);
        if (next != null) {
            xmlInstanceTreeView.selectAttribute(element, next);
        } else {
            xmlInstanceTreeView.selectNode(element);
        }
    }

    /** Builds the XML Tree again after an undo / redo, keeping its expansion. */
    private void refreshXmlTreeAfterHistoryStep() {
        if (viewMode == ViewMode.TREE && xmlInstanceTreeView != null && xmlEditorContext != null) {
            xmlInstanceTreeView.rebuildPreservingState(xmlEditorContext);
        }
    }

    /** Centered ProgressIndicator + "Loading …" label on a dimmed backdrop; hidden by default. */
    private static javafx.scene.layout.StackPane buildLoadingOverlay() {
        javafx.scene.control.ProgressIndicator spinner = new javafx.scene.control.ProgressIndicator();
        spinner.setMaxSize(48, 48);
        javafx.scene.control.Label label = new javafx.scene.control.Label(I18n.t("EditorTab.loading"));
        label.getStyleClass().add("fxt-editor-loading-label");
        javafx.scene.layout.VBox box = new javafx.scene.layout.VBox(10, spinner, label);
        box.setAlignment(javafx.geometry.Pos.CENTER);
        javafx.scene.layout.StackPane overlay = new javafx.scene.layout.StackPane(box);
        overlay.getStyleClass().add("fxt-editor-loading-overlay");
        overlay.setVisible(false);
        overlay.setManaged(false);
        return overlay;
    }

    /** Arm the delayed spinner; it appears only if loading outlasts {@link #loadDelay}. */
    void beginLoading() {
        loadDelay.playFromStart();
    }

    /** Cancel a pending spinner and hide the overlay (loading finished or failed). */
    void endLoading() {
        loadDelay.stop();
        loadingOverlay.setVisible(false);
        loadingOverlay.setManaged(false);
        releaseLoadWaiters();
    }

    /** Completes once the file's text is in the editor (see {@link #loadedAsync()}). */
    private CompletableFuture<Void> loaded;

    /**
     * @return completes on the FX thread once the file being read is shown (or could not be read, or the tab
     *         was closed); at once when nothing is loading
     */
    CompletableFuture<Void> loadedAsync() {
        if (!loading || closed.get()) {
            return CompletableFuture.completedFuture(null);
        }
        if (loaded == null) {
            loaded = new CompletableFuture<>();
        }
        return loaded;
    }

    /** Lets those waiting for {@link #loadedAsync()} go on, after the pulse that sets text and state. */
    void releaseLoadWaiters() {
        if (loaded == null) {
            return;
        }
        Platform.runLater(() -> {
            // the overlay also ends for other reasons while the file is still being read
            if (loaded != null && (!loading || closed.get())) {
                CompletableFuture<Void> done = loaded;
                loaded = null;
                done.complete(null);
            }
        });
    }

    /** The tab's content: the views' stack, overlays above it (scroll markers, loading spinner). */
    private final javafx.scene.layout.StackPane contentRoot;

    /** The tab's content: {@link #contentRoot}, with a bar about the document on top. */
    private final javafx.scene.layout.BorderPane contentFrame;

    /** The bars above the document, one below the other (a long line and a missing schema at the same time). */
    private final javafx.scene.layout.VBox topBars = new javafx.scene.layout.VBox();

    /**
     * Shows a bar above the document; a bar with the same {@code id} is replaced, others stay ({@code null}
     * removes every bar).
     */
    void showTopBar(javafx.scene.Node bar) {
        if (bar == null) {
            topBars.getChildren().clear();
        } else {
            topBars.getChildren().removeIf(b -> b == bar || (bar.getId() != null && bar.getId().equals(b.getId())));
            topBars.getChildren().add(bar);
        }
        contentFrame.setTop(topBars.getChildren().isEmpty() ? null : topBars);
    }

    /** Removes the bar with this {@code id}, if shown. */
    void removeTopBar(String id) {
        topBars.getChildren().removeIf(b -> id.equals(b.getId()));
        contentFrame.setTop(topBars.getChildren().isEmpty() ? null : topBars);
    }

    /** @return the bar with this {@code id} above the document, or {@code null} */
    javafx.scene.Node topBar(String id) {
        return topBars.getChildren().stream().filter(b -> id.equals(b.getId())).findFirst().orElse(null);
    }

    /** @return the first bar above the document, or {@code null} */
    javafx.scene.Node topBar() {
        return topBars.getChildren().isEmpty() ? null : topBars.getChildren().getFirst();
    }

    /** The schema the document refers to that was not found ({@link MissingSchemaBar}), or {@code null}. */
    MissingSchema missingSchema;
    /** The location whose bar the user closed: it stays closed until the reference changes. */
    String dismissedMissingSchema;

    /**
     * Hides every view until the next view switch shows one: the text editor of a document with a
     * very long line must not be laid out while its Tree view is being prepared ({@link LongLines}).
     */
    void hideViewsUntilShown() {
        showOnly(null);
        // Hidden is not enough: JavaFX lays out invisible, unmanaged children too, and RichTextFX then
        // measured the whole line to follow the caret (telemetry 3.9.0: 4 s for an 18 MB line). Out of
        // the scene graph it is not laid out until a view switch shows it again.
        contentStack.getChildren().remove(view.getNode());
    }
    /** Markers over the text view's scroll bar (bookmarks), created on first use. */
    private org.fxt.freexmltoolkit.controls.shared.ScrollMarkerStrip scrollMarkers;

    /**
     * @param onClick called with the 1-based line of a clicked marker (first call only)
     * @return the scroll-bar markers of the text view, stacked over it and shown with it
     */
    org.fxt.freexmltoolkit.controls.shared.ScrollMarkerStrip scrollMarkers(java.util.function.IntConsumer onClick) {
        if (scrollMarkers == null) {
            scrollMarkers = new org.fxt.freexmltoolkit.controls.shared.ScrollMarkerStrip(view.getCodeArea(), onClick);
            scrollMarkers.visibleProperty().bind(view.getNode().visibleProperty());
            contentRoot.getChildren().add(1, scrollMarkers); // below the loading overlay
        }
        return scrollMarkers;
    }

    private void showOnly(javafx.scene.Node node) {
        if (node == view.getNode() && node.getParent() == null) {
            contentStack.getChildren().addFirst(node); // taken out by hideViewsUntilShown
        }
        for (javafx.scene.Node child : contentStack.getChildren()) {
            boolean visible = child == node;
            child.setVisible(visible);
            child.setManaged(visible);
        }
    }

    /** A {@link #refreshStructuredFromText} is queued for the current text change. */
    private boolean structuredRefreshQueued;

    /**
     * Rebuilds the shown Tree / Graphic view of an XML or JSON document whose text changed without its model -
     * a panel action's text edits, a quick fix, an editor undo. The views' own edits write the text and mark the
     * model current, so they rebuild nothing. The grid keeps its expanded rows, selection and scroll position;
     * the Tree selects the node it showed.
     */
    private void refreshStructuredFromText() {
        structuredRefreshQueued = false;
        if (!viewMode.isStructured() || pendingViewMode != null || isAbandoned(this)) {
            return;
        }
        if (document.isCsv()) {
            if (viewMode == ViewMode.GRAPHIC) {
                refreshCsvGrid();
            }
            return;
        }
        if (xsltBlocksShown) {
            if (xsltBlocksWanted()) {
                refreshXsltBlocks();
                xmlCaretDebounce.playFromStart();
            } else {
                showViewModeAfterTextChange(ViewMode.GRAPHIC); // grown too large: the grid
            }
            return;
        }
        boolean json = usesJsonModel();
        boolean behind = json ? jsonEditorContext != null && lastParsedJsonRevision != textRevision
                : document.getFileType() != EditorFileType.XSD && xmlEditorContext != null
                        && lastParsedXmlRevision != textRevision;
        if (!behind) {
            return;
        }
        boolean grid = viewMode == ViewMode.GRAPHIC && (json ? jsonGridView != null : xmlGridView != null);
        // the selected node (a table row or cell too), found again by its place in the new model
        ViewAnchor anchor = captureAnchor();
        if (grid && json) {
            jsonGridView.keepViewStateOnNextContext();
        } else if (grid) {
            xmlGridView.keepViewStateOnNextContext();
        }
        ViewMode mode = viewMode;
        showViewModeAfterTextChange(mode);
        if (anchor != null && pendingViewMode == null && viewMode == mode) {
            restoreAnchor(anchor);
        }
    }

    /** {@link #setViewMode} for the mode already shown: parses the changed text (in the background when large). */
    private void showViewModeAfterTextChange(ViewMode mode) {
        setViewMode(mode);
        if (pendingViewMode == null) { // otherwise the background parse reports it when done
            viewModeAppliedCallback.run();
        }
    }

    /**
     * Replaces the editor text with content re-read from disk: pending model edits are
     * dropped rather than written back over the new text, the caret stays where it was
     * (clamped), and a visible Tree/Graphic/Preview view is rebuilt from the new text.
     */
    void replaceContentFromDisk(String content) {
        roundTripDebounce.stop();
        markXsdTextCurrent();
        int caret = view.getCodeArea().getCaretPosition();
        view.setText(content);
        view.getCodeArea().moveTo(Math.min(caret, view.getCodeArea().getLength()));
        view.getCodeArea().requestFollowCaret();
        lastParsedText = null;
        lastParsedRevision = -1;
        lastParsedXmlRevision = -1;
        lastParsedJsonRevision = -1;
        caretMapRevision = -1;
        if (viewMode != ViewMode.TEXT) {
            setViewMode(viewMode);
        }
        refreshPreviewIfActive();
    }

    void attachDirtyTracking() {
        if (dirtyTrackingAttached) {
            return;
        }
        dirtyTrackingAttached = true;
        // plainTextChanges, not textProperty: a ChangeListener there builds the whole text per keystroke
        org.fxt.freexmltoolkit.controls.v2.editor.TextEdits.of(view.getCodeArea())
                .subscribe(change -> document.setDirty(true));
    }

    void refreshIcon() {
        setGraphic(new IconifyIcon(document.getFileType().icon()));
    }

    /**
     * Cooperative cancellation for a tab's background schema work.
     * <p>
     * Cancellation is cooperative by design: a detection already inside a blocking call still
     * runs to that call's own timeout - interrupting Xerces or a socket read mid-flight is not
     * safe - but nothing further is started, and no result is applied.
     *
     * @param tab the tab whose background work is checking in
     * @return true when that work should stop: the tab was closed, or the application is
     *         shutting down
     */
    static boolean isAbandoned(EditorTab tab) {
        return tab.closed.get() || org.fxt.freexmltoolkit.FxtGui.executorService.isShutdown();
    }
}
