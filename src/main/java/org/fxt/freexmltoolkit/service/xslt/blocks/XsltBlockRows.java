package org.fxt.freexmltoolkit.service.xslt.blocks;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;

import org.fxt.freexmltoolkit.i18n.I18n;
import org.fxt.freexmltoolkit.service.xslt.blocks.InlinePart.Kind;

/**
 * Turns a template into the rows of the block view. The rules are in the section "Row rules" of
 * {@code docs/superpowers/specs/2026-12-31-xslt-graphic-editor-design.md}.
 */
public final class XsltBlockRows {

    /** A template with more rows opens folded. */
    static final int OPEN_ROWS = 80;
    /** Comments before blocks of so many levels are headings. */
    private static final int HEADING_LEVELS = 2;
    private static final int LONG_SUMMARY = 80;

    /** Elements that stand in a line of text, in HTML and XSL-FO. */
    private static final Set<String> INLINE = Set.of("a", "abbr", "b", "bdi", "bdo", "br", "cite", "code", "data", "del", "dfn",
            "em", "font", "i", "img", "ins", "kbd", "label", "mark", "q", "s", "samp", "small", "span", "strong", "sub",
            "sup", "time", "tt", "u", "var", "wbr", "fo:inline", "fo:basic-link", "fo:character", "fo:external-graphic",
            "fo:leader", "fo:page-number", "fo:page-number-citation");
    private static final Set<String> HEADERS = Set.of("th", "summary", "caption", "legend", "h1", "h2", "h3", "h4", "h5",
            "h6");
    private static final List<String> MAIN_ATTRIBUTES = List.of("select", "href", "key", "errors", "name");
    private static final List<String> GROUP_KEYS = List.of("group-by", "group-adjacent", "group-starting-with",
            "group-ending-with");

    private final XsltBlockTree tree;
    private final Predicate<XsltBlock> folded;
    private final List<BlockRow> rows = new ArrayList<>();
    private final List<OutlineEntry> outline = new ArrayList<>();

    private XsltBlockRows(XsltBlockTree tree, Predicate<XsltBlock> folded) {
        this.tree = tree;
        this.folded = folded;
    }

    /**
     * A heading of the outline.
     *
     * @param title the comment's text
     * @param block the block the comment stands before
     */
    public record OutlineEntry(String title, XsltBlock block) {
    }

    /** What a row shows, before folding: {@code below} are the blocks that get rows of their own. */
    private record Shape(List<XsltBlock> chain, String label, List<InlinePart> parts, List<XsltBlock> below) {
    }

    /**
     * @param template a template or function, or the root for the declarations
     * @param folded   whether a row, asked with {@link BlockRow#block()}, hides the rows below it
     */
    public static List<BlockRow> of(XsltBlockTree tree, XsltBlock template, Predicate<XsltBlock> folded) {
        XsltBlockRows builder = new XsltBlockRows(tree, folded);
        builder.addAll(template.children(), 0, List.of());
        return List.copyOf(builder.rows);
    }

    /** @return the headings: comments directly before a block of the first two levels */
    public static List<OutlineEntry> outline(XsltBlockTree tree, XsltBlock template) {
        XsltBlockRows builder = new XsltBlockRows(tree, block -> false);
        builder.addAll(template.children(), 0, List.of());
        return List.copyOf(builder.outline);
    }

    /**
     * @return the {@linkplain XsltBlockTree#indexPath paths} of the blocks that are folded when a template is opened: in a
     *         long one everything below the second level
     */
    public static Set<List<Integer>> initiallyFolded(XsltBlockTree tree, XsltBlock template) {
        List<BlockRow> all = of(tree, template, block -> false);
        Set<List<Integer>> paths = new HashSet<>();
        if (all.size() > OPEN_ROWS) {
            for (BlockRow row : all) {
                if (row.foldable() && row.depth() >= HEADING_LEVELS - 1) {
                    paths.add(tree.indexPath(row.block()));
                }
            }
        }
        return paths;
    }

    // ----- rows -------------------------------------------------------------

    private void addAll(List<XsltBlock> blocks, int depth, List<Integer> loops) {
        for (int i = 0; i < blocks.size(); i++) {
            XsltBlock block = blocks.get(i);
            XsltBlock next = i + 1 < blocks.size() ? blocks.get(i + 1) : null;
            if (block.kind() == BlockKind.COMMENT && depth < HEADING_LEVELS && next != null
                    && next.kind() != BlockKind.COMMENT) {
                Optional<String> title = heading(block);
                if (title.isPresent()) {
                    outline.add(new OutlineEntry(title.get(), next));
                    continue;
                }
            }
            if (isSort(block)) {
                continue; // in the row of the parent
            }
            if (block.kind() == BlockKind.CHOICE && valueTable(block).isEmpty()) {
                addAll(block.children(), depth, loops); // one row per branch
            } else {
                add(block, depth, loops);
            }
        }
    }

    private void add(XsltBlock block, int depth, List<Integer> loops) {
        Shape shape = shape(block);
        List<XsltBlock> below = shape.below().stream().filter(b -> !isSort(b)).toList();
        boolean isFolded = !below.isEmpty() && folded.test(block);
        List<InlinePart> parts = shape.parts();
        String summary = "";
        if (isFolded) {
            boolean onlyChoice = below.size() == 1 && below.getFirst().kind() == BlockKind.CHOICE;
            summary = summary(shape.chain().getLast(), below, onlyChoice);
            if (onlyChoice && parts.isEmpty()) {
                parts = firstTest(below.getFirst());
            }
        } else if (isTableRow(shape.chain().getLast()) && !below.isEmpty()) {
            summary = columns(below);
        }
        rows.add(new BlockRow(shape.chain(), depth, loops, shape.label(), parts, !below.isEmpty(), isFolded, summary));
        if (!below.isEmpty() && !isFolded) {
            List<Integer> inner = loops;
            if (block.kind() == BlockKind.LOOP || block.kind() == BlockKind.GROUP) {
                inner = new ArrayList<>(loops);
                inner.add(depth);
            }
            addAll(below, depth + 1, inner);
        }
    }

    private Shape shape(XsltBlock block) {
        List<InlinePart> parts = new ArrayList<>();
        List<XsltBlock> children = block.children();
        String label = switch (block.kind()) {
            case ELEMENT -> null;
            case TEMPLATE, FUNCTION -> {
                value(block, "mode").ifPresent(mode -> parts.add(new InlinePart(Kind.LABEL, mode, text("mode", mode), block)));
                yield value(block, "name").or(() -> value(block, "match")).orElse("");
            }
            case TEXT -> {
                parts.add(textPart(block));
                children = List.of();
                yield "";
            }
            case VALUE -> {
                addValue(block, parts);
                yield "";
            }
            case ATTRIBUTE -> value(block, "name").orElse("");
            case VARIABLE, PARAM -> "$" + value(block, "name").orElse("");
            case LOOP, GROUP -> {
                addExpression(block, "select", Kind.EXPRESSION, parts);
                GROUP_KEYS.forEach(key -> addExpression(block, key, Kind.GROUP_KEY, parts));
                addSorts(block, parts);
                yield text("forEach");
            }
            case CONDITION -> {
                addExpression(block, "test", Kind.EXPRESSION, parts);
                yield text("if");
            }
            case BRANCH -> {
                addExpression(block, "test", Kind.EXPRESSION, parts);
                yield branchLabel(block);
            }
            case CHOICE -> {
                parts.addAll(valueTable(block));
                children = List.of();
                yield "";
            }
            case APPLY, CALL -> {
                addCall(block, parts);
                yield callLabel(block);
            }
            case KEY -> {
                addExpression(block, "match", Kind.EXPRESSION, parts);
                addExpression(block, "use", Kind.GROUP_KEY, parts);
                yield value(block, "name").orElse("");
            }
            case CONTAINER, STYLESHEET -> {
                MAIN_ATTRIBUTES.stream().filter(name -> value(block, name).isPresent()).findFirst()
                        .ifPresent(name -> addExpression(block, name, Kind.EXPRESSION, parts));
                addSorts(block, parts);
                yield block.localName();
            }
            case PART -> {
                addExpression(block, "select", Kind.EXPRESSION, parts);
                yield text(block.localName().equals("on-empty") ? "onEmpty" : "onNonEmpty");
            }
            case COMMENT -> cut(collapse(block.content().of(tree.text())).strip());
            case CODE -> cut(block.range().of(tree.text()).lines().findFirst().orElse(""));
        };
        if (block.kind() == BlockKind.ELEMENT) {
            return elementShape(block);
        }
        if (block.kind() == BlockKind.VARIABLE || block.kind() == BlockKind.PARAM || block.kind() == BlockKind.ATTRIBUTE) {
            addExpression(block, "select", Kind.EXPRESSION, parts);
            children = takeInline(children, parts);
        }
        return new Shape(List.of(block), label, parts, children);
    }

    /** An element with the elements it only wraps, the text it starts with, and a single instruction inside it. */
    private Shape elementShape(XsltBlock block) {
        List<XsltBlock> chain = new ArrayList<>(List.of(block));
        while (isLiteral(chain.getLast()) && chain.getLast().children().size() == 1
                && isLiteral(chain.getLast().children().getFirst())) {
            chain.add(chain.getLast().children().getFirst());
        }
        String label = String.join(" › ", chain.stream().map(this::elementLabel).toList());
        List<InlinePart> parts = new ArrayList<>();
        List<XsltBlock> below = takeInline(chain.getLast().children(), parts);
        if (parts.isEmpty() && below.size() == 1) {
            XsltBlock only = below.getFirst();
            if (only.kind() == BlockKind.APPLY || only.kind() == BlockKind.CALL) {
                parts.add(new InlinePart(Kind.LABEL, callLabel(only), callLabel(only), only));
                addCall(only, parts);
                below = only.children();
            } else if (only.kind() == BlockKind.CHOICE && !valueTable(only).isEmpty()) {
                parts.addAll(valueTable(only));
                below = List.of();
            }
        }
        return new Shape(chain, label, parts, below);
    }

    /** Moves the text, values and inline elements at the start of {@code blocks} into {@code parts}; returns the rest. */
    private List<XsltBlock> takeInline(List<XsltBlock> blocks, List<InlinePart> parts) {
        int count = 0;
        while (count < blocks.size() && isInline(blocks.get(count))) {
            addInline(blocks.get(count), parts);
            count++;
        }
        if (!parts.isEmpty()) {
            trim(parts, 0, true);
            trim(parts, parts.size() - 1, false);
        }
        return blocks.subList(count, blocks.size());
    }

    private void addInline(XsltBlock block, List<InlinePart> parts) {
        switch (block.kind()) {
            case TEXT -> parts.add(textPart(block));
            case VALUE -> addValue(block, parts);
            default -> {
                if (block.children().isEmpty()) {
                    parts.add(new InlinePart(Kind.ELEMENT, block.name(), elementLabel(block), block));
                }
                block.children().forEach(child -> addInline(child, parts));
            }
        }
    }

    /** White space at the edge of the row is layout, unless {@code xsl:text} asks for it. */
    private static void trim(List<InlinePart> parts, int index, boolean leading) {
        InlinePart part = parts.get(index);
        if (part.kind() == Kind.TEXT && !part.block().isElement()) {
            String label = leading ? part.label().stripLeading() : part.label().stripTrailing();
            parts.set(index, new InlinePart(part.kind(), part.text(), label, part.block()));
        }
    }

    // ----- parts ------------------------------------------------------------

    private InlinePart textPart(XsltBlock block) {
        String raw = (block.isElement() ? block.content() : block.range()).of(tree.text());
        String decoded = XsltBlockParser.decodeText(raw);
        return new InlinePart(Kind.TEXT, decoded, collapse(decoded), block);
    }

    private static void addValue(XsltBlock block, List<InlinePart> parts) {
        String select = value(block, "select").orElse("");
        Optional<ExpressionText.Format> format = ExpressionText.format(select);
        parts.add(new InlinePart(Kind.EXPRESSION, select,
                ExpressionText.shorten(format.map(ExpressionText.Format::value).orElse(select)), block));
        format.ifPresent(f -> parts.add(new InlinePart(Kind.FORMAT, f.picture(), f.picture(), block)));
    }

    private static void addExpression(XsltBlock block, String attribute, Kind kind, List<InlinePart> parts) {
        value(block, attribute).ifPresent(expression ->
                parts.add(new InlinePart(kind, expression, ExpressionText.shorten(expression), block)));
    }

    private static void addSorts(XsltBlock block, List<InlinePart> parts) {
        for (XsltBlock child : block.children()) {
            if (isSort(child)) {
                String key = value(child, "select").orElse(".");
                parts.add(new InlinePart(Kind.SORT, key, ExpressionText.shorten(key), child));
            }
        }
    }

    private static void addCall(XsltBlock block, List<InlinePart> parts) {
        addExpression(block, block.kind() == BlockKind.CALL ? "name" : "select", Kind.EXPRESSION, parts);
        value(block, "mode").ifPresent(mode -> parts.add(new InlinePart(Kind.LABEL, mode, text("mode", mode), block)));
        addSorts(block, parts);
    }

    /**
     * @return the compared expression and one part per case, when every test compares the same expression with a literal and
     *         every branch gives a text or one value; else empty
     */
    private List<InlinePart> valueTable(XsltBlock choice) {
        List<InlinePart> parts = new ArrayList<>();
        String subject = null;
        for (XsltBlock branch : choice.children()) {
            if (branch.kind() != BlockKind.BRANCH || branch.children().size() > 1) {
                return List.of();
            }
            String literal = text("otherwise");
            Optional<String> test = value(branch, "test");
            if (test.isPresent()) {
                Optional<ExpressionText.Comparison> comparison = ExpressionText.comparison(test.get());
                if (comparison.isEmpty() || subject != null && !subject.equals(comparison.get().subject())) {
                    return List.of();
                }
                if (subject == null) {
                    subject = comparison.get().subject();
                    parts.add(new InlinePart(Kind.EXPRESSION, subject, ExpressionText.shorten(subject), choice));
                }
                literal = comparison.get().literal();
            }
            String result = "";
            if (!branch.children().isEmpty()) {
                XsltBlock content = branch.children().getFirst();
                if (content.kind() == BlockKind.TEXT) {
                    result = textPart(content).label().strip();
                } else if (content.kind() == BlockKind.VALUE) {
                    result = ExpressionText.shorten(value(content, "select").orElse(""));
                } else {
                    return List.of();
                }
            }
            parts.add(new InlinePart(Kind.CASE, literal, literal + ": " + result, branch));
        }
        return subject == null ? List.of() : parts;
    }

    private static List<InlinePart> firstTest(XsltBlock choice) {
        List<InlinePart> parts = new ArrayList<>();
        choice.children().stream().filter(b -> b.kind() == BlockKind.BRANCH).findFirst()
                .ifPresent(branch -> addExpression(branch, "test", Kind.EXPRESSION, parts));
        return parts;
    }

    // ----- labels -----------------------------------------------------------

    /** The name with id and first class, as in CSS; computed ones ({@code id="{…}"}) say nothing before a run. */
    private String elementLabel(XsltBlock block) {
        if (!isLiteral(block)) {
            return value(block, "name").orElse(block.name());
        }
        StringBuilder label = new StringBuilder(block.name());
        value(block, "id").map(String::strip).filter(id -> !id.isEmpty() && !id.contains("{"))
                .ifPresent(id -> label.append('#').append(id));
        value(block, "class").map(c -> c.strip().split("\\s+")[0]).filter(c -> !c.isEmpty() && !c.contains("{"))
                .ifPresent(c -> label.append('.').append(c));
        return label.toString();
    }

    private String branchLabel(XsltBlock branch) {
        if (branch.localName().equals("otherwise")) {
            return text("otherwise");
        }
        List<XsltBlock> path = tree.path(branch);
        boolean first = path.size() < 2 || path.get(path.size() - 2).children().stream()
                .filter(b -> b.kind() == BlockKind.BRANCH).findFirst().filter(b -> b.range().equals(branch.range()))
                .isPresent();
        return text(first ? "if" : "elseIf");
    }

    private static String callLabel(XsltBlock block) {
        return text(block.kind() == BlockKind.CALL ? "callTemplate" : "applyTemplates");
    }

    private Optional<String> heading(XsltBlock comment) {
        String title = collapse(comment.content().of(tree.text())).replaceAll("[=*_#~-]{3,}", "").strip();
        return title.isEmpty() || title.startsWith("<") ? Optional.empty() : Optional.of(cut(title));
    }

    /** Header texts of the hidden rows, and the number of hidden elements unless the headers are all there is. */
    private String summary(XsltBlock parent, List<XsltBlock> below, boolean onlyChoice) {
        List<String> headers = below.stream().filter(b -> isLiteral(b) && HEADERS.contains(lower(b)))
                .map(this::plainText).filter(s -> !s.isEmpty()).toList();
        long elements = below.stream().filter(XsltBlock::isElement).count();
        String texts = cut(String.join(", ", headers));
        if (!headers.isEmpty() && headers.size() == elements) {
            return texts;
        }
        String amount = isTableRow(parent) ? columns(below) : count("element", below.stream()
                .mapToInt(XsltBlockRows::elements).sum());
        String lead = onlyChoice ? text("ifOtherwise") : texts;
        return lead.isEmpty() ? amount : lead + ", " + amount;
    }

    private static String columns(List<XsltBlock> below) {
        return count("column", (int) below.stream().filter(b -> lower(b).equals("td") || lower(b).equals("th")).count());
    }

    private static String count(String what, int count) {
        return count == 1 ? text("one" + Character.toUpperCase(what.charAt(0)) + what.substring(1)) : text(what + "s", count);
    }

    private static int elements(XsltBlock block) {
        return (block.isElement() ? 1 : 0) + block.children().stream().mapToInt(XsltBlockRows::elements).sum();
    }

    /** The literal text directly in an element and its inline elements. */
    private String plainText(XsltBlock block) {
        List<InlinePart> parts = new ArrayList<>();
        takeInline(block.children(), parts);
        return String.join("", parts.stream().filter(p -> p.kind() == Kind.TEXT).map(InlinePart::label).toList())
                .replaceFirst("[\\s:\u2013\u2014-]+$", "").strip(); // "Portfolio — " before a value
    }

    // ----- tests ------------------------------------------------------------

    private boolean isInline(XsltBlock block) {
        return switch (block.kind()) {
            case TEXT, VALUE -> true;
            case ELEMENT -> isLiteral(block) && INLINE.contains(lower(block))
                    && block.children().stream().allMatch(this::isInline);
            default -> false;
        };
    }

    /** A literal result element, not {@code xsl:element}. */
    private boolean isLiteral(XsltBlock block) {
        return block.kind() == BlockKind.ELEMENT && !block.name().equals(tree.instruction("element"));
    }

    private static boolean isSort(XsltBlock block) {
        return block.kind() == BlockKind.PART && block.localName().equals("sort");
    }

    private static boolean isTableRow(XsltBlock block) {
        return lower(block).equals("tr");
    }

    private static String lower(XsltBlock block) {
        return block.name().toLowerCase(Locale.ROOT);
    }

    private static Optional<String> value(XsltBlock block, String attribute) {
        return block.attribute(attribute).map(XsltBlock.Attr::value);
    }

    private static String collapse(String text) {
        return text.replaceAll("[ \\t\\r\\n]+", " ");
    }

    private static String cut(String text) {
        return text.length() <= LONG_SUMMARY ? text : text.substring(0, LONG_SUMMARY - 1).stripTrailing() + "…";
    }

    private static String text(String key, Object... args) {
        return args.length == 0 ? I18n.t("XsltBlockRows." + key) : I18n.t("XsltBlockRows." + key, args);
    }
}
