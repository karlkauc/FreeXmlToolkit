package org.fxt.freexmltoolkit.controls.shell.editor;

import org.fxt.freexmltoolkit.di.ServiceRegistry;
import org.fxt.freexmltoolkit.service.PropertiesService;

/** What the Graphic view of stylesheets remembers: blocks or grid, and whether outline and example values are shown. */
final class XsltGraphicPreferences {

    /** {@code blocks} or {@code grid}: the view last chosen; the grid until one was chosen. */
    static final String SUBVIEW = "xslt.graphic.subview";
    static final String OUTLINE = "xslt.blocks.outline";
    /** Whether the rows show values from an example input. */
    static final String EXAMPLE_VALUES = "xslt.blocks.exampleValues";
    private static final String BLOCKS = "blocks";

    private XsltGraphicPreferences() {
    }

    static boolean blocksChosen() {
        return !"grid".equals(get(SUBVIEW));
    }

    static void saveBlocksChosen(boolean blocks) {
        set(SUBVIEW, blocks ? BLOCKS : "grid");
    }

    static boolean outlineShown() {
        return !"false".equals(get(OUTLINE));
    }

    static void saveOutlineShown(boolean shown) {
        set(OUTLINE, Boolean.toString(shown));
    }

    static boolean exampleValuesShown() {
        return !"false".equals(get(EXAMPLE_VALUES));
    }

    static void saveExampleValuesShown(boolean shown) {
        set(EXAMPLE_VALUES, Boolean.toString(shown));
    }

    private static String get(String key) {
        try {
            return ServiceRegistry.get(PropertiesService.class).get(key);
        } catch (RuntimeException e) {
            return null; // no settings (tests without services): the defaults
        }
    }

    private static void set(String key, String value) {
        ServiceRegistry.get(PropertiesService.class).set(key, value);
    }
}
