package org.fxt.freexmltoolkit.service.xslt.blocks;

import java.util.List;

import org.fxt.freexmltoolkit.service.xslt.blocks.XsltBlockEdits.Place;

/**
 * Where something dropped on the rows of the block view goes.
 *
 * @param row    the index of the row that shows the place
 * @param edge   where in that row it is shown
 * @param target the block the place is seen from
 */
public record XsltBlockDrop(int row, Edge edge, XsltBlock target, Place place) {

    /** The part of a row that marks the place. */
    public enum Edge {
        TOP,
        BOTTOM,
        /** The whole row: into its block. */
        ROW
    }

    /** The upper and lower part of a row that stand for "before" and "after" when the row can take blocks itself. */
    private static final double EDGE = 0.25;

    /**
     * @param index    the row under the mouse; behind the last one for the empty space below the rows
     * @param fraction how far down in the row, from 0 to 1
     * @param branch   whether a branch of a {@code choose} is dropped, which goes beside another one
     */
    public static XsltBlockDrop at(XsltBlockViewState state, int index, double fraction, boolean branch) {
        List<BlockRow> rows = state.rows();
        if (index >= rows.size()) {
            return new XsltBlockDrop(rows.size() - 1, Edge.BOTTOM, state.scope(), Place.INTO);
        }
        BlockRow row = rows.get(index);
        double edge = holdsBlocks(row.inner()) ? EDGE : 0.5;
        if (fraction < edge) {
            return before(state, index, Edge.TOP, row.block(), branch);
        }
        if (fraction <= 1 - edge && edge < 0.5) {
            return new XsltBlockDrop(index, Edge.ROW, row.inner(), Place.INTO);
        }
        if (row.foldable() && !row.folded()) { // the next row is the first one inside
            return before(state, index, Edge.BOTTOM, rows.get(index + 1).block(), branch);
        }
        XsltBlock block = row.block();
        XsltBlock choice = choiceAround(state.tree(), block, branch, false);
        return new XsltBlockDrop(index, Edge.BOTTOM, choice == null ? block : choice, Place.AFTER);
    }

    private static XsltBlockDrop before(XsltBlockViewState state, int index, Edge edge, XsltBlock block, boolean branch) {
        XsltBlock choice = choiceAround(state.tree(), block, branch, true);
        XsltBlock target = choice == null ? block : choice;
        return new XsltBlockDrop(index, edge, state.headingOf(target).orElse(target), Place.BEFORE);
    }

    /** The {@code choose} has no row: before its first branch means before it, and behind the last one behind it. */
    private static XsltBlock choiceAround(XsltBlockTree tree, XsltBlock block, boolean branch, boolean first) {
        List<XsltBlock> path = tree.path(block);
        if (branch || block.kind() != BlockKind.BRANCH || path.size() < 2) {
            return null;
        }
        XsltBlock choice = path.get(path.size() - 2);
        XsltBlock edge = first ? choice.children().getFirst() : choice.children().getLast();
        return edge.range().equals(block.range()) ? choice : null;
    }

    private static boolean holdsBlocks(XsltBlock block) {
        return switch (block.kind()) {
            case TEXT, VALUE, COMMENT, CODE, KEY, CHOICE -> false;
            default -> true;
        };
    }
}
