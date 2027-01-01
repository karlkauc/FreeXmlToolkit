package org.fxt.freexmltoolkit.service.xslt.blocks.values;

import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.BooleanSupplier;

import org.fxt.freexmltoolkit.debugger.ExpressionCheck;
import org.fxt.freexmltoolkit.service.XsltTransformationEngine;
import org.fxt.freexmltoolkit.service.XsltTransformationEngine.OutputFormat;
import org.fxt.freexmltoolkit.service.XsltTransformationEngine.SandboxedTransformation;
import org.fxt.freexmltoolkit.service.xslt.blocks.XsltBlock;
import org.fxt.freexmltoolkit.service.xslt.blocks.XsltBlockTree;
import org.fxt.freexmltoolkit.service.xslt.blocks.values.ExampleValues.Status;

/**
 * Runs a copy of a stylesheet with probes over an example input and returns what its blocks gave. The run is sandboxed: it
 * writes nothing, has no network and reads only in the folders of the stylesheet and the input.
 */
public final class ExampleValueRunner {

    /** After this time a run is stopped. */
    public static final Duration LIMIT = Duration.ofSeconds(5);

    private ExampleValueRunner() {
    }

    /**
     * @param tree          the blocks of the stylesheet, with a root
     * @param stylesheetUri where the stylesheet lies, or {@code null}
     * @param inputUri      where the input lies, or {@code null}
     * @param format        how the result is serialized; some stylesheets only run with the one they declare
     */
    public record Request(XsltBlockTree tree, String stylesheetUri, String input, String inputUri,
                          Map<String, Object> parameters, OutputFormat format) {
    }

    /**
     * Not for the FX thread.
     *
     * @param stop asked again and again; {@code true} ends the run, the values up to there are returned
     */
    public static ExampleValues run(Request request, BooleanSupplier stop) {
        return run(request, stop, LIMIT);
    }

    static ExampleValues run(Request request, BooleanSupplier stop, Duration limit) {
        ProbeInstrumenter.Instrumented copy = ProbeInstrumenter.instrument(request.tree());
        Run run = run(request, copy, stop, limit);
        return new ExampleValues(request.tree(), run.status(), run.message(), run.line(), run.values().passes(),
                run.values().tallies(), copy.loops());
    }

    /**
     * Runs expressions at the place of a block, which see the same variables and the same context as its own expression. Not
     * for the FX thread.
     *
     * @param block       a block of the tree: an instruction with an expression, a branch, a parameter or a {@code sort}
     * @param expressions each one builds on those before it: with the first that does not compile the rest is left out
     * @param stop        as for {@link #run(Request, BooleanSupplier)}
     */
    public static StepValues runSteps(Request request, XsltBlock block, List<String> expressions, BooleanSupplier stop) {
        StepValues checked = checkSteps(expressions);
        int usable = checked.usable();
        String mistake = checked.mistake();
        // what only the stylesheet knows, such as its variables and functions, shows when the copy is compiled
        Run run = runFirst(request, block, expressions, usable, stop);
        for (int count = usable; count > 0 && isNotCompiled(run) && !stop.getAsBoolean(); count--) {
            Run shorter = runFirst(request, block, expressions, count - 1, stop);
            if (!isNotCompiled(shorter)) {
                mistake = run.message();
                usable = count - 1;
            }
            run = shorter;
        }
        if (isNotCompiled(run)) {
            return new StepValues(run.status(), run.message(), 0, "", List.of(), List.of()); // the stylesheet has an error
        }
        int scope = scopeOf(request.tree(), block);
        List<StepValues.Row> rows = new ArrayList<>();
        List<ExampleValues.Pass> passes = run.values().passes().getOrDefault(scope, List.of());
        int name = nameOf(passes);
        for (ExampleValues.Pass pass : passes) {
            List<StepValues.StepValue> values = valuesOf(pass, usable);
            if (!values.isEmpty() && rows.size() < StepValues.MAX_ROWS) {
                ExampleValues.Value value = pass.values.get(name);
                rows.add(new StepValues.Row(value == null ? "" : value.text(), pass.position, values));
            }
        }
        List<StepValues.Result> results = new ArrayList<>();
        for (int i = 0; i < usable; i++) {
            int key = ProbeInstrumenter.stepKey(i);
            results.add(new StepValues.Result(run.values().tallies().getOrDefault(key, new ExampleValues.Tally(0, 0, 0)),
                    run.values().failed().getOrDefault(key, 0)));
        }
        return new StepValues(run.status(), run.message(), usable, mistake, rows, results);
    }

    /**
     * Checks the syntax of expressions that build on each other, without an input. Not for the FX thread.
     *
     * @return no values, only how many are usable and what is wrong with the next one
     */
    public static StepValues checkSteps(List<String> expressions) {
        int usable = 0;
        String mistake = "";
        while (usable < expressions.size() && mistake.isEmpty()) {
            mistake = mistakeIn(expressions.get(usable));
            usable += mistake.isEmpty() ? 1 : 0;
        }
        return new StepValues(Status.DONE, "", usable, mistake, List.of(), List.of());
    }

    /** @return the first block whose value tells the passes apart; a constant names nothing. Without one the first block */
    private static int nameOf(List<ExampleValues.Pass> passes) {
        TreeMap<Integer, Set<String>> texts = new TreeMap<>();
        for (ExampleValues.Pass pass : passes) {
            pass.values.forEach((block, value) -> {
                if (block >= 0 && !value.text().isBlank()) {
                    texts.computeIfAbsent(block, k -> new HashSet<>()).add(value.text());
                }
            });
        }
        for (Map.Entry<Integer, Set<String>> block : texts.entrySet()) {
            if (block.getValue().size() > 1) {
                return block.getKey();
            }
        }
        return texts.isEmpty() ? 0 : texts.firstKey();
    }

    private static String mistakeIn(String expression) {
        String mistake = expression.isBlank() ? "XPST0003" : ExpressionCheck.checkXPath(expression);
        return mistake == null ? "" : mistake;
    }

    /** @return one for every expression; empty when the run did not come by in this pass */
    private static List<StepValues.StepValue> valuesOf(ExampleValues.Pass pass, int expressions) {
        List<StepValues.StepValue> values = new ArrayList<>();
        for (int i = 0; i < expressions; i++) {
            int key = ProbeInstrumenter.stepKey(i);
            ExampleValues.Value value = pass.values.get(key);
            if (value == null && !pass.errors.containsKey(key)) {
                return List.of();
            }
            values.add(value == null ? new StepValues.StepValue(0, "", pass.errors.get(key))
                    : new StepValues.StepValue(value.items(), value.text(), null));
        }
        return values;
    }

    private static int scopeOf(XsltBlockTree tree, XsltBlock block) {
        List<XsltBlock> path = tree.path(block);
        for (int i = path.size() - 2; i >= 0; i--) {
            switch (path.get(i).kind()) {
                case LOOP, GROUP, TEMPLATE, FUNCTION -> {
                    return path.get(i).range().start();
                }
                default -> {
                    // no passes of its own
                }
            }
        }
        return -1;
    }

    private static boolean isNotCompiled(Run run) {
        return run.status() == Status.FAILED && run.values().passes().isEmpty();
    }

    private static Run runFirst(Request request, XsltBlock block, List<String> expressions, int count, BooleanSupplier stop) {
        return run(request, ProbeInstrumenter.instrument(request.tree(),
                new ProbeInstrumenter.Steps(block, expressions.subList(0, count))), stop, LIMIT);
    }

    /** @param line of the error, or 0 */
    private record Run(Status status, String message, int line, ProbeCollector values) {
    }

    private static Run run(Request request, ProbeInstrumenter.Instrumented copy, BooleanSupplier stop, Duration limit) {
        ProbeCollector collector = new ProbeCollector(copy);
        SandboxedTransformation run = XsltTransformationEngine.getInstance().transformSandboxed(request.input(),
                request.inputUri(), copy.text(), request.stylesheetUri(), request.parameters(), request.format(), limit,
                folders(request), collector::accept, () -> collector.isFull() || stop.getAsBoolean());
        Status status = run.result().isSuccess() ? Status.DONE
                : run.timedOut() || collector.isFull() ? Status.LIMIT : Status.FAILED;
        return new Run(status, status == Status.FAILED ? String.valueOf(run.result().getErrorMessage()) : "",
                status != Status.FAILED ? 0 : Math.max(0, run.result().getErrorLine()), collector);
    }

    private static List<Path> folders(Request request) {
        List<Path> folders = new ArrayList<>();
        for (String uri : new String[] {request.stylesheetUri(), request.inputUri()}) {
            if (uri != null && uri.startsWith("file:")) {
                Path folder = Path.of(URI.create(uri)).getParent();
                if (folder != null && Files.isDirectory(folder)) {
                    folders.add(folder);
                }
            }
        }
        return folders;
    }
}
