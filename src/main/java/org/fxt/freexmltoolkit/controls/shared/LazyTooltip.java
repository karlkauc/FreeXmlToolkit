package org.fxt.freexmltoolkit.controls.shared;

import java.util.function.Supplier;

import javafx.event.EventHandler;
import javafx.scene.Node;
import javafx.scene.control.Control;
import javafx.scene.control.Tooltip;
import javafx.scene.input.MouseEvent;

/**
 * Tooltips for nodes that are created in large numbers and thrown away often, such as the markers
 * of an editor gutter (one per visible line, rebuilt on every scroll and re-render).
 *
 * <p>A {@link Tooltip} is a popup window with its own scene and CSS bridge; making one per marker
 * piles thousands of them up, and JavaFX's style bookkeeping ({@code StyleManager.forget}) gets
 * slower with every one of them — telemetry showed 3–10 s UI stalls building gutter cells. Here the
 * tooltip is made when the pointer first enters the node, so a marker nobody points at costs a
 * string and one event handler.
 */
public final class LazyTooltip {

    /** Property key holding the pending tooltip's text (read by {@link #textOf}). */
    private static final String TEXT_KEY = LazyTooltip.class.getName() + ".text";
    private static final String TOOLTIP_KEY = "javafx.scene.control.Tooltip";

    private LazyTooltip() {
    }

    /** Shows {@code text} as the node's tooltip once the pointer enters it. */
    public static void install(Node node, String text) {
        install(node, text, () -> new Tooltip(text));
    }

    /**
     * Shows the tooltip {@code factory} makes once the pointer enters the node; {@code text} is what
     * {@link #textOf} reports before that (tests, accessibility).
     */
    public static void install(Node node, String text, Supplier<Tooltip> factory) {
        node.getProperties().put(TEXT_KEY, text);
        EventHandler<MouseEvent> onEnter = new EventHandler<>() {
            @Override
            public void handle(MouseEvent event) {
                node.removeEventHandler(MouseEvent.MOUSE_ENTERED, this);
                Tooltip tooltip = factory.get();
                if (node instanceof Control control) {
                    control.setTooltip(tooltip);
                } else {
                    Tooltip.install(node, tooltip);
                }
            }
        };
        node.addEventHandler(MouseEvent.MOUSE_ENTERED, onEnter);
    }

    /** @return the node's tooltip text, made already or still pending, or {@code null} */
    public static String textOf(Node node) {
        if (node.getProperties().get(TOOLTIP_KEY) instanceof Tooltip tooltip) {
            return tooltip.getText();
        }
        return node.getProperties().get(TEXT_KEY) instanceof String text ? text : null;
    }
}
