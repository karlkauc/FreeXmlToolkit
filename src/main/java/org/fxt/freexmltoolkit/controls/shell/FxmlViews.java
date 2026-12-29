package org.fxt.freexmltoolkit.controls.shell;

import java.io.IOException;
import java.net.URL;

import javafx.fxml.FXMLLoader;
import javafx.scene.Node;
import javafx.scene.control.Spinner;

import org.fxt.freexmltoolkit.controls.shared.SpinnerInput;

/**
 * Loads the static layout of a view from its FXML file under {@code /pages/}. The layout
 * (structure, texts, icons, style classes, ids) lives in FXML so it can be maintained apart
 * from the behaviour; the Java class keeps listeners, runners and data-driven content.
 *
 * <p>Convention: the file is named after the class ({@code pages/panels/FopPanel.fxml} for
 * {@code FopPanel}); {@code FxmlContractTest} checks {@code fx:id}s and handlers against it.
 */
public final class FxmlViews {

    private FxmlViews() {
    }

    /**
     * Loads an {@code fx:root} layout into {@code view}, which is both the root node and the
     * controller. Call it from the view's constructor once the fields the handlers need are
     * set; {@code @FXML} fields are injected when it returns.
     *
     * @param view     the custom control whose base type matches the {@code fx:root} type
     * @param resource absolute classpath path, e.g. {@code /pages/panels/FopPanel.fxml}
     */
    public static void load(Node view, String resource) {
        FXMLLoader loader = loader(resource);
        loader.setRoot(view);
        loader.setController(view);
        run(loader, resource);
    }

    /**
     * Loads a plain (non-{@code fx:root}) layout with {@code controller} as its controller and
     * returns the root node, e.g. the content of a dialog pane.
     *
     * @param controller the object receiving the {@code @FXML} fields and handlers
     * @param resource   absolute classpath path, e.g. {@code /pages/dialogs/NewFileDialog.fxml}
     */
    public static <T extends Node> T loadContent(Object controller, String resource) {
        FXMLLoader loader = loader(resource);
        loader.setController(controller);
        return run(loader, resource);
    }

    private static FXMLLoader loader(String resource) {
        URL url = FxmlViews.class.getResource(resource);
        if (url == null) {
            throw new IllegalStateException("FXML not found: " + resource);
        }
        // %key texts resolve in the interface language (i18n/messages*.properties)
        return new FXMLLoader(url, org.fxt.freexmltoolkit.i18n.I18n.bundle());
    }

    private static <T> T run(FXMLLoader loader, String resource) {
        try {
            T root = loader.load();
            guardSpinners(loader);
            return root;
        } catch (IOException e) {
            throw new IllegalStateException("Failed to load " + resource, e);
        }
    }

    /** Number fields keep their value when they are emptied or hold letters (every spinner with an fx:id). */
    private static void guardSpinners(FXMLLoader loader) {
        for (Object node : loader.getNamespace().values()) {
            if (node instanceof Spinner<?> spinner) {
                SpinnerInput.keepValueOnInvalidText(spinner);
            }
        }
    }
}
