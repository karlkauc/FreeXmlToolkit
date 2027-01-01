package org.fxt.freexmltoolkit.service.xslt.blocks;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.function.UnaryOperator;

import org.fxt.freexmltoolkit.service.xmledit.EditPlan;
import org.fxt.freexmltoolkit.service.xmledit.TextEdit;
import org.fxt.freexmltoolkit.service.xslt.blocks.BlockSource.Around;
import org.fxt.freexmltoolkit.service.xslt.blocks.BlockSource.Change;
import org.fxt.freexmltoolkit.service.xslt.blocks.XsltBlock.Attr;
import org.fxt.freexmltoolkit.service.xslt.blocks.XsltBlock.Range;
import org.fxt.freexmltoolkit.service.xslt.blocks.XsltBlockRules.Placement;

/**
 * Turns the operations of the block view into changes of the stylesheet's text. Only the text of the edited blocks changes,
 * together with the lines they stand on; everything else stays character by character.
 *
 * <p>The blocks must come from the tree that is passed along. An edit that {@link XsltBlockRules} blocks throws an
 * {@link IllegalArgumentException} with the reason, so ask there first.
 */
public final class XsltBlockEdits {

    /** Where a block goes, seen from the target. */
    public enum Place {
        BEFORE,
        AFTER,
        /** Inside the target, at its end or where such a block belongs: parameters and sort keys come first. */
        INTO
    }

    /**
     * A change of the text.
     *
     * @param plan         apply it with {@link EditPlan#mergedRegion}, as one undo step; empty when nothing changes
     * @param selectOffset the place in the changed text where the block to select afterwards starts
     */
    public record Edit(EditPlan plan, int selectOffset) {
    }

    private final XsltBlockTree tree;
    private final String text;
    private final List<TextEdit> edits = new ArrayList<>();

    private XsltBlockEdits(XsltBlockTree tree) {
        this.tree = tree;
        this.text = tree.text();
    }

    // ----- operations -------------------------------------------------------

    /** @param value the value as it is meant, not escaped; {@code null} removes the attribute */
    public static Edit setAttribute(XsltBlockTree tree, XsltBlock block, String name, String value) {
        allow(XsltBlockRules.setAttribute(tree, block, name, value));
        XsltBlockEdits edit = new XsltBlockEdits(tree);
        Optional<Attr> attribute = block.attribute(name);
        if (attribute.isPresent()) {
            Attr old = attribute.get();
            if (value == null) {
                int index = block.attributes().indexOf(old);
                int start = index == 0 ? block.startTag().start() + 1 + block.name().length()
                        : block.attributes().get(index - 1).valueRange().end() + 1;
                edit.replace(start, old.valueRange().end() + 1, "");
            } else {
                edit.change(old.valueRange(), value, v -> BlockSource.escapeAttribute(v, old.quote()));
            }
        } else if (value != null) {
            int end = block.attributes().isEmpty() ? block.startTag().start() + 1 + block.name().length()
                    : block.attributes().getLast().valueRange().end() + 1;
            edit.replace(end, end, BlockSource.styleOf(tree).attribute(name, value));
        }
        return edit.done(block.range().start(), 0);
    }

    /** @param newText the text or comment as it is meant, not escaped; for a code block its source */
    public static Edit setText(XsltBlockTree tree, XsltBlock block, String newText) {
        allow(XsltBlockRules.setText(tree, block, newText));
        XsltBlockEdits edit = new XsltBlockEdits(tree);
        Range content = block.content();
        boolean same = block.kind() == BlockKind.TEXT
                && XsltBlockParser.decodeText(content.of(tree.text())).equals(newText);
        if (same) {
            return edit.done(extent(block).start(), 0);
        }
        if (block.kind() == BlockKind.CODE) {
            edit.replace(block.range().start(), block.range().end(), newText);
        } else if (block.kind() == BlockKind.COMMENT) {
            edit.replace(content.start(), content.end(), newText);
        } else if (block.isSelfClosing()) {
            edit.replace(block.range().end() - 2, block.range().end(),
                    ">" + BlockSource.escapeText(newText) + "</" + block.name() + ">");
        } else if (!block.isElement() && newText.isBlank()) {
            // white space alone would be dropped by the processor
            edit.replace(content.start(), content.end(), newText.isEmpty() ? ""
                    : BlockSource.styleOf(tree).write(NewBlock.text(newText), ""));
        } else if (content.of(tree.text()).contains("<![CDATA[")) {
            edit.replace(content.start(), content.end(), BlockSource.escapeText(newText));
        } else {
            edit.change(content, newText, BlockSource::escapeText);
        }
        return edit.done(extent(block).start(), 0);
    }

    /**
     * Renames an output element, or changes the {@code name} of what has one. References to the old name, such as
     * {@code $old} or {@code call-template}, stay.
     */
    public static Edit rename(XsltBlockTree tree, XsltBlock block, String name) {
        allow(XsltBlockRules.rename(tree, block, name));
        if (block.kind() != BlockKind.ELEMENT || block.name().equals(tree.instruction("element"))) {
            return setAttribute(tree, block, "name", name);
        }
        XsltBlockEdits edit = new XsltBlockEdits(tree);
        if (!name.equals(block.name())) {
            int start = block.startTag().start() + 1;
            edit.replace(start, start + block.name().length(), name);
            if (!block.isSelfClosing()) {
                int end = block.content().end() + 2;
                edit.replace(end, end + block.name().length(), name);
            }
        }
        return edit.done(block.range().start(), 0);
    }

    public static Edit insert(XsltBlockTree tree, XsltBlock target, Place place, NewBlock block) {
        allow(XsltBlockRules.insert(tree, target, place, block));
        BlockSource style = BlockSource.styleOf(tree);
        XsltBlockTree fragment = XsltBlockRules.fragmentTree(tree, style.write(block, ""));
        List<XsltBlock> blocks = fragment.root().children();
        XsltBlockEdits edit = new XsltBlockEdits(tree);
        Placement placement = XsltBlockRules.placement(tree, target, place, blocks, List.of());
        Spot spot = edit.spot(placement, style);
        int start = extent(blocks.getFirst()).start();
        int end = extent(blocks.getLast()).end();
        String from = block.name() == null ? BlockSource.commonIndent(fragment.text().substring(start, end)) : "";
        String source = BlockSource.reindent(fragment, start, end, from, spot.indent());
        return edit.put(spot, source.replaceAll("\\r\\n|\\r|\\n", style.lineEnd()), style);
    }

    /** Inserts a block and a declaration at the end of the stylesheet, in one step. The block is selected afterwards. */
    public static Edit insertBoth(XsltBlockTree tree, XsltBlock target, Place place, NewBlock block, NewBlock declaration) {
        Edit first = insert(tree, target, place, block);
        List<TextEdit> both = new ArrayList<>(first.plan().edits());
        both.addAll(insert(tree, tree.root(), Place.INTO, declaration).plan().edits());
        return new Edit(new EditPlan(both), first.selectOffset());
    }

    /**
     * Adds declarations to an edit, so that both are one step.
     *
     * @param first  an edit of the same tree that does not touch the place of the declarations
     * @param behind a declaration to put them behind, or {@code null} for the end of the stylesheet
     */
    public static Edit withDeclarations(XsltBlockTree tree, Edit first, XsltBlock behind, List<NewBlock> declarations) {
        BlockSource style = BlockSource.styleOf(tree);
        NewBlock source = NewBlock.code(declarations.stream().map(d -> style.write(d, ""))
                .collect(java.util.stream.Collectors.joining("\n")));
        Edit second = behind == null ? insert(tree, tree.root(), Place.INTO, source)
                : insert(tree, behind, Place.AFTER, source);
        List<TextEdit> both = new ArrayList<>(first.plan().edits());
        both.addAll(second.plan().edits());
        int moved = second.plan().edits().stream().filter(e -> e.start() <= first.selectOffset())
                .mapToInt(e -> e.replacement().length() - (e.end() - e.start())).sum();
        return new Edit(new EditPlan(both), first.selectOffset() + moved);
    }

    /** Deletes blocks with the lines they fill. Afterwards the next block is selected, else the previous one, else the parent. */
    public static Edit delete(XsltBlockTree tree, List<XsltBlock> blocks) {
        allow(XsltBlockRules.delete(tree, blocks));
        XsltBlockEdits edit = new XsltBlockEdits(tree);
        List<XsltBlock> gone = topMost(XsltBlockRules.deleted(tree, blocks));
        if (gone.isEmpty()) {
            return edit.done(tree.root().range().start(), 0);
        }
        edit.remove(gone, null);
        XsltBlock last = gone.getLast();
        List<XsltBlock> siblings = parentOf(tree, last).children();
        XsltBlock select = parentOf(tree, last);
        int index = siblings.indexOf(last);
        if (index + 1 < siblings.size()) {
            select = siblings.get(index + 1);
        } else {
            for (int i = index; i >= 0; i--) {
                if (!gone.contains(siblings.get(i))) {
                    select = siblings.get(i);
                    break;
                }
            }
        }
        return edit.done(extent(select).start(), 0);
    }

    /** Moves blocks, in the order of the document. Their source stays as it is, apart from the indentation. */
    public static Edit move(XsltBlockTree tree, List<XsltBlock> blocks, XsltBlock target, Place place) {
        List<XsltBlock> moved = topMost(blocks);
        allow(XsltBlockRules.move(tree, moved, target, place));
        XsltBlockEdits edit = new XsltBlockEdits(tree);
        BlockSource style = BlockSource.styleOf(tree);
        Placement placement = XsltBlockRules.placement(tree, target, place, moved, moved);
        if (placement.neighbor() == null && !target.children().isEmpty()) {
            return edit.done(extent(moved.getFirst()).start(), 0); // already the only content
        }
        Spot spot = edit.spot(placement, style);
        List<String> sources = new ArrayList<>();
        for (Span span : spans(tree, moved)) {
            sources.add(BlockSource.reindent(tree, span.start(), span.end(), lineIndent(tree.text(), span.start()),
                    spot.indent()));
        }
        edit.remove(moved, placement.parent());
        Edit result = edit.put(spot, String.join(spot.ownLine() ? style.lineEnd() + spot.indent() : "", sources), style);
        return result.plan().applyTo(tree.text()).equals(tree.text()) ? new XsltBlockEdits(tree)
                .done(extent(moved.getFirst()).start(), 0) : result;
    }

    /** Puts a copy behind the block. */
    public static Edit duplicate(XsltBlockTree tree, XsltBlock block) {
        allow(XsltBlockRules.duplicate(tree, block));
        XsltBlockEdits edit = new XsltBlockEdits(tree);
        BlockSource style = BlockSource.styleOf(tree);
        Range extent = extent(block);
        Placement placement = XsltBlockRules.placement(tree, block, Place.AFTER, List.of(block), List.of());
        return edit.put(edit.spot(placement, style), extent.of(tree.text()), style);
    }

    /**
     * Puts neighbouring blocks into a new one.
     *
     * @param wrapper elements around each other, such as a loop or a {@code choose} with its {@code when}
     */
    public static Edit wrap(XsltBlockTree tree, List<XsltBlock> blocks, NewBlock wrapper) {
        List<XsltBlock> wrapped = topMost(blocks);
        allow(XsltBlockRules.wrap(tree, wrapped, wrapper));
        XsltBlockEdits edit = new XsltBlockEdits(tree);
        BlockSource style = BlockSource.styleOf(tree);
        Span span = spans(tree, wrapped).getFirst();
        boolean lines = lines(tree.text(), span.start(), span.end()) != null;
        String indent = lineIndent(tree.text(), span.start());
        Around around = style.around(wrapper, indent, lines);
        if (lines) {
            String inner = indent + style.unit().repeat(around.levels());
            edit.replace(span.start(), span.end(), around.before() + inner
                    + BlockSource.reindent(tree, span.start(), span.end(), indent, inner) + around.after());
        } else {
            edit.replace(span.start(), span.start(), around.before());
            edit.replace(span.end(), span.end(), around.after());
        }
        return new Edit(new EditPlan(edit.edits), span.start());
    }

    /** Puts the content in the place of the block. The sort keys of a loop go with it. */
    public static Edit unwrap(XsltBlockTree tree, XsltBlock block) {
        allow(XsltBlockRules.unwrap(tree, block));
        XsltBlockEdits edit = new XsltBlockEdits(tree);
        String text = tree.text();
        List<XsltBlock> content = XsltBlockRules.unwrapped(tree, block);
        int start = extent(content.getFirst()).start();
        int end = extent(content.getLast()).end();
        if (lines(text, block.range().start(), block.range().end()) != null && lines(text, start, end) != null) {
            edit.replace(block.range().start(), block.range().end(), BlockSource.reindent(tree, start, end,
                    lineIndent(text, start), lineIndent(text, block.range().start())));
        } else {
            edit.replace(block.range().start(), content.getFirst().range().start(), "");
            edit.replace(content.getLast().range().end(), block.range().end(), "");
        }
        return new Edit(new EditPlan(edit.edits), block.range().start()
                + (edit.edits.size() > 1 ? start - content.getFirst().range().start() : 0));
    }

    /** @return the source of blocks for the clipboard, in the order of the document and without the indentation around them */
    public static String source(XsltBlockTree tree, List<XsltBlock> blocks) {
        List<String> sources = new ArrayList<>();
        for (Span span : spans(tree, blocks)) {
            sources.add(BlockSource.reindent(tree, span.start(), span.end(), lineIndent(tree.text(), span.start()), ""));
        }
        return String.join(BlockSource.styleOf(tree).lineEnd(), sources);
    }

    // ----- places in the text -----------------------------------------------

    /** Neighbouring blocks with nothing but white space between them. */
    record Span(int start, int end) {
    }

    static List<Span> spans(XsltBlockTree tree, List<XsltBlock> blocks) {
        List<Span> spans = new ArrayList<>();
        for (XsltBlock block : topMost(blocks)) {
            Range extent = extent(block);
            Span last = spans.isEmpty() ? null : spans.getLast();
            if (last != null && tree.text().substring(last.end(), extent.start()).isBlank()) {
                spans.set(spans.size() - 1, new Span(last.start(), extent.end()));
            } else {
                spans.add(new Span(extent.start(), extent.end()));
            }
        }
        return spans;
    }

    /** @return the blocks in document order, without those inside another one */
    private static List<XsltBlock> topMost(List<XsltBlock> blocks) {
        List<XsltBlock> sorted = new ArrayList<>(blocks);
        sorted.sort(Comparator.comparingInt((XsltBlock b) -> b.range().start()).thenComparing(b -> -b.range().end()));
        List<XsltBlock> top = new ArrayList<>();
        for (XsltBlock block : sorted) {
            if (top.isEmpty() || block.range().start() >= top.getLast().range().end()) {
                top.add(block);
            }
        }
        return top;
    }

    /** What is moved or deleted with a block: for text the characters without the white space around them. */
    private static Range extent(XsltBlock block) {
        return block.name().equals(XsltBlock.TEXT_NAME) ? block.content() : block.range();
    }

    /** @return the lines from {@code start} to {@code end} with the last line end, or {@code null} if they hold more */
    private static Range lines(String text, int start, int end) {
        int blanks = leadingBlanks(text, start);
        int to = end;
        while (to < text.length() && isBlank(text.charAt(to))) {
            to++;
        }
        if (blanks < 0 || to == text.length() || text.charAt(to) != '\n' && text.charAt(to) != '\r') {
            return null;
        }
        return new Range(start - blanks, text.startsWith("\r\n", to) ? to + 2 : to + 1);
    }

    /** @return the number of blanks between the start of the line and {@code offset}, or -1 if there is something else */
    private static int leadingBlanks(String text, int offset) {
        int i = offset;
        while (i > 0 && isBlank(text.charAt(i - 1))) {
            i--;
        }
        return i == 0 || text.charAt(i - 1) == '\n' || text.charAt(i - 1) == '\r' ? offset - i : -1;
    }

    /** @return the white space the line of {@code offset} starts with */
    private static String lineIndent(String text, int offset) {
        int lineStart = offset;
        while (lineStart > 0 && text.charAt(lineStart - 1) != '\n' && text.charAt(lineStart - 1) != '\r') {
            lineStart--;
        }
        int end = lineStart;
        while (end < offset && isBlank(text.charAt(end))) {
            end++;
        }
        return text.substring(lineStart, end);
    }

    private static boolean isBlank(char c) {
        return c == ' ' || c == '\t';
    }

    private static XsltBlock parentOf(XsltBlockTree tree, XsltBlock block) {
        List<XsltBlock> path = tree.path(block);
        return path.get(path.size() - 2);
    }

    /**
     * Where new source goes.
     *
     * @param ownLine whether it gets lines of its own; else it stands between its neighbours without white space
     * @param opens   the self-closing parent that has to be opened, or {@code null}
     */
    private record Spot(int offset, boolean ownLine, String indent, XsltBlock opens) {
    }

    private Spot spot(Placement placement, BlockSource style) {
        XsltBlock neighbor = placement.neighbor();
        if (neighbor != null) {
            Range extent = extent(neighbor);
            Range lines = lines(text, extent.start(), extent.end());
            String indent = lineIndent(text, extent.start());
            if (lines != null) {
                return new Spot(placement.after() ? lines.end() : lines.start(), true, indent, null);
            }
            return new Spot(placement.after() ? extent.end() : extent.start(), false, indent, null);
        }
        XsltBlock parent = placement.parent();
        String indent = lineIndent(text, parent.range().start());
        if (parent.isSelfClosing()) {
            return new Spot(parent.range().end() - 2, true, indent + style.unit(), parent);
        }
        Range line = lines(text, parent.range().start(), parent.startTag().end());
        if (line != null) {
            return new Spot(line.end(), true, indent + style.unit(), null);
        }
        return new Spot(parent.startTag().end(), false, indent, null);
    }

    // ----- building ---------------------------------------------------------

    private Edit put(Spot spot, String source, BlockSource style) {
        if (spot.opens() != null) {
            String before = ">" + style.lineEnd() + spot.indent();
            replace(spot.offset(), spot.offset() + 2, before + source + style.lineEnd()
                    + lineIndent(text, spot.opens().range().start()) + "</" + spot.opens().name() + ">");
            return done(spot.offset(), before.length());
        }
        replace(spot.offset(), spot.offset(), spot.ownLine() ? spot.indent() + source + style.lineEnd() : source);
        return done(spot.offset(), spot.ownLine() ? spot.indent().length() : 0);
    }

    /**
     * Removes blocks with the lines they fill. An element that loses its only content becomes {@code <a/>}.
     *
     * @param keep an element that gets new content, or {@code null}
     */
    private void remove(List<XsltBlock> blocks, XsltBlock keep) {
        for (Span span : spans(tree, blocks)) {
            Range lines = lines(text, span.start(), span.end());
            XsltBlock parent = parentOf(tree, blocks.stream().filter(b -> extent(b).start() == span.start()).findFirst()
                    .orElseThrow());
            boolean only = lines != null && blocks.containsAll(parent.children()) && parent != tree.root()
                    && (keep == null || !keep.range().equals(parent.range()));
            if (only) {
                replace(parent.startTag().end() - 1, parent.range().end(), "/>");
            } else {
                replace(lines == null ? span.start() : lines.start(), lines == null ? span.end() : lines.end(), "");
            }
        }
    }

    private void change(Range range, String value, UnaryOperator<String> escape) {
        Change change = BlockSource.change(range.of(text), value, escape);
        if (change.start() < change.end() || !change.replacement().isEmpty()) {
            replace(range.start() + change.start(), range.start() + change.end(), change.replacement());
        }
    }

    /** An insertion where a removal starts becomes one edit with it: a plan cannot hold two edits at one offset. */
    private void replace(int start, int end, String replacement) {
        for (int i = 0; i < edits.size(); i++) {
            TextEdit other = edits.get(i);
            if (other.start() == start && (other.end() == start || end == start)) {
                String both = end == start ? replacement + other.replacement() : other.replacement() + replacement;
                edits.set(i, new TextEdit(start, Math.max(end, other.end()), both));
                return;
            }
        }
        edits.add(new TextEdit(start, end, replacement));
    }

    /** @param offset a place in the old text; what is replaced or inserted there does not move it */
    private Edit done(int offset, int shift) {
        int moved = offset;
        for (TextEdit edit : edits) {
            if (edit.end() <= offset && edit.start() < offset) {
                moved += edit.replacement().length() - (edit.end() - edit.start());
            }
        }
        return new Edit(new EditPlan(edits), moved + shift);
    }

    private static void allow(Optional<String> reason) {
        reason.ifPresent(why -> {
            throw new IllegalArgumentException(why);
        });
    }
}
