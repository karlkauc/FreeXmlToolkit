package org.fxt.freexmltoolkit.controls.shell.editor;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import javafx.fxml.FXML;
import javafx.scene.control.Toggle;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

import org.fxt.freexmltoolkit.controls.shell.FxmlViews;

/**
 * The dock at the bottom of the {@link EditorHost} (editor column only — the Inspector stays
 * full height). It hosts the transform OUTPUT panel and, while an XSLT debug session is
 * alive, the DEBUG pane; a strip of segmented toggles switches between them and only appears
 * once more than one panel is registered, so with OUTPUT alone the dock looks like the plain
 * panel it replaces. The height is user-draggable at the top edge and persisted.
 */
public final class EditorBottomDock extends VBox {

    /** Properties key of the persisted dock height. */
    static final String HEIGHT_KEY = "editor.bottomDock.height";
    static final double DEFAULT_HEIGHT = 260;
    static final double MIN_HEIGHT = 120;
    /** Style class on a toggle whose panel received an update while another one was selected. */
    static final String UPDATED_CLASS = "fxt-dock-updated";

    private static final class Entry {
        final ToggleButton toggle;
        final Region panel;
        final String title;
        /** The panel is shown as a zone of the editor area instead of in this dock. */
        boolean inEditorArea;

        Entry(ToggleButton toggle, Region panel, String title) {
            this.toggle = toggle;
            this.panel = panel;
            this.title = title;
        }
    }

    /** The editor area a panel can move into (implemented by the {@link EditorHost}). */
    interface EditorArea {
        /** Shows {@code panel} as a zone beside the editor groups. */
        void host(String key, Region panel, String title);

        /** Takes the zone {@code key} away again (the panel is detached). */
        void release(String key);
    }

    private EditorArea editorArea;

    @FXML private Region resizer;
    @FXML private HBox strip;
    @FXML private HBox tabsBox;
    @FXML private StackPane content;
    private final ToggleGroup group = new ToggleGroup();
    private final Map<String, Entry> panels = new LinkedHashMap<>();

    public EditorBottomDock() {
        FxmlViews.load(this, "/pages/panels/EditorBottomDock.fxml");
        setMinHeight(MIN_HEIGHT);
        setPrefHeight(new DockResizer(this, resizer, HEIGHT_KEY, MIN_HEIGHT, DEFAULT_HEIGHT).load());
        // A segmented control always keeps one segment active while panels exist.
        group.selectedToggleProperty().addListener((obs, oldT, newT) -> {
            if (newT == null && oldT != null && panels.values().stream().anyMatch(en -> en.toggle == oldT)) {
                oldT.setSelected(true);
                return;
            }
            updateContent();
        });
        hide();
    }

    /**
     * Adds (or replaces) a panel under {@code key} with a toggle labelled {@code title}. The
     * panel starts hidden until it is {@linkplain #show(String) shown}.
     */
    public void register(String key, Region panel, String title) {
        // A panel that was moved into the editor area stays there when it is registered anew
        boolean wasInEditorArea = isInEditorArea(key);
        remove(key);
        ToggleButton toggle = new ToggleButton(title);
        toggle.setId("bottom-dock-" + key);
        toggle.getStyleClass().add("fxt-seg");
        toggle.setToggleGroup(group);
        toggle.selectedProperty().addListener((obs, was, selected) -> {
            if (selected) {
                toggle.getStyleClass().remove(UPDATED_CLASS);
            }
        });
        panel.setVisible(false);
        panel.setManaged(false);
        panels.put(key, new Entry(toggle, panel, title));
        tabsBox.getChildren().add(toggle);
        content.getChildren().add(panel);
        if (group.getSelectedToggle() == null) {
            toggle.setSelected(true);
        }
        updateStrip();
        updateContent();
        if (wasInEditorArea) {
            moveToEditorArea(key);
        }
    }

    /** Sets where {@link #moveToEditorArea} puts a panel (the host, at start). */
    void setEditorArea(EditorArea editorArea) {
        this.editorArea = editorArea;
    }

    /**
     * Shows {@code key}'s panel as a zone beside the editor groups instead of in this dock. The dock
     * hides when no other panel is left in it.
     *
     * @return {@code true} if the panel moved
     */
    public boolean moveToEditorArea(String key) {
        Entry entry = panels.get(key);
        if (entry == null || entry.inEditorArea || editorArea == null) {
            return false;
        }
        entry.inEditorArea = true;
        content.getChildren().remove(entry.panel);
        entry.toggle.setVisible(false);
        entry.toggle.setManaged(false);
        Entry other = panels.values().stream().filter(en -> !en.inEditorArea).findFirst().orElse(null);
        if (other == null) {
            hide();
        } else if (entry.toggle.isSelected()) {
            other.toggle.setSelected(true);
        }
        editorArea.host(key, entry.panel, entry.title);
        updateStrip();
        updateContent();
        return true;
    }

    /**
     * Brings {@code key}'s panel back from the editor area into this dock, in front.
     *
     * @return {@code true} if the panel moved
     */
    public boolean moveToDock(String key) {
        Entry entry = panels.get(key);
        if (entry == null || !entry.inEditorArea) {
            return false;
        }
        entry.inEditorArea = false;
        editorArea.release(key);
        content.getChildren().add(entry.panel);
        entry.toggle.setVisible(true);
        entry.toggle.setManaged(true);
        updateStrip();
        show(key);
        return true;
    }

    /** @return whether {@code key}'s panel is shown in the editor area instead of this dock */
    public boolean isInEditorArea(String key) {
        Entry entry = panels.get(key);
        return entry != null && entry.inEditorArea;
    }

    /** Removes the panel registered under {@code key}; hides the dock when none is left. */
    public void remove(String key) {
        Entry entry = panels.remove(key);
        if (entry == null) {
            return;
        }
        if (entry.inEditorArea) {
            editorArea.release(key);
        }
        boolean wasSelected = entry.toggle.isSelected();
        entry.toggle.setToggleGroup(null);
        tabsBox.getChildren().remove(entry.toggle);
        content.getChildren().remove(entry.panel);
        if (wasSelected) {
            Entry other = panels.values().stream().filter(en -> !en.inEditorArea).findFirst().orElse(null);
            if (other == null) {
                hide();
            } else {
                other.toggle.setSelected(true);
            }
        }
        updateStrip();
        updateContent();
    }

    /** Shows the dock with {@code key}'s panel selected. */
    public void show(String key) {
        show(key, true);
    }

    /**
     * Shows the dock. With {@code select}, {@code key}'s panel comes to the front; otherwise
     * the current selection stays (unless nothing is selected yet).
     */
    public void show(String key, boolean select) {
        Entry entry = panels.get(key);
        if (entry == null || entry.inEditorArea) {
            return; // a panel in the editor area is always visible there
        }
        setVisible(true);
        setManaged(true);
        if (select || group.getSelectedToggle() == null) {
            entry.toggle.setSelected(true);
        }
        updateContent();
    }

    /** Brings {@code key}'s panel to the front without changing the dock's visibility. */
    public void select(String key) {
        Entry entry = panels.get(key);
        if (entry != null && !entry.inEditorArea) {
            entry.toggle.setSelected(true);
        }
    }

    /** Flags {@code key}'s toggle as holding fresh content, unless that panel is in front. */
    public void markUpdated(String key) {
        Entry entry = panels.get(key);
        if (entry != null && !entry.inEditorArea && !entry.toggle.isSelected()
                && !entry.toggle.getStyleClass().contains(UPDATED_CLASS)) {
            entry.toggle.getStyleClass().add(UPDATED_CLASS);
        }
    }

    /** Hides the whole dock; the registered panels stay and come back with the next show. */
    public void hide() {
        setVisible(false);
        setManaged(false);
    }

    /** @return {@code true} while the dock is visible below the editor. */
    public boolean isShowing() {
        return isVisible();
    }

    /** @return {@code true} while the dock is visible with {@code key}'s panel in front. */
    public boolean isShowing(String key) {
        return isInEditorArea(key) || isShowing() && isSelected(key);
    }

    /** @return {@code true} if {@code key}'s panel is the selected one (visible or not). */
    public boolean isSelected(String key) {
        Entry entry = panels.get(key);
        return entry != null && entry.toggle.isSelected();
    }

    /** @return {@code true} if a panel is registered under {@code key}. */
    public boolean has(String key) {
        return panels.containsKey(key);
    }

    /** @return the registered keys in registration order (for tests/observers). */
    public List<String> keys() {
        return new ArrayList<>(panels.keySet());
    }

    /** @return {@code true} while the toggle strip is shown (more than one panel registered). */
    public boolean isStripShown() {
        return strip.isVisible();
    }

    private void updateStrip() {
        boolean several = panels.values().stream().filter(en -> !en.inEditorArea).count() > 1;
        strip.setVisible(several);
        strip.setManaged(several);
    }

    private void updateContent() {
        Toggle selected = group.getSelectedToggle();
        for (Entry entry : panels.values()) {
            if (entry.inEditorArea) {
                continue; // shown by its zone
            }
            boolean front = entry.toggle == selected;
            entry.panel.setVisible(front);
            entry.panel.setManaged(front);
        }
    }
}
