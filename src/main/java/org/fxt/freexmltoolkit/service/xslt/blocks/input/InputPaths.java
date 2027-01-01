package org.fxt.freexmltoolkit.service.xslt.blocks.input;

import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;

import org.fxt.freexmltoolkit.service.xslt.blocks.BlockKind;
import org.fxt.freexmltoolkit.service.xslt.blocks.XsltBlock;
import org.fxt.freexmltoolkit.service.xslt.blocks.XsltBlock.Attr;
import org.fxt.freexmltoolkit.service.xslt.blocks.XsltBlockTree;

/**
 * Connects the expressions of a stylesheet with the places of its input: which places it uses, and the path from a place in
 * the stylesheet to a place in the input. It follows paths, conditions and simple variables; where it cannot tell the
 * context (such as {@code key()}), a path starts at the root.
 */
public final class InputPaths {

    /** Attributes that hold an expression, or a pattern. */
    private static final Set<String> EXPRESSIONS = Set.of("select", "test", "group-by", "group-adjacent", "use", "value",
            "group-starting-with", "group-ending-with", "initial-value");

    private final XsltBlockTree tree;
    private final InputNode document;
    private final Set<InputNode> used = new HashSet<>();
    /** The context inside a block, by its start; no entry where it is not known. */
    private final Map<Integer, Set<InputNode>> inside = new HashMap<>();
    private final Map<String, Set<InputNode>> variables = new HashMap<>();
    private final Map<Integer, Map<String, String>> scopes = new HashMap<>();

    public InputPaths(XsltBlockTree tree, InputStructure input) {
        this.tree = tree;
        this.document = input.document();
        if (tree.root() != null) {
            visit(tree.root(), Set.of(document), Map.of());
        }
    }

    /** @return the places of the input an expression of the stylesheet leads to */
    public Set<InputNode> used() {
        return used;
    }

    // ----- the context ------------------------------------------------------------

    private void visit(XsltBlock block, Set<InputNode> context, Map<String, String> outer) {
        if (!block.isElement()) {
            return;
        }
        Map<String, String> scope = declare(outer, block);
        scopes.put(block.range().start(), scope);
        Set<InputNode> selected = null;
        for (Attr attribute : block.attributes()) {
            if (isExpression(block, attribute.name())) {
                Set<InputNode> around = attribute.name().startsWith("group-") && selected != null ? selected : context;
                Set<InputNode> result = new InputExpression(attribute.value(), around, scope, this).result();
                if (attribute.name().equals("select")) {
                    selected = result;
                }
            } else if (!isInstruction(block) || attribute.name().equals("name")) {
                templates(attribute.value()).forEach(e -> new InputExpression(e, context, scope, this).result());
            }
        }
        Set<InputNode> next = switch (block.kind()) {
            case TEMPLATE -> block.attribute("match").map(m -> matching(m.value(), scope)).orElse(null);
            case FUNCTION -> null;
            case LOOP, GROUP -> selected;
            case KEY -> block.attribute("match").map(m -> matching(m.value(), scope)).orElse(null);
            default -> context;
        };
        if (block.kind() == BlockKind.KEY) {
            block.attribute("use").ifPresent(use -> new InputExpression(use.value(), next, scope, this).result());
        }
        if ((block.kind() == BlockKind.VARIABLE || block.kind() == BlockKind.PARAM) && selected != null) {
            Set<InputNode> value = selected;
            block.attribute("name").ifPresent(n -> variables.put(n.value(), value));
        }
        if (next != null) {
            inside.put(block.range().start(), next);
        }
        block.children().forEach(child -> visit(child, next, scope));
    }

    private boolean isInstruction(XsltBlock block) {
        return tree.instruction(block.localName()).equals(block.name());
    }

    private boolean isExpression(XsltBlock block, String attribute) {
        return isInstruction(block) && EXPRESSIONS.contains(attribute) && block.kind() != BlockKind.KEY;
    }

    /** The expressions between braces. */
    private static List<String> templates(String value) {
        List<String> found = new java.util.ArrayList<>();
        int open = value.indexOf('{');
        while (open >= 0) {
            int close = value.indexOf('}', open);
            if (open + 1 < value.length() && value.charAt(open + 1) == '{' || close < 0) {
                open = value.indexOf('{', open + 2);
                continue;
            }
            found.add(value.substring(open + 1, close));
            open = value.indexOf('{', close);
        }
        return found;
    }

    /** A pattern matches anywhere in the input. */
    private Set<InputNode> matching(String pattern, Map<String, String> scope) {
        Set<InputNode> everywhere = new LinkedHashSet<>();
        collect(document, everywhere);
        return new InputExpression(pattern, everywhere, scope, this).result();
    }

    private static void collect(InputNode node, Set<InputNode> all) {
        all.add(node);
        node.children().forEach(child -> collect(child, all));
    }

    static Map<String, String> declare(Map<String, String> outer, XsltBlock block) {
        Map<String, String> scope = new HashMap<>(outer);
        for (Attr attribute : block.attributes()) {
            String name = attribute.name();
            if (name.startsWith("xmlns:")) {
                scope.put(name.substring(6), attribute.value());
            } else if (name.equals("xpath-default-namespace") || name.endsWith(":xpath-default-namespace")) {
                scope.put("", attribute.value());
            }
        }
        return scope;
    }

    // ----- for InputExpression ------------------------------------------------------

    InputNode document() {
        return document;
    }

    Set<InputNode> variable(String name) {
        return variables.get(name);
    }

    void use(Set<InputNode> nodes) {
        nodes.stream().filter(n -> n.parent() != null).forEach(used::add);
    }

    static Predicate<InputNode> named(String test, boolean attribute, Map<String, String> scope) {
        int colon = test.lastIndexOf(':');
        String local = test.substring(colon + 1);
        String prefix = colon < 0 ? "" : test.substring(0, colon);
        String namespace = attribute && colon < 0 ? "" : scope.getOrDefault(prefix, "");
        return node -> node.parent() != null && node.isAttribute() == attribute
                && (local.equals("*") || node.name().equals(local))
                && (prefix.equals("*") || colon < 0 && local.equals("*") || node.namespace().equals(namespace));
    }

    // ----- a path -------------------------------------------------------------------

    /** @return whether code in {@code container} has a context item; in a function it has none */
    public boolean hasContext(XsltBlock container) {
        List<XsltBlock> path = tree.path(container);
        for (int i = path.size() - 1; i >= 0; i--) {
            XsltBlock block = path.get(i);
            if (block.kind() == BlockKind.LOOP || block.kind() == BlockKind.GROUP) {
                return true;
            }
            if (block.kind() == BlockKind.FUNCTION) {
                return false;
            }
        }
        return true;
    }

    /** @return the context of code in {@code container}, when it is known */
    private Optional<Set<InputNode>> context(XsltBlock container) {
        List<XsltBlock> path = tree.path(container);
        if (path.isEmpty()) {
            return Optional.empty();
        }
        return Optional.ofNullable(inside.get(path.getLast().range().start())).filter(c -> !c.isEmpty());
    }

    /**
     * @param container the block the expression will be in
     * @return the path to {@code target}: relative to the context where that is known, else from the root
     */
    public String path(XsltBlock container, InputNode target) {
        return path(context(container).orElse(Set.of()), container, target);
    }

    /**
     * Finds what an expression leads to.
     *
     * @param container   the block the expression is in
     * @param expressions each one is evaluated from where the one before it leads, like a filter in the path it belongs to
     * @return the places of the input; empty when that cannot be told
     */
    public Set<InputNode> find(XsltBlock container, List<String> expressions) {
        Set<InputNode> nodes = context(container).orElse(null);
        for (String expression : expressions) {
            nodes = new InputExpression(expression, nodes, scope(container), this).result();
        }
        return nodes == null ? Set.of() : nodes;
    }

    /** @return the path to {@code target} from the nearest of some places, or from the root when it is not near one */
    public String path(Set<InputNode> places, XsltBlock container, InputNode target) {
        Map<String, String> scope = scope(container);
        InputNode from = null;
        for (InputNode node : places) {
            int common = common(node, target);
            if (from == null || common > common(from, target)) {
                from = node;
            }
        }
        List<InputNode> steps = target.path();
        if (from == null || from == document || common(from, target) < Math.min(2, from.path().size())) {
            // nothing but the root element in common: the way up would only be harder to read
            return steps.isEmpty() ? "/" : "/" + names(steps, scope);
        }
        int common = common(from, target);
        int up = from.path().size() - common;
        String way = "../".repeat(up) + names(steps.subList(common, steps.size()), scope);
        return way.isEmpty() ? "." : way.endsWith("/") ? way.substring(0, way.length() - 1) : way;
    }

    /** @return the path from a node to one below it */
    public String below(XsltBlock container, InputNode from, InputNode target) {
        List<InputNode> steps = target.path();
        return from == target ? "." : names(steps.subList(from.path().size(), steps.size()), scope(container));
    }

    /** @return the test for the node's name, for the pattern of a template */
    public String name(XsltBlock container, InputNode node) {
        return names(List.of(node), scope(container));
    }

    private Map<String, String> scope(XsltBlock container) {
        List<XsltBlock> path = tree.path(container);
        return path.isEmpty() ? Map.of() : scopes.getOrDefault(path.getLast().range().start(), Map.of());
    }

    private static int common(InputNode one, InputNode other) {
        List<InputNode> a = one.path();
        List<InputNode> b = other.path();
        int common = 0;
        while (common < a.size() && common < b.size() && a.get(common) == b.get(common)) {
            common++;
        }
        return common;
    }

    private static String names(List<InputNode> steps, Map<String, String> scope) {
        StringBuilder path = new StringBuilder();
        for (InputNode step : steps) {
            path.append(path.isEmpty() ? "" : "/").append(step.isAttribute() ? "@" : "");
            String plain = step.isAttribute() ? "" : scope.getOrDefault("", "");
            if (step.namespace().equals(plain)) {
                path.append(step.name());
            } else {
                String prefix = step.namespace().equals("http://www.w3.org/XML/1998/namespace") ? "xml"
                        : scope.entrySet().stream().filter(e -> !e.getKey().isEmpty() && !e.getValue().isEmpty()
                                && e.getValue().equals(step.namespace())).map(Map.Entry::getKey).sorted().findFirst().orElse("*");
                path.append(prefix).append(':').append(step.name());
            }
        }
        return path.toString();
    }
}
