package org.fxt.freexmltoolkit.service.xslt.blocks.expression;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.fxt.freexmltoolkit.service.xslt.blocks.BlockKind;
import org.fxt.freexmltoolkit.service.xslt.blocks.XsltBlock;
import org.fxt.freexmltoolkit.service.xslt.blocks.XsltBlockTree;

/**
 * What an expression can use at the place of a block, as far as the stylesheet itself says it: included files are not read.
 *
 * @param variables    the names of variables and parameters, the nearest first
 * @param keys         the names of the declared keys
 * @param functions    the functions of the stylesheet
 * @param schemaPrefix the prefix of the schema types, usually {@code xs}, or {@code null} when none is declared
 * @param version1     whether the stylesheet says {@code version="1.0"}
 */
public record ExpressionScope(List<String> variables, List<String> keys, List<Function> functions, String schemaPrefix,
                              boolean version1) {

    private static final String SCHEMA = "http://www.w3.org/2001/XMLSchema";

    /** @param parameters the names of its parameters */
    public record Function(String name, List<String> parameters) {
        public Function {
            parameters = List.copyOf(parameters);
        }
    }

    public ExpressionScope {
        variables = List.copyOf(variables);
        keys = List.copyOf(keys);
        functions = List.copyOf(functions);
    }

    /** @param block a block of the tree, whose own name is not visible to its expression */
    public static ExpressionScope of(XsltBlockTree tree, XsltBlock block) {
        List<XsltBlock> path = tree.path(block);
        Set<String> variables = new LinkedHashSet<>();
        String prefix = null;
        for (int i = path.size() - 1; i > 0; i--) {
            XsltBlock inner = path.get(i);
            List<XsltBlock> siblings = path.get(i - 1).children();
            // those at the top are visible everywhere, others only behind their declaration
            List<XsltBlock> before = i == 1 ? siblings.stream().filter(b -> !b.equals(block)).toList()
                    : siblings.subList(0, siblings.indexOf(inner));
            before.reversed().stream().filter(b -> isVariable(tree, b)).map(ExpressionScope::name)
                    .flatMap(Optional::stream).forEach(variables::add);
        }
        for (XsltBlock outer : path) {
            prefix = outer.attributes().stream().filter(a -> a.name().startsWith("xmlns:") && a.value().equals(SCHEMA))
                    .map(a -> a.name().substring(6)).findFirst().orElse(prefix);
        }
        List<XsltBlock> declarations = tree.root() == null ? List.of() : tree.root().children();
        List<Function> functions = new ArrayList<>();
        declarations.stream().filter(b -> b.kind() == BlockKind.FUNCTION).forEach(f -> name(f).ifPresent(n -> functions.add(
                new Function(n, f.children().stream().filter(c -> c.kind() == BlockKind.PARAM)
                        .map(c -> name(c).orElse("")).toList()))));
        return new ExpressionScope(List.copyOf(variables),
                declarations.stream().filter(b -> b.kind() == BlockKind.KEY).map(ExpressionScope::name)
                        .flatMap(Optional::stream).distinct().toList(),
                functions, prefix, tree.root() != null && tree.root().attribute("version")
                        .filter(v -> v.value().strip().equals("1.0")).isPresent());
    }

    private static boolean isVariable(XsltBlockTree tree, XsltBlock block) {
        return block.kind() == BlockKind.VARIABLE
                || block.kind() == BlockKind.PARAM && !block.name().equals(tree.instruction("with-param"));
    }

    private static Optional<String> name(XsltBlock block) {
        return block.attribute("name").map(a -> a.value().strip()).filter(n -> !n.isEmpty());
    }
}
