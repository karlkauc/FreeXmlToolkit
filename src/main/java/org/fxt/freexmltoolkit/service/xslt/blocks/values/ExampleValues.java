package org.fxt.freexmltoolkit.service.xslt.blocks.values;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;

import org.fxt.freexmltoolkit.service.xslt.blocks.BlockKind;
import org.fxt.freexmltoolkit.service.xslt.blocks.XsltBlock;
import org.fxt.freexmltoolkit.service.xslt.blocks.XsltBlockTree;

/**
 * What the blocks of a stylesheet gave in one run with an example input: the values of each pass of the loops, templates
 * and functions, and which pass is looked at. The values are document content: they are neither logged nor written anywhere.
 */
public final class ExampleValues {

    /** How the run ended. */
    public enum Status {
        DONE,
        /** Stopped at a limit; the values up to there are kept. */
        LIMIT,
        /** The stylesheet or the input has an error; the values up to there are kept. */
        FAILED
    }

    /**
     * The value of an expression in one pass.
     *
     * @param items the number of items it selects; for a condition 1 when it holds, else 0
     * @param text  the text, cut after {@link ProbeInstrumenter#MAX_VALUE_CHARS} characters
     */
    public record Value(int items, String text) {
    }

    /**
     * How often an expression was evaluated, over all passes, also those whose values are not kept.
     *
     * @param empty   how often its text was empty
     * @param noMatch how often it selected nothing at all
     */
    public record Tally(int evaluated, int empty, int noMatch) {

        Tally plus(Value value) {
            return new Tally(evaluated + 1, empty + (value.text().isBlank() ? 1 : 0), noMatch + (value.items() == 0 ? 1 : 0));
        }
    }

    /** One time a loop, template or function was entered. */
    static final class Pass {
        final int scope;
        /** The pass of the loop, template or function the loop stands in; {@code null} for templates and functions. */
        final Pass parent;
        /** From 1. */
        final int position;
        /** How many passes there are, 0 when the run does not say. */
        final int size;
        final boolean kept;
        /** By the place of the block, or {@link ProbeInstrumenter#stepKey}. */
        final Map<Integer, Value> values = new HashMap<>();
        /** Only for the expressions of a builder. */
        final Map<Integer, String> errors = new HashMap<>();
        /** The probe that reported last. */
        int lastProbe = -1;
        /** The pass of the loop whose probe reported last. */
        int loopPosition;
        int loopSize;

        Pass(int scope, Pass parent, int position, int size, boolean kept) {
            this.scope = scope;
            this.parent = parent;
            this.position = position;
            this.size = size;
            this.kept = kept;
        }
    }

    /**
     * A choice of passes, for the stepper and the Inspector.
     *
     * @param loop  the loop, template or function
     * @param index the pass looked at, from 0
     * @param kept  how many can be chosen
     * @param size  how many there were
     */
    public record Passes(XsltBlock loop, int index, int kept, int size) {
    }

    private final XsltBlockTree tree;
    private final Status status;
    private final String message;
    private final int line;
    private final Map<Integer, List<Pass>> passes;
    private final Map<Integer, Tally> tallies;
    private final Map<Integer, Integer> loops;
    /** The chosen pass by loop, from 0. */
    private final Map<Integer, Integer> chosen = new HashMap<>();

    ExampleValues(XsltBlockTree tree, Status status, String message, int line, Map<Integer, List<Pass>> passes,
                  Map<Integer, Tally> tallies, Map<Integer, Integer> loops) {
        this.tree = tree;
        this.status = status;
        this.message = message;
        this.line = line;
        this.passes = passes;
        this.tallies = tallies;
        this.loops = loops;
    }

    /** @return the blocks the values belong to */
    public XsltBlockTree tree() {
        return tree;
    }

    public Status status() {
        return status;
    }

    /** @return why the run ended early, as the processor says it; empty after a complete one */
    public String message() {
        return message;
    }

    /** @return whether the run ended before it reached a template */
    public boolean nothingReached() {
        return passes.isEmpty();
    }

    /** @return the line (from 1) of the error, or 0 */
    public int line() {
        return line;
    }

    // ----- values of the pass looked at --------------------------------------

    /**
     * @return the value of a block of {@link #tree} in the pass looked at; empty when it has none, or was not reached. For a
     *         condition the number of items says whether it holds; for a loop it is the number of passes
     */
    public Optional<Value> value(XsltBlock block) {
        Pass pass = current(scopeOf(block));
        return pass == null ? Optional.empty() : value(block, pass);
    }

    private Optional<Value> value(XsltBlock block, Pass pass) {
        int start = block.range().start();
        if (block.kind() == BlockKind.GROUP && pass.values.containsKey(start)) {
            List<Pass> groups = passesOf(start, pass); // the number of groups, not of what is grouped
            return Optional.of(new Value(groups.isEmpty() ? 0 : groups.getFirst().size, ""));
        }
        if (block.kind() == BlockKind.BRANCH && block.attribute("test").isEmpty()) {
            return otherwise(block, pass);
        }
        return Optional.ofNullable(pass.values.get(start));
    }

    /** {@code xsl:otherwise} applies when no test before it does. */
    private Optional<Value> otherwise(XsltBlock block, Pass pass) {
        List<Optional<Value>> tests = siblings(block).stream().filter(b -> b.attribute("test").isPresent())
                .map(b -> Optional.ofNullable(pass.values.get(b.range().start()))).toList();
        if (tests.stream().allMatch(Optional::isEmpty)) {
            return Optional.empty();
        }
        boolean none = tests.stream().noneMatch(t -> t.isPresent() && t.get().items() > 0);
        return Optional.of(new Value(none ? 1 : 0, ""));
    }

    /** @return the branch of a choice that applies in the pass looked at: the first one whose test holds */
    public Optional<XsltBlock> branch(XsltBlock choice) {
        return choice.children().stream().filter(b -> b.kind() == BlockKind.BRANCH)
                .filter(b -> value(b).filter(v -> v.items() > 0).isPresent()).findFirst();
    }

    private List<XsltBlock> siblings(XsltBlock block) {
        List<XsltBlock> path = tree.path(block);
        return path.size() < 2 ? List.of() : path.get(path.size() - 2).children();
    }

    /** @return how often a block was evaluated; empty when it never was */
    public Optional<Tally> tally(XsltBlock block) {
        return Optional.ofNullable(tallies.get(block.range().start()));
    }

    // ----- passes ---------------------------------------------------------------

    /**
     * @param block a loop, or a block in one
     * @return the innermost loop around the block with more than one pass; a template or function counts as one when it was
     *         entered several times
     */
    public Optional<Passes> passes(XsltBlock block) {
        List<XsltBlock> path = tree.path(block);
        for (int i = path.size() - 1; i >= 0; i--) {
            XsltBlock scope = path.get(i);
            List<Pass> all = chosenPasses(scope.range().start());
            if (all.size() > 1) {
                int index = indexIn(all, scope.range().start());
                return Optional.of(new Passes(scope, index, all.size(), Math.max(all.size(), sizeOf(scope, all))));
            }
        }
        return Optional.empty();
    }

    private int sizeOf(XsltBlock scope, List<Pass> all) {
        return Math.max(all.getFirst().size, isLoop(scope) ? 0 : tally(scope).map(Tally::evaluated).orElse(0));
    }

    private static boolean isLoop(XsltBlock block) {
        return block.kind() == BlockKind.LOOP || block.kind() == BlockKind.GROUP;
    }

    /** Looks at another pass of a loop. @param index from 0 */
    public void choose(XsltBlock loop, int index) {
        chosen.put(loop.range().start(), index);
    }

    /** Looks at the passes chosen in {@code before}. @param found finds a block of that run among the blocks of this one */
    public void chooseAs(ExampleValues before, Function<XsltBlock, Optional<XsltBlock>> found) {
        before.chosen.forEach((scope, index) -> before.tree.blockAt(scope).flatMap(found).ifPresent(loop -> choose(loop, index)));
    }

    /**
     * What a block gave in each kept pass of the loop around it.
     *
     * @param block a block with a value, or a loop, for which each pass is described by its first value
     * @param loop  the loop of {@link #passes(XsltBlock)}
     */
    public List<Optional<Value>> values(XsltBlock block, XsltBlock loop) {
        int scope = scopeOf(block);
        int start = loop.range().start();
        return chosenPasses(start).stream().map(pass -> {
            if (block.range().equals(loop.range())) {
                return pass.values.entrySet().stream().filter(e -> !e.getValue().text().isBlank()).min(Map.Entry.comparingByKey())
                        .map(Map.Entry::getValue);
            }
            return scope == start ? value(block, pass) : Optional.<Value>empty();
        }).toList();
    }

    /** @return the start of the loop, template or function around a block; for a loop the one it stands in */
    private int scopeOf(XsltBlock block) {
        int start = block.range().start();
        if (loops.containsKey(start)) {
            return loops.get(start);
        }
        List<XsltBlock> path = tree.path(block);
        for (int i = path.size() - 2; i >= 0; i--) {
            int around = path.get(i).range().start();
            if (loops.containsKey(around) || passes.containsKey(around)) {
                return around;
            }
        }
        return -1;
    }

    private Pass current(int scope) {
        List<Pass> all = chosenPasses(scope);
        return all.isEmpty() ? null : all.get(indexIn(all, scope));
    }

    private int indexIn(List<Pass> all, int scope) {
        return Math.clamp(chosen.getOrDefault(scope, 0), 0, all.size() - 1);
    }

    /** The passes of a loop within the pass looked at of what is around it. */
    private List<Pass> chosenPasses(int scope) {
        if (!loops.containsKey(scope)) {
            return passes.getOrDefault(scope, List.of());
        }
        Pass around = current(loops.get(scope));
        return around == null ? List.of() : passesOf(scope, around);
    }

    private List<Pass> passesOf(int scope, Pass parent) {
        return passes.getOrDefault(scope, List.of()).stream().filter(p -> p.parent == parent).toList();
    }
}
