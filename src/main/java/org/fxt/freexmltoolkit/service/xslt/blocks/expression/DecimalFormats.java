package org.fxt.freexmltoolkit.service.xslt.blocks.expression;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

import org.fxt.freexmltoolkit.service.xslt.blocks.NewBlock;
import org.fxt.freexmltoolkit.service.xslt.blocks.XsltBlock;
import org.fxt.freexmltoolkit.service.xslt.blocks.XsltBlockEdits;
import org.fxt.freexmltoolkit.service.xslt.blocks.XsltBlockEdits.Edit;
import org.fxt.freexmltoolkit.service.xslt.blocks.XsltBlockTree;

/**
 * The decimal formats a stylesheet declares. A picture such as {@code '0,00'} only works with one that has the comma as its
 * decimal separator.
 */
public final class DecimalFormats {

    private static final String ELEMENT = "decimal-format";
    /** Attributes that give other characters of a picture a meaning of their own. */
    private static final Set<String> UNUSUAL = Set.of("digit", "zero-digit", "pattern-separator", "exponent-separator");

    /** @param name {@code null} for the format that is used without a name */
    public record Format(String name, char decimal, char grouping) {

        /** @return the last argument of {@code format-number()}, or {@code null} when none is needed */
        public String argument() {
            return name == null ? null : ExpressionWriter.literal(name);
        }

        private boolean hasCharacters(char otherDecimal, char otherGrouping) {
            return decimal == otherDecimal && grouping == otherGrouping;
        }
    }

    private final XsltBlockTree tree;
    private final List<XsltBlock> declarations;
    private final List<Format> declared = new ArrayList<>();
    private final List<String> names = new ArrayList<>();

    private DecimalFormats(XsltBlockTree tree) {
        this.tree = tree;
        declarations = tree.root() == null ? List.of() : tree.root().children();
        boolean unnamed = false;
        for (XsltBlock block : declarations) {
            if (!block.name().equals(tree.instruction(ELEMENT))) {
                continue;
            }
            String name = value(block, "name");
            unnamed |= name == null;
            names.add(name);
            String decimal = value(block, "decimal-separator");
            String grouping = value(block, "grouping-separator");
            if (block.attributes().stream().noneMatch(a -> UNUSUAL.contains(a.name()))) {
                declared.add(new Format(name, decimal == null || decimal.isEmpty() ? '.' : decimal.charAt(0),
                        grouping == null || grouping.isEmpty() ? ',' : grouping.charAt(0)));
            }
        }
        if (!unnamed) {
            declared.addFirst(new Format(null, '.', ','));
        }
    }

    public static DecimalFormats of(XsltBlockTree tree) {
        return new DecimalFormats(tree);
    }

    private static String value(XsltBlock block, String attribute) {
        return block.attribute(attribute).map(a -> a.value().strip()).orElse(null);
    }

    /**
     * @param argument the last argument of {@code format-number()} as it is written, or {@code null}
     * @return the declared format; empty when it is calculated, unknown here or has unusual characters
     */
    public Optional<Format> find(String argument) {
        return declared.stream().filter(f -> argument == null ? f.name() == null
                : f.name() != null && ExpressionReader.literalValue(argument).filter(f.name()::equals).isPresent()).findFirst();
    }

    /** @return a declared format with these characters, the one without a name first, or a new one with a free name */
    public Format with(char decimal, char grouping) {
        return Stream.concat(declared.stream().filter(f -> f.name() == null), declared.stream())
                .filter(f -> f.hasCharacters(decimal, grouping)).findFirst()
                .orElseGet(() -> new Format(freeName(decimal == ',' ? "de" : "en"), decimal, grouping));
    }

    private String freeName(String wanted) {
        String name = wanted;
        for (int i = 2; names.contains(name); i++) {
            name = wanted + "-" + i;
        }
        return name;
    }

    /** @return those of the formats that are not declared */
    public List<Format> missing(Collection<Format> formats) {
        return formats.stream().filter(f -> f.name() != null && !names.contains(f.name())).distinct().toList();
    }

    /**
     * Adds declarations to an edit, so that both are one step: behind the last declaration of their kind, else behind
     * {@code xsl:output}, else at the end of the stylesheet.
     *
     * @param edit an edit of the same tree; may be one that changes nothing
     */
    public Edit declare(Edit edit, List<Format> formats) {
        if (formats.isEmpty()) {
            return edit;
        }
        XsltBlock behind = null;
        for (String kind : List.of("output", ELEMENT)) {
            behind = declarations.stream().filter(b -> b.name().equals(tree.instruction(kind)))
                    .reduce((a, b) -> b).orElse(behind);
        }
        return XsltBlockEdits.withDeclarations(tree, edit, behind, formats.stream().map(DecimalFormats::declaration).toList());
    }

    private static NewBlock declaration(Format format) {
        return NewBlock.instruction(ELEMENT, java.util.Map.of()).with("name", format.name())
                .with("decimal-separator", String.valueOf(format.decimal()))
                .with("grouping-separator", String.valueOf(format.grouping()));
    }
}
