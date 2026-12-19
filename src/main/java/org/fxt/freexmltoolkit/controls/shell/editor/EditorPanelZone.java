package org.fxt.freexmltoolkit.controls.shell.editor;

import javafx.fxml.FXML;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

import org.fxt.freexmltoolkit.controls.shell.FxmlViews;

/**
 * A zone of the split editor area that shows a panel instead of editor tabs: the OUTPUT panel of
 * the XSLT Workbench, or a bottom-dock panel (OUTPUT, DEBUG) moved into the editor area. The
 * header carries the title, optional extra controls and a button that gives the panel back.
 */
public final class EditorPanelZone extends VBox {

    /**
     * Style class a hosted panel carries while it is in the editor area: the zone header names it, so the panel can
     * drop its own title and compact its header (narrow zones).
     */
    public static final String IN_EDITOR_AREA = "fxt-in-editor-area";

    @FXML private HBox header;
    @FXML private Label titleLabel;
    @FXML private HBox extras;
    @FXML private Button restoreButton;
    @FXML private StackPane content;

    private final String key;
    private final Region panel;
    private Runnable onRestore;

    EditorPanelZone(String key, Region panel, String title, Runnable onRestore) {
        this.key = key;
        this.panel = panel;
        this.onRestore = onRestore;
        FxmlViews.load(this, "/pages/panels/EditorPanelZone.fxml");
        setId("editor-panel-zone-" + key);
        titleLabel.setText(title);
        panel.setVisible(true);
        panel.setManaged(true);
        if (!panel.getStyleClass().contains(IN_EDITOR_AREA)) {
            panel.getStyleClass().add(IN_EDITOR_AREA);
        }
        content.getChildren().setAll(panel);
        restoreButton.setVisible(onRestore != null);
        restoreButton.setManaged(onRestore != null);
    }

    /** @return the key the panel was hosted under */
    public String key() {
        return key;
    }

    /** @return the hosted panel */
    public Region panel() {
        return panel;
    }

    /** Replaces the header's extra controls (between the title and the restore button). */
    public void setExtras(Node... nodes) {
        extras.getChildren().setAll(nodes);
    }

    /** Changes what the restore button does ({@code null} hides it). */
    void setOnRestore(Runnable onRestore) {
        this.onRestore = onRestore;
        restoreButton.setVisible(onRestore != null);
        restoreButton.setManaged(onRestore != null);
    }

    /** Takes the panel out of this zone (before it goes back to its old place). */
    void detach() {
        panel.getStyleClass().remove(IN_EDITOR_AREA);
        content.getChildren().remove(panel);
    }

    @FXML
    public void onRestore() {
        if (onRestore != null) {
            onRestore.run();
        }
    }
}
