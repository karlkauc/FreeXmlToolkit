package org.fxt.freexmltoolkit.controls.shell.editor;

import java.util.function.Consumer;

import javafx.fxml.FXML;
import javafx.scene.control.Label;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.layout.HBox;

import org.fxt.freexmltoolkit.controls.shell.FxmlViews;

/** The sub-switch <b>Blocks | Grid</b> in the header of both Graphic views of a stylesheet. */
final class XsltGraphicSwitch extends HBox {

    @FXML private ToggleGroup group;
    @FXML private ToggleButton blocksToggle;
    @FXML private ToggleButton gridToggle;
    @FXML private Label limit;

    /**
     * @param blocks   whether it stands in the block view
     * @param onSwitch told {@code true} for the blocks and {@code false} for the grid when the user chooses the other view
     */
    XsltGraphicSwitch(boolean blocks, Consumer<Boolean> onSwitch) {
        FxmlViews.load(this, "/pages/views/XsltGraphicSwitch.fxml");
        ToggleButton own = blocks ? blocksToggle : gridToggle;
        own.setSelected(true);
        // The switch belongs to its view: it always shows that view and only reports the wish for the other one
        group.selectedToggleProperty().addListener((obs, before, now) -> {
            if (now != own) {
                own.setSelected(true);
                if (now != null) {
                    onSwitch.accept(!blocks);
                }
            }
        });
    }

    /** Says that the stylesheet is too large for the blocks, which are then not offered. */
    void setTooLarge(boolean tooLarge) {
        blocksToggle.setDisable(tooLarge);
        limit.setVisible(tooLarge);
        limit.setManaged(tooLarge);
    }
}
