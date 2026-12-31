package org.fxt.freexmltoolkit.service.xslt.blocks.input;

import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Follows the paths of an XPath expression or a pattern through the structure of the input. It is no parser: what it does not
 * know it passes over, so an expression with a mistake does no harm.
 */
final class InputExpression {

    private static final Set<String> UP = Set.of("ancestor", "ancestor-or-self");

    private final String text;
    /** {@code null} when the context is not known. */
    private final Set<InputNode> context;
    private final Map<String, String> scope;
    private final InputPaths paths;
    private int at;

    InputExpression(String text, Set<InputNode> context, Map<String, String> scope, InputPaths paths) {
        this.text = text;
        this.context = context;
        this.scope = scope;
        this.paths = paths;
    }

    /** @return the nodes the expression selects: one path or a union; {@code null} when that cannot be told */
    Set<InputNode> result() {
        Set<InputNode> all = new LinkedHashSet<>();
        boolean known = true;
        boolean expectPath = true;
        while (skipSpace()) {
            char c = text.charAt(at);
            if (c == '|' && !expectPath) {
                at++;
                expectPath = true;
            } else if (startsPath(c)) {
                Set<InputNode> nodes = path();
                known = known && nodes != null && expectPath;
                if (nodes != null) {
                    all.addAll(nodes);
                }
                expectPath = false;
            } else {
                known = false;
                other(c);
            }
        }
        return known && !expectPath ? all : null;
    }

    private boolean skipSpace() {
        while (at < text.length() && Character.isWhitespace(text.charAt(at))) {
            at++;
        }
        return at < text.length();
    }

    private static boolean startsPath(char c) {
        return c == '/' || c == '.' || c == '@' || c == '*' || c == '$' || isNameStart(c);
    }

    private static boolean isNameStart(char c) {
        return Character.isLetter(c) || c == '_';
    }

    private static boolean isName(char c) {
        return Character.isLetterOrDigit(c) || c == '_' || c == '-' || c == '.' || c == '·';
    }

    private void other(char c) {
        if (c == '"' || c == '\'') {
            int end = text.indexOf(c, at + 1);
            at = end < 0 ? text.length() : end + 1;
        } else if (c == '(' && text.startsWith("(:", at)) {
            int end = text.indexOf(":)", at + 2);
            at = end < 0 ? text.length() : end + 2;
        } else if (Character.isDigit(c)) {
            while (at < text.length() && isName(text.charAt(at))) {
                at++;
            }
        } else {
            at++;
        }
    }

    private Set<InputNode> path() {
        Set<InputNode> nodes = context;
        if (text.charAt(at) == '$') {
            at++;
            nodes = paths.variable(name());
            nodes = conditions(nodes);
            if (!nextStep()) {
                return nodes;
            }
            nodes = afterSlash(nodes);
        } else if (text.charAt(at) == '/') {
            nodes = Set.of(paths.document());
            if (text.startsWith("//", at)) {
                at += 2;
                nodes = withBelow(nodes);
            } else {
                at++;
                if (!skipSpace() || !startsPath(text.charAt(at))) {
                    return nodes;
                }
            }
        }
        while (skipSpace()) {
            nodes = step(nodes);
            if (nodes != null) {
                paths.use(nodes);
            }
            nodes = conditions(nodes);
            if (!nextStep()) {
                break;
            }
            nodes = afterSlash(nodes);
        }
        return nodes;
    }

    private boolean nextStep() {
        return skipSpace() && text.charAt(at) == '/';
    }

    private Set<InputNode> afterSlash(Set<InputNode> nodes) {
        boolean below = text.startsWith("//", at);
        at += below ? 2 : 1;
        return below ? withBelow(nodes) : nodes;
    }

    private Set<InputNode> step(Set<InputNode> nodes) {
        char c = text.charAt(at);
        if (c == '.') {
            boolean up = text.startsWith("..", at);
            at += up ? 2 : 1;
            return up ? parents(nodes) : nodes;
        }
        if (c == '@') {
            at++;
            return select(nodes, "attribute", test());
        }
        if (c != '*' && !isNameStart(c)) {
            at++;
            return null;
        }
        String name = test();
        if (text.startsWith("::", at)) {
            at += 2;
            String axisTest = skipSpace() ? test() : "";
            if (skipSpace() && text.charAt(at) == '(') {
                skipParentheses();
                axisTest = "*";
            }
            return select(nodes, name, axisTest);
        }
        if (skipSpace() && text.charAt(at) == '(') {
            return function(nodes, name);
        }
        return select(nodes, "child", name);
    }

    /** A name, perhaps with a prefix, or a wildcard; the colons of an axis are not part of it. */
    private String test() {
        int start = at;
        while (at < text.length()) {
            char c = text.charAt(at);
            boolean colon = c == ':' && !text.startsWith("::", at) && at + 1 < text.length() && at > start
                    && (isNameStart(text.charAt(at + 1)) || text.charAt(at + 1) == '*');
            if (!isName(c) && c != '*' && !colon) {
                break;
            }
            at++;
        }
        if (at == start) {
            at++;
        }
        return text.substring(start, Math.min(at, text.length()));
    }

    private String name() {
        int start = at;
        while (at < text.length() && (isName(text.charAt(at)) || text.charAt(at) == ':')) {
            at++;
        }
        return text.substring(start, at);
    }

    /** The arguments are followed; what the function gives is known only for a few. */
    private Set<InputNode> function(Set<InputNode> nodes, String name) {
        int start = at + 1;
        skipParentheses();
        String arguments = text.substring(start, Math.max(start, Math.min(at, text.length()) - 1));
        switch (name) {
            case "node", "text", "element" -> {
                return name.equals("text") ? nodes : select(nodes, "child", "*");
            }
            case "current", "current-group" -> {
                return context;
            }
            case "root", "document-node" -> {
                return Set.of(paths.document());
            }
            default -> {
                new InputExpression(arguments, nodes, scope, paths).result();
                return null;
            }
        }
    }

    private void skipParentheses() {
        int depth = 0;
        while (at < text.length()) {
            char c = text.charAt(at);
            if (c == '"' || c == '\'') {
                other(c);
                continue;
            }
            at++;
            if (c == '(' || c == '[') {
                depth++;
            } else if ((c == ')' || c == ']') && --depth == 0) {
                return;
            }
        }
    }

    private Set<InputNode> conditions(Set<InputNode> nodes) {
        while (skipSpace() && text.charAt(at) == '[') {
            int start = at + 1;
            skipParentheses();
            new InputExpression(text.substring(start, Math.max(start, Math.min(at, text.length()) - 1)), nodes, scope, paths)
                    .result();
        }
        return nodes;
    }

    private Set<InputNode> select(Set<InputNode> nodes, String axis, String test) {
        if (nodes == null) {
            return null;
        }
        Set<InputNode> found = new LinkedHashSet<>();
        Predicate<InputNode> named = InputPaths.named(test, axis.equals("attribute"), scope);
        for (InputNode node : nodes) {
            if (axis.equals("self") || axis.endsWith("-or-self")) {
                add(node, named, found);
            }
            if (axis.equals("child") || axis.equals("attribute")) {
                node.children().forEach(child -> add(child, named, found));
            } else if (axis.startsWith("descendant")) {
                withBelow(Set.of(node)).stream().filter(n -> n != node).forEach(n -> add(n, named, found));
            } else if (axis.equals("parent") && node.parent() != null) {
                add(node.parent(), named, found);
            } else if (UP.contains(axis)) {
                node.path().stream().filter(n -> n != node).forEach(n -> add(n, named, found));
            } else if (axis.endsWith("-sibling") && node.parent() != null) {
                node.parent().children().forEach(child -> add(child, named, found));
            }
        }
        return found;
    }

    private static void add(InputNode node, Predicate<InputNode> named, Set<InputNode> found) {
        if (named.test(node)) {
            found.add(node);
        }
    }

    private static Set<InputNode> parents(Set<InputNode> nodes) {
        if (nodes == null) {
            return null;
        }
        Set<InputNode> found = new LinkedHashSet<>();
        nodes.stream().filter(n -> n.parent() != null).forEach(n -> found.add(n.parent()));
        return found;
    }

    private static Set<InputNode> withBelow(Set<InputNode> nodes) {
        if (nodes == null) {
            return null;
        }
        Set<InputNode> all = new LinkedHashSet<>();
        nodes.forEach(node -> below(node, all));
        return all;
    }

    private static void below(InputNode node, Set<InputNode> all) {
        if (all.add(node)) {
            node.children().forEach(child -> below(child, all));
        }
    }
}
