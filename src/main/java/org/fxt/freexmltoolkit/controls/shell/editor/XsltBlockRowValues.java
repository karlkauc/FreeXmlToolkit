package org.fxt.freexmltoolkit.controls.shell.editor;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.fxt.freexmltoolkit.i18n.I18n;
import org.fxt.freexmltoolkit.service.xslt.blocks.BlockKind;
import org.fxt.freexmltoolkit.service.xslt.blocks.BlockRow;
import org.fxt.freexmltoolkit.service.xslt.blocks.InlinePart;
import org.fxt.freexmltoolkit.service.xslt.blocks.XsltBlock;
import org.fxt.freexmltoolkit.service.xslt.blocks.XsltBlockParser;
import org.fxt.freexmltoolkit.service.xslt.blocks.values.ExampleValues;
import org.fxt.freexmltoolkit.service.xslt.blocks.values.ExampleValues.Passes;
import org.fxt.freexmltoolkit.service.xslt.blocks.values.ExampleValues.Tally;
import org.fxt.freexmltoolkit.service.xslt.blocks.values.ExampleValues.Value;

/** The words for the example values of a block: what its row shows, and the warning when it selects nothing. */
final class XsltBlockRowValues {

    /**
     * What a row shows.
     *
     * @param text    the value in the pass looked at; may be empty
     * @param warning why the value deserves a look, or empty
     */
    record RowValue(String text, String warning) {
        static final RowValue NONE = new RowValue("", "");
    }

    /** The name at the end of a path, before its conditions. */
    private static final Pattern LAST_STEP = Pattern.compile("(?:^|[/:])(@?[\\p{L}_][\\p{L}\\d_.-]*)\\s*$");

    private XsltBlockRowValues() {
    }

    /**
     * @param source the text the row is from
     * @param found  finds a block of the row among the blocks of the values, which may be those of an earlier text
     */
    static RowValue of(BlockRow row, String source, ExampleValues values, Function<XsltBlock, Optional<XsltBlock>> found) {
        List<String> texts = new ArrayList<>();
        String warning = "";
        for (XsltBlock block : blocks(row)) {
            Optional<XsltBlock> known = found.apply(block);
            if (known.isPresent()) {
                String text = text(known.get(), values);
                if (!text.isEmpty()) {
                    texts.add(text);
                }
                if (warning.isEmpty()) {
                    warning = warning(known.get(), values);
                }
            }
        }
        String whole = texts.isEmpty() ? "" : wholeText(row, source, values, found);
        return new RowValue(whole.isEmpty() ? String.join(" · ", texts) : whole, warning);
    }

    /** @return text and values of an element together, as the output has them; empty when the row holds anything else */
    private static String wholeText(BlockRow row, String source, ExampleValues values, Function<XsltBlock, Optional<XsltBlock>> found) {
        if (row.block().kind() != BlockKind.ELEMENT) {
            return "";
        }
        Set<XsltBlock> used = new LinkedHashSet<>();
        StringBuilder text = new StringBuilder();
        if (!append(row.block(), source, values, found, used, text) || !used.equals(blocks(row))) {
            return "";
        }
        boolean anyValue = used.stream().map(found).flatMap(Optional::stream).map(values::value).flatMap(Optional::stream)
                .anyMatch(v -> !v.text().isBlank());
        return anyValue ? text.toString().strip().replaceAll("\\s+", " ") : "";
    }

    /** @return whether the element holds nothing but text, values and elements with these, all reached in this pass */
    private static boolean append(XsltBlock element, String source, ExampleValues values, Function<XsltBlock, Optional<XsltBlock>> found,
                                  Set<XsltBlock> used, StringBuilder text) {
        for (XsltBlock child : element.children()) {
            switch (child.kind()) {
                case TEXT -> {
                    String raw = (child.isElement() ? child.content() : child.range()).of(source);
                    if (child.isElement() || !raw.isBlank()) {
                        text.append(XsltBlockParser.decodeText(raw));
                    }
                }
                case VALUE -> {
                    Optional<Value> value = found.apply(child).flatMap(values::value);
                    if (value.isEmpty()) {
                        return false;
                    }
                    used.add(child);
                    text.append(value.get().text());
                }
                case ELEMENT -> {
                    if (!append(child, source, values, found, used, text)) {
                        return false;
                    }
                }
                case COMMENT -> { }
                default -> {
                    return false;
                }
            }
        }
        return true;
    }

    /** The blocks whose values the row shows: its own, or those of its parts. */
    static Set<XsltBlock> blocks(BlockRow row) {
        return switch (row.block().kind()) {
            case LOOP, GROUP, CONDITION, BRANCH, VARIABLE, PARAM -> Set.of(row.block());
            default -> {
                Set<XsltBlock> blocks = new LinkedHashSet<>();
                for (InlinePart part : row.parts()) {
                    BlockKind kind = part.block().kind();
                    if (kind == BlockKind.VALUE || kind == BlockKind.ATTRIBUTE || kind == BlockKind.APPLY
                            || kind == BlockKind.CHOICE && !row.folded()) {
                        blocks.add(part.block());
                    }
                }
                if (row.block().kind() == BlockKind.APPLY) {
                    blocks.add(row.block()); // without select there is no part
                }
                yield blocks;
            }
        };
    }

    /** @return the value of a block in the pass looked at; empty when it was not reached */
    static String text(XsltBlock block, ExampleValues values) {
        if (block.kind() == BlockKind.CHOICE) {
            return values.branch(block).map(branch -> branchText(branch, values)).orElse("");
        }
        return values.value(block).map(v -> text(block, v)).orElse("");
    }

    static String text(XsltBlock block, Value value) {
        return switch (block.kind()) {
            case LOOP, GROUP, APPLY -> I18n.t("XsltBlockView.values.times", value.items());
            case CONDITION, BRANCH -> I18n.t(value.items() > 0 ? "XsltBlockView.values.applies"
                    : "XsltBlockView.values.applies-not");
            default -> value.text().isBlank() ? I18n.t("XsltBlockView.values.empty")
                    : value.text().strip().replaceAll("\\s+", " ");
        };
    }

    /** What a case of a value table gives: its text or its value. */
    private static String branchText(XsltBlock branch, ExampleValues values) {
        if (branch.children().isEmpty()) {
            return I18n.t("XsltBlockView.values.empty");
        }
        XsltBlock content = branch.children().getFirst();
        return content.kind() == BlockKind.TEXT
                ? XsltBlockParser.decodeText((content.isElement() ? content.content() : content.range())
                        .of(values.tree().text())).strip().replaceAll("\\s+", " ")
                : text(content, values);
    }

    private static String warning(XsltBlock block, ExampleValues values) {
        boolean value = block.kind() == BlockKind.VALUE || block.kind() == BlockKind.ATTRIBUTE;
        boolean selects = value || block.kind() == BlockKind.LOOP || block.kind() == BlockKind.GROUP
                || block.kind() == BlockKind.APPLY && block.attribute("select").isPresent();
        Tally tally = values.tally(block).orElse(null);
        if (!selects || tally == null) {
            return "";
        }
        if (tally.noMatch() == tally.evaluated()) {
            return I18n.t("XsltBlockView.values.no-match");
        }
        return value && tally.empty() > 0 && tally.evaluated() > 1
                ? I18n.t("XsltBlockView.values.some-empty", tally.empty(), tally.evaluated()) : "";
    }

    /** @return the words of the stepper, such as {@code Position 1 of 5} */
    static String pass(Passes passes) {
        String name = I18n.t("XsltBlockView.values.pass");
        if (passes.loop().kind() == BlockKind.GROUP) {
            name = I18n.t("XsltBlockView.values.group");
        } else {
            String path = passes.loop().attribute("select").or(() -> passes.loop().attribute("match"))
                    .map(XsltBlock.Attr::value).orElse("");
            Matcher last = LAST_STEP.matcher(withoutConditions(path));
            if (last.find()) {
                name = last.group(1);
            }
        }
        return I18n.t("XsltBlockView.values.pass-of", name, passes.index() + 1, passes.size());
    }

    private static String withoutConditions(String path) {
        String before;
        String now = path;
        do {
            before = now;
            now = before.replaceAll("\\[[^\\[\\]]*]", "");
        } while (!now.equals(before));
        return now;
    }
}
