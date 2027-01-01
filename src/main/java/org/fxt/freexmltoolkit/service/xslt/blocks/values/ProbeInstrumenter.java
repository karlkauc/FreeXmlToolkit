package org.fxt.freexmltoolkit.service.xslt.blocks.values;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.fxt.freexmltoolkit.service.xmledit.EditPlan;
import org.fxt.freexmltoolkit.service.xmledit.TextEdit;
import org.fxt.freexmltoolkit.service.xslt.blocks.BlockKind;
import org.fxt.freexmltoolkit.service.xslt.blocks.XsltBlock;
import org.fxt.freexmltoolkit.service.xslt.blocks.XsltBlock.Attr;
import org.fxt.freexmltoolkit.service.xslt.blocks.XsltBlockTree;

/**
 * Makes a copy of a stylesheet that reports the values of its blocks while it runs: an {@code xsl:message} in front of each
 * block, on the same line, so the lines in error messages stay right. The result of the copy is the result of the
 * stylesheet ({@code ProbeFeasibilityTest}).
 */
final class ProbeInstrumenter {

    /** The namespace of the elements in the messages, by which they are told from the messages of the stylesheet. */
    static final String NAMESPACE = "urn:fxt:probe";
    /** Characters of a value that are reported. */
    static final int MAX_VALUE_CHARS = 200;
    private static final int MAX_ITEMS = 20;
    /** Attributes of an instruction that decide how its expression is read; the probe stands outside of the instruction. */
    private static final Set<String> CONTEXT = Set.of("xmlns", "xpath-default-namespace", "default-collation", "version",
            "use-when");
    /** Declarations that have to stay in front of everything else in a template, function or loop. */
    private static final Set<String> LEADING = Set.of("param", "sort", "context-item", "on-completion");

    /** What a probe reports. */
    enum Kind {
        /** How often and at which position a loop, template or function is entered. */
        PASS,
        /** The number of items and the text of an expression. */
        VALUE,
        /** Whether a condition holds. */
        TEST,
        /** An expression of {@link Steps}; its block is {@link #stepKey}. */
        STEP
    }

    /**
     * Expressions to run at the place of a block, where they see what its own expression sees.
     *
     * @param block an instruction with an expression, or a {@code sort}, whose expressions are run in every pass of its loop
     */
    record Steps(XsltBlock block, List<String> expressions) {
    }

    /** @return the key of the values of an expression: below all places of blocks */
    static int stepKey(int index) {
        return -index - 1;
    }

    /**
     * @param block where the block starts in the text
     * @param scope where the loop, template or function around it starts; for {@link Kind#PASS} the one entered
     */
    record Probe(Kind kind, int block, int scope) {
    }

    /**
     * @param text   the copy
     * @param probes by the number in their message; within one pass they report in ascending order
     * @param loops  the loops with the loop, template or function each stands in
     */
    record Instrumented(String text, List<Probe> probes, Map<Integer, Integer> loops) {
    }

    private final XsltBlockTree tree;
    /** One insertion per place: {@link EditPlan} would reverse several at the same one. */
    private final Map<Integer, StringBuilder> insertions = new LinkedHashMap<>();
    private final List<Probe> probes = new ArrayList<>();
    private final Map<Integer, Integer> loops = new HashMap<>();
    /** {@code null} when the values of all blocks are wanted. */
    private final Steps steps;
    /** With steps: the loops and the template or function they stand in, and the innermost of them. */
    private final Set<Integer> around = new HashSet<>();
    private int innermost = -1;

    private ProbeInstrumenter(XsltBlockTree tree, Steps steps) {
        this.tree = tree;
        this.steps = steps;
        if (steps != null) {
            List<XsltBlock> path = tree.path(steps.block());
            for (XsltBlock block : path.subList(0, Math.max(0, path.size() - 1))) {
                if (isLoop(block) || block.kind() == BlockKind.TEMPLATE || block.kind() == BlockKind.FUNCTION) {
                    innermost = block.range().start();
                    around.add(innermost);
                }
            }
        }
    }

    private static boolean isLoop(XsltBlock block) {
        return block.kind() == BlockKind.LOOP || block.kind() == BlockKind.GROUP;
    }

    /** @param tree with a root */
    static Instrumented instrument(XsltBlockTree tree) {
        return instrument(tree, null);
    }

    /** @param steps what to report instead of the values of all blocks; besides only the values that name a pass */
    static Instrumented instrument(XsltBlockTree tree, Steps steps) {
        ProbeInstrumenter instrumenter = new ProbeInstrumenter(tree, steps);
        if (tree.xsltPrefix() != null) {
            if (tree.root().kind() == BlockKind.STYLESHEET) {
                tree.root().children().forEach(instrumenter::declaration);
            } else {
                instrumenter.body(tree.root()); // a literal result element as stylesheet
            }
        }
        List<TextEdit> edits = new ArrayList<>();
        instrumenter.insertions.forEach((at, text) -> edits.add(new TextEdit(at, at, text.toString())));
        String text = edits.isEmpty() ? tree.text() : new EditPlan(edits).applyTo(tree.text());
        return new Instrumented(text, List.copyOf(instrumenter.probes), Map.copyOf(instrumenter.loops));
    }

    private void declaration(XsltBlock block) {
        switch (block.kind()) {
            // the content of a variable is evaluated when it is first used, somewhere else in the run
            case TEMPLATE, FUNCTION, VARIABLE, PARAM -> body(block);
            default -> { }
        }
    }

    /** The inside of a template, function or loop: its parameters, the probe for the pass, and its content. */
    private void body(XsltBlock scope) {
        if (scope.isSelfClosing()) {
            return;
        }
        int at = scope.startTag().end();
        for (XsltBlock child : scope.children()) {
            if (isLeading(child)) {
                at = child.range().end();
            }
        }
        pass(scope, at, isLoop(scope));
        for (XsltBlock child : scope.children()) {
            if (isLeading(child)) {
                steps(child, at, scope); // nothing may stand in front of a parameter or sort
            }
            if (child.kind() == BlockKind.PARAM) {
                value(child, "\"$" + name(child) + "\"", at, scope);
                content(child, scope);
            }
        }
        for (XsltBlock child : scope.children()) {
            if (!isLeading(child)) {
                visit(child, scope);
            }
        }
    }

    private boolean isLeading(XsltBlock child) {
        return child.name().startsWith(tree.instruction("")) && LEADING.contains(child.localName());
    }

    private void content(XsltBlock block, XsltBlock scope) {
        if (block.kind() != BlockKind.PARAM) { // the default of a parameter is evaluated before the pass begins
            block.children().forEach(child -> visit(child, scope));
        }
    }

    private void visit(XsltBlock block, XsltBlock scope) {
        int start = block.range().start();
        if (block.kind() != BlockKind.BRANCH) { // those stand in front of the choice
            steps(block, start, scope);
        }
        switch (block.kind()) {
            case VALUE, ATTRIBUTE -> {
                expression(block, "select", start, scope);
                content(block, scope);
            }
            case CONDITION -> {
                test(block, start, scope);
                content(block, scope);
            }
            case CHOICE -> {
                block.children().stream().filter(b -> b.kind() == BlockKind.BRANCH).forEach(b -> {
                    steps(b, start, scope);
                    test(b, start, scope);
                });
                content(block, scope);
            }
            case LOOP, GROUP -> {
                expression(block, "select", start, scope);
                loops.put(start, scope.range().start());
                body(block);
            }
            case APPLY, CALL -> {
                if (block.kind() == BlockKind.APPLY) {
                    if (block.attribute("select").isPresent()) {
                        expression(block, "select", start, scope);
                    } else {
                        value(block, "\"node()\"", start, scope);
                    }
                }
                for (XsltBlock argument : block.children()) {
                    if (argument.kind() == BlockKind.PARAM) {
                        steps(argument, start, scope);
                        expression(argument, "select", start, scope);
                        argument.children().forEach(child -> visit(child, scope));
                    }
                }
            }
            case VARIABLE -> {
                content(block, scope);
                value(block, "\"$" + name(block) + "\"", block.range().end(), scope);
            }
            case BRANCH -> block.children().forEach(child -> visit(child, scope));
            case ELEMENT, CONTAINER -> content(block, scope);
            // text and comments have no value; the rest is not looked into
            default -> { }
        }
    }

    private static String name(XsltBlock declaration) {
        return declaration.attribute("name").map(Attr::value).orElse("").strip();
    }

    private void expression(XsltBlock block, String attribute, int at, XsltBlock scope) {
        block.attribute(attribute).filter(a -> !a.value().isBlank())
                .ifPresent(a -> value(block, quoted(a), at, scope));
    }

    private void test(XsltBlock block, int at, XsltBlock scope) {
        block.attribute("test").filter(a -> !a.value().isBlank()).ifPresent(a -> {
            String expression = quoted(a);
            char quote = expression.charAt(0);
            String test = quote + "boolean((" + expression.substring(1, expression.length() - 1) + "))" + quote;
            insert(at, block, Kind.TEST, scope, variable(test) + open() + " v=\"{$fxt-v}\"/>");
        });
    }

    /** The expressions of the builder. An error in one of them is reported instead of its value and hides no other. */
    private void steps(XsltBlock block, int at, XsltBlock scope) {
        if (steps == null || !steps.block().range().equals(block.range())) {
            return;
        }
        String prefix = tree.instruction("");
        for (int i = 0; i < steps.expressions().size(); i++) {
            String expression = '"' + steps.expressions().get(i).replace("&", "&amp;").replace("<", "&lt;")
                    .replace("\"", "&quot;").replaceAll("[\\r\\n\\t]", " ") + '"';
            add(at, block, new Probe(Kind.STEP, stepKey(i), scope.range().start()), '<' + prefix + "try>" + reported(expression)
                    + '<' + prefix + "catch xmlns:fxt-err=\"http://www.w3.org/2005/xqt-errors\">" + open()
                    + " e=\"{$fxt-err:description}\"/></" + prefix + "catch></" + prefix + "try>");
        }
    }

    private void value(XsltBlock block, String expression, int at, XsltBlock scope) {
        insert(at, block, Kind.VALUE, scope, reported(expression));
    }

    private String reported(String expression) {
        // a map, array or function has no text
        String text = "string-join(for $fxt-i in subsequence($fxt-v, 1, " + MAX_ITEMS + ") return"
                + " if ($fxt-i instance of map(*)) then '(map)' else if ($fxt-i instance of array(*)) then '(array)'"
                + " else if ($fxt-i instance of function(*)) then '(function)' else string($fxt-i), ' ')";
        return variable(expression) + open() + " n=\"{count($fxt-v)}\" v=\"{substring(" + text
                + ", 1, " + (MAX_VALUE_CHARS + 1) + ")}\"/>";
    }

    private void pass(XsltBlock scope, int at, boolean loop) {
        // in a function there is no context item, and none for sure in a template that is called
        insert(at, null, scope, Kind.PASS, scope, open() + (loop ? " i=\"{position()}\" l=\"{last()}\"" : "") + "/>");
    }

    private void insert(int at, XsltBlock block, Kind kind, XsltBlock scope, String content) {
        insert(at, block, block, kind, scope, content);
    }

    /** @param context the instruction whose namespaces the probe needs, or {@code null} inside of it */
    private void insert(int at, XsltBlock context, XsltBlock block, Kind kind, XsltBlock scope, String content) {
        int around = scope.range().start();
        if (steps == null || (kind == Kind.PASS ? this.around.contains(around) : around == innermost)) {
            add(at, context, new Probe(kind, block.range().start(), around), content);
        }
    }

    private void add(int at, XsltBlock context, Probe probe, String content) {
        int number = probes.size();
        probes.add(probe);
        String message = tree.instruction("message");
        insertions.computeIfAbsent(at, k -> new StringBuilder()).append('<').append(message)
                .append(context == null ? "" : context(context)).append('>')
                .append(content.replace("<fxt-probe:p", "<fxt-probe:p xmlns:fxt-probe=\"" + NAMESPACE + "\" b=\"" + number + '"'))
                .append("</").append(message).append('>');
    }

    private static String open() {
        return "<fxt-probe:p";
    }

    private String variable(String select) {
        return '<' + tree.instruction("variable") + " name=\"fxt-v\" select=" + select + "/>";
    }

    private String context(XsltBlock block) {
        StringBuilder sb = new StringBuilder();
        for (Attr a : block.attributes()) {
            if (a.name().startsWith("xmlns:") || CONTEXT.contains(a.name())) {
                sb.append(' ').append(a.name()).append('=').append(quoted(a));
            }
        }
        return sb.toString();
    }

    /** The attribute's value as written, with its quotes and references, on one line. */
    private String quoted(Attr a) {
        return a.quote() + a.valueRange().of(tree.text()).replaceAll("[\\r\\n\\t]", " ") + a.quote();
    }
}
