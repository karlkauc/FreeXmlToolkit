package org.fxt.freexmltoolkit.controls.shell.editor;

import javafx.geometry.Orientation;

/**
 * How the editor area is split into editor groups: one group, two or three side by side, or two
 * on top of each other. Panel zones (OUTPUT, DEBUG moved into the editor area) come after the
 * groups and do not count here.
 */
public enum EditorLayout {
    SINGLE(1, Orientation.HORIZONTAL),
    TWO_COLUMNS(2, Orientation.HORIZONTAL),
    THREE_COLUMNS(3, Orientation.HORIZONTAL),
    TWO_ROWS(2, Orientation.VERTICAL);

    private final int groups;
    private final Orientation orientation;

    EditorLayout(int groups, Orientation orientation) {
        this.groups = groups;
        this.orientation = orientation;
    }

    /** @return the number of editor groups of this layout */
    public int groups() {
        return groups;
    }

    /** @return the direction the groups are laid out in */
    public Orientation orientation() {
        return orientation;
    }

    /** @return the layout with {@code count} groups in {@code orientation} (count clamped to 1..3) */
    public static EditorLayout of(int count, Orientation orientation) {
        if (count <= 1) {
            return SINGLE;
        }
        if (orientation == Orientation.VERTICAL && count == 2) {
            return TWO_ROWS;
        }
        return count == 2 ? TWO_COLUMNS : THREE_COLUMNS;
    }
}
