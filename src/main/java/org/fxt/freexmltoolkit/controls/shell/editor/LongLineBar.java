package org.fxt.freexmltoolkit.controls.shell.editor;

import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;

import org.fxt.freexmltoolkit.controls.shell.FxmlViews;
import org.fxt.freexmltoolkit.i18n.I18n;

/**
 * The bar above a document that opened in the Tree view because a line is too long for the text
 * editor ({@link LongLines}): <b>Format</b> pretty-prints it and shows the text, <b>Show as Text</b>
 * shows the text as it is (slow), <b>Close</b> only removes the bar. The actions are the host's.
 */
public final class LongLineBar extends HBox {

    @FXML private Label message;
    @FXML private Button formatButton;
    @FXML private Button textButton;
    @FXML private Button viewerButton;
    @FXML private Button dismissButton;

    private final Runnable onFormat;
    private final Runnable onShowText;
    private final Runnable onOpenViewer;

    /**
     * @param longestLine the length of the longest line
     * @param canFormat   whether the document type has a formatter
     * @param onFormat    formats the document and shows the text
     * @param onShowText  shows the text view as it is
     */
    public LongLineBar(int longestLine, boolean canFormat, Runnable onFormat, Runnable onShowText) {
        this(longestLine, canFormat, false, onFormat, onShowText, null);
    }

    /**
     * @param inserted     whether the line came from an edit (a paste) rather than from opening the file
     * @param onOpenViewer opens the file in the Large File Viewer; null when it cannot (unsaved changes, no file)
     */
    public LongLineBar(int longestLine, boolean canFormat, boolean inserted, Runnable onFormat, Runnable onShowText,
                       Runnable onOpenViewer) {
        this.onFormat = onFormat;
        this.onShowText = onShowText;
        this.onOpenViewer = onOpenViewer;
        FxmlViews.load(this, "/pages/views/LongLineBar.fxml");
        boolean textAllowed = LongLines.textViewAllowed(longestLine);
        String key = textAllowed ? (inserted ? "LongLineBar.inserted" : "LongLineBar.message")
                : (inserted ? "LongLineBar.inserted-too-long" : "LongLineBar.too-long");
        message.setText(I18n.t(key, String.format(java.util.Locale.ROOT, "%,d", longestLine),
                LongLines.TEXT_VIEW_LIMIT / (1024 * 1024)));
        show(formatButton, canFormat);
        // a line over the limit is never shown as text: "Show as Text" made the window hang
        show(textButton, textAllowed);
        show(viewerButton, !textAllowed && onOpenViewer != null);
    }

    private static void show(Button button, boolean visible) {
        button.setVisible(visible);
        button.setManaged(visible);
    }

    @FXML
    public void onFormat() {
        close();
        onFormat.run();
    }

    @FXML
    public void onShowText() {
        close();
        onShowText.run();
    }

    @FXML
    public void onOpenViewer() {
        close();
        if (onOpenViewer != null) {
            onOpenViewer.run();
        }
    }

    @FXML
    public void onDismiss() {
        close();
    }

    /** Removes the bar from the tab. */
    void close() {
        if (getParent() instanceof javafx.scene.layout.BorderPane frame && frame.getTop() == this) {
            frame.setTop(null);
        } else if (getParent() instanceof javafx.scene.layout.Pane parent) {
            parent.getChildren().remove(this);
            // the stack of bars above a document: an empty stack takes no room
            if (parent.getChildren().isEmpty() && parent.getParent() instanceof javafx.scene.layout.BorderPane frame
                    && frame.getTop() == parent) {
                frame.setTop(null);
            }
        }
    }

    // test access
    String messageForTesting() {
        return message.getText();
    }
}
