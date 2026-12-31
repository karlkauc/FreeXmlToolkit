package org.fxt.freexmltoolkit.service.xslt.blocks;

/**
 * What a block of an XSLT stylesheet is, as the block view shows it. The table with icon and colour of each kind is in
 * {@code docs/superpowers/specs/2026-12-31-xslt-graphic-editor-design.md}.
 */
public enum BlockKind {
    /** {@code xsl:stylesheet}, {@code xsl:transform} or {@code xsl:package}: the root around the declarations. */
    STYLESHEET,
    TEMPLATE,
    FUNCTION,
    /** A literal result element or {@code xsl:element}. */
    ELEMENT,
    /** Literal text or {@code xsl:text}. */
    TEXT,
    ATTRIBUTE,
    /** {@code value-of}, {@code sequence} or {@code copy-of} with {@code select}. */
    VALUE,
    /** {@code for-each} or {@code iterate}. */
    LOOP,
    /** {@code for-each-group}. */
    GROUP,
    /** {@code if}. */
    CONDITION,
    /** {@code choose}; its branches are {@link #BRANCH} blocks. */
    CHOICE,
    /** {@code when} or {@code otherwise}. */
    BRANCH,
    /** {@code apply-templates}. */
    APPLY,
    /** {@code call-template}. */
    CALL,
    VARIABLE,
    /** {@code param} or {@code with-param}. */
    PARAM,
    KEY,
    /** Another instruction whose content is shown as blocks, such as {@code copy} or {@code result-document}. */
    CONTAINER,
    COMMENT,
    /** {@code sort}, {@code on-empty} or {@code on-non-empty}: shown in the row of the parent. */
    PART,
    /** Everything else: shown as source text, without child blocks. */
    CODE
}
