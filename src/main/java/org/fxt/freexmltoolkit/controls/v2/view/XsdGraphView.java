package org.fxt.freexmltoolkit.controls.v2.view;

import java.beans.PropertyChangeEvent;
import java.beans.PropertyChangeListener;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.CacheHint;
import javafx.scene.canvas.Canvas;
import javafx.scene.control.Button;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Separator;
import javafx.scene.control.SplitPane;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToolBar;
import javafx.scene.control.Tooltip;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.util.Duration;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.fxt.freexmltoolkit.controls.v2.editor.XsdEditorContext;
import org.fxt.freexmltoolkit.controls.v2.editor.commands.CopyNodeCommand;
import org.fxt.freexmltoolkit.controls.v2.editor.commands.DeleteNodeCommand;
import org.fxt.freexmltoolkit.controls.v2.editor.commands.MoveNodeCommand;
import org.fxt.freexmltoolkit.controls.v2.editor.commands.PasteNodeCommand;
import org.fxt.freexmltoolkit.controls.v2.editor.menu.XsdContextMenuFactory;
import org.fxt.freexmltoolkit.controls.v2.editor.panels.XsdPropertiesPanel;
import org.fxt.freexmltoolkit.controls.v2.editor.selection.SelectionModel;
import org.fxt.freexmltoolkit.controls.v2.model.IncludeSourceInfo;
import org.fxt.freexmltoolkit.controls.v2.model.XsdNode;
import org.fxt.freexmltoolkit.controls.v2.model.XsdSchema;
import org.fxt.freexmltoolkit.controls.v2.view.XsdNodeRenderer.VisualNode;
import org.fxt.freexmltoolkit.controls.v2.view.render.DiagramGraphics;
import org.fxt.freexmltoolkit.controls.v2.view.render.ExportableDiagram;
import org.fxt.freexmltoolkit.controls.v2.view.render.FxDiagramGraphics;
import org.fxt.freexmltoolkit.i18n.I18n;

/**
 * Graphical XSD visualization with rectangular nodes and expand/collapse functionality.
 * Renders schema structure with boxes and connection lines.
 *
 * @since 2.0
 */
public class XsdGraphView extends BorderPane implements PropertyChangeListener,
        org.fxt.freexmltoolkit.controls.shared.utilities.XmlSearchTarget, ExportableDiagram {

    private static final Logger logger = LogManager.getLogger(XsdGraphView.class);

    private final XsdSchema xsdSchema;

    // Search state (XmlSearchTarget): match list over the model tree, cycled by find().
    private String lastSearchText = "";
    private java.util.List<org.fxt.freexmltoolkit.controls.v2.model.XsdNode> searchMatches = java.util.List.of();
    private int currentMatchIndex = -1;
    private Map<String, org.fxt.freexmltoolkit.controls.v2.model.XsdSchema> importedSchemas = new HashMap<>();
    private final Canvas canvas;
    private final ScrollPane scrollPane;
    // Viewport rendering: the canvas is only as large as the visible viewport. It floats inside
    // this transparent spacer, which is sized to the full ("virtual") diagram so the ScrollPane
    // shows correct scrollbars. On scroll the canvas is repositioned over the visible region and
    // the diagram is re-rendered with a translate(-scroll)+scale(zoom) transform. This keeps the
    // backing texture small (a few MB) regardless of schema size, avoiding GPU VRAM exhaustion.
    private final Pane viewportSpacer;
    private final XsdNodeRenderer renderer;

    /** Details of the constraint rows under the pointer; on the canvas only while it is over them. */
    private final Tooltip constraintTooltip = new Tooltip();
    private boolean constraintTooltipInstalled;

    /** A strong reference: the option outlives this view and holds its listener only weakly. */
    private final javafx.beans.value.ChangeListener<Boolean> showConstraintsListener =
            (obs, old, show) -> applyShowConstraints(show);
    private final javafx.beans.value.ChangeListener<Boolean> showConstraintTargetsListener =
            (obs, old, show) -> applyShowConstraintTargets();
    private final SelectionModel selectionModel;
    private XsdEditorContext editorContext;
    private XsdContextMenuFactory contextMenuFactory;
    private XsdPropertiesPanel propertiesPanel;
    private SplitPane mainSplitPane;
    private ToggleButton propertiesToggle;

    private VisualNode rootNode;
    private VisualNode hoveredNode;
    private final Map<String, VisualNode> nodeMap = new HashMap<>();

    // Incremental redraw (P4): paint-only changes (selection, hover) repaint just the
    // affected node regions instead of the whole canvas. Counters are read-only
    // diagnostics used by tests to confirm a change did not trigger a full repaint.
    private static final double REPAINT_MARGIN = 24.0;
    private int renderedNodeCount;
    private boolean lastPaintWasRegional;

    // Zoom state
    private double zoomLevel = 1.0;
    private static final double ZOOM_MIN = 0.1;
    private static final double ZOOM_MAX = 5.0;
    private static final double ZOOM_STEP = 0.1;
    private Label zoomLabel;

    // Source file indicator for include support
    private Label currentSourceFileLabel;

    // Minimal (shell) chrome: a top-left title chip shown instead of the action toolbar,
    // matching the Figma "Schema (graphical)" frame. Null in the default toolbar chrome.
    private XsdGraphTitleChip titleChip;

    // Drag & Drop state
    private boolean isDragging = false;
    private VisualNode draggedNode = null;
    private VisualNode dropTarget = null;
    private double dragStartX = 0;
    private double dragStartY = 0;
    private static final double DRAG_THRESHOLD = 5.0; // Pixels before drag starts
    private static final double AUTO_SCROLL_EDGE = 30.0; // viewport px from the edge that scroll while dragging
    private static final double AUTO_SCROLL_STEP = 18.0; // virtual px per auto-scroll tick
    private XsdDropPlanner dropPlanner;
    private XsdDropPlanner.Plan dropPlan;
    private boolean dragCopy;
    private double lastDragX;
    private double lastDragY;
    private javafx.animation.Timeline autoScrollTimeline;
    // A drag ends with a MOUSE_CLICKED on the canvas, which must not select the drop target.
    private boolean suppressNextClick;
    // Model id of a node to select once the rebuild after a drop-copy is done.
    private String pendingSelectionId;

    // Debounce for model change events (prevents multiple rebuilds from rapid events)
    private PauseTransition rebuildDebounce;
    private PauseTransition incrementalUpdateDebounce;
    private static final double DEBOUNCE_DELAY_MS = 150.0; // 150ms debounce for structural changes
    private static final double INCREMENTAL_DEBOUNCE_MS = 80.0; // 80ms debounce for property changes

    // Viewport tracking for culling optimization (Phase 3)
    private double viewportX = 0;
    private double viewportY = 0;
    private double viewportWidth = 800;
    private double viewportHeight = 600;
    // Unscaled diagram bounds from the last layout pass; the "virtual" scroll size is this * zoom.
    private double diagramWidth = 800;
    private double diagramHeight = 600;
    private boolean viewportCullingEnabled = true;
    private static final double VIEWPORT_MARGIN = 100;  // Render nodes slightly outside viewport for smooth scrolling

    // Type Editor callbacks (stored to re-apply when contextMenuFactory is recreated)
    private java.util.function.Consumer<org.fxt.freexmltoolkit.controls.v2.model.XsdComplexType> openComplexTypeEditorCallback;
    private java.util.function.Consumer<org.fxt.freexmltoolkit.controls.v2.model.XsdSimpleType> openSimpleTypeEditorCallback;

    /**
     * Constructor using the XsdSchema (XsdNode-based tree structure).
     *
     * @param schema the XSD schema to visualize
     * @since 2.0
     */
    public XsdGraphView(XsdSchema schema) {
        this(buildOwnContext(schema));
    }

    /**
     * Creates a graphical view that adopts an existing {@link XsdEditorContext},
     * sharing its schema, command stack and selection model. Used when the view is
     * embedded in the unified shell so that graphical edits, inspector edits and
     * undo/redo all run through one context.
     *
     * @param context the editor context to adopt (must hold a non-null schema)
     */
    public XsdGraphView(XsdEditorContext context) {
        if (context == null || context.getSchema() == null) {
            throw new IllegalArgumentException("Schema cannot be null");
        }

        this.xsdSchema = context.getSchema();
        // Refs into an imported namespace (e.g. ref="ds:Signature" from xmldsig-core-schema.xsd)
        // can only be resolved when the visual tree builder sees the imported schemas.
        // XsdNodeFactory keeps imported components out of the main schema tree on purpose — it
        // only tags them with source info — but flattens transitive imports onto the root schema,
        // so seeding from the schema itself covers nested imports too.
        this.importedSchemas = new HashMap<>(xsdSchema.getImportedSchemas());
        this.renderer = new XsdNodeRenderer();
        renderer.setShowConstraints(XsdDiagramOptions.showConstraintsProperty().get());
        XsdDiagramOptions.showConstraintsProperty().addListener(
                new javafx.beans.value.WeakChangeListener<>(showConstraintsListener));
        XsdDiagramOptions.showConstraintTargetsProperty().addListener(
                new javafx.beans.value.WeakChangeListener<>(showConstraintTargetsListener));
        this.selectionModel = context.getSelectionModel();

        // Create a viewport-sized canvas floating inside a virtual-sized spacer (see field doc).
        this.canvas = new Canvas(800, 600);
        this.viewportSpacer = new Pane(canvas);
        this.scrollPane = new ScrollPane(viewportSpacer);
        scrollPane.setPannable(true);
        scrollPane.getStyleClass().add("theme-bg-primary");

        this.editorContext = context;
        this.contextMenuFactory = new XsdContextMenuFactory(editorContext);

        applyTheme(org.fxt.freexmltoolkit.controls.theme.DesignTokens.currentTheme());
        org.fxt.freexmltoolkit.controls.theme.DesignTokens.addThemeListener(themeListener);

        initializeUI();
    }

    /** Diagram page background — white in light mode, the dark canvas token in dark mode. */
    private Color pageBackground = Color.WHITE;

    /**
     * Weakly registered with DesignTokens — the instance field keeps it alive
     * exactly as long as this view; see DesignTokens.addThemeListener.
     */
    private final java.util.function.Consumer<org.fxt.freexmltoolkit.controls.theme.DesignTokens.Theme>
            themeListener = theme -> {
                applyTheme(theme);
                updateTitleChip();
                repaint();
            };

    private void applyTheme(org.fxt.freexmltoolkit.controls.theme.DesignTokens.Theme theme) {
        boolean dark = theme == org.fxt.freexmltoolkit.controls.theme.DesignTokens.Theme.DARK;
        // The canvas token, not white: white cards on a white page had no separation at all
        pageBackground = org.fxt.freexmltoolkit.controls.theme.DesignTokens.ColorToken.BG_CANVAS.color(theme);
        renderer.setDarkMode(dark);
    }

    /** Builds a fresh, self-owned context for the schema-only constructor. */
    private static XsdEditorContext buildOwnContext(XsdSchema schema) {
        if (schema == null) {
            throw new IllegalArgumentException("Schema cannot be null");
        }
        return new XsdEditorContext(schema, new SelectionModel());
    }

    /**
     * Initializes the UI components (called from constructors).
     */
    private void initializeUI() {

        // Setup selection listener
        // Use getSelectionModel() to ensure we're using the same instance as editorContext
        getSelectionModel().addSelectionListener((oldSelection, newSelection) -> {
            // Update visual state of previously selected nodes
            for (VisualNode node : oldSelection) {
                node.setSelected(false);
                node.setFocused(false);
                node.setInEditMode(false);
            }
            // Update visual state of newly selected nodes
            boolean editMode = editorContext != null && editorContext.isEditMode();
            for (VisualNode node : newSelection) {
                node.setSelected(true);
                node.setInEditMode(editMode);
            }
            // Set focus on primary selection
            VisualNode primarySelection = getSelectionModel().getPrimarySelection();
            if (primarySelection != null) {
                primarySelection.setFocused(true);
            }
            // Update source file indicator + minimal-chrome breadcrumb
            updateSourceFileIndicator();
            updateTitleChip();
            // Selection does not affect layout: repaint only the affected node regions (P4).
            java.util.List<VisualNode> affected = new java.util.ArrayList<>(oldSelection);
            affected.addAll(newSelection);
            repaintNodes(affected);
        });

        // Setup UI
        setupLayout();

        // Build visual tree
        buildVisualTree();
        unresolvedBar.setEntries(UnresolvedSchemaReferences.of(xsdSchema));

        // Draw initial state
        redraw();

        // Register for model changes
        xsdSchema.addPropertyChangeListener(this);

        // Setup mouse interaction
        setupMouseHandlers();

        // Setup viewport tracking for culling optimization
        setupViewportTracking();

        logger.info("XsdGraphView initialized (graphical mode) using XsdSchema");
    }

    /**
     * Sets up viewport tracking for rendering optimization.
     * Tracks the visible area of the ScrollPane to enable viewport culling.
     */
    private void setupViewportTracking() {
        // Track scroll position changes
        scrollPane.hvalueProperty().addListener((obs, oldVal, newVal) -> updateViewport());
        scrollPane.vvalueProperty().addListener((obs, oldVal, newVal) -> updateViewport());

        // Track viewport size changes
        scrollPane.viewportBoundsProperty().addListener((obs, oldVal, newVal) -> {
            if (newVal != null) {
                viewportWidth = newVal.getWidth();
                viewportHeight = newVal.getHeight();
                updateViewport();
            }
        });

        // Initial viewport update (deferred to allow layout to complete)
        javafx.application.Platform.runLater(this::updateViewport);
    }

    /**
     * Recomputes the scroll offset from the current scroll position over the virtual (scaled)
     * diagram size, then re-renders the visible region. Called when the scroll position or
     * viewport size changes — no relayout, so scrolling stays cheap even for huge schemas.
     */
    private void updateViewport() {
        refreshScrollOffset();
        renderViewport();
    }

    /** Recomputes {@link #viewportX}/{@link #viewportY} (scroll offset, in virtual px). */
    private void refreshScrollOffset() {
        double virtualWidth = diagramWidth * zoomLevel;
        double virtualHeight = diagramHeight * zoomLevel;
        double maxHScroll = Math.max(0, virtualWidth - viewportWidth);
        double maxVScroll = Math.max(0, virtualHeight - viewportHeight);
        viewportX = scrollPane.getHvalue() * maxHScroll;
        viewportY = scrollPane.getVvalue() * maxVScroll;
    }

    /**
     * Sizes the spacer to the virtual diagram (driving the scrollbars) and floats the
     * viewport-sized canvas over the currently visible region.
     */
    private void positionViewportCanvas() {
        double virtualWidth = diagramWidth * zoomLevel;
        double virtualHeight = diagramHeight * zoomLevel;
        if (viewportSpacer.getPrefWidth() != virtualWidth || viewportSpacer.getPrefHeight() != virtualHeight) {
            viewportSpacer.setMinSize(virtualWidth, virtualHeight);
            viewportSpacer.setPrefSize(virtualWidth, virtualHeight);
            viewportSpacer.setMaxSize(virtualWidth, virtualHeight);
        }
        if (viewportWidth > 0 && canvas.getWidth() != viewportWidth) {
            canvas.setWidth(viewportWidth);
        }
        if (viewportHeight > 0 && canvas.getHeight() != viewportHeight) {
            canvas.setHeight(viewportHeight);
        }
        canvas.setLayoutX(viewportX);
        canvas.setLayoutY(viewportY);
    }

    /**
     * Checks if a node is visible within the current viewport (with margin).
     *
     * @param node the node to check
     * @return true if the node is visible or partially visible
     */
    private boolean isNodeInViewport(VisualNode node) {
        return isRectInViewport(node.getX(), node.getY(), node.getWidth(), node.getHeight());
    }

    /** @return whether a rectangle in diagram coordinates meets the viewport (with margin) */
    private boolean isRectInViewport(double x, double y, double w, double h) {
        if (!viewportCullingEnabled) {
            return true;  // Culling disabled - render everything
        }

        double nodeX = x * zoomLevel;
        double nodeY = y * zoomLevel;
        double nodeWidth = w * zoomLevel;
        double nodeHeight = h * zoomLevel;

        // Check if node intersects viewport (with margin)
        double vpLeft = viewportX - VIEWPORT_MARGIN;
        double vpTop = viewportY - VIEWPORT_MARGIN;
        double vpRight = viewportX + viewportWidth + VIEWPORT_MARGIN;
        double vpBottom = viewportY + viewportHeight + VIEWPORT_MARGIN;

        // Node is visible if it intersects the viewport
        return nodeX + nodeWidth >= vpLeft &&
               nodeX <= vpRight &&
               nodeY + nodeHeight >= vpTop &&
               nodeY <= vpBottom;
    }

    /**
     * Checks if any child of this node might be visible in the viewport.
     * Used to determine if we should traverse into children for rendering.
     *
     * @param node the parent node
     * @return true if any children might be visible
     */
    private boolean hasVisibleChildren(VisualNode node) {
        if (!viewportCullingEnabled || !node.isExpanded() || !node.hasChildren()) {
            return false;
        }

        // Quick check: if the subtree bounds intersect viewport, children might be visible
        double[] subtreeBounds = calculateSubtreeBounds(node);
        double subtreeRight = subtreeBounds[0] * zoomLevel;
        double subtreeBottom = subtreeBounds[1] * zoomLevel;

        double vpRight = viewportX + viewportWidth + VIEWPORT_MARGIN;

        // If subtree is entirely to the left of viewport or above it, no children are visible
        return subtreeRight >= viewportX - VIEWPORT_MARGIN &&
               subtreeBottom >= viewportY - VIEWPORT_MARGIN &&
               node.getX() * zoomLevel <= vpRight;
    }

    /**
     * Calculates the bounds of a subtree (node and all its expanded children).
     *
     * @param node the root of the subtree
     * @return [maxX, maxY] coordinates
     */
    private double[] calculateSubtreeBounds(VisualNode node) {
        double maxX = node.getX() + node.getWidth();
        double maxY = node.getY() + node.getHeight();

        if (node.isExpanded() && node.hasChildren()) {
            for (VisualNode child : node.getChildren()) {
                double[] childBounds = calculateSubtreeBounds(child);
                maxX = Math.max(maxX, childBounds[0]);
                maxY = Math.max(maxY, childBounds[1]);
            }
        }

        return new double[]{maxX, maxY};
    }

    /**
     * Sets up the UI layout.
     */
    private void setupLayout() {
        // Toolbar with caching enabled (static content)
        toolbar = createToolbar();
        toolbar.setCache(true);
        toolbar.setCacheHint(CacheHint.SPEED);
        unresolvedBar = new UnresolvedReferencesBar();
        unresolvedBar.visibleProperty().addListener((obs, was, is) -> updateTop());
        updateTop();

        // NOTE: Do NOT enable node caching on the canvas or the scroll pane.
        // The diagram canvas can grow very large (up to MAX_CANVAS_SIZE) for big schemas such
        // as FundsXML's FundStaticData. With setCache(true) JavaFX's CacheFilter tries to render
        // the entire canvas subtree into a single backing RTTexture; when that exceeds the GPU's
        // texture limit the allocation returns null and the render thread crashes with
        // "RTTexture.createGraphics() because newtex is null" / "Unrecognized PGCanvas token".
        // Caching is also pointless here: the canvas is re-rendered on every model change, so the
        // cache is invalidated each frame. Let JavaFX render the canvas directly.

        // Properties panel (initially hidden)
        propertiesPanel = new XsdPropertiesPanel(editorContext);
        propertiesPanel.setPrefWidth(300);
        propertiesPanel.setMinWidth(200);
        propertiesPanel.setMaxWidth(500);

        // Main split pane: horizontal split with canvas and properties panel
        mainSplitPane = new SplitPane(scrollPane, propertiesPanel);
        mainSplitPane.setOrientation(javafx.geometry.Orientation.HORIZONTAL);
        mainSplitPane.setDividerPositions(0.7);

        setCenter(mainSplitPane);
        getStyleClass().add("theme-bg-secondary");
    }

    /**
     * Creates the toolbar.
     */
    /** Top of the view: the toolbar (gone in minimal chrome) and the bar for unloaded schemas. */
    private void updateTop() {
        if (toolbar != null && unresolvedBar.isVisible()) {
            setTop(new VBox(toolbar, unresolvedBar));
        } else {
            setTop(unresolvedBar.isVisible() ? unresolvedBar : toolbar);
        }
    }

    private ToolBar createToolbar() {
        ToolBar toolbar = new ToolBar();

        // Note: Save button removed - use the Save button in the XSD tab toolbar instead

        Button expandAllBtn = new Button(I18n.t("XsdGraphView.expand-all"));
        expandAllBtn.setOnAction(e -> {
            expandAll(rootNode);
            redraw();
        });

        Button collapseAllBtn = new Button(I18n.t("XsdGraphView.collapse-all"));
        collapseAllBtn.setOnAction(e -> {
            collapseAll(rootNode);
            redraw();
        });

        Button fitBtn = new Button(I18n.t("XsdGraphView.fit-to-view"));
        fitBtn.setOnAction(e -> fitToView());

        // Separator
        Separator separator = new Separator();
        separator.setOrientation(javafx.geometry.Orientation.VERTICAL);

        // Properties Panel Toggle Button
        propertiesToggle = new ToggleButton(I18n.t("XsdGraphView.properties"));
        propertiesToggle.setSelected(true); // Initially visible
        propertiesToggle.setTooltip(new Tooltip(I18n.t("XsdGraphView.show-hide-properties-panel-ctrl")));
        propertiesToggle.setOnAction(e -> {
            if (propertiesToggle.isSelected()) {
                // Show properties panel
                if (!mainSplitPane.getItems().contains(propertiesPanel)) {
                    mainSplitPane.getItems().add(propertiesPanel);
                    mainSplitPane.setDividerPositions(0.7);
                }
            } else {
                // Hide properties panel
                mainSplitPane.getItems().remove(propertiesPanel);
            }
        });

        // Zoom buttons
        Button zoomInBtn = new Button("+");
        zoomInBtn.setStyle("-fx-font-weight: bold; -fx-padding: 5 10;");
        zoomInBtn.setTooltip(new Tooltip(I18n.t("XsdGraphView.zoom-in-ctrl")));
        zoomInBtn.setOnAction(e -> zoomIn());

        Button zoomOutBtn = new Button("-");
        zoomOutBtn.setStyle("-fx-font-weight: bold; -fx-padding: 5 10;");
        zoomOutBtn.setTooltip(new Tooltip(I18n.t("XsdGraphView.zoom-out-ctrl")));
        zoomOutBtn.setOnAction(e -> zoomOut());

        Button zoomResetBtn = new Button(I18n.t("XsdGraphView.reset"));
        zoomResetBtn.setStyle("-fx-padding: 5 10;");
        zoomResetBtn.setTooltip(new Tooltip(I18n.t("XsdGraphView.reset-zoom-to-100-ctrl")));
        zoomResetBtn.setOnAction(e -> zoomReset());

        zoomLabel = new Label("100%");
        zoomLabel.setStyle("-fx-padding: 5; -fx-font-weight: bold;");

        // Source file indicator (shows current source file of selected node)
        currentSourceFileLabel = new Label("");
        currentSourceFileLabel.setStyle("-fx-padding: 5; -fx-text-fill: #0369a1; -fx-font-style: italic;");
        currentSourceFileLabel.setVisible(false);

        // A trailing spacer pushes the (functional) source-file indicator to the right.
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        toolbar.getItems().addAll(
                expandAllBtn, collapseAllBtn, fitBtn,
                separator,
                zoomInBtn, zoomOutBtn, zoomResetBtn, zoomLabel,
                spacer, currentSourceFileLabel
        );

        return toolbar;
    }

    /**
     * Builds the visual tree from the schema.
     * Shows only global elements (not complex/simple types directly).
     * Types are resolved when elements reference them.
     */
    private void buildVisualTree() {
        // Set flag to prevent PropertyChangeEvents from triggering rebuilds during initial build
        isRebuilding = true;
        try {
            nodeMap.clear();

            XsdVisualTreeBuilder builder = new XsdVisualTreeBuilder().withEditableRootType(rootKind != null);
            // Redraw callback for Model → View synchronization, debounced: VisualNode.updateFromModel()
            // already updates the visual properties in-place, and one edit notifies many nodes, each of
            // which used to run a full layout. Structural changes (add/delete) are handled separately
            // by XsdGraphView.propertyChange().
            disposeVisualTree();
            rootNode = builder.buildFromSchema(xsdSchema, this::requestRedraw, importedSchemas);
            nodeMap.putAll(builder.getNodeMap());
            refreshTitleChipLater();
            logger.debug("Visual tree built from XsdSchema with {} nodes (with redraw callback for property changes)", nodeMap.size());
        } finally {
            isRebuilding = false;
        }
    }

    /**
     * Rebuilds the visual tree while preserving expansion and selection state.
     * This is called when structural changes occur (add/delete child elements).
     * <p>
     * The method:
     * 1. Saves which nodes are currently expanded
     * 2. Saves current selection
     * 3. Rebuilds the entire VisualNode tree from the model
     * 4. Restores expansion state
     * 5. Restores selection
     * 6. Triggers a redraw
     *
     * @since 2.0
     */
    private void rebuildVisualTree() {
        if (rootNode == null) {
            logger.warn("Cannot rebuild visual tree: rootNode is null");
            return;
        }

        // Prevent infinite recursion during rebuild
        // When we call buildVisualTree(), it creates new VisualNodes with this::rebuildVisualTree as callback
        // We need to prevent those new nodes from triggering another rebuild during construction
        if (isRebuilding) {
            logger.trace("Already rebuilding, skipping nested rebuild call");
            return;
        }

        try {
            isRebuilding = true;

            logger.debug("Rebuilding visual tree (structural change detected)");

            // 1. Save collapsed state (inverse logic - track what's collapsed, not expanded)
            // This ensures new nodes are expanded by default
            Set<String> collapsedNodeIds = new HashSet<>();
            Set<String> expandedNodeIds = new HashSet<>();
            collectCollapsedNodes(rootNode, collapsedNodeIds, expandedNodeIds);
            logger.trace("Saved {} collapsed nodes", collapsedNodeIds.size());

            // 2. Save selection state
            Set<String> selectedNodeIds = new HashSet<>();
            for (VisualNode selected : getSelectionModel().getSelectedNodes()) {
                Object modelObj = selected.getModelObject();
                if (modelObj instanceof XsdNode xsdNode) {
                    selectedNodeIds.add(xsdNode.getId());
                }
            }
            logger.trace("Saved {} selected nodes", selectedNodeIds.size());

            // 3. Rebuild tree from schema
            // Debounced redraw as callback - structural changes are handled by XsdGraphView.propertyChange()
            XsdVisualTreeBuilder builder = new XsdVisualTreeBuilder().withEditableRootType(rootKind != null);
            disposeVisualTree();
            rootNode = builder.buildFromSchema(xsdSchema, this::requestRedraw, importedSchemas);
            nodeMap.clear();
            nodeMap.putAll(builder.getNodeMap());
            refreshTitleChipLater();
            logger.debug("Visual tree rebuilt with {} nodes", nodeMap.size());
            logger.debug("Root node has {} children", rootNode.getChildren().size());

            // 4. Restore expansion state in single pass (optimized from double traversal)
            restoreExpansionState(rootNode, collapsedNodeIds, expandedNodeIds);
            // Subtrees the restore loaded lazily are not in the builder's map yet.
            indexLoadedNodes(rootNode);
            unresolvedBar.setEntries(UnresolvedSchemaReferences.of(xsdSchema));
            logger.trace("Restored expansion state (single pass O(n))");

            // 5. Restore selection using nodeMap for O(1) lookup instead of O(n) findNodeById
            getSelectionModel().clearSelection();
            for (String selectedId : selectedNodeIds) {
                // Use nodeMap for O(1) lookup instead of recursive findNodeById O(n)
                VisualNode nodeToSelect = nodeMap.get(selectedId);
                if (nodeToSelect != null) {
                    getSelectionModel().addToSelection(nodeToSelect);
                }
            }
            if (pendingSelectionId != null) {
                VisualNode pending = nodeMap.get(pendingSelectionId);
                pendingSelectionId = null;
                if (pending != null) {
                    getSelectionModel().select(pending);
                }
            }
            logger.trace("Restored selection state (using HashMap O(1) lookup)");

            // Note: Callback update removed - the nodes consistently use the debounced requestRedraw
            // Structural changes are handled by XsdGraphView.propertyChange() which calls scheduleFullRebuild()

        } finally {
            isRebuilding = false;
        }

        // 7. Trigger redraw on JavaFX thread
        logger.debug("Triggering redraw after rebuild");
        javafx.application.Platform.runLater(this::redraw);
    }

    private boolean isRebuilding = false;

    /**
     * Takes over what the user arranged in the view of the same document before its model was
     * parsed anew: open and closed cards, zoom and scroll position. Node ids do not survive a
     * parse, so cards are matched by their path of labels from the root; a card that no longer
     * exists is skipped and a new one keeps its default. Opening a deferred card loads it.
     *
     * @param previous the view being replaced
     */
    public void adoptViewState(XsdGraphView previous) {
        if (previous.rootNode != null && rootNode != null) {
            Map<String, Boolean> expansion = new HashMap<>();
            collectExpansion(previous.rootNode, "", expansion);
            applyExpansion(rootNode, "", expansion);
            indexLoadedNodes(rootNode);
        }
        double hvalue = previous.scrollPane.getHvalue();
        double vvalue = previous.scrollPane.getVvalue();
        setZoom(previous.zoomLevel);
        redraw();
        javafx.application.Platform.runLater(() -> { // after the layout sized the scrollable area
            scrollPane.setHvalue(hvalue);
            scrollPane.setVvalue(vvalue);
        });
    }

    /** Test seam: the current zoom factor. */
    double zoomForTest() {
        return zoomLevel;
    }

    /** Test seam: the scrolled pane. */
    ScrollPane scrollPaneForTest() {
        return scrollPane;
    }

    private static void collectExpansion(VisualNode node, String path, Map<String, Boolean> expansion) {
        if (node.hasChildren()) {
            expansion.put(path, node.isExpanded());
        }
        forEachChildWithPath(node, path, (child, childPath) -> collectExpansion(child, childPath, expansion));
    }

    private static void applyExpansion(VisualNode node, String path, Map<String, Boolean> expansion) {
        Boolean expanded = expansion.get(path);
        if (expanded != null && node.hasChildren()) {
            node.setExpanded(expanded);
        }
        forEachChildWithPath(node, path, (child, childPath) -> applyExpansion(child, childPath, expansion));
    }

    /** Visits the children with their path; siblings of the same label are told apart by a counter. */
    private static void forEachChildWithPath(VisualNode node, String path,
                                             java.util.function.BiConsumer<VisualNode, String> visitor) {
        Map<String, Integer> seen = new HashMap<>();
        for (VisualNode child : java.util.List.copyOf(node.getChildren())) {
            String label = String.valueOf(child.getLabel());
            visitor.accept(child, path + "/" + label + "#" + seen.merge(label, 1, Integer::sum));
        }
    }

    /** The action toolbar; null in minimal chrome. */
    private ToolBar toolbar;

    private UnresolvedReferencesBar unresolvedBar;

    /**
     * Recursively collects IDs of all COLLAPSED nodes (nodes that have children but are not expanded).
     * This inverse logic ensures that new nodes are expanded by default.
     */
    private void collectCollapsedNodes(VisualNode node, Set<String> collapsedIds, Set<String> expandedIds) {
        if (node == null) {
            return;
        }
        if (node.isExpanded() && node.getModelObject() instanceof XsdNode expandedModel) {
            expandedIds.add(expandedModel.getId());
        }

        // Only track nodes that have children but are collapsed
        if (node.hasChildren() && !node.isExpanded()) {
            Object modelObj = node.getModelObject();
            if (modelObj instanceof XsdNode xsdNode) {
                collapsedIds.add(xsdNode.getId());
            }
        }

        for (VisualNode child : node.getChildren()) {
            collectCollapsedNodes(child, collapsedIds, expandedIds);
        }
    }

    /**
     * Recursively restores expansion state in a single pass.
     * Expands nodes that were NOT in the collapsed set, collapses those that were.
     * This is an optimization over the previous two-pass approach (expandAll + applyCollapsed).
     *
     * A node whose children are not loaded yet (past the builder's budget) is expanded only if it was
     * expanded before: expanding it loads its subtree, and doing that for every new lazy node would
     * unfold the whole type graph again.
     *
     * @param node         the node to process
     * @param collapsedIds set of node IDs that should be collapsed
     * @param expandedIds  set of node IDs that were expanded before the rebuild
     */
    private void restoreExpansionState(VisualNode node, Set<String> collapsedIds, Set<String> expandedIds) {
        if (node == null) {
            return;
        }

        // Determine expansion state: expand unless it was in the collapsed set
        Object modelObj = node.getModelObject();
        if (modelObj instanceof XsdNode xsdNode) {
            boolean shouldBeCollapsed = collapsedIds.contains(xsdNode.getId())
                    || (node.hasUnloadedChildren() && !expandedIds.contains(xsdNode.getId()));
            node.setExpanded(!shouldBeCollapsed);
        } else {
            // Non-model nodes default to expanded
            node.setExpanded(true);
        }

        // Recursively process children
        for (VisualNode child : node.getChildren()) {
            restoreExpansionState(child, collapsedIds, expandedIds);
        }
    }

    /**
     * Relays out the diagram and repaints the visible viewport. Use after structural changes
     * (expand/collapse, model edits) that move nodes. Pure scroll/selection repaints should call
     * {@link #renderViewport()} instead so the layout is not recomputed.
     */
    /** Detaches the current visual tree's listeners from the model (before it is replaced). */
    private void disposeVisualTree() {
        if (rootNode != null) {
            rootNode.dispose();
        }
    }

    /**
     * Coalesces redraw requests from the visual nodes into one layout per short burst (the same
     * debounce as {@link #scheduleIncrementalUpdate}). FX thread.
     */
    private void requestRedraw() {
        if (incrementalUpdateDebounce == null) {
            incrementalUpdateDebounce = new PauseTransition(Duration.millis(INCREMENTAL_DEBOUNCE_MS));
            incrementalUpdateDebounce.setOnFinished(e -> redraw());
        }
        incrementalUpdateDebounce.playFromStart();
    }

    /** The cards keep their rows, so only the layout changes: expanded cards stay as they are. */
    private void applyShowConstraints(boolean show) {
        renderer.setShowConstraints(show);
        showConstraintTooltip(null);
        if (rootNode != null) {
            redraw();
        }
    }

    /** Field targets gain or lose rows: every card asks its source again, expansion stays as it is. */
    private void applyShowConstraintTargets() {
        showConstraintTooltip(null);
        if (rootNode == null) {
            return;
        }
        java.util.ArrayDeque<VisualNode> pending = new java.util.ArrayDeque<>();
        java.util.Set<VisualNode> seen = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        pending.push(rootNode);
        while (!pending.isEmpty()) {
            VisualNode node = pending.pop();
            if (seen.add(node)) {
                node.refreshConstraints();
                node.getChildren().forEach(pending::push);
            }
        }
        redraw();
    }

    private void showConstraintTooltip(String text) {
        if (text == null) {
            if (constraintTooltipInstalled) {
                Tooltip.uninstall(canvas, constraintTooltip);
                constraintTooltipInstalled = false;
            }
            return;
        }
        constraintTooltip.setText(text);
        if (!constraintTooltipInstalled) {
            constraintTooltip.setShowDelay(Duration.millis(300));
            constraintTooltip.setWrapText(true);
            constraintTooltip.setMaxWidth(520);
            Tooltip.install(canvas, constraintTooltip);
            constraintTooltipInstalled = true;
        }
    }

    private void redraw() {
        if (rootNode == null) {
            logger.warn("redraw() aborted: rootNode is null");
            return;
        }
        // Layout nodes in (unscaled) diagram space and record the diagram bounds.
        layoutNode(rootNode, 50, 50, 0);
        double[] bounds = calculateCanvasBounds(rootNode);
        diagramWidth = Math.max(bounds[0] + 100, 800);
        diagramHeight = Math.max(bounds[1] + 100, 600);
        renderViewport();
    }

    /**
     * Repaints the currently visible region. The canvas is only as large as the viewport; the
     * diagram is drawn under a {@code translate(-scroll) + scale(zoom)} transform so node/render
     * code keeps working in diagram coordinates. Viewport culling skips off-screen cards, so this
     * is cheap regardless of schema size — and the small backing texture never exhausts GPU VRAM.
     */
    private void renderViewport() {
        if (rootNode == null || CanvasThreadGuard.offFxThread("xsd-graph", this::renderViewport)) {
            return;
        }
        positionViewportCanvas();
        DiagramGraphics gc = new FxDiagramGraphics(canvas.getGraphicsContext2D());
        // Clear the whole (small) canvas in device space.
        gc.setFill(pageBackground);
        gc.fillRect(0, 0, canvas.getWidth(), canvas.getHeight());

        gc.save();
        try {
            gc.translate(-viewportX, -viewportY);
            gc.scale(zoomLevel, zoomLevel);
            renderedNodeCount = 0;
            lastPaintWasRegional = false;
            renderTree(gc, rootNode);
        } catch (Exception e) {
            logger.error("Failed to render tree: {}. Schema may be too large for graphical display.",
                    e.getMessage());
        } finally {
            gc.restore();
        }
    }

    /**
     * Incrementally repaints only the regions occupied by the given nodes (P4).
     * Used for paint-only changes (selection, hover) that do not affect layout, so the
     * whole canvas need not be relaid-out and cleared. Falls back to a full
     * {@link #redraw()} if the layout has not been computed yet.
     *
     * @param nodes the nodes whose appearance changed (may contain nulls)
     */
    private void repaintNodes(java.util.Collection<VisualNode> nodes) {
        if (rootNode == null || canvas.getWidth() <= 0 || canvas.getHeight() <= 0) {
            redraw();
            return;
        }
        double minX = Double.MAX_VALUE;
        double minY = Double.MAX_VALUE;
        double maxX = -Double.MAX_VALUE;
        double maxY = -Double.MAX_VALUE;
        int count = 0;
        for (VisualNode n : nodes) {
            if (n == null) {
                continue;
            }
            minX = Math.min(minX, n.getX());
            minY = Math.min(minY, n.getY());
            maxX = Math.max(maxX, n.getX() + n.getWidth());
            maxY = Math.max(maxY, n.getY() + n.getHeight());
            count++;
        }
        if (count == 0) {
            return;
        }
        repaintRegion(minX - REPAINT_MARGIN, minY - REPAINT_MARGIN,
                (maxX - minX) + 2 * REPAINT_MARGIN, (maxY - minY) + 2 * REPAINT_MARGIN);
    }

    /**
     * Clears and redraws a single rectangular region (canvas coordinates), restoring
     * every node and connection that intersects it. A clip keeps painting inside the
     * region so partially-overlapping neighbours and connector lines are not corrupted.
     */
    private void repaintRegion(double rx, double ry, double rw, double rh) {
        if (CanvasThreadGuard.offFxThread("xsd-graph", () -> repaintRegion(rx, ry, rw, rh))) {
            return;
        }
        DiagramGraphics gc = new FxDiagramGraphics(canvas.getGraphicsContext2D());
        gc.save();
        try {
            // Same viewport transform as the full render, so the region's diagram coordinates
            // map onto the correct canvas pixels. The clip buffer is bounded by the (small)
            // viewport-sized canvas, so it can never exhaust GPU VRAM.
            gc.translate(-viewportX, -viewportY);
            gc.scale(zoomLevel, zoomLevel);
            gc.beginPath();
            gc.rect(rx, ry, rw, rh);
            gc.clip();
            gc.setFill(pageBackground);
            gc.fillRect(rx, ry, rw, rh);
            renderedNodeCount = 0;
            lastPaintWasRegional = true;
            renderTreeInRegion(gc, rootNode, rx, ry, rw, rh);
        } catch (Exception e) {
            logger.error("Region repaint failed ({}); falling back to full redraw", e.getMessage());
            gc.restore();
            redraw();
            return;
        }
        gc.restore();
    }

    /**
     * Renders only the nodes and connections intersecting the given region. The
     * surrounding {@link #repaintRegion} clip guarantees nothing paints outside it.
     */
    private void renderTreeInRegion(DiagramGraphics gc, VisualNode node,
            double rx, double ry, double rw, double rh) {
        if (isNodeInViewport(node)
                && rectsIntersect(node.getX(), node.getY(), node.getWidth(), node.getHeight(),
                        rx, ry, rw, rh)) {
            renderer.renderNode(gc, node, node.getX(), node.getY());
            renderedNodeCount++;
        }
        if (node.isExpanded() && node.hasChildren()) {
            renderTypeFrames(gc, node, new double[]{rx, ry, rw, rh});
            for (VisualNode child : node.getChildren()) {
                if (connectionIntersectsRegion(node, child, rx, ry, rw, rh)) {
                    renderer.renderConnection(gc, node, child);
                }
                renderTreeInRegion(gc, child, rx, ry, rw, rh);
            }
        }
    }

    /**
     * Draws the type frames over a card's children, outer ones first, behind connectors and cards.
     *
     * @param region the repaint region {x, y, w, h}, or null for the viewport
     */
    private void renderTypeFrames(DiagramGraphics gc, VisualNode node, double[] region) {
        java.util.List<TypeFrame> frames = node.getTypeFrames();
        for (int i = frames.size() - 1; i >= 0; i--) { // stored innermost first
            TypeFrame frame = frames.get(i);
            boolean visible = region == null
                    ? isRectInViewport(frame.getX(), frame.getY(), frame.getWidth(), frame.getHeight())
                    : rectsIntersect(frame.getX(), frame.getY(), frame.getWidth(), frame.getHeight(),
                            region[0], region[1], region[2], region[3]);
            if (visible) {
                renderer.renderTypeFrame(gc, frame);
            }
        }
    }

    /** @return the type frame whose title row lies at the point (diagram coordinates), or null */
    TypeFrame typeFrameTitleAt(double x, double y) {
        return rootNode == null ? null : typeFrameTitleAt(rootNode, x, y);
    }

    private TypeFrame typeFrameTitleAt(VisualNode node, double x, double y) {
        if (!node.isExpanded()) {
            return null;
        }
        for (TypeFrame frame : node.getTypeFrames()) { // innermost first
            if (XsdNodeRenderer.onTypeFrameTitle(frame, x, y)) {
                return frame;
            }
        }
        for (VisualNode child : node.getChildren()) {
            TypeFrame hit = typeFrameTitleAt(child, x, y);
            if (hit != null) {
                return hit;
            }
        }
        return null;
    }

    /** @return whether the bounding box spanning {@code parent} and {@code child} meets the region. */
    private boolean connectionIntersectsRegion(VisualNode parent, VisualNode child,
            double rx, double ry, double rw, double rh) {
        double cx = Math.min(parent.getX(), child.getX());
        double cy = Math.min(parent.getY(), child.getY());
        double cw = Math.max(parent.getX() + parent.getWidth(), child.getX() + child.getWidth()) - cx;
        double ch = Math.max(parent.getY() + parent.getHeight(), child.getY() + child.getHeight()) - cy;
        return rectsIntersect(cx, cy, cw, ch, rx, ry, rw, rh);
    }

    private static boolean rectsIntersect(double ax, double ay, double aw, double ah,
            double bx, double by, double bw, double bh) {
        return ax < bx + bw && ax + aw > bx && ay < by + bh && ay + ah > by;
    }

    /** Forces a full relayout and repaint of the whole canvas. */
    public void repaint() {
        redraw();
    }

    /** @return number of node cards drawn in the last paint (diagnostics/tests). */
    public int getLastRenderedNodeCount() {
        return renderedNodeCount;
    }

    /** @return whether the last paint was an incremental region repaint, not a full redraw (diagnostics/tests). */
    public boolean wasLastPaintRegional() {
        return lastPaintWasRegional;
    }

    /**
     * Enables or disables viewport culling (rendering only nodes inside the visible
     * viewport). Enabled by default; disabling renders every node (useful for tests).
     *
     * @param enabled whether to cull off-screen nodes
     */
    public void setViewportCullingEnabled(boolean enabled) {
        this.viewportCullingEnabled = enabled;
    }

    /**
     * Switches to the minimal "shell" chrome that matches the Figma
     * "Redesign · Unified — Schema (graphical)" frame: the bulky top action toolbar is
     * removed (the unified shell provides the editor toolbar above), a title chip (Figma 07.6b)
     * is shown at the top-left of the canvas, and zoom moves to a small control at the
     * bottom-right. Expand/collapse stay reachable via node chevrons and the context menu.
     */
    public void useMinimalChrome() {
        // 1. Drop the top action toolbar (Expand/Collapse/Fit/zoom buttons).
        toolbar = null;
        updateTop();

        javafx.scene.Node center = getCenter();
        if (center == null) {
            return;
        }

        // 2. Title chip (top-left), following the selection (else the diagram root).
        titleChip = new XsdGraphTitleChip();
        StackPane.setAlignment(titleChip, Pos.TOP_LEFT);
        StackPane.setMargin(titleChip, new Insets(16, 0, 0, 20));
        updateTitleChip();

        // 3. Zoom control (bottom-right): [⊟] 100% [⊞]; the label is re-pointed (the old one
        //    went away with the toolbar).
        XsdGraphZoomControl zoomControl = new XsdGraphZoomControl(this::zoomOut, this::zoomIn, this::zoomReset);
        zoomLabel = zoomControl.percentLabel();
        zoomLabel.setText(String.format("%.0f%%", zoomLevel * 100));
        StackPane.setAlignment(zoomControl, Pos.BOTTOM_RIGHT);
        // Clear of the scroll bars of the canvas
        StackPane.setMargin(zoomControl, new Insets(0, 24, 24, 0));

        // 4. Overlay the chip and the zoom control on top of the canvas.
        StackPane overlay = new StackPane(center, titleChip, zoomControl);
        setCenter(overlay);
    }

    /** Updates the title chip from the primary selection (or the diagram root). */
    private void updateTitleChip() {
        if (titleChip == null) {
            return;
        }
        VisualNode node = getSelectionModel().getPrimarySelection();
        if (node == null) {
            node = rootNode;
        }
        String fallback = xsdSchema != null && xsdSchema.getName() != null ? xsdSchema.getName() : "Schema";
        titleChip.show(node, fallback,
                renderer.kindTint(node != null ? node.getType() : XsdNodeRenderer.NodeWrapperType.SCHEMA),
                node != null && node == rootNode ? rootKind : null);
    }

    /** What the root card stands for, when it is not what its card says (null = the card's kind). */
    private String rootKind;

    /**
     * Names the kind the root card stands for in the title chip, e.g. {@code "complexType"} in a type
     * editor, whose root is a stand-in element named after the type.
     *
     * @param kind the kind, or null for the card's own
     */
    public void setRootKind(String kind) {
        boolean framingChanged = (kind == null) != (rootKind == null);
        this.rootKind = kind;
        updateTitleChip();
        if (framingChanged && rootNode != null) {
            // The root's own type is framed (read-only) only when the root is no type stand-in
            rebuildVisualTree();
        }
    }

    /** A new tree has a new root: the chip shows it when nothing is selected. */
    private void refreshTitleChipLater() {
        if (Platform.isFxApplicationThread()) {
            updateTitleChip();
        } else {
            Platform.runLater(this::updateTitleChip);
        }
    }

    /** @return the title chip of the minimal chrome, or null without it (tests) */
    XsdGraphTitleChip getTitleChip() {
        return titleChip;
    }

    // ------------------------------------------------------------------ export

    /** Room around the card bounds for what is drawn outside them (stack outline, shadow, labels). */
    private static final double EXPORT_SLACK = 8;

    @Override
    public javafx.geometry.Rectangle2D exportContentBounds() {
        if (rootNode == null) {
            return javafx.geometry.Rectangle2D.EMPTY;
        }
        double[] min = {Double.MAX_VALUE, Double.MAX_VALUE};
        collectMinBounds(rootNode, min);
        double[] max = calculateCanvasBounds(rootNode);
        double minX = min[0] - EXPORT_SLACK;
        double minY = min[1] - EXPORT_SLACK;
        // Compositor cardinality labels hang below their box
        return new javafx.geometry.Rectangle2D(minX, minY,
                max[0] + EXPORT_SLACK - minX, max[1] + EXPORT_SLACK + 12 - minY);
    }

    private static void collectMinBounds(VisualNode node, double[] min) {
        min[0] = Math.min(min[0], node.getX());
        min[1] = Math.min(min[1], node.getY());
        if (node.isExpanded() && node.hasChildren()) {
            for (TypeFrame frame : node.getTypeFrames()) {
                min[0] = Math.min(min[0], frame.getX());
                min[1] = Math.min(min[1], frame.getY());
            }
            for (VisualNode child : node.getChildren()) {
                collectMinBounds(child, min);
            }
        }
    }

    @Override
    public javafx.geometry.Rectangle2D exportVisibleBounds() {
        return new javafx.geometry.Rectangle2D(viewportX / zoomLevel, viewportY / zoomLevel,
                Math.max(1, viewportWidth / zoomLevel), Math.max(1, viewportHeight / zoomLevel));
    }

    @Override
    public String exportTitle() {
        if (rootNode != null && rootNode.getLabel() != null && !rootNode.getLabel().isBlank()) {
            return rootNode.getLabel();
        }
        return xsdSchema != null && xsdSchema.getName() != null ? xsdSchema.getName() : "schema";
    }

    @Override
    public void paintExport(DiagramGraphics g, javafx.geometry.Rectangle2D region,
                            org.fxt.freexmltoolkit.controls.theme.DesignTokens.Theme theme) {
        if (rootNode == null) {
            return;
        }
        boolean dark = renderer.isDarkMode();
        renderer.setDarkMode(theme == org.fxt.freexmltoolkit.controls.theme.DesignTokens.Theme.DARK);
        renderer.setExportMode(true);
        try {
            exportTree(g, rootNode, region.getMinX(), region.getMinY(), region.getWidth(), region.getHeight());
        } finally {
            renderer.setExportMode(false);
            renderer.setDarkMode(dark);
        }
    }

    /** Like {@link #renderTreeInRegion} without the viewport: every card meeting the region. */
    private void exportTree(DiagramGraphics g, VisualNode node, double rx, double ry, double rw, double rh) {
        if (rectsIntersect(node.getX() - EXPORT_SLACK, node.getY() - EXPORT_SLACK,
                node.getWidth() + 2 * EXPORT_SLACK, node.getHeight() + 2 * EXPORT_SLACK + 12, rx, ry, rw, rh)) {
            renderer.renderNode(g, node, node.getX(), node.getY());
        }
        if (node.isExpanded() && node.hasChildren()) {
            renderTypeFrames(g, node, new double[]{rx, ry, rw, rh});
            for (VisualNode child : node.getChildren()) {
                if (connectionIntersectsRegion(node, child, rx, ry, rw, rh)) {
                    renderer.renderConnection(g, node, child);
                }
                exportTree(g, child, rx, ry, rw, rh);
            }
        }
    }

    @Override
    public Color exportBackground(org.fxt.freexmltoolkit.controls.theme.DesignTokens.Theme theme) {
        return org.fxt.freexmltoolkit.controls.theme.DesignTokens.ColorToken.BG_CANVAS.color(theme);
    }

    @Override
    public void exportFinished() {
        renderViewport();
    }

    /**
     * Calculates the required canvas bounds based on all visible nodes.
     * Returns [maxX, maxY] coordinates.
     */
    private double[] calculateCanvasBounds(VisualNode node) {
        double maxX = node.getX() + node.getWidth();
        double maxY = node.getY() + node.getHeight();

        if (node.isExpanded() && node.hasChildren()) {
            for (VisualNode child : node.getChildren()) {
                double[] childBounds = calculateCanvasBounds(child);
                maxX = Math.max(maxX, childBounds[0]);
                maxY = Math.max(maxY, childBounds[1]);
            }
            for (TypeFrame frame : node.getTypeFrames()) {
                maxX = Math.max(maxX, frame.getX() + frame.getWidth());
                maxY = Math.max(maxY, frame.getY() + frame.getHeight());
            }
        }

        return new double[]{maxX, maxY};
    }

    /**
     * Recursively lays out the tree: children form one column right of their parent, the parent is
     * centred on them, and all cards of a sibling group share the width of the widest one.
     *
     * @param presetWidth the width of the node's sibling group, or 0 to use its own width
     * @return the height of the laid-out subtree
     */
    private double layoutNode(VisualNode node, double x, double y, double presetWidth) {
        boolean isCompositor = isCompositor(node);
        double actualWidth = isCompositor ? renderer.getCompositorSize()
                : Math.max(presetWidth, renderer.calculateNodeWidth(node));
        double actualHeight = renderer.calculateNodeHeight(node);

        node.setX(x);
        node.setY(y);
        node.setWidth(actualWidth);
        node.setHeight(actualHeight);

        if (!node.isExpanded() || !node.hasChildren()) {
            return actualHeight;
        }

        // One column for all children: the widest gap any of them needs keeps a single connector bus
        double groupWidth = 0;
        double gap = 0;
        for (VisualNode child : node.getChildren()) {
            if (!isCompositor(child)) {
                groupWidth = Math.max(groupWidth, renderer.calculateNodeWidth(child));
            }
            gap = Math.max(gap, renderer.horizontalGap(node, child));
        }

        java.util.List<TypeFrame> frames = node.getTypeFrames();
        int frameDepth = 0;
        for (TypeFrame frame : frames) {
            frameDepth = Math.max(frameDepth, frame.level() + 1);
        }
        double childX = x + actualWidth + gap + frameDepth * XsdNodeRenderer.FRAME_PAD;
        double siblingGap = renderer.siblingGap(node);
        double childY = y;
        java.util.List<VisualNode> children = node.getChildren();
        double[] frameTops = new double[frames.size()];
        double[] frameRights = new double[frames.size()];
        for (int i = 0; i < children.size(); i++) {
            VisualNode child = children.get(i);
            // Frames opening here: outer ones first, each with its title row above the content
            for (int level = frameDepth - 1; level >= 0; level--) {
                for (int f = 0; f < frames.size(); f++) {
                    if (frames.get(f).from() == i && frames.get(f).level() == level) {
                        frameTops[f] = childY;
                        childY += XsdNodeRenderer.FRAME_HEADER;
                    }
                }
            }
            childY += layoutNode(child, childX, childY, isCompositor(child) ? 0 : groupWidth);
            double subtreeRight = calculateCanvasBounds(child)[0];
            // Frames closing after this child: inner ones first, each with its bottom padding
            for (int level = 0; level < frameDepth; level++) {
                for (int f = 0; f < frames.size(); f++) {
                    TypeFrame frame = frames.get(f);
                    if (frame.contains(i)) {
                        frameRights[f] = Math.max(frameRights[f], subtreeRight);
                    }
                    if (frame.to() == i + 1 && frame.level() == level) {
                        childY += XsdNodeRenderer.FRAME_PAD;
                        double left = childX - (level + 1) * XsdNodeRenderer.FRAME_PAD;
                        double right = Math.max(frameRights[f] + (level + 1) * XsdNodeRenderer.FRAME_PAD,
                                left + renderer.typeFrameTitleWidth(frame));
                        frame.setBounds(left, frameTops[f], right - left, childY - frameTops[f]);
                        // An enclosing frame reaches at least as far right as this one
                        for (int g = 0; g < frames.size(); g++) {
                            if (g != f && frames.get(g).encloses(frame)) {
                                frameRights[g] = Math.max(frameRights[g], right);
                            }
                        }
                    }
                }
            }
            childY += siblingGap;
        }
        double totalHeight = Math.max(childY - y - siblingGap, actualHeight);

        // Center parent vertically with children
        node.setY(y + (totalHeight - actualHeight) / 2);
        return totalHeight;
    }

    private static boolean isCompositor(VisualNode node) {
        return node.getType() == XsdNodeRenderer.NodeWrapperType.SEQUENCE
                || node.getType() == XsdNodeRenderer.NodeWrapperType.CHOICE
                || node.getType() == XsdNodeRenderer.NodeWrapperType.ALL;
    }

    /**
     * Recursively renders the tree with viewport culling optimization.
     * Only renders nodes that are visible within the current viewport.
     */
    private void renderTree(DiagramGraphics gc, VisualNode node) {
        // Check if this node is visible in the viewport
        boolean nodeVisible = isNodeInViewport(node);

        // Render node only if visible
        if (nodeVisible) {
            renderer.renderNode(gc, node, node.getX(), node.getY());
            renderedNodeCount++;
        }

        // Render connections and children
        if (node.isExpanded() && node.hasChildren()) {
            renderTypeFrames(gc, node, null);
            // Check if any children might be visible before iterating
            boolean shouldTraverseChildren = !viewportCullingEnabled || hasVisibleChildren(node);

            if (shouldTraverseChildren) {
                for (VisualNode child : node.getChildren()) {
                    // Always render connection if parent was visible (connection might be partially visible)
                    if (nodeVisible || isNodeInViewport(child)) {
                        renderer.renderConnection(gc, node, child);
                    }
                    renderTree(gc, child);
                }
            }
        }
    }

    /**
     * Sets up mouse event handlers.
     */
    private void setupMouseHandlers() {
        canvas.setOnMouseClicked(this::handleMouseClick);
        canvas.setOnMouseMoved(this::handleMouseMove);

        // Setup drag & drop handlers
        canvas.setOnMousePressed(this::handleMousePressed);
        canvas.setOnMouseDragged(this::handleMouseDragged);
        canvas.setOnMouseReleased(this::handleMouseReleased);

        // A press anywhere in the window closes an open context menu (presses inside the menu
        // never reach the scene: the popup is a window of its own)
        sceneProperty().addListener((obs, oldScene, newScene) -> {
            if (oldScene != null) {
                oldScene.removeEventFilter(MouseEvent.MOUSE_PRESSED, hideContextMenuFilter);
            }
            if (newScene != null) {
                newScene.addEventFilter(MouseEvent.MOUSE_PRESSED, hideContextMenuFilter);
            }
        });

        // Setup keyboard shortcuts for zoom, properties toggle, and node operations
        this.setOnKeyPressed(event -> {
            if (event.isControlDown()) {
                switch (event.getCode()) {
                    case PLUS, EQUALS -> {
                        event.consume();
                        zoomIn();
                    }
                    case MINUS -> {
                        event.consume();
                        zoomOut();
                    }
                    case DIGIT0, NUMPAD0 -> {
                        event.consume();
                        zoomReset();
                    }
                    case P -> {
                        event.consume();
                        togglePropertiesPanel();
                    }
                    case UP -> {
                        event.consume();
                        moveSelectedNodeUp();
                    }
                    case DOWN -> {
                        event.consume();
                        moveSelectedNodeDown();
                    }
                    case C -> {
                        event.consume();
                        copySelectedNode();
                    }
                    case X -> {
                        event.consume();
                        cutSelectedNode();
                    }
                    case V -> {
                        event.consume();
                        pasteToSelectedNode();
                    }
                    default -> { }
                }
            } else {
                // Non-Ctrl shortcuts
                switch (event.getCode()) {
                    case DELETE -> {
                        event.consume();
                        deleteSelectedNode();
                    }
                    case ESCAPE -> {
                        if (draggedNode != null) {
                            event.consume();
                            cancelDrag();
                        }
                    }
                    default -> { }
                }
            }
        });

        // Setup mouse wheel zoom
        canvas.setOnScroll(event -> {
            if (event.isControlDown()) {
                event.consume();
                double deltaY = event.getDeltaY();
                if (deltaY > 0) {
                    zoomIn();
                } else if (deltaY < 0) {
                    zoomOut();
                }
            }
        });

        // Make this component focusable for keyboard shortcuts
        this.setFocusTraversable(true);
    }

    /**
     * Handles mouse move events for hover detection.
     */
    private void handleMouseMove(MouseEvent event) {
        // Adjust coordinates for zoom level
        double x = (event.getX() + viewportX) / zoomLevel;
        double y = (event.getY() + viewportY) / zoomLevel;

        VisualNode nodeAtPosition = findNodeAt(rootNode, x, y);
        showConstraintTooltip(renderer.constraintTooltipAt(nodeAtPosition, y));

        // Update hover state
        if (nodeAtPosition != hoveredNode) {
            // Clear previous hover
            if (hoveredNode != null) {
                hoveredNode.setHovered(false);
            }

            VisualNode previousHover = hoveredNode;
            // Set new hover
            hoveredNode = nodeAtPosition;
            if (hoveredNode != null) {
                hoveredNode.setHovered(true);
            }

            // Hover does not affect layout: repaint only the two affected node regions (P4).
            repaintNodes(java.util.Arrays.asList(previousHover, hoveredNode));
        }
    }

    /**
     * Handles mouse clicks on the canvas.
     */
    private void handleMouseClick(MouseEvent event) {
        if (suppressNextClick && event.getButton() == MouseButton.PRIMARY) {
            suppressNextClick = false;
            return;
        }
        // Handle right-click for context menu
        if (event.getButton() == MouseButton.SECONDARY) {
            handleContextMenu(event);
            return;
        }

        // Handle left-click for selection
        if (event.getButton() != MouseButton.PRIMARY) {
            return;
        }

        // Adjust coordinates for zoom level
        double x = (event.getX() + viewportX) / zoomLevel;
        double y = (event.getY() + viewportY) / zoomLevel;

        VisualNode clickedNode = findNodeAt(rootNode, x, y);

        if (clickedNode == null && event.getClickCount() >= 2 && openTypeOfFrame(typeFrameTitleAt(x, y))) {
            return;
        }
        if (clickedNode != null) {
            // Check if expand button was clicked
            if (clickedNode.expandButtonContainsPoint(x, y)) {
                clickedNode.toggleExpanded();
                // Cards a deferred subtree just loaded are not in the builder's map yet.
                indexLoadedNodes(clickedNode);
                redraw();
            } else {
                // Node body clicked - select it via SelectionModel
                if (event.isControlDown()) {
                    // Ctrl+Click: toggle selection
                    getSelectionModel().toggleSelection(clickedNode);
                } else if (event.isShiftDown() && !getSelectionModel().isEmpty()) {
                    // Shift+Click: add to selection
                    getSelectionModel().addToSelection(clickedNode);
                } else {
                    // Normal click: single selection
                    getSelectionModel().select(clickedNode);
                }
            }
        } else {
            // Clicked on empty space - clear selection
            getSelectionModel().clearSelection();
        }
    }

    /** The context menu shown last, hidden by any press in the window. */
    private ContextMenu openContextMenu;

    private final javafx.event.EventHandler<MouseEvent> hideContextMenuFilter = e -> hideContextMenu();

    /** Hides the open context menu, if any. */
    void hideContextMenu() {
        if (openContextMenu != null) {
            openContextMenu.hide();
            openContextMenu = null;
        }
    }

    /** @return the root card of the diagram (for tests and the tutorial videos), or null */
    VisualNode rootNodeForTest() {
        return rootNode;
    }

    /** @return the diagram canvas (for tests that fire mouse events at it) */
    javafx.scene.canvas.Canvas canvasForTest() {
        return canvas;
    }

    /** @return the context menu shown last while it is still open (for tests) */
    ContextMenu openContextMenuForTest() {
        return openContextMenu != null && openContextMenu.isShowing() ? openContextMenu : null;
    }

    /**
     * Handles right-click context menu.
     */
    private void handleContextMenu(MouseEvent event) {
        if (contextMenuFactory == null) {
            logger.warn("Context menu factory not initialized");
            return;
        }

        // Adjust coordinates for zoom level
        double x = (event.getX() + viewportX) / zoomLevel;
        double y = (event.getY() + viewportY) / zoomLevel;

        VisualNode clickedNode = findNodeAt(rootNode, x, y);

        // If node is clicked but not selected, select it first
        if (clickedNode != null && !getSelectionModel().isSelected(clickedNode)) {
            getSelectionModel().select(clickedNode);
        }

        // Create and show context menu
        hideContextMenu();
        ContextMenu contextMenu = contextMenuFactory.createContextMenu(clickedNode);
        if (clickedNode == null) {
            contextMenu.getItems().addAll(
                    org.fxt.freexmltoolkit.controls.v2.view.render.DiagramExportMenu.items(this, canvas));
        }
        openContextMenu = contextMenu;
        contextMenu.show(canvas, event.getScreenX(), event.getScreenY());

        logger.debug("Context menu shown for node: {}", clickedNode != null ? clickedNode.getLabel() : "empty canvas");
    }

    /** Scene coordinates of a diagram point, the inverse of the mapping in the mouse handlers. */
    javafx.geometry.Point2D scenePointOf(double x, double y) {
        return canvas.localToScene(x * zoomLevel - viewportX, y * zoomLevel - viewportY);
    }

    /**
     * Finds the node at the given coordinates.
     */
    private VisualNode findNodeAt(VisualNode node, double x, double y) {
        if (node.containsPoint(x, y)) {
            return node;
        }

        if (node.isExpanded()) {
            for (VisualNode child : node.getChildren()) {
                VisualNode found = findNodeAt(child, x, y);
                if (found != null) {
                    return found;
                }
            }
        }

        return null;
    }

    /** Cards "Expand All" opens at most: past it, lazily loaded subtrees stay closed. */
    static final int EXPAND_ALL_LIMIT = 5000;

    /**
     * Expands all nodes, up to {@link #EXPAND_ALL_LIMIT} cards: nodes whose children are not loaded
     * yet are left closed once the limit is reached (a schema that reuses types in nested places
     * would otherwise unfold without end).
     */
    private void expandAll(VisualNode root) {
        if (root == null) {
            return;
        }
        int opened = 0;
        java.util.Deque<VisualNode> pending = new java.util.ArrayDeque<>();
        pending.add(root);
        while (!pending.isEmpty()) {
            VisualNode node = pending.poll();
            if (node.hasUnloadedChildren() && opened >= EXPAND_ALL_LIMIT) {
                continue;
            }
            node.setExpanded(true);
            opened++;
            pending.addAll(node.getChildren());
        }
        indexLoadedNodes(root);
    }

    /** Adds the loaded cards below {@code root} that the builder's map does not know (lazy subtrees). */
    private void indexLoadedNodes(VisualNode root) {
        java.util.Deque<VisualNode> pending = new java.util.ArrayDeque<>();
        pending.push(root);
        while (!pending.isEmpty()) {
            VisualNode node = pending.pop();
            if (node.getModelObject() instanceof XsdNode model) {
                nodeMap.putIfAbsent(model.getId(), node);
            }
            node.getChildren().forEach(pending::push);
        }
    }

    /**
     * Collapses all nodes recursively.
     */
    private void collapseAll(VisualNode node) {
        if (node == null) {
            return;
        }
        // Keep root expanded
        if (node != rootNode) {
            node.setExpanded(false);
        }
        for (VisualNode child : node.getChildren()) {
            collapseAll(child);
        }
    }

    /**
     * Sets the imported schemas for this graph view.
     * This should be called after loading the schema to provide access to imported schema elements.
     *
     * @param importedSchemas map of namespace/location to imported schema
     */
    public void setImportedSchemas(Map<String, org.fxt.freexmltoolkit.controls.v2.model.XsdSchema> importedSchemas) {
        this.importedSchemas = importedSchemas != null ? importedSchemas : new HashMap<>();
        logger.info("Set {} imported schemas", this.importedSchemas.size());

        // Invalidate the main schema's cache to ensure imported elements are included in re-indexing
        // This is necessary because the first build (without imports) may have cached only the main schema elements
        if (!this.importedSchemas.isEmpty()) {
            XsdVisualTreeBuilder.invalidateCacheFor(xsdSchema);
            logger.debug("Invalidated cache for main schema to include imported schema elements");
        }

        // Rebuild visual tree to include imported elements
        rebuildVisualTree();
    }

    /**
     * Fits the view to show all content.
     */
    private void fitToView() {
        scrollPane.setHvalue(0);
        scrollPane.setVvalue(0);
    }

    @Override
    public void propertyChange(PropertyChangeEvent evt) {
        // Skip events during rebuild to prevent infinite loops
        if (isRebuilding) {
            logger.trace("Ignoring property change during rebuild: {}", evt.getPropertyName());
            return;
        }

        String propertyName = evt.getPropertyName();
        logger.debug("Model change detected: {} (source: {})", propertyName,
                evt.getSource() instanceof XsdNode xsdNode ? xsdNode.getName() : evt.getSource().getClass().getSimpleName());

        // Distinguish between structural and property changes for performance optimization
        if (isStructuralChange(propertyName)) {
            // Structural changes (children, descendantChanged) require full tree rebuild
            scheduleFullRebuild();
        } else {
            // Property changes (name, type, documentation, appinfo, etc.) only need node update
            scheduleIncrementalUpdate(evt);
        }
    }

    /**
     * Checks if the property change is a structural change requiring full rebuild.
     * Structural changes: children added/removed, descendant structure changed
     * Non-structural: name, type, documentation, appinfo, minOccurs, maxOccurs, etc.
     */
    private boolean isStructuralChange(String propertyName) {
        return "children".equals(propertyName) || "descendantChanged".equals(propertyName);
    }

    /**
     * Schedules a full tree rebuild with debouncing.
     * Used for structural changes (add/delete children).
     */
    private void scheduleFullRebuild() {
        javafx.application.Platform.runLater(() -> {
            if (isRebuilding) {
                return;
            }
            if (rebuildDebounce == null) {
                rebuildDebounce = new PauseTransition(Duration.millis(DEBOUNCE_DELAY_MS));
                rebuildDebounce.setOnFinished(e -> {
                    logger.debug("Debounced full rebuild triggered");
                    // Invalidate caches since structure changed
                    XsdVisualTreeBuilder.invalidateCacheFor(xsdSchema);
                    renderer.clearTextWidthCache();
                    rebuildVisualTree();
                    redraw();
                });
            }
            rebuildDebounce.playFromStart();
        });
    }

    /**
     * Schedules an incremental update for property changes with debouncing.
     * Since VisualNode already updates itself via its PropertyChangeListener,
     * we just need to trigger a redraw to show the changes.
     * Debouncing coalesces rapid property changes (e.g., typing a name) into one redraw.
     */
    private void scheduleIncrementalUpdate(PropertyChangeEvent evt) {
        javafx.application.Platform.runLater(() -> {
            if (isRebuilding) {
                return;
            }

            logger.debug("Incremental update (redraw only) for property '{}' on '{}'",
                    evt.getPropertyName(),
                    evt.getSource() instanceof XsdNode xsdNode ? xsdNode.getName() : "unknown");

            if (incrementalUpdateDebounce == null) {
                incrementalUpdateDebounce = new PauseTransition(Duration.millis(INCREMENTAL_DEBOUNCE_MS));
                incrementalUpdateDebounce.setOnFinished(e -> redraw());
            }
            incrementalUpdateDebounce.playFromStart();
        });
    }

    // Note: updateVisualNodeFromModel, buildNodeLabel, buildCardinalityString removed
    // VisualNode already has updateFromModel() which is called automatically
    // when the model fires PropertyChangeEvents. This is handled via the
    // PropertyChangeListener registered in VisualNode constructor.

    /**
     * Zooms in by one step.
     */
    private void zoomIn() {
        setZoom(zoomLevel + ZOOM_STEP);
    }

    /**
     * Zooms out by one step.
     */
    private void zoomOut() {
        setZoom(zoomLevel - ZOOM_STEP);
    }

    /**
     * Resets zoom to 100%.
     */
    private void zoomReset() {
        setZoom(1.0);
    }

    /**
     * Toggles the visibility of the properties panel.
     * Triggered by Ctrl+P keyboard shortcut.
     */
    private void togglePropertiesPanel() {
        propertiesToggle.setSelected(!propertiesToggle.isSelected());
        propertiesToggle.fire();
        logger.debug("Properties panel toggled: {}", propertiesToggle.isSelected() ? "visible" : "hidden");
    }

    /**
     * Moves the selected node up (to a lower index among siblings).
     * Triggered by Ctrl+Up keyboard shortcut.
     */
    private void moveSelectedNodeUp() {
        if (editorContext == null || !editorContext.isEditMode()) {
            logger.debug("Cannot move node: not in edit mode");
            return;
        }

        VisualNode selected = getSelectionModel().getPrimarySelection();
        if (selected == null) {
            logger.debug("Cannot move node: no node selected");
            return;
        }
        if (blockedByTypeFrame(selected, I18n.t("XsdGraphView.action-move"))) {
            return;
        }

        Object modelObject = selected.getModelObject();
        if (modelObject instanceof XsdNode xsdNode) {
            XsdNode parent = xsdNode.getParent();
            if (parent != null) {
                int index = parent.getChildren().indexOf(xsdNode);
                if (index > 0) {
                    MoveNodeCommand command = new MoveNodeCommand(xsdNode, parent, index - 1);
                    editorContext.getCommandManager().executeCommand(command);
                    logger.info("Moved node '{}' up via Ctrl+Up", xsdNode.getName());
                } else {
                    logger.debug("Cannot move up: node is already at the top");
                }
            }
        }
    }

    /**
     * Moves the selected node down (to a higher index among siblings).
     * Triggered by Ctrl+Down keyboard shortcut.
     */
    private void moveSelectedNodeDown() {
        if (editorContext == null || !editorContext.isEditMode()) {
            logger.debug("Cannot move node: not in edit mode");
            return;
        }

        VisualNode selected = getSelectionModel().getPrimarySelection();
        if (selected == null) {
            logger.debug("Cannot move node: no node selected");
            return;
        }
        if (blockedByTypeFrame(selected, I18n.t("XsdGraphView.action-move"))) {
            return;
        }

        Object modelObject = selected.getModelObject();
        if (modelObject instanceof XsdNode xsdNode) {
            XsdNode parent = xsdNode.getParent();
            if (parent != null) {
                int index = parent.getChildren().indexOf(xsdNode);
                if (index >= 0 && index < parent.getChildren().size() - 1) {
                    MoveNodeCommand command = new MoveNodeCommand(xsdNode, parent, index + 1);
                    editorContext.getCommandManager().executeCommand(command);
                    logger.info("Moved node '{}' down via Ctrl+Down", xsdNode.getName());
                } else {
                    logger.debug("Cannot move down: node is already at the bottom");
                }
            }
        }
    }

    /**
     * Copies the selected node to the clipboard.
     * Triggered by Ctrl+C keyboard shortcut.
     */
    private void copySelectedNode() {
        VisualNode selected = getSelectionModel().getPrimarySelection();
        if (selected == null) {
            logger.debug("Cannot copy: no node selected");
            return;
        }

        Object modelObject = selected.getModelObject();
        if (modelObject instanceof XsdNode xsdNode) {
            editorContext.getClipboard().copy(xsdNode);
            logger.info("Copied node '{}' to clipboard via Ctrl+C", xsdNode.getName());
        }
    }

    /**
     * Cuts the selected node to the clipboard.
     * Triggered by Ctrl+X keyboard shortcut.
     */
    private void cutSelectedNode() {
        if (editorContext == null || !editorContext.isEditMode()) {
            logger.debug("Cannot cut node: not in edit mode");
            return;
        }

        VisualNode selected = getSelectionModel().getPrimarySelection();
        if (selected == null) {
            logger.debug("Cannot cut: no node selected");
            return;
        }
        if (blockedByTypeFrame(selected, I18n.t("XsdGraphView.action-cut"))) {
            return;
        }

        Object modelObject = selected.getModelObject();
        if (modelObject instanceof XsdNode xsdNode) {
            editorContext.getClipboard().cut(xsdNode);
            logger.info("Cut node '{}' to clipboard via Ctrl+X", xsdNode.getName());
        }
    }

    /**
     * Pastes from clipboard to the selected node.
     * Triggered by Ctrl+V keyboard shortcut.
     */
    private void pasteToSelectedNode() {
        if (editorContext == null || !editorContext.isEditMode()) {
            logger.debug("Cannot paste: not in edit mode");
            return;
        }

        if (!editorContext.getClipboard().hasContent()) {
            logger.debug("Cannot paste: clipboard is empty");
            return;
        }

        VisualNode selected = getSelectionModel().getPrimarySelection();
        if (selected == null) {
            logger.debug("Cannot paste: no target node selected");
            return;
        }
        if (blockedByTypeFrame(selected, selected.contentLockingFrame(), I18n.t("XsdGraphView.action-paste"))) {
            return;
        }

        Object modelObject = selected.getModelObject();
        if (modelObject instanceof XsdNode targetParent) {
            var check = org.fxt.freexmltoolkit.controls.v2.editor.commands.XsdEditRules.paste(
                    targetParent, editorContext.getClipboard().getClipboardNode());
            if (check.isBlocked()) {
                org.fxt.freexmltoolkit.controls.shell.schema.EditRuleDialogs.showBlocked(
                        getScene() == null ? null : getScene().getWindow(), I18n.t("XsdGraphView.action-paste"), check);
                return;
            }
            PasteNodeCommand command = new PasteNodeCommand(editorContext.getClipboard(), targetParent);
            editorContext.getCommandManager().executeCommand(command);
            logger.info("Pasted node to '{}' via Ctrl+V", targetParent.getName());
        }
    }

    /**
     * Deletes the selected node.
     * Triggered by Delete key.
     */
    private void deleteSelectedNode() {
        if (editorContext == null || !editorContext.isEditMode()) {
            logger.debug("Cannot delete node: not in edit mode");
            return;
        }

        VisualNode selected = getSelectionModel().getPrimarySelection();
        if (selected == null) {
            logger.debug("Cannot delete: no node selected");
            return;
        }
        if (blockedByTypeFrame(selected, I18n.t("XsdGraphView.action-delete"))) {
            return;
        }

        Object modelObject = selected.getModelObject();
        if (modelObject instanceof XsdNode xsdNode) {
            DeleteNodeCommand command = new DeleteNodeCommand(xsdNode);
            editorContext.getCommandManager().executeCommand(command);
            logger.info("Deleted node '{}' via Delete key", xsdNode.getName());
        }
    }

    /**
     * Refuses an edit of a node that belongs to a named type shown in a frame: it is read-only in
     * place and changed by editing the type. Explains why (blocked-edit dialog).
     *
     * @return true when the edit must not run
     */
    private boolean blockedByTypeFrame(VisualNode node, String actionTitle) {
        return blockedByTypeFrame(node, node == null ? null : node.lockingFrame(), actionTitle);
    }

    private boolean blockedByTypeFrame(VisualNode node, TypeFrame frame, String actionTitle) {
        if (frame == null) {
            return false;
        }
        String reason = node.lockingFrame() == frame
                ? frame.lockReason(node.getLabel()) : frame.contentLockReason(node.getLabel());
        org.fxt.freexmltoolkit.controls.shell.schema.EditRuleDialogs.showBlocked(
                getScene() == null ? null : getScene().getWindow(), actionTitle,
                org.fxt.freexmltoolkit.controls.v2.editor.commands.EditCheck.blocked(reason));
        return true;
    }

    /**
     * Opens the type of a frame in its type editor (the shell's type-editor tab).
     *
     * @return whether a type editor was asked to open
     */
    public boolean openTypeOfFrame(TypeFrame frame) {
        if (frame == null || frame.type() == null || openComplexTypeEditorCallback == null) {
            return false;
        }
        openComplexTypeEditorCallback.accept(frame.type());
        return true;
    }

    /**
     * @return the frame that keeps content from being added under the primary selection (its own,
     *         or the named type that holds all of its content), or null
     */
    public TypeFrame contentLockingFrameOfSelection() {
        VisualNode selected = getSelectionModel().getPrimarySelection();
        return selected == null ? null : selected.contentLockingFrame();
    }

    /** @return the frame of the named type the primary selection belongs to, or null */
    public TypeFrame lockingFrameOfSelection() {
        VisualNode selected = getSelectionModel().getPrimarySelection();
        return selected == null ? null : selected.lockingFrame();
    }

    // ==================== Drag & Drop Implementation ====================

    /**
     * Handles mouse press for initiating drag operations.
     * Remembers the card under the mouse; the press is consumed then so the pannable
     * ScrollPane does not scroll the diagram while a card is dragged (panning keeps working on
     * empty space).
     */
    private void handleMousePressed(MouseEvent event) {
        suppressNextClick = false;
        if (event.getButton() != MouseButton.PRIMARY) {
            return;
        }

        // Adjust coordinates for zoom level
        double x = (event.getX() + viewportX) / zoomLevel;
        double y = (event.getY() + viewportY) / zoomLevel;

        // Store drag start position
        dragStartX = x;
        dragStartY = y;

        // Reset drag state
        endDragFeedback();
        draggedNode = null;

        if (editorContext == null || !editorContext.isEditMode() || rootNode == null) {
            return;
        }
        VisualNode nodeAtPosition = findNodeAt(rootNode, x, y);
        // Don't start a drag when the click is on the expand button.
        if (nodeAtPosition != null && nodeAtPosition.getModelNode() != null
                && nodeAtPosition != rootNode && !nodeAtPosition.expandButtonContainsPoint(x, y)) {
            draggedNode = nodeAtPosition;
            scrollPane.setPannable(false);
            event.consume();
        }
    }

    /**
     * Handles mouse drag: starts dragging once the threshold is exceeded, then shows where the
     * card would land (insertion line / frame, red when the edit rules refuse it) and scrolls
     * the diagram when the cursor nears the viewport edge.
     */
    private void handleMouseDragged(MouseEvent event) {
        if (!event.isPrimaryButtonDown() || draggedNode == null) {
            return;
        }
        event.consume();

        // Adjust coordinates for zoom level
        double x = (event.getX() + viewportX) / zoomLevel;
        double y = (event.getY() + viewportY) / zoomLevel;

        if (!isDragging && (Math.abs(x - dragStartX) > DRAG_THRESHOLD || Math.abs(y - dragStartY) > DRAG_THRESHOLD)) {
            isDragging = true;
            logger.debug("Started dragging node '{}'", draggedNode.getLabel());
            draggedNode.setDragging(true);
            requestFocus(); // Esc cancels
            repaintNodes(java.util.List.of(draggedNode));
        }
        if (!isDragging) {
            return;
        }
        lastDragX = event.getX();
        lastDragY = event.getY();
        dragCopy = event.isShortcutDown();
        updateDropTarget();
        updateAutoScroll();
    }

    /**
     * Handles mouse release: performs the planned move (or copy with the shortcut key held) as
     * one undoable command, after asking when it changes a shared type or explaining why it is
     * not possible.
     */
    private void handleMouseReleased(MouseEvent event) {
        if (event.getButton() != MouseButton.PRIMARY) {
            return;
        }
        boolean dragged = isDragging;
        VisualNode source = draggedNode;
        if (dragged) {
            dragCopy = event.isShortcutDown();
            lastDragX = event.getX();
            lastDragY = event.getY();
            updateDropTarget();
        }
        XsdDropPlanner.Plan plan = dropPlan;
        VisualNode target = dropTarget;
        endDragFeedback();
        draggedNode = null;
        scrollPane.setPannable(true);
        if (source != null) {
            event.consume();
        }
        if (!dragged) {
            return;
        }
        suppressNextClick = true;
        if (plan != null) {
            performDrop(plan, source, target);
        }
    }

    /** Cancels a running drag (Esc) without changing the model. */
    private void cancelDrag() {
        if (draggedNode == null) {
            return;
        }
        endDragFeedback();
        draggedNode = null;
        scrollPane.setPannable(true);
        suppressNextClick = true;
    }

    /** Recomputes the drop target and plan for the last cursor position and repaints the feedback. */
    private void updateDropTarget() {
        if (draggedNode == null || rootNode == null) {
            return;
        }
        double x = (lastDragX + viewportX) / zoomLevel;
        double y = (lastDragY + viewportY) / zoomLevel;
        VisualNode newTarget = findDropTargetAt(rootNode, x, y);
        XsdDropPlanner.Plan newPlan = null;
        XsdDropPlanner.Position position = null;
        if (newTarget != null && newTarget.getModelNode() != null) {
            XsdNode targetModel = newTarget.getModelNode();
            boolean into = XsdDropPlanner.acceptsInto(targetModel);
            position = XsdDropPlanner.intoOnly(targetModel)
                    ? XsdDropPlanner.Position.INTO
                    : XsdDropPlanner.zone(y, newTarget.getY(), newTarget.getHeight(), into);
            newPlan = dropPlanner().plan(draggedNode.getModelNode(), targetModel, position, dragCopy);
            newPlan = blockInsideTypeFrames(newPlan, draggedNode, newTarget);
        }
        if (newPlan == null) {
            newTarget = null; // a drop here changes nothing: no feedback
        }
        boolean blocked = newPlan != null && newPlan.isBlocked();
        boolean changed = newTarget != dropTarget || newTarget != null
                && (position != newTarget.getDropPosition() || blocked != newTarget.isDropBlocked());
        dropPlan = newPlan;
        if (!changed) {
            return;
        }
        VisualNode previous = dropTarget;
        if (previous != null) {
            previous.setDropTarget(false);
        }
        dropTarget = newTarget;
        if (dropTarget != null) {
            dropTarget.setDropIndicator(position, blocked);
        }
        canvas.setCursor(dropTarget == null ? javafx.scene.Cursor.CLOSED_HAND
                : blocked ? javafx.scene.Cursor.DISAPPEAR : javafx.scene.Cursor.MOVE);
        repaintNodes(java.util.Arrays.asList(previous, dropTarget));
    }

    /**
     * Blocks a drop that would change a named type shown in a frame: moving a node out of a frame,
     * or dropping next to or into a node inside one. Copying a node out of a frame stays allowed.
     */
    static XsdDropPlanner.Plan blockInsideTypeFrames(XsdDropPlanner.Plan plan, VisualNode source, VisualNode target) {
        if (plan == null || plan.isBlocked()) {
            return plan;
        }
        // INTO adds under the target: an element whose content is a type's frame adds to that type
        TypeFrame frame = plan.position() == XsdDropPlanner.Position.INTO
                ? target.contentLockingFrame() : target.lockingFrame();
        VisualNode locked = target;
        if (frame == null && !plan.copy()) {
            frame = source.lockingFrame();
            locked = source;
        }
        if (frame == null) {
            return plan;
        }
        String reason = locked.lockingFrame() == frame
                ? frame.lockReason(locked.getLabel()) : frame.contentLockReason(locked.getLabel());
        return new XsdDropPlanner.Plan(plan.node(), plan.target(), null, -1, plan.position(), plan.copy(),
                org.fxt.freexmltoolkit.controls.v2.editor.commands.EditCheck.blocked(reason));
    }

    /** Clears the drag feedback (dragging overlay, drop indicator, cursor, auto-scroll). */
    private void endDragFeedback() {
        stopAutoScroll();
        java.util.List<VisualNode> affected = new java.util.ArrayList<>();
        if (draggedNode != null && draggedNode.isDragging()) {
            draggedNode.setDragging(false);
            affected.add(draggedNode);
        }
        if (dropTarget != null) {
            dropTarget.setDropTarget(false);
            affected.add(dropTarget);
        }
        isDragging = false;
        dropTarget = null;
        dropPlan = null;
        canvas.setCursor(null);
        if (!affected.isEmpty()) {
            repaintNodes(affected);
        }
    }

    /** Runs the planned drop as a command, after the rule / shared-type dialogs. */
    private void performDrop(XsdDropPlanner.Plan plan, VisualNode source, VisualNode target) {
        javafx.stage.Window owner = getScene() != null ? getScene().getWindow() : null;
        String title = plan.copy() ? I18n.t("XsdGraphView.copy-node") : I18n.t("XsdGraphView.move-node");
        if (plan.isBlocked()) {
            org.fxt.freexmltoolkit.controls.shell.schema.EditRuleDialogs.showBlocked(owner, title, plan.check());
            return;
        }
        java.util.List<String> shared = dropPlanner().sharedComponents(plan);
        if (!shared.isEmpty() && !org.fxt.freexmltoolkit.controls.shell.schema.EditRuleDialogs.confirm(owner, title,
                I18n.t("XsdGraphView.shared-definition-header"),
                I18n.t("XsdGraphView.dropping-changes-shared",
                        String.join(I18n.t("XsdGraphView.shared-joiner"), shared)),
                plan.copy() ? I18n.t("XsdGraphView.copy-anyway") : I18n.t("XsdGraphView.move-anyway"))) {
            return;
        }
        if (plan.position() == XsdDropPlanner.Position.INTO && target != null) {
            target.setExpanded(true); // show the dropped node
        }
        if (plan.copy()) {
            CopyNodeCommand command = new CopyNodeCommand(plan.node(), plan.parent(), plan.index());
            if (editorContext.getCommandManager().executeCommand(command)) {
                pendingSelectionId = command.getCopy().getId();
            }
        } else {
            getSelectionModel().select(source); // the rebuild restores the selection by id
            editorContext.getCommandManager().executeCommand(
                    new MoveNodeCommand(plan.node(), plan.parent(), plan.index()));
        }
        logger.info("Dropped '{}' {} '{}' (parent '{}', index {})", plan.node().getName(),
                plan.position(), plan.target().getName(), plan.parent().getName(), plan.index());
    }

    /**
     * Converts a diagram point (card coordinates) into canvas coordinates, as mouse events on the
     * canvas carry them. For tests that drive the canvas with synthetic mouse events.
     */
    double[] toCanvasPoint(double diagramX, double diagramY) {
        return new double[]{diagramX * zoomLevel - viewportX, diagramY * zoomLevel - viewportY};
    }

    private XsdDropPlanner dropPlanner() {
        if (dropPlanner == null) {
            dropPlanner = new XsdDropPlanner(xsdSchema);
        }
        return dropPlanner;
    }

    /** Starts or stops scrolling depending on whether the cursor is near the viewport edge. */
    private void updateAutoScroll() {
        if (autoScrollDelta()[0] == 0 && autoScrollDelta()[1] == 0) {
            stopAutoScroll();
            return;
        }
        if (autoScrollTimeline == null) {
            autoScrollTimeline = new javafx.animation.Timeline(
                    new javafx.animation.KeyFrame(Duration.millis(40), e -> autoScrollStep()));
            autoScrollTimeline.setCycleCount(javafx.animation.Animation.INDEFINITE);
        }
        if (autoScrollTimeline.getStatus() != javafx.animation.Animation.Status.RUNNING) {
            autoScrollTimeline.play();
        }
    }

    private void stopAutoScroll() {
        if (autoScrollTimeline != null) {
            autoScrollTimeline.stop();
        }
    }

    /** @return the scroll step (virtual px, x and y) for the last cursor position; 0 = not at an edge */
    private double[] autoScrollDelta() {
        double dx = 0;
        double dy = 0;
        if (lastDragX < AUTO_SCROLL_EDGE) {
            dx = -AUTO_SCROLL_STEP;
        } else if (lastDragX > viewportWidth - AUTO_SCROLL_EDGE) {
            dx = AUTO_SCROLL_STEP;
        }
        if (lastDragY < AUTO_SCROLL_EDGE) {
            dy = -AUTO_SCROLL_STEP;
        } else if (lastDragY > viewportHeight - AUTO_SCROLL_EDGE) {
            dy = AUTO_SCROLL_STEP;
        }
        return new double[]{dx, dy};
    }

    private void autoScrollStep() {
        if (!isDragging) {
            stopAutoScroll();
            return;
        }
        double[] delta = autoScrollDelta();
        double maxH = Math.max(0, diagramWidth * zoomLevel - viewportWidth);
        double maxV = Math.max(0, diagramHeight * zoomLevel - viewportHeight);
        if (delta[0] != 0 && maxH > 0) {
            scrollPane.setHvalue(Math.max(0, Math.min(1, scrollPane.getHvalue() + delta[0] / maxH)));
        }
        if (delta[1] != 0 && maxV > 0) {
            scrollPane.setVvalue(Math.max(0, Math.min(1, scrollPane.getVvalue() + delta[1] / maxV)));
        }
        // the card under the (unmoved) cursor changed with the scroll offset
        updateDropTarget();
    }

    /**
     * Finds a valid drop target at the given coordinates.
     * A valid drop target is any node except:
     * - The dragged node itself
     * - Descendants of the dragged node
     */
    private VisualNode findDropTargetAt(VisualNode node, double x, double y) {
        if (node == null || node == draggedNode) {
            return null;
        }

        // Check if point is within this node
        if (node.containsPoint(x, y)) {
            return node;
        }

        // Search children if expanded
        if (node.isExpanded()) {
            for (VisualNode child : node.getChildren()) {
                VisualNode found = findDropTargetAt(child, x, y);
                if (found != null) {
                    return found;
                }
            }
        }

        return null;
    }

    /**
     * Sets the zoom level and updates the canvas.
     */
    void setZoom(double zoom) {
        zoomLevel = Math.max(ZOOM_MIN, Math.min(ZOOM_MAX, zoom));

        // Update zoom label
        if (zoomLabel != null) {
            zoomLabel.setText(String.format("%.0f%%", zoomLevel * 100));
        }

        // Zoom is applied in the render transform (scale on the GraphicsContext), not by scaling
        // the canvas node — re-render at the new virtual size and clamp the scroll offset.
        refreshScrollOffset();
        renderViewport();

        logger.debug("Zoom level set to: {}%", zoomLevel * 100);
    }

    /**
     * Gets the selection model.
     * Returns the selection model from the editorContext to ensure consistency
     * with the properties panel and other components.
     *
     * @return the selection model
     */
    public SelectionModel getSelectionModel() {
        // Always return the selectionModel from editorContext to ensure consistency
        // This ensures that selection changes are synchronized across all components
        if (editorContext != null) {
            return editorContext.getSelectionModel();
        }
        return selectionModel;
    }

    /**
     * Reveals and selects the visual card backing the given model node: expands its
     * ancestors (loading lazy subtrees if needed), selects it and scrolls it into
     * view. Used by the shell to mirror a selection made elsewhere (e.g. Find Usage).
     * No-op if the node cannot be located in the schema.
     *
     * @param modelNode the model node to reveal and select
     */
    public void selectModelNode(org.fxt.freexmltoolkit.controls.v2.model.XsdNode modelNode) {
        if (modelNode == null || rootNode == null) {
            return;
        }
        VisualNode match = findVisualByModel(rootNode, modelNode);
        if (match == null) {
            // The card may live in a not-yet-loaded lazy subtree: expand along the
            // model ancestry to materialize it, then look again.
            materializeAlongPath(modelNode);
            match = findVisualByModel(rootNode, modelNode);
        }
        if (match == null) {
            return;
        }
        revealAndSelect(match);
    }

    /**
     * Reveals and selects the card at an instance path: {@code particlePath} holds the model
     * particle of every step from a global element down to the target (as
     * {@code XsdInstanceLocator.Located#particlePath()} returns it). Unlike
     * {@link #selectModelNode}, this tells apart the occurrences of a named type's children —
     * {@code person/work/street} selects the {@code street} card under {@code work}, not the first
     * one under {@code home} — and loads lazy subtrees along the way. If a step cannot be found
     * (circular-ref or external placeholder), the deepest card reached is selected.
     *
     * @return true if the card of the last particle was found and selected
     */
    public boolean revealModelPath(java.util.List<? extends org.fxt.freexmltoolkit.controls.v2.model.XsdNode> particlePath) {
        if (particlePath == null || particlePath.isEmpty() || rootNode == null) {
            return false;
        }
        VisualNode current = rootNode.getModelObject() == particlePath.get(0)
                ? rootNode : findInContent(rootNode, particlePath.get(0));
        if (current == null) {
            selectModelNode(particlePath.get(particlePath.size() - 1));
            return false;
        }
        boolean exact = true;
        for (int i = 1; i < particlePath.size(); i++) {
            VisualNode next = findInContent(current, particlePath.get(i));
            if (next == null) {
                exact = false;
                break;
            }
            current = next;
        }
        revealAndSelect(current);
        return exact;
    }

    /**
     * Breadth-first search below {@code card} for the card backed by {@code model}, passing
     * through compositor and group cards (expanding them, which loads lazy children) but not into
     * other element cards, so the match stays in {@code card}'s own content model.
     */
    private VisualNode findInContent(VisualNode card, Object model) {
        java.util.Deque<VisualNode> queue = new java.util.ArrayDeque<>();
        card.setExpanded(true);
        queue.addAll(card.getChildren());
        java.util.Set<VisualNode> seen = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        while (!queue.isEmpty()) {
            VisualNode n = queue.poll();
            if (!seen.add(n)) {
                continue;
            }
            if (n.getModelObject() == model) {
                return n;
            }
            switch (n.getType()) {
                case SEQUENCE, CHOICE, ALL, GROUP -> {
                    n.setExpanded(true);
                    queue.addAll(n.getChildren());
                }
                default -> {
                    // element / attribute cards belong to another step of the path
                }
            }
        }
        return null;
    }

    /** Expands every ancestor of {@code match}, selects it and scrolls it into view. */
    private void revealAndSelect(VisualNode match) {
        // Expand every ancestor so the node is laid out and actually visible (P3).
        for (VisualNode ancestor = match.getParent(); ancestor != null; ancestor = ancestor.getParent()) {
            ancestor.setExpanded(true);
        }
        redraw(); // recompute coordinates after expansion before scrolling
        getSelectionModel().select(match);
        VisualNode target = match;
        Platform.runLater(() -> scrollToNode(target));
    }

    /**
     * Walks the model ancestry from the root down to {@code target}, expanding each
     * matching visual node so lazy children are loaded along the path.
     */
    private void materializeAlongPath(org.fxt.freexmltoolkit.controls.v2.model.XsdNode target) {
        java.util.Deque<org.fxt.freexmltoolkit.controls.v2.model.XsdNode> path = new java.util.ArrayDeque<>();
        for (org.fxt.freexmltoolkit.controls.v2.model.XsdNode n = target; n != null; n = n.getParent()) {
            path.push(n);
        }
        VisualNode current = rootNode;
        while (!path.isEmpty() && current != null) {
            org.fxt.freexmltoolkit.controls.v2.model.XsdNode wanted = path.pop();
            if (current.getModelObject() != wanted) {
                return; // visual/model structure diverges; the caller's full search will retry
            }
            current.setExpanded(true); // triggers loadChildrenIfNeeded() for lazy nodes
            if (!path.isEmpty()) {
                current = childForModel(current, path.peek());
            }
        }
    }

    private VisualNode childForModel(
            VisualNode parent, org.fxt.freexmltoolkit.controls.v2.model.XsdNode model) {
        for (VisualNode child : parent.getChildren()) {
            if (child.getModelObject() == model) {
                return child;
            }
        }
        return null;
    }

    private VisualNode findVisualByModel(
            VisualNode node, org.fxt.freexmltoolkit.controls.v2.model.XsdNode modelNode) {
        if (node.getModelObject() == modelNode) {
            return node;
        }
        for (VisualNode child : node.getChildren()) {
            VisualNode found = findVisualByModel(child, modelNode);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    /**
     * Sets the editor context and registers listeners for edit mode changes.
     *
     * @param editorContext the editor context
     */
    public void setEditorContext(XsdEditorContext editorContext) {
        // Remove old listener if present
        if (this.editorContext != null) {
            this.editorContext.removePropertyChangeListener("editMode", this::handleEditModeChange);
        }

        // If a new editorContext is provided, ensure it uses the existing selectionModel
        // This ensures that selection changes in the graph view are reflected in the properties panel
        if (editorContext != null) {
            // Check if the new context has a different selectionModel
            SelectionModel newContextSelectionModel = editorContext.getSelectionModel();
            if (newContextSelectionModel != this.selectionModel) {
                // The new context has a different selectionModel - this shouldn't happen in normal usage
                // but if it does, we need to ensure the graph view uses the context's selectionModel
                logger.warn("New editorContext has different SelectionModel - selection may not sync properly");
            }
        } else {
            // Create new context with existing selectionModel to maintain selection state
            editorContext = new XsdEditorContext(xsdSchema, this.selectionModel);
        }

        this.editorContext = editorContext;

        // Add listener for edit mode changes
        this.editorContext.addPropertyChangeListener("editMode", this::handleEditModeChange);
        // Update visual state immediately
        updateEditModeVisuals();

        // Reinitialize context menu factory with new context
        this.contextMenuFactory = new XsdContextMenuFactory(this.editorContext);

        // Re-apply stored callbacks to the new factory
        if (openComplexTypeEditorCallback != null) {
            logger.debug("Re-applying stored openComplexTypeEditorCallback to new contextMenuFactory");
            contextMenuFactory.setOpenComplexTypeEditorCallback(openComplexTypeEditorCallback);
        }
        if (openSimpleTypeEditorCallback != null) {
            logger.debug("Re-applying stored openSimpleTypeEditorCallback to new contextMenuFactory");
            contextMenuFactory.setOpenSimpleTypeEditorCallback(openSimpleTypeEditorCallback);
        }

        logger.debug("EditorContext set, editMode: {}", this.editorContext.isEditMode());
    }

    /**
     * Handles edit mode changes from EditorContext.
     */
    private void handleEditModeChange(PropertyChangeEvent evt) {
        logger.debug("Edit mode changed: {} -> {}", evt.getOldValue(), evt.getNewValue());
        updateEditModeVisuals();
    }

    /**
     * Updates the visual edit mode indicators for all selected nodes.
     */
    private void updateEditModeVisuals() {
        boolean editMode = editorContext != null && editorContext.isEditMode();

        // Update all selected nodes
        for (VisualNode node : getSelectionModel().getSelectedNodes()) {
            node.setInEditMode(editMode);
        }

        // Redraw to show changes
        redraw();
    }

    // ==================== Search (XmlSearchTarget) ====================

    /**
     * Navigates to the next or previous model node whose searchable text (name,
     * documentation, attributes, facet values, comments …) matches. Reveal,
     * selection and scrolling are delegated to {@link #selectModelNode}, which
     * also materializes lazy subtrees.
     *
     * @param searchText the text to find (case-insensitive)
     * @param forward    true to move to the next match, false for the previous
     * @return true if a match was found and navigated to
     */
    @Override
    public boolean find(String searchText, boolean forward) {
        if (searchText == null || searchText.isEmpty()) {
            return false;
        }
        if (!searchText.equals(lastSearchText)) {
            rebuildSearchMatches(searchText);
        }
        if (searchMatches.isEmpty()) {
            return false;
        }

        if (currentMatchIndex < 0) {
            currentMatchIndex = forward ? 0 : searchMatches.size() - 1;
        } else if (forward) {
            currentMatchIndex = (currentMatchIndex + 1) % searchMatches.size();
        } else {
            currentMatchIndex = (currentMatchIndex - 1 + searchMatches.size()) % searchMatches.size();
        }

        selectModelNode(searchMatches.get(currentMatchIndex));
        return true;
    }

    /**
     * Counts matches for the given text and navigates to the first one.
     *
     * @param searchText the text to find (case-insensitive)
     * @return the number of matching nodes
     */
    @Override
    public int findAll(String searchText) {
        rebuildSearchMatches(searchText);
        if (!searchMatches.isEmpty()) {
            currentMatchIndex = 0;
            selectModelNode(searchMatches.get(0));
        }
        return searchMatches.size();
    }

    /**
     * Clears the cached search state. The current selection is left untouched —
     * it is shared with the inspector via the {@link SelectionModel}.
     */
    @Override
    public void clearSearch() {
        lastSearchText = "";
        searchMatches = java.util.List.of();
        currentMatchIndex = -1;
    }

    /** Rebuilds the match list for the given search text and resets the cursor. */
    private void rebuildSearchMatches(String searchText) {
        lastSearchText = searchText;
        searchMatches = org.fxt.freexmltoolkit.controls.v2.model.XsdNodeSearch.findMatches(xsdSchema, searchText);
        currentMatchIndex = -1;
    }

    /**
     * Navigates to a specific element by name in the graphical view.
     * Expands parent nodes, selects the element, and scrolls it into view.
     *
     * @param elementName the element name to navigate to
     */
    public void navigateToElement(String elementName) {
        if (elementName == null || elementName.isEmpty() || rootNode == null) {
            return;
        }

        VisualNode target = findNodeByName(rootNode, elementName);
        if (target == null) {
            logger.debug("Element not found in graphical view: {}", elementName);
            return;
        }

        // Expand all ancestors so the target is visible
        VisualNode ancestor = target.getParent();
        while (ancestor != null) {
            ancestor.setExpanded(true);
            ancestor = ancestor.getParent();
        }

        // Redraw to compute correct coordinates after expanding
        redraw();

        // Select the node (triggers highlight redraw)
        getSelectionModel().select(target);

        // Scroll to make the node visible
        Platform.runLater(() -> scrollToNode(target));

        logger.debug("Navigated to element: {}", elementName);
    }

    /**
     * Finds a VisualNode by element name (recursive tree traversal).
     */
    private VisualNode findNodeByName(VisualNode node, String name) {
        if (node == null) {
            return null;
        }
        if (name.equals(node.getLabel())) {
            return node;
        }
        for (VisualNode child : node.getChildren()) {
            VisualNode found = findNodeByName(child, name);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    /**
     * Scrolls the viewport to make the given node visible.
     */
    private void scrollToNode(VisualNode node) {
        // Work in virtual (scaled) coordinates: the scrollbars span diagram * zoom.
        double virtualWidth = diagramWidth * zoomLevel;
        double virtualHeight = diagramHeight * zoomLevel;
        double vpWidth = viewportWidth;
        double vpHeight = viewportHeight;

        double maxHScroll = Math.max(1, virtualWidth - vpWidth);
        double maxVScroll = Math.max(1, virtualHeight - vpHeight);

        // Center the node in the viewport.
        double targetX = (node.getX() + node.getWidth() / 2) * zoomLevel - vpWidth / 2;
        double targetY = (node.getY() + node.getHeight() / 2) * zoomLevel - vpHeight / 2;

        scrollPane.setHvalue(Math.max(0, Math.min(1, targetX / maxHScroll)));
        scrollPane.setVvalue(Math.max(0, Math.min(1, targetY / maxVScroll)));
    }

    /**
     * Gets the root visual node.
     *
     * @return the root visual node, or null if not yet built
     */
    public VisualNode getRootNode() {
        return rootNode;
    }

    /**
     * Gets the XSD schema.
     *
     * @return the XSD schema
     */
    public XsdSchema getXsdSchema() {
        return xsdSchema;
    }

    /**
     * Gets the editor context.
     *
     * @return the editor context
     */
    public XsdEditorContext getEditorContext() {
        return editorContext;
    }

    /**
     * Gets the properties panel.
     *
     * @return the properties panel
     */
    public XsdPropertiesPanel getPropertiesPanel() {
        return propertiesPanel;
    }

    /**
     * Sets the callback for opening a ComplexType in the Type Editor.
     * This is invoked when the user selects "Edit Type in Editor" from the context menu.
     *
     * @param callback the callback to open ComplexType editor
     */
    public void setOpenComplexTypeEditorCallback(java.util.function.Consumer<org.fxt.freexmltoolkit.controls.v2.model.XsdComplexType> callback) {
        // Store callback locally so it survives contextMenuFactory recreation
        this.openComplexTypeEditorCallback = callback;
        logger.debug("setOpenComplexTypeEditorCallback: callback={}, contextMenuFactory={}",
                callback != null ? "set" : "null",
                contextMenuFactory != null ? "exists" : "null");

        if (contextMenuFactory != null) {
            contextMenuFactory.setOpenComplexTypeEditorCallback(callback);
        } else {
            logger.warn("setOpenComplexTypeEditorCallback: contextMenuFactory is null, callback stored for later");
        }
    }

    /**
     * Sets the callback for opening a SimpleType in the Type Editor.
     * This is invoked when the user selects "Edit Type in Editor" from the context menu.
     *
     * @param callback the callback to open SimpleType editor
     */
    public void setOpenSimpleTypeEditorCallback(java.util.function.Consumer<org.fxt.freexmltoolkit.controls.v2.model.XsdSimpleType> callback) {
        // Store callback locally so it survives contextMenuFactory recreation
        this.openSimpleTypeEditorCallback = callback;
        logger.debug("setOpenSimpleTypeEditorCallback: callback={}, contextMenuFactory={}",
                callback != null ? "set" : "null",
                contextMenuFactory != null ? "exists" : "null");

        if (contextMenuFactory != null) {
            contextMenuFactory.setOpenSimpleTypeEditorCallback(callback);
        } else {
            logger.warn("setOpenSimpleTypeEditorCallback: contextMenuFactory is null, callback stored for later");
        }
    }

    /**
     * Hides the embedded properties panel.
     * Use this when the XsdGraphView is used in a context that has its own external properties panel
     * (e.g., UnifiedEditor with MultiFunctionalSidePane).
     */
    public void hideEmbeddedPropertiesPanel() {
        if (mainSplitPane != null && propertiesPanel != null) {
            mainSplitPane.getItems().remove(propertiesPanel);
            if (propertiesToggle != null) {
                propertiesToggle.setSelected(false);
            }
            logger.debug("Embedded properties panel hidden");
        }
    }

    /**
     * Shows the embedded properties panel.
     */
    public void showEmbeddedPropertiesPanel() {
        if (mainSplitPane != null && propertiesPanel != null && !mainSplitPane.getItems().contains(propertiesPanel)) {
            mainSplitPane.getItems().add(propertiesPanel);
            mainSplitPane.setDividerPositions(0.7);
            if (propertiesToggle != null) {
                propertiesToggle.setSelected(true);
            }
            logger.debug("Embedded properties panel shown");
        }
    }

    /**
     * Checks if the embedded properties panel is currently visible.
     */
    public boolean isEmbeddedPropertiesPanelVisible() {
        return mainSplitPane != null && propertiesPanel != null && mainSplitPane.getItems().contains(propertiesPanel);
    }

    /**
     * Updates the source file indicator label in the toolbar based on the currently selected node.
     * Shows the source file name if the node is from an included file.
     */
    private void updateSourceFileIndicator() {
        if (currentSourceFileLabel == null) {
            return;
        }

        VisualNode primarySelection = selectionModel.getPrimarySelection();
        if (primarySelection == null) {
            currentSourceFileLabel.setVisible(false);
            currentSourceFileLabel.setText("");
            return;
        }

        Object modelObject = primarySelection.getModelObject();
        logger.debug("updateSourceFileIndicator: modelObject={}, class={}",
                modelObject, modelObject != null ? modelObject.getClass().getSimpleName() : "null");

        if (modelObject instanceof XsdNode xsdNode) {
            IncludeSourceInfo sourceInfo = xsdNode.getSourceInfo();
            logger.debug("updateSourceFileIndicator: sourceInfo={}, isFromInclude={}",
                    sourceInfo, sourceInfo != null ? sourceInfo.isFromInclude() : "null");

            if (sourceInfo != null && sourceInfo.isFromInclude()) {
                String fileName = sourceInfo.getFileName();
                currentSourceFileLabel.setText(I18n.t("XsdGraphView.from", fileName));
                currentSourceFileLabel.setVisible(true);
                currentSourceFileLabel.setTooltip(new Tooltip(
                        I18n.t("XsdGraphView.this-element-is-defined-in", sourceInfo.getSchemaLocation())));
                logger.info("Node '{}' is from included file: {}", xsdNode.getName(), fileName);
            } else {
                currentSourceFileLabel.setText("");
                currentSourceFileLabel.setVisible(false);
                logger.debug("Node '{}' is from main schema (sourceInfo={})",
                        xsdNode.getName(), sourceInfo);
            }
        } else {
            currentSourceFileLabel.setText("");
            currentSourceFileLabel.setVisible(false);
        }
    }
}
