package org.fxt.freexmltoolkit.controls.shared;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import javafx.event.Event;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.StackPane;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.testfx.framework.junit5.ApplicationExtension;

/**
 * Gutter markers get their tooltip only when the pointer enters them: one Tooltip (a popup with its
 * own scene) per gutter line made JavaFX's style bookkeeping slow enough for 3–10 s UI stalls.
 */
@ExtendWith(ApplicationExtension.class)
class LazyTooltipTest {

    private static final String TOOLTIP_KEY = "javafx.scene.control.Tooltip";

    @Test
    void noTooltipUntilThePointerEnters() {
        StackPane marker = new StackPane();
        LazyTooltip.install(marker, "Fold region");

        assertNull(marker.getProperties().get(TOOLTIP_KEY), "no popup is made for an unvisited marker");
        assertEquals("Fold region", LazyTooltip.textOf(marker));

        enter(marker);
        Object made = marker.getProperties().get(TOOLTIP_KEY);
        assertTrue(made instanceof Tooltip t && "Fold region".equals(t.getText()));
        assertEquals("Fold region", LazyTooltip.textOf(marker));

        enter(marker);
        assertSame(made, marker.getProperties().get(TOOLTIP_KEY), "made once only");
    }

    @Test
    void aControlGetsTheFactorysTooltip() {
        Label badge = new Label();
        LazyTooltip.install(badge, "two problems", () -> {
            Tooltip t = new Tooltip("two problems");
            t.setWrapText(true);
            return t;
        });
        assertNull(badge.getTooltip());
        enter(badge);
        assertTrue(badge.getTooltip() != null && badge.getTooltip().isWrapText());
        assertEquals("two problems", LazyTooltip.textOf(badge));
    }

    @Test
    void aPlainNodeHasNoText() {
        assertNull(LazyTooltip.textOf(new StackPane()));
    }

    private static void enter(javafx.scene.Node node) {
        Event.fireEvent(node, new MouseEvent(MouseEvent.MOUSE_ENTERED, 1, 1, 1, 1, MouseButton.NONE, 0,
                false, false, false, false, false, false, false, false, false, false, null));
    }
}
