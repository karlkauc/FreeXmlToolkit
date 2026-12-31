package org.fxt.freexmltoolkit.service.xslt.blocks;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.function.Function;

/**
 * What the block view shows of a stylesheet: the scope (one template, or the stylesheet with its declarations), the folded
 * rows and the rows that result. It survives a change of the text: {@link #show} finds the scope and the folded blocks
 * again by their place in the new text. It knows nothing about the user interface.
 *
 * <p>Blocks are remembered by the offset of their start, which no two blocks of a tree share.</p>
 */
public final class XsltBlockViewState {

    private XsltBlockTree tree;
    private XsltBlock scope;
    private Set<Integer> folded = new HashSet<>();
    /** Scopes that were shown already: their folded rows are the user's choice. */
    private Set<Integer> opened = new HashSet<>();
    private List<BlockRow> rows = List.of();
    private List<XsltBlockRows.OutlineEntry> outline = List.of();
    private Map<Integer, Integer> rowByStart = Map.of();

    /**
     * Shows a stylesheet, or a new revision of the one shown.
     *
     * @param next a tree with blocks
     */
    public void show(XsltBlockTree next) {
        XsltBlockTree before = tree;
        XsltBlock scopeBefore = scope;
        tree = next;
        if (before == null) {
            scope = firstScope();
        } else {
            Shift shift = Shift.between(before.text(), next.text());
            Set<Integer> foldedBefore = folded;
            Set<Integer> openedBefore = opened;
            folded = new HashSet<>();
            opened = new HashSet<>();
            foldedBefore.forEach(start -> moved(before, shift, start).ifPresent(folded::add));
            openedBefore.forEach(start -> moved(before, shift, start).ifPresent(opened::add));
            scope = scopeBefore == before.root() ? next.root()
                    : find(before, next, shift, scopeBefore).filter(XsltBlockViewState::isScope)
                            .orElseGet(this::firstScope);
        }
        open();
    }

    /** @return the tree shown, or {@code null} */
    public XsltBlockTree tree() {
        return tree;
    }

    /** @return what can be shown: the stylesheet itself, then its templates and functions in document order */
    public List<XsltBlock> scopes() {
        List<XsltBlock> scopes = new ArrayList<>();
        if (tree != null) {
            scopes.add(tree.root());
            tree.root().children().stream().filter(XsltBlockViewState::isScope).forEach(scopes::add);
        }
        return List.copyOf(scopes);
    }

    /** @return the block whose content is shown */
    public XsltBlock scope() {
        return scope;
    }

    /** @param block one of {@link #scopes()} */
    public void setScope(XsltBlock block) {
        scope = block;
        open();
    }

    public List<BlockRow> rows() {
        return rows;
    }

    public List<XsltBlockRows.OutlineEntry> outline() {
        return outline;
    }

    /** Folds or unfolds a row. */
    public void setFolded(BlockRow row, boolean fold) {
        if (row.foldable() && (fold ? folded.add(start(row.block())) : folded.remove(start(row.block())))) {
            rebuild();
        }
    }

    /** @return the index of the row that shows {@code block}, itself or in the row of a block around it */
    public OptionalInt rowOf(XsltBlock block) {
        List<XsltBlock> path = tree == null ? List.of() : tree.path(block);
        for (int i = path.size() - 1; i >= 0; i--) {
            Integer row = rowByStart.get(start(path.get(i)));
            if (row != null) {
                return OptionalInt.of(row);
            }
        }
        return OptionalInt.empty();
    }

    /**
     * Makes {@code block} visible: changes the scope and unfolds what hides it.
     *
     * @return the index of its row; empty for a scope itself and for a block of another tree
     */
    public OptionalInt reveal(XsltBlock block) {
        List<XsltBlock> path = tree == null ? List.of() : tree.path(block);
        if (path.isEmpty()) {
            return OptionalInt.empty();
        }
        XsltBlock wanted = path.size() > 1 && isScope(path.get(1)) ? path.get(1) : tree.root();
        if (wanted != scope) {
            setScope(wanted);
        }
        // Only what really hides the block: one in the row of its element is visible while the element is folded
        for (XsltBlock around : path) {
            if (start(around) != start(block) && folded.contains(start(around)) && !inRowOf(around, block)) {
                folded.remove(start(around));
                rebuild();
            }
        }
        return rowOf(block);
    }

    /** @return a block of the tree {@code before} in the tree {@code now}, if it is still there */
    public static Optional<XsltBlock> find(XsltBlockTree before, XsltBlockTree now, XsltBlock block) {
        return find(before, now, Shift.between(before.text(), now.text()), block);
    }

    /** @return as {@link #find(XsltBlockTree, XsltBlockTree, XsltBlock)}, for many blocks of the same two trees */
    public static Function<XsltBlock, Optional<XsltBlock>> finder(XsltBlockTree before, XsltBlockTree now) {
        if (before == now) {
            return Optional::of;
        }
        Shift shift = Shift.between(before.text(), now.text());
        return block -> find(before, now, shift, block);
    }

    /** By its place in the text; when the text changed around it in several places, by its place in the structure. */
    private static Optional<XsltBlock> find(XsltBlockTree before, XsltBlockTree now, Shift shift, XsltBlock block) {
        int start = shift.apply(start(block));
        return now.blockAt(start).filter(b -> start(b) == start && b.name().equals(block.name()))
                .or(() -> block.isElement() ? now.element(before.indexPath(block))
                        .filter(b -> b.name().equals(block.name())) : Optional.empty());
    }

    /** @return the row the row {@code index} is indented under, if any */
    public OptionalInt parentRow(int index) {
        for (int i = index - 1; i >= 0; i--) {
            if (rows.get(i).depth() < rows.get(index).depth()) {
                return OptionalInt.of(i);
            }
        }
        return OptionalInt.empty();
    }

    /** @return the comment that is the heading of {@code block}: it has no row and moves with the block */
    public Optional<XsltBlock> headingOf(XsltBlock block) {
        if (outline.stream().noneMatch(entry -> start(entry.block()) == start(block))) {
            return Optional.empty();
        }
        List<XsltBlock> siblings = siblings(block);
        int index = indexOf(siblings, block);
        return index > 0 && siblings.get(index - 1).kind() == BlockKind.COMMENT
                ? Optional.of(siblings.get(index - 1)) : Optional.empty();
    }

    /** @return the next or previous sibling that is visible, which a move steps over */
    public Optional<XsltBlock> neighbor(XsltBlock block, boolean next) {
        List<XsltBlock> siblings = siblings(block);
        int step = next ? 1 : -1;
        for (int i = indexOf(siblings, block) + step; i >= 0 && i < siblings.size(); i += step) {
            XsltBlock sibling = siblings.get(i);
            boolean heading = i + 1 < siblings.size()
                    && headingOf(siblings.get(i + 1)).filter(h -> start(h) == start(sibling)).isPresent();
            if (!heading && !(sibling.kind() == BlockKind.PART && sibling.localName().equals("sort"))) {
                return Optional.of(sibling);
            }
        }
        return Optional.empty();
    }

    // ----- internals --------------------------------------------------------

    private List<XsltBlock> siblings(XsltBlock block) {
        List<XsltBlock> path = tree == null ? List.of() : tree.path(block);
        return path.size() < 2 ? List.of(block) : path.get(path.size() - 2).children();
    }

    private static int indexOf(List<XsltBlock> siblings, XsltBlock block) {
        for (int i = 0; i < siblings.size(); i++) {
            if (start(siblings.get(i)) == start(block)) {
                return i;
            }
        }
        return -1;
    }

    private boolean inRowOf(XsltBlock around, XsltBlock block) {
        Integer row = rowByStart.get(start(around));
        return row != null && rows.get(row).parts().stream().anyMatch(p -> p.block().equals(block));
    }

    private static boolean isScope(XsltBlock block) {
        return block.kind() == BlockKind.TEMPLATE || block.kind() == BlockKind.FUNCTION;
    }

    private static int start(XsltBlock block) {
        return block.range().start();
    }

    private Optional<Integer> moved(XsltBlockTree before, Shift shift, int offset) {
        return before.blockAt(offset).flatMap(block -> find(before, tree, shift, block)).map(XsltBlockViewState::start);
    }

    /** The template for the document node, else the first one, else the declarations. */
    private XsltBlock firstScope() {
        List<XsltBlock> scopes = scopes();
        return scopes.stream().filter(s -> s.attribute("match").filter(m -> m.value().strip().equals("/")).isPresent())
                .findFirst().orElse(scopes.size() > 1 ? scopes.get(1) : scopes.getFirst());
    }

    private void open() {
        if (opened.add(start(scope))) {
            for (List<Integer> path : XsltBlockRows.initiallyFolded(tree, scope)) {
                tree.element(path).ifPresent(b -> folded.add(start(b)));
            }
            if (scope == tree.root()) {
                scope.children().stream().filter(XsltBlockViewState::isScope).forEach(b -> folded.add(start(b)));
            }
        }
        rebuild();
    }

    private void rebuild() {
        rows = XsltBlockRows.of(tree, scope, block -> folded.contains(start(block)));
        outline = XsltBlockRows.outline(tree, scope);
        rowByStart = new HashMap<>();
        for (int i = 0; i < rows.size(); i++) {
            for (XsltBlock block : rows.get(i).chain()) {
                rowByStart.putIfAbsent(start(block), i);
            }
        }
    }

    /** The one changed region between two texts; offsets behind it move by the difference in length. */
    private record Shift(int changedFrom, int changedTo, int delta) {

        static Shift between(String before, String now) {
            int shorter = Math.min(before.length(), now.length());
            int prefix = 0;
            while (prefix < shorter && before.charAt(prefix) == now.charAt(prefix)) {
                prefix++;
            }
            int suffix = 0;
            while (suffix < shorter - prefix
                    && before.charAt(before.length() - 1 - suffix) == now.charAt(now.length() - 1 - suffix)) {
                suffix++;
            }
            return new Shift(prefix, before.length() - suffix, now.length() - before.length());
        }

        int apply(int offset) {
            return offset >= changedTo && delta != 0 ? offset + delta : offset;
        }
    }
}
