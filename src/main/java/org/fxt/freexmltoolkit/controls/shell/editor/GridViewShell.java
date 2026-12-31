package org.fxt.freexmltoolkit.controls.shell.editor;

import javafx.scene.control.Label;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

import org.fxt.freexmltoolkit.controls.v2.xmleditor.view.GridCanvasView;
import org.fxt.freexmltoolkit.controls.v2.xmleditor.view.stats.ColumnValues;
import org.fxt.freexmltoolkit.controls.v2.xmleditor.view.stats.GridSelectionStatistics;

/**
 * Shared chrome of the shell's Grid views (XML and JSON): the header bar
 * ({@link GridViewHeader}), the placeholder shown when there is nothing to
 * display, and the toast container role for the embedded {@link GridCanvasView}.
 * Subclasses bind a concrete editor context.
 *
 * <p>The zoom factor, word wrap and the cell-height limit are shared by all grids and
 * persisted through {@link GridZoomPreference} / {@link GridDisplayPreferences}; every newly
 * installed canvas starts at the saved values.</p>
 */
public abstract class GridViewShell extends StackPane {

    protected GridViewShell() {
        getStyleClass().add("fxt-xml-grid");
        setMaxSize(Double.MAX_VALUE, Double.MAX_VALUE);
    }

    /** @return the subtitle shown next to the "Grid view" title */
    protected abstract String subtitle();

    /**
     * Installs the canvas below the header, applies the persisted zoom and focuses the
     * canvas so arrow keys work right away.
     */
    protected void installCanvas(GridCanvasView<?> view) {
        statisticsRun++;
        statistics.set(null);
        statisticsSource = null;
        configure(view);
        GridDisplayPreferences.loadColors();
        primary = view;
        secondary = null;
        header = new GridViewHeader(view, subtitle(), this::setSplit, split);
        if (graphicSwitch != null) {
            header.getChildren().addFirst(graphicSwitch);
        }
        layoutRoot = new VBox(header, view);
        getChildren().add(layoutRoot);
        if (split != null) {
            applySplit();
        }
        // Arrow-key navigation should work right away, without a mouse click first.
        javafx.application.Platform.runLater(view::focusCanvas);
    }

    private void configure(GridCanvasView<?> view) {
        view.setMaxSize(Double.MAX_VALUE, Double.MAX_VALUE);
        view.setToastContainer(this);
        view.setZoom(GridZoomPreference.load());
        view.zoomProperty().addListener((obs, oldZoom, newZoom) -> GridZoomPreference.save(newZoom.doubleValue()));
        view.setWordWrap(GridDisplayPreferences.loadWordWrap());
        view.setMaxCellLines(GridDisplayPreferences.loadMaxCellLines());
        view.setSiblingGroupSize(GridDisplayPreferences.loadSiblingGroupSize());
        view.addCellSelectionListener(() -> updateStatistics(view));
        VBox.setVgrow(view, Priority.ALWAYS);
    }

    // ==================== Key figures of the selected cells ====================

    private final javafx.beans.property.ReadOnlyObjectWrapper<GridSelectionStatistics> statistics =
            new javafx.beans.property.ReadOnlyObjectWrapper<>(this, "statistics", null);
    /** Counts the computations, so a background result that was overtaken is dropped. */
    private long statisticsRun;
    /** The canvas the current figures come from. */
    private GridCanvasView<?> statisticsSource;

    /**
     * @return the key figures of the selected table cells of the grid last clicked into (primary or
     *         split canvas); {@code null} while fewer than two cells are selected
     */
    public javafx.beans.property.ReadOnlyObjectProperty<GridSelectionStatistics> selectionStatisticsProperty() {
        return statistics.getReadOnlyProperty();
    }

    private void updateStatistics(GridCanvasView<?> view) {
        java.util.List<ColumnValues> values = view.selectedCellValues();
        int cells = GridSelectionStatistics.cellCount(values);
        if (cells == 0 && statisticsSource != null && view != statisticsSource) {
            return; // the other half of a split view without a selection (e.g. rebuilt after an edit)
        }
        statisticsSource = view;
        long run = ++statisticsRun;
        if (cells < 2) {
            statistics.set(null);
            return;
        }
        if (cells < GridSelectionStatistics.BACKGROUND_CELLS) {
            statistics.set(GridSelectionStatistics.of(values));
            return;
        }
        statistics.set(GridSelectionStatistics.pending(values));
        org.fxt.freexmltoolkit.FxtGui.executorService.submit(() -> {
            GridSelectionStatistics result = GridSelectionStatistics.of(values);
            javafx.application.Platform.runLater(() -> {
                if (run == statisticsRun) {
                    statistics.set(result);
                }
            });
        });
    }

    // ==================== Split view ====================

    private GridCanvasView<?> primary;
    private GridCanvasView<?> secondary;
    private GridViewHeader header;
    private VBox layoutRoot;
    /** The split orientation (kept across context replacements), {@code null} = not split. */
    private javafx.geometry.Orientation split;

    /**
     * Creates a second canvas over the same editor context for the split view (two
     * independently scrolled views of one document).
     *
     * @return the canvas, or {@code null} when there is no document
     */
    protected abstract GridCanvasView<?> createSplitCanvas();

    /**
     * Splits the grid into two views of the same document (top/bottom or side by side), or
     * back into one. Both views scroll, expand and select independently; an edit in either is
     * shown in both.
     *
     * @param orientation {@link javafx.geometry.Orientation#VERTICAL} = top/bottom,
     *                    {@code HORIZONTAL} = side by side, {@code null} = one view
     */
    public void setSplit(javafx.geometry.Orientation orientation) {
        split = orientation;
        if (primary != null && layoutRoot != null) {
            applySplit();
        }
    }

    /** @return the split orientation, {@code null} when not split */
    public javafx.geometry.Orientation getSplit() {
        return split;
    }

    /** @return the second canvas of the split view, or {@code null} */
    public GridCanvasView<?> getSecondaryCanvas() {
        return split != null ? secondary : null;
    }

    private void applySplit() {
        if (split == null) {
            showContent(primary);
            return;
        }
        if (secondary == null) {
            secondary = createSplitCanvas();
            if (secondary == null) {
                split = null;
                showContent(primary);
                return;
            }
            configure(secondary);
            // An edit in one view is shown in the other (both share the document)
            Runnable original = primary.getOnModelModified();
            GridCanvasView<?> first = primary;
            GridCanvasView<?> second = secondary;
            first.setOnModelModified(() -> {
                if (original != null) {
                    original.run();
                }
                if (split != null) {
                    second.rebuild();
                }
            });
            second.setOnModelModified(() -> {
                if (original != null) {
                    original.run();
                }
                first.rebuild();
            });
        }
        javafx.scene.control.SplitPane pane = new javafx.scene.control.SplitPane(primary, secondary);
        pane.setId("grid-split-pane");
        pane.setOrientation(split);
        pane.setDividerPositions(0.5);
        showContent(pane);
    }

    /** Puts the grid (one canvas or the split pane) below the header. */
    private void showContent(javafx.scene.Node content) {
        VBox.setVgrow(content, Priority.ALWAYS);
        layoutRoot.getChildren().setAll(header, content);
    }

    /** Rebuilds the second view of a split (after a change made outside the grid). */
    protected void rebuildSecondary() {
        if (split != null && secondary != null) {
            secondary.rebuild();
        }
    }

    /** @return whether a canvas of the given class is currently installed */
    protected boolean showsCanvas(Class<?> canvasClass) {
        return primary != null && canvasClass.isInstance(primary) && layoutRoot != null
                && getChildren().contains(layoutRoot);
    }

    /** Replaces the content with the placeholder message. */
    protected void showPlaceholder(String message) {
        getChildren().clear();
        primary = null;
        secondary = null;
        VBox box = placeholder(message);
        if (graphicSwitch == null) {
            getChildren().add(box);
            return;
        }
        // The way back to the blocks stays, also for a stylesheet the grid cannot show
        javafx.scene.layout.HBox bar = new javafx.scene.layout.HBox(graphicSwitch);
        bar.getStyleClass().add("fxt-grid-header");
        VBox.setVgrow(box, Priority.ALWAYS);
        getChildren().add(new VBox(bar, box));
    }

    /** Blocks | Grid for stylesheets, in front of the header; {@code null} for other documents. */
    private XsltGraphicSwitch graphicSwitch;

    final void setGraphicSwitch(XsltGraphicSwitch graphicSwitch) {
        this.graphicSwitch = graphicSwitch;
    }

    final XsltGraphicSwitch getGraphicSwitch() {
        return graphicSwitch;
    }

    private static VBox placeholder(String message) {
        Label label = new Label(message);
        label.getStyleClass().add("fxt-empty-state-text");
        label.setWrapText(true);
        VBox box = new VBox(label);
        box.getStyleClass().add("fxt-empty-state");
        box.setFillWidth(true);
        VBox.setVgrow(label, Priority.NEVER);
        return box;
    }
}
