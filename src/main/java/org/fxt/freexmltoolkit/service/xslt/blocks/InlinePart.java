package org.fxt.freexmltoolkit.service.xslt.blocks;

/**
 * A piece of a {@link BlockRow} behind its label: text or a chip.
 *
 * @param text  the whole expression, format picture or text
 * @param label what the row shows of it; long expressions are shortened
 * @param block the block it comes from, which an edit of this part changes
 */
public record InlinePart(Kind kind, String text, String label, XsltBlock block) {

    /** What the part is, which decides how it looks. */
    public enum Kind {
        TEXT,
        EXPRESSION,
        /** The format picture of a {@code format-number} call. */
        FORMAT,
        SORT,
        /** What a group is formed by, or the {@code use} of a key. */
        GROUP_KEY,
        /** One case of a value table: its literal and its result. */
        CASE,
        /** An inline element without content, such as {@code br}. */
        ELEMENT,
        /** Words that name an instruction sharing the row of its element. */
        LABEL
    }
}
