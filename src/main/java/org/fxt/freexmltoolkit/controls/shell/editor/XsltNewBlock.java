package org.fxt.freexmltoolkit.controls.shell.editor;

import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

import org.fxt.freexmltoolkit.controls.icons.IconifyIcon;
import org.fxt.freexmltoolkit.i18n.I18n;
import org.fxt.freexmltoolkit.service.xslt.blocks.NewBlock;

/** The kinds of blocks the block view can add, with what a new one holds until the user edits it. */
enum XsltNewBlock {
    ELEMENT("element", "bi-code-slash", "output", () -> NewBlock.element("div")),
    TEXT("text", "bi-fonts", "output", () -> NewBlock.text(I18n.t("XsltNewBlock.text"))),
    VALUE("value", "bi-braces", "value", () -> NewBlock.value(".")),
    LOOP("loop", "bi-repeat", "flow", () -> NewBlock.loop("*")),
    CONDITION("condition", "bi-signpost-split", "flow", () -> NewBlock.condition("true()")),
    APPLY("apply", "bi-puzzle", "flow", () -> NewBlock.applyTemplates("*")),
    VARIABLE("variable", "bi-box", "variable", () -> NewBlock.variable("name", ".")),
    /** Its source is typed first: there is nothing to insert before. */
    CODE("code", "bi-terminal", "neutral", null),
    ELSE_IF("elseIf", "bi-signpost-split", "flow", () -> NewBlock.instruction("when", Map.of("test", "true()"))),
    OTHERWISE("otherwise", "bi-signpost-split", "flow", () -> NewBlock.instruction("otherwise", Map.of())),
    TEMPLATE("template", "bi-puzzle", "flow", () -> NewBlock.template("*"));

    /** What the palette offers; the others fit only in few places and are in the context menu there. */
    static final List<XsltNewBlock> PALETTE = List.of(ELEMENT, TEXT, VALUE, LOOP, CONDITION, APPLY, VARIABLE, CODE);
    /** What can go around blocks. */
    static final List<XsltNewBlock> WRAPPERS = List.of(LOOP, CONDITION, ELEMENT);

    private final String key;
    private final String icon;
    private final String family;
    private final Supplier<NewBlock> block;

    XsltNewBlock(String key, String icon, String family, Supplier<NewBlock> block) {
        this.key = key;
        this.icon = icon;
        this.family = family;
        this.block = block;
    }

    String title() {
        return I18n.t("XsltNewBlock." + key);
    }

    /** The part of an id. */
    String key() {
        return key;
    }

    /** The colour family of the design, as in {@link XsltBlockCell#family}. */
    String family() {
        return family;
    }

    IconifyIcon icon(int size) {
        IconifyIcon graphic = new IconifyIcon(icon);
        graphic.setIconSize(size);
        return graphic;
    }

    /** @return the block, or {@code null} for {@link #CODE} */
    NewBlock block() {
        return block == null ? null : block.get();
    }

    boolean isBranch() {
        return this == ELSE_IF || this == OTHERWISE;
    }
}
