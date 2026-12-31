package org.fxt.freexmltoolkit.service.xslt.blocks;

import java.util.List;

/**
 * One row of the block view.
 *
 * @param chain      the blocks that share the row, from the outside in: {@code div › table} has two, most rows have one
 * @param depth      the indentation level, from 0
 * @param loopDepths the levels among the row's guide lines that belong to a loop around it
 * @param label      the words in front: an element with its id and class, "For each", {@code $name}; may be empty
 * @param foldable   whether the row has rows below it
 * @param folded     whether these are hidden
 * @param summary    what the hidden rows hold, or the number of columns of a table row; may be empty
 */
public record BlockRow(List<XsltBlock> chain, int depth, List<Integer> loopDepths, String label, List<InlinePart> parts,
                       boolean foldable, boolean folded, String summary) {

    public BlockRow {
        chain = List.copyOf(chain);
        loopDepths = List.copyOf(loopDepths);
        parts = List.copyOf(parts);
    }

    /** @return the block that is selected, moved and folded with the row */
    public XsltBlock block() {
        return chain.getFirst();
    }

    /** @return the block whose content the row and the rows below it show */
    public XsltBlock inner() {
        return chain.getLast();
    }
}
