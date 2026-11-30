package org.fxt.freexmltoolkit.controls.shell.inspector;

import javafx.scene.control.TitledPane;

import org.fxt.freexmltoolkit.di.ServiceRegistry;
import org.fxt.freexmltoolkit.service.PropertiesService;

/**
 * Remembers whether an inspector section is expanded, per section, under
 * {@code inspector.section.<id>.expanded}. A section without a saved state keeps the FXML default.
 */
final class SectionState {

    static final String KEY_PREFIX = "inspector.section.";
    static final String KEY_SUFFIX = ".expanded";

    private SectionState() {
    }

    /** @return the properties key of {@code pane}'s expanded state */
    static String key(TitledPane pane) {
        return KEY_PREFIX + pane.getId() + KEY_SUFFIX;
    }

    /** Applies the saved state of {@code pane} and saves every later change of it. */
    static void restore(TitledPane pane) {
        String saved = read(key(pane));
        if ("true".equals(saved) || "false".equals(saved)) {
            pane.setExpanded(Boolean.parseBoolean(saved));
        }
        pane.expandedProperty().addListener((obs, was, isNow) -> write(key(pane), Boolean.toString(isNow)));
    }

    private static String read(String key) {
        try {
            return ServiceRegistry.get(PropertiesService.class).get(key);
        } catch (Throwable ignored) {
            return null; // no properties service (tests) — keep the default
        }
    }

    private static void write(String key, String value) {
        try {
            ServiceRegistry.get(PropertiesService.class).set(key, value);
        } catch (Throwable ignored) {
            // nothing to persist to
        }
    }
}
