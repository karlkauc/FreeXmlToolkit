package org.fxt.freexmltoolkit.app;

import java.util.List;

import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.stage.Window;

/**
 * Brings the application to the front when a later launch forwarded its files.
 *
 * <p>While a modal dialog is open (the update notice at start, for example) the main window is disabled.
 * Raising and focusing a disabled window on Windows blocked the FX thread for 10–12 s (telemetry
 * ea17264c / 5405f1a8, {@code WinWindow._requestFocus} / {@code _toFront} inside the update dialog's
 * nested event loop), and the focus belongs to the dialog anyway. So the main window is only restored,
 * and the topmost open modal window is raised and focused instead.
 */
public final class WindowActivation {

    private WindowActivation() {
    }

    /** Restores {@code primary} and raises the window that should get the focus. FX thread. */
    public static void activate(Stage primary) {
        if (primary.isIconified()) {
            primary.setIconified(false);
        }
        Stage target = target(primary, Window.getWindows());
        target.toFront();
        target.requestFocus();
    }

    /**
     * The window to raise: the last shown modal stage that is showing, otherwise {@code primary}.
     * {@code Window.getWindows()} lists windows in the order they were shown.
     */
    static Stage target(Stage primary, List<? extends Window> windows) {
        for (int i = windows.size() - 1; i >= 0; i--) {
            if (windows.get(i) instanceof Stage stage && stage != primary && stage.isShowing()
                    && stage.getModality() != Modality.NONE) {
                return stage;
            }
        }
        return primary;
    }
}
