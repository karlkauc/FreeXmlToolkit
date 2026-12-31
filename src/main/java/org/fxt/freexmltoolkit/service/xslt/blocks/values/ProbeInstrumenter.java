package org.fxt.freexmltoolkit.service.xslt.blocks.values;

import java.util.ArrayList;
import java.util.HashMap;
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
        TEST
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

    private ProbeInstrumenter(XsltBlockTree tree) {
        this.tree = tree;
    }

    /** @param tree with a root */
    static Instrumented instrument(XsltBlockTree tree) {
        ProbeInstrumenter instrumenter = new ProbeInstrumenter(tree);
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
            if (child.name().startsWith(tree.instruction("")) && LEADING.contains(child.localName())) {
                at = child.range().end();
            }
        }
        boolean loop = scope.kind() == BlockKind.LOOP || scope.kind() == BlockKind.GROUP;
        pass(scope, at, loop);
        for (XsltBlock child : scope.children()) {
            if (child.kind() == BlockKind.PARAM) {
                value(child, "\"$" + name(child) + "\"", at, scope);
                content(child, scope);
            }
        }
        for (XsltBlock child : scope.children()) {
            if (child.kind() != BlockKind.PARAM) {
                visit(child, scope);
            }
        }
    }

    private void content(XsltBlock block, XsltBlock scope) {
        if (block.kind() != BlockKind.PARAM) { // the default of a parameter is evaluated before the pass begins
            block.children().forEach(child -> visit(child, scope));
        }
    }

    private void visit(XsltBlock block, XsltBlock scope) {
        int start = block.range().start();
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
                block.children().stream().filter(b -> b.kind() == BlockKind.BRANCH).forEach(b -> test(b, start, scope));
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
                        expression(argument, "select", start, scope);
                        argument.children().forEach(child -> visit(child, scope));
                    }
                }
            }
            case VARIABLE -> {
                content(block, scope);
                value(block, "\"$" + name(block) + "\"", block.range().end(), scope);
            }
            case ELEMENT, BRANCH, CONTAINER -> content(block, scope);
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

    private void value(XsltBlock block, String expression, int at, XsltBlock scope) {
        // a map, array or function has no text
        String text = "string-join(for $fxt-i in subsequence($fxt-v, 1, " + MAX_ITEMS + ") return"
                + " if ($fxt-i instance of map(*)) then '(map)' else if ($fxt-i instance of array(*)) then '(array)'"
                + " else if ($fxt-i instance of function(*)) then '(function)' else string($fxt-i), ' ')";
        insert(at, block, Kind.VALUE, scope, variable(expression) + open() + " n=\"{count($fxt-v)}\" v=\"{substring(" + text
                + ", 1, " + (MAX_VALUE_CHARS + 1) + ")}\"/>");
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
        int number = probes.size();
        probes.add(new Probe(kind, block.range().start(), scope.range().start()));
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
