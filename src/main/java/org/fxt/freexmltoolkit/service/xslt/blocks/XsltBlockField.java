package org.fxt.freexmltoolkit.service.xslt.blocks;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

import org.fxt.freexmltoolkit.service.xslt.blocks.XsltBlockEdits.Edit;

/**
 * A piece of a {@link BlockRow} that can be edited in place: an expression, a name, a text or the source of a code block.
 *
 * @param block     the block an edit changes
 * @param attribute the attribute that holds the value; {@code null} for a name, a text or source
 * @param value     the value as it is meant, not escaped; for source without the indentation of the lines after the first
 */
public record XsltBlockField(XsltBlock block, Type type, String attribute, String value) {

    /** What the value is, which decides how it is checked and completed. */
    public enum Type {
        /** An XPath expression. */
        EXPRESSION,
        /** A match pattern. */
        PATTERN,
        /** Another attribute, such as a mode or a location. */
        VALUE,
        /** The name of an element, a variable or a template. */
        NAME,
        TEXT,
        /** XSLT source. */
        CODE
    }

    private static final List<String> EXPRESSIONS = List.of("select", "test", "use", "group-by", "group-adjacent");
    private static final List<String> PATTERNS = List.of("match", "group-starting-with", "group-ending-with");

    /** @return everything that can be edited in a row, from left to right */
    public static List<XsltBlockField> of(XsltBlockTree tree, BlockRow row) {
        List<XsltBlockField> fields = new ArrayList<>();
        for (XsltBlock block : row.chain()) {
            label(tree, block).ifPresent(fields::add);
        }
        for (InlinePart part : row.parts()) {
            of(tree, part).filter(field -> !fields.contains(field)).ifPresent(fields::add);
        }
        return List.copyOf(fields);
    }

    /** @return the field that Enter edits: the first expression, else the first field */
    public static Optional<XsltBlockField> main(XsltBlockTree tree, BlockRow row) {
        List<XsltBlockField> fields = of(tree, row);
        return fields.stream().filter(f -> f.type() == Type.EXPRESSION || f.type() == Type.TEXT).findFirst()
                .or(() -> fields.stream().findFirst());
    }

    /** @return what the words in front of a row name, if it can be changed there */
    public static Optional<XsltBlockField> label(XsltBlockTree tree, XsltBlock block) {
        return switch (block.kind()) {
            case ELEMENT -> Optional.of(new XsltBlockField(block, Type.NAME, null,
                    block.name().equals(tree.instruction("element")) ? value(block, "name") : block.name()));
            case VARIABLE, PARAM, ATTRIBUTE, KEY, FUNCTION -> Optional.of(name(block));
            case TEMPLATE -> block.attribute("name").isPresent() ? Optional.of(name(block)) : attribute(block, "match");
            case COMMENT -> Optional.of(new XsltBlockField(block, Type.TEXT, null, block.content().of(tree.text())));
            case CODE -> {
                String source = block.range().of(tree.text());
                yield Optional.of(new XsltBlockField(block, Type.CODE, null, shift(source, BlockSource.commonIndent(source), "")));
            }
            default -> Optional.empty();
        };
    }

    /** @return the field a part of a row shows; empty for words and for the subject of a value table */
    public static Optional<XsltBlockField> of(XsltBlockTree tree, InlinePart part) {
        XsltBlock block = part.block();
        return switch (part.kind()) {
            case TEXT -> Optional.of(new XsltBlockField(block, Type.TEXT, null,
                    XsltBlockParser.decodeText(block.content().of(tree.text()))));
            case ELEMENT -> label(tree, block);
            case SORT -> Optional.of(attribute(block, "select")
                    .orElseGet(() -> new XsltBlockField(block, Type.EXPRESSION, "select", ".")));
            case CASE -> attribute(block, "test");
            case FORMAT -> attribute(block, "select");
            case EXPRESSION, GROUP_KEY, LABEL -> block.kind() == BlockKind.CALL && part.text().equals(value(block, "name"))
                    ? Optional.of(name(block))
                    : block.attributes().stream().filter(a -> a.value().equals(part.text())).map(XsltBlock.Attr::name)
                            .findFirst().flatMap(name -> attribute(block, name));
        };
    }

    /** What an expression is for, which decides how it is built. */
    public enum Form {
        /** It gives a value. */
        VALUE,
        /** It holds or not. */
        CONDITION,
        /** It says what a loop, groups or templates work on. */
        SELECTION
    }

    /** @return what the expression is for; empty when it is none */
    public Optional<Form> form() {
        if (type != Type.EXPRESSION) {
            return Optional.empty();
        }
        return Optional.of(attribute.equals("test") ? Form.CONDITION : attribute.equals("select")
                && (block.kind() == BlockKind.LOOP || block.kind() == BlockKind.GROUP || block.kind() == BlockKind.APPLY)
                ? Form.SELECTION : Form.VALUE);
    }

    /** @return whether it is evaluated where its block stands; the value of a group or a key is not */
    public boolean isEvaluatedInPlace() {
        return "select".equals(attribute) || "test".equals(attribute);
    }

    /** @return why the value cannot be written, or empty. An expression with a mistake can. */
    public Optional<String> blocked(XsltBlockTree tree, String newValue) {
        return switch (type) {
            case NAME -> XsltBlockRules.rename(tree, block, newValue.strip());
            case TEXT, CODE -> XsltBlockRules.setText(tree, block, written(tree, newValue));
            default -> XsltBlockRules.setAttribute(tree, block, attribute, newValue);
        };
    }

    /** @param newValue one that is not {@link #blocked} */
    public Edit edit(XsltBlockTree tree, String newValue) {
        return switch (type) {
            case NAME -> XsltBlockEdits.rename(tree, block, newValue.strip());
            case TEXT, CODE -> XsltBlockEdits.setText(tree, block, written(tree, newValue));
            default -> XsltBlockEdits.setAttribute(tree, block, attribute, newValue);
        };
    }

    private String written(XsltBlockTree tree, String newValue) {
        return type == Type.CODE
                ? shift(newValue, "", BlockSource.commonIndent(block.range().of(tree.text()))) : newValue;
    }

    /** Replaces the indentation of the lines after the first; blank lines and line ends stay. */
    private static String shift(String source, String from, String to) {
        if (from.equals(to)) {
            return source;
        }
        List<String> lines = List.of(source.split("(?<=\n)", -1));
        return lines.getFirst() + lines.stream().skip(1)
                .map(line -> line.isBlank() || !line.startsWith(from) ? line : to + line.substring(from.length()))
                .collect(Collectors.joining());
    }

    private static XsltBlockField name(XsltBlock block) {
        return new XsltBlockField(block, Type.NAME, null, value(block, "name"));
    }

    private static Optional<XsltBlockField> attribute(XsltBlock block, String name) {
        Type type = EXPRESSIONS.contains(name) ? Type.EXPRESSION : PATTERNS.contains(name) ? Type.PATTERN : Type.VALUE;
        return block.attribute(name).map(a -> new XsltBlockField(block, type, name, a.value()));
    }

    private static String value(XsltBlock block, String attribute) {
        return block.attribute(attribute).map(XsltBlock.Attr::value).orElse("");
    }
}
