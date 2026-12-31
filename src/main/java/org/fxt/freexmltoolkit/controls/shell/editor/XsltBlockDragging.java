package org.fxt.freexmltoolkit.controls.shell.editor;

import java.util.List;
import java.util.Optional;

import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.scene.Node;
import javafx.scene.control.ListView;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.DataFormat;
import javafx.scene.input.DragEvent;
import javafx.scene.input.Dragboard;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.TransferMode;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Region;
import javafx.util.Duration;

import org.fxt.freexmltoolkit.service.xslt.blocks.BlockKind;
import org.fxt.freexmltoolkit.service.xslt.blocks.BlockRow;
import org.fxt.freexmltoolkit.service.xslt.blocks.XsltBlock;
import org.fxt.freexmltoolkit.service.xslt.blocks.XsltBlockDrop;
import org.fxt.freexmltoolkit.service.xslt.blocks.XsltBlockEdits;
import org.fxt.freexmltoolkit.service.xslt.blocks.XsltBlockRules;
import org.fxt.freexmltoolkit.service.xslt.blocks.XsltBlockTree;
import org.fxt.freexmltoolkit.service.xslt.blocks.input.InputDrop;
import org.fxt.freexmltoolkit.service.xslt.blocks.input.InputNode;
import org.fxt.freexmltoolkit.service.xslt.blocks.input.InputPaths;
import org.fxt.freexmltoolkit.service.xslt.blocks.input.InputStructure;

/**
 * Dragging rows and new blocks from the palette. A line shows where the drop goes; where it is blocked there is no line, and
 * the reason stands below the rows.
 */
final class XsltBlockDragging {

    /** Rows or a new block of the view the drag started in; other views and programs do not take it. */
    private static final DataFormat FORMAT = new DataFormat("application/x-fxt-xslt-block");
    private static final double SCROLL_ZONE = 24;

    private final XsltBlockView view;
    private final XsltBlockEditing editing;
    private final ListView<BlockRow> list;
    private final Region line = new Region();
    private final Timeline scrolling = new Timeline(new KeyFrame(Duration.millis(90), e -> scroll()));
    private int scrollStep;
    /** What is dragged: a new block, else the rows. */
    private XsltNewBlock kind;
    private List<XsltBlock> blocks = List.of();
    private XsltBlockTree draggedFrom;
    /** A node of the input, when that is dragged. */
    private InputNode inputNode;
    private InputPaths inputPaths;
    private XsltBlockDrop drop;
    private Optional<String> reason = Optional.empty();

    XsltBlockDragging(XsltBlockView view, XsltBlockEditing editing, Pane overlay) {
        this.view = view;
        this.editing = editing;
        this.list = view.list();
        scrolling.setCycleCount(Animation.INDEFINITE);
        line.setManaged(false);
        line.setVisible(false);
        line.setMouseTransparent(true);
        overlay.getChildren().add(line);
        list.setOnDragDetected(this::startRows);
        list.setOnDragOver(this::over);
        list.setOnDragExited(e -> hide());
        list.setOnDragDropped(e -> {
            boolean ours = e.getDragboard().hasContent(FORMAT) && draggedFrom != null;
            e.setDropCompleted(ours && drop(e.getScreenX(), e.getScreenY()));
            e.consume();
        });
        list.setOnDragDone(e -> end());
    }

    /** Lets a palette button be dragged onto the rows. */
    void install(Node button, XsltNewBlock dragged) {
        button.setOnDragDetected(e -> {
            if (view.tree() != null) {
                start(dragged, List.of());
                putOn(button.startDragAndDrop(TransferMode.COPY), dragged.title());
                e.consume();
            }
        });
        button.setOnDragDone(e -> end());
    }

    /** Drags a node of the input tree. */
    void startInput(Node cell, InputNode node, InputStructure input) {
        if (view.tree() != null && input != null) {
            start(node, input);
            putOn(cell.startDragAndDrop(TransferMode.COPY), node.name());
        }
    }

    void start(InputNode node, InputStructure input) {
        start(null, List.of());
        inputNode = node;
        inputPaths = new InputPaths(draggedFrom, input);
    }

    private void startRows(MouseEvent event) {
        List<XsltBlock> selected = view.selectedBlocks();
        if (view.tree() == null || selected.isEmpty() || rowAt(event.getPickResult().getIntersectedNode()) == null) {
            return;
        }
        start(null, selected);
        putOn(list.startDragAndDrop(TransferMode.MOVE), XsltBlockEdits.source(view.tree(), selected));
        event.consume();
    }

    private static void putOn(Dragboard board, String text) {
        ClipboardContent content = new ClipboardContent();
        content.put(FORMAT, "");
        content.putString(text);
        board.setContent(content);
    }

    /** @param dragged a new block, or {@code null} for {@code rows} */
    void start(XsltNewBlock dragged, List<XsltBlock> rows) {
        kind = dragged;
        blocks = rows;
        inputNode = null;
        inputPaths = null;
        draggedFrom = view.tree();
        drop = null;
    }

    private void over(DragEvent event) {
        if (!event.getDragboard().hasContent(FORMAT) || draggedFrom == null) {
            return;
        }
        XsltBlockCell cell = rowAt(event.getPickResult().getIntersectedNode());
        double y = list.sceneToLocal(event.getSceneX(), event.getSceneY()).getY();
        scrollStep = y < SCROLL_ZONE ? -1 : y > list.getHeight() - SCROLL_ZONE ? 1 : 0;
        if (scrollStep != 0) {
            scrolling.play();
        } else {
            scrolling.stop();
        }
        boolean possible = cell == null ? over(list.getItems().size(), 0)
                : over(cell.getIndex(), cell.sceneToLocal(event.getSceneX(), event.getSceneY()).getY() / cell.getHeight());
        if (possible) {
            event.acceptTransferModes(kind == null && inputNode == null ? TransferMode.MOVE : TransferMode.COPY);
        }
        event.consume();
    }

    /** @return whether a drop at this place is possible; the line or the reason is shown */
    boolean over(int row, double fraction) {
        XsltBlockTree tree = view.tree();
        if (tree == null || tree != draggedFrom) {
            hide(); // the text was changed meanwhile, what is dragged may be gone
            return false;
        }
        boolean branch = inputNode == null && (kind == null ? blocks.stream().allMatch(b -> b.kind() == BlockKind.BRANCH) : kind.isBranch());
        XsltBlockDrop next = XsltBlockDrop.at(view.state(), row, fraction, branch);
        if (!next.equals(drop)) {
            drop = next;
            reason = inputNode != null ? XsltBlockEditing.reason(inputDrop(tree))
                    : kind == XsltNewBlock.CODE ? Optional.empty() : kind != null
                    ? XsltBlockRules.insert(tree, next.target(), next.place(), kind.block())
                    : XsltBlockRules.move(tree, editing.withHeadings(blocks), next.target(), next.place());
            editing.status(reason.orElse(null));
        }
        showLine(reason.isEmpty());
        return reason.isEmpty();
    }

    private InputDrop inputDrop(XsltBlockTree tree) {
        return new InputDrop(tree, inputPaths, inputNode, drop.target(), drop.place());
    }

    boolean drop() {
        return drop(0, 0);
    }

    /**
     * Puts what is dragged to the place of the last {@link #over}. A node of the input asks at the given place of the screen
     * what it becomes; a single value dropped on a block does not have to ask.
     */
    private boolean drop(double screenX, double screenY) {
        XsltBlockDrop place = drop;
        XsltNewBlock dragged = kind;
        List<XsltBlock> rows = blocks;
        boolean possible = place != null && reason.isEmpty() && view.tree() == draggedFrom;
        InputDrop input = possible && inputNode != null ? inputDrop(draggedFrom) : null;
        end();
        if (input != null) {
            if (place.edge() == XsltBlockDrop.Edge.ROW && input.choices().getFirst() == InputDrop.Choice.VALUE) {
                editing.insert(input, InputDrop.Choice.VALUE, List.of());
            } else {
                editing.choose(input, screenX, screenY);
            }
        } else if (possible && dragged != null) {
            editing.insertAt(dragged, place.target(), place.place());
        } else if (possible) {
            editing.moveTo(rows, place.target(), place.place());
        }
        return possible;
    }

    void end() {
        hide();
        draggedFrom = null;
        blocks = List.of();
        inputNode = null;
        inputPaths = null;
    }

    private void hide() {
        scrolling.stop();
        line.setVisible(false);
        drop = null;
    }

    private void showLine(boolean shown) {
        line.setVisible(shown);
        if (!shown) {
            return;
        }
        boolean into = drop.edge() == XsltBlockDrop.Edge.ROW;
        line.getStyleClass().setAll(into ? "fxt-block-drop-into" : "fxt-block-drop-line");
        var row = view.placeOf(Math.max(0, drop.row()), null);
        double y = into || drop.edge() == XsltBlockDrop.Edge.TOP ? row.getMinY() : row.getMaxY();
        line.resizeRelocate(row.getMinX(), into ? y : Math.max(0, y - 1), Math.max(0, list.getWidth() - row.getMinX() - 16),
                into ? row.getHeight() : 2);
    }

    /** Moves the rows on while the mouse stays at the upper or lower edge. */
    private void scroll() {
        int first = view.firstVisibleRow();
        list.scrollTo(Math.max(0, Math.min(first + scrollStep, list.getItems().size() - 1)));
        line.setVisible(false); // until the mouse says where it is in the new rows
        drop = null;
    }

    private static XsltBlockCell rowAt(Node node) {
        for (Node at = node; at != null; at = at.getParent()) {
            if (at instanceof XsltBlockCell cell) {
                return cell.isEmpty() ? null : cell;
            }
        }
        return null;
    }
}
