package org.fxt.freexmltoolkit.controls.shell.editor;

import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Supplier;

import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TreeCell;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

import org.fxt.freexmltoolkit.service.xslt.blocks.XsltBlock;
import org.fxt.freexmltoolkit.service.xslt.blocks.XsltBlockTree;
import org.fxt.freexmltoolkit.service.xslt.blocks.input.InputNode;
import org.fxt.freexmltoolkit.service.xslt.blocks.input.InputPaths;
import org.fxt.freexmltoolkit.service.xslt.blocks.input.InputStructure;

/** The places of the example input, as they are seen from the expression that is being built. */
final class ExpressionPlaces {

    /** More different values are not offered. */
    private static final int MAX_VALUES = 15;

    private final XsltBlockTree tree;
    private final XsltBlock context;
    private final Supplier<InputStructure> input;
    private InputStructure known;
    private InputPaths paths;

    /** @param context the block the expression sees the input from */
    ExpressionPlaces(XsltBlockTree tree, XsltBlock context, Supplier<InputStructure> input) {
        this.tree = tree;
        this.context = context;
        this.input = input;
    }

    private InputPaths paths() {
        InputStructure now = input.get();
        if (now != known) {
            known = now;
            paths = now == null ? null : new InputPaths(tree, now);
        }
        return paths;
    }

    /**
     * @param within what a filter belongs to; empty outside of one
     * @return the values a field has in the input, when there are only a few
     */
    List<String> values(List<String> within, String field) {
        if (paths() == null || field.isBlank()) {
            return List.of();
        }
        List<String> path = new java.util.ArrayList<>(within);
        path.add(field);
        Set<InputNode> found = paths.find(context, path);
        return found.size() == 1 ? found.iterator().next().choices(MAX_VALUES) : List.of();
    }

    /**
     * Opens the input in a box to choose a place, or closes it.
     *
     * @param within as for {@link #values}
     * @param chosen told the path
     */
    void pick(VBox box, List<String> within, Consumer<String> chosen) {
        if (box.isVisible()) {
            setShown(box, false);
            return;
        }
        XsltInputTree view = new XsltInputTree();
        InputPaths from = paths();
        Consumer<InputNode> take = node -> {
            chosen.accept(within.isEmpty() ? from.path(context, node) : from.path(from.find(context, within), context, node));
            setShown(box, false);
        };
        view.setActions((cell, node) -> { }, () -> { }, take);
        view.show(known, from == null ? Set.of() : new InputPaths(tree, known).used(), null, null);
        view.tree().setContextMenu(null); // it would offer to insert into the stylesheet
        view.tree().setOnMouseClicked(e -> {
            var item = view.tree().getSelectionModel().getSelectedItem();
            if (item != null && item.getValue().node() != null && e.getButton() == MouseButton.PRIMARY
                    && isPlace(e.getPickResult().getIntersectedNode())) {
                take.accept(item.getValue().node());
            }
        });
        VBox.setVgrow(view, Priority.ALWAYS);
        box.getChildren().setAll(view);
        setShown(box, true);
        reveal(box);
        view.tree().requestFocus();
    }

    /** @return whether a name was clicked, and not the arrow before it or the scroll bar */
    private static boolean isPlace(Node clicked) {
        for (Node node = clicked; node != null; node = node.getParent()) {
            if (node.getStyleClass().contains("tree-disclosure-node")) {
                return false;
            }
            if (node instanceof TreeCell<?>) {
                return true;
            }
        }
        return false;
    }

    static void setShown(Node node, boolean shown) {
        node.setVisible(shown);
        node.setManaged(shown);
    }

    /** Scrolls so far that all of a node is seen, as little as needed. */
    static void reveal(Node node) {
        for (Parent at = node.getParent(); at != null; at = at.getParent()) {
            if (at instanceof ScrollPane scroll && scroll.getContent() != null) {
                scroll.applyCss();
                scroll.layout();
                Node content = scroll.getContent();
                double view = scroll.getViewportBounds().getHeight();
                double hidden = content.getLayoutBounds().getHeight() - view;
                var place = content.sceneToLocal(node.localToScene(node.getLayoutBounds()));
                double top = scroll.getVvalue() * hidden;
                if (hidden > 0 && place.getMaxY() > top + view) {
                    scroll.setVvalue(Math.min(1, Math.min(place.getMinY(), place.getMaxY() - view) / hidden));
                }
                return;
            }
        }
    }
}
