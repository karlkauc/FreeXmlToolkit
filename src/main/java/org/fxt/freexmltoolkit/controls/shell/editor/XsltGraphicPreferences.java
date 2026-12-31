package org.fxt.freexmltoolkit.controls.shell.editor;

import org.fxt.freexmltoolkit.di.ServiceRegistry;
import org.fxt.freexmltoolkit.service.PropertiesService;

/** What the Graphic view of stylesheets remembers: blocks or grid, and whether the outline is shown. */
final class XsltGraphicPreferences {

    /** {@code blocks} or {@code grid}: the view last chosen; the grid until one was chosen. */
    static final String SUBVIEW = "xslt.graphic.subview";
    static final String OUTLINE = "xslt.blocks.outline";
    private static final String BLOCKS = "blocks";

    private XsltGraphicPreferences() {
    }

    static boolean blocksChosen() {
        return BLOCKS.equals(get(SUBVIEW));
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
