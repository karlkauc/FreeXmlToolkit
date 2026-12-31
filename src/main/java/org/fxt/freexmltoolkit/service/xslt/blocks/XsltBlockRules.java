package org.fxt.freexmltoolkit.service.xslt.blocks;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.fxt.freexmltoolkit.i18n.I18n;
import org.fxt.freexmltoolkit.service.xslt.blocks.XsltBlock.Attr;
import org.fxt.freexmltoolkit.service.xslt.blocks.XsltBlockEdits.Place;

/**
 * What may stand where in a stylesheet. Every question is answered with the reason why not, in the user's language, or empty.
 * {@link XsltBlockEdits} asks the same questions and refuses a blocked edit.
 *
 * <p>Only problems of the edited blocks count: a stylesheet that breaks a rule elsewhere can still be edited.
 */
public final class XsltBlockRules {

    /** Declarations that are shown as code. */
    private static final Set<String> CODE_DECLARATIONS = Set.of("accumulator", "attribute-set", "character-map",
            "decimal-format", "global-context-item", "import", "import-schema", "include", "mode", "namespace-alias", "output",
            "preserve-space", "strip-space", "use-package", "expose");
    private static final Set<BlockKind> DECLARATIONS = Set.of(BlockKind.TEMPLATE, BlockKind.FUNCTION, BlockKind.KEY,
            BlockKind.STYLESHEET);
    private static final Pattern NAME = Pattern.compile("[\\p{L}_][\\p{L}\\p{N}\\p{M}_.\\u00B7-]*"
            + "(:[\\p{L}_][\\p{L}\\p{N}\\p{M}_.\\u00B7-]*)?");
    private static final Pattern PREFIX_IN_TEXT = Pattern.compile("([\\p{L}_][\\p{L}\\p{N}_.-]*):(?=[\\p{L}_*])");

    private final XsltBlockTree tree;

    private XsltBlockRules(XsltBlockTree tree) {
        this.tree = tree;
    }

    // ----- questions --------------------------------------------------------

    public static Optional<String> insert(XsltBlockTree tree, XsltBlock target, Place place, NewBlock block) {
        XsltBlockRules rules = new XsltBlockRules(tree);
        return rules.fragment(BlockSource.styleOf(tree), block, rules.scopeAt(target, place)).or(() ->
                rules.place(target, place, rules.parse(BlockSource.styleOf(tree), block), List.of()).reason());
    }

    public static Optional<String> move(XsltBlockTree tree, List<XsltBlock> blocks, XsltBlock target, Place place) {
        XsltBlockRules rules = new XsltBlockRules(tree);
        for (XsltBlock block : blocks) {
            if (tree.path(target).stream().anyMatch(b -> b.range().equals(block.range()))) {
                return reason("intoItself");
            }
        }
        return rules.leaving(blocks)
                .or(() -> rules.place(target, place, blocks, blocks).reason())
                .or(() -> rules.namespaces(blocks, rules.scopeAt(target, place)));
    }

    public static Optional<String> delete(XsltBlockTree tree, List<XsltBlock> blocks) {
        return new XsltBlockRules(tree).leaving(deleted(tree, blocks));
    }

    public static Optional<String> duplicate(XsltBlockTree tree, XsltBlock block) {
        // a copy with ranges of its own, so that both count
        XsltBlock copy = new XsltBlock(block.kind(), block.name(), block.range(), block.startTag(), block.content(),
                block.line(), block.attributes(), block.children());
        return new XsltBlockRules(tree).place(block, Place.AFTER, List.of(copy), List.of()).reason();
    }

    public static Optional<String> wrap(XsltBlockTree tree, List<XsltBlock> blocks, NewBlock wrapper) {
        XsltBlockRules rules = new XsltBlockRules(tree);
        XsltBlock parent = blocks.isEmpty() ? null : rules.parentOf(blocks.getFirst());
        if (parent == null) {
            return reason("root");
        }
        if (XsltBlockEdits.spans(tree, blocks).size() != 1) {
            return reason("notAdjacent");
        }
        if (wrapper.name() == null || wrapper.text() != null) {
            return reason("noWrapper", "xsl:text");
        }
        Optional<String> wrong = rules.fragment(BlockSource.styleOf(tree), wrapper, rules.scope(parent));
        if (wrong.isPresent()) {
            return wrong;
        }
        XsltBlock outer = rules.parse(BlockSource.styleOf(tree), wrapper).getFirst();
        List<XsltBlock> siblings = new ArrayList<>(parent.children());
        int index = siblings.indexOf(first(blocks));
        siblings.removeAll(blocks);
        siblings.add(index, outer);
        XsltBlock inner = outer;
        while (!inner.children().isEmpty()) {
            inner = inner.children().getFirst();
        }
        XsltBlock innermost = inner;
        return rules.violation(parent, siblings, List.of(outer)).or(() -> rules.violation(innermost, blocks, blocks));
    }

    public static Optional<String> unwrap(XsltBlockTree tree, XsltBlock block) {
        XsltBlockRules rules = new XsltBlockRules(tree);
        XsltBlock parent = rules.parentOf(block);
        if (parent == null) {
            return reason("root");
        }
        boolean wraps = switch (block.kind()) {
            case ELEMENT, LOOP, GROUP, CONDITION, CONTAINER, CHOICE, APPLY, CALL -> true;
            default -> false;
        };
        List<XsltBlock> content = unwrapped(tree, block);
        if (!wraps || content.isEmpty()) {
            return reason("noWrapper", block.name());
        }
        if (block.attributes().stream().anyMatch(a -> a.name().startsWith("xmlns"))) {
            return reason("declaresNamespace", block.name());
        }
        List<XsltBlock> siblings = new ArrayList<>(parent.children());
        int index = siblings.indexOf(block);
        siblings.remove(index);
        siblings.addAll(index, content);
        return rules.violation(parent, siblings, content);
    }

    /** @param name the new element name of a literal element, else the new value of {@code name} */
    public static Optional<String> rename(XsltBlockTree tree, XsltBlock block, String name) {
        XsltBlockRules rules = new XsltBlockRules(tree);
        boolean literal = rules.isLiteral(block);
        if (!literal && block.attribute("name").isEmpty()) {
            return reason("noName", block.name());
        }
        boolean computed = !literal && (block.kind() == BlockKind.ELEMENT || block.kind() == BlockKind.ATTRIBUTE);
        if (computed && name.contains("{")) {
            return Optional.empty();
        }
        if (!NAME.matcher(name).matches()) {
            return reason("badName", name);
        }
        Optional<String> undeclared = rules.undeclared(prefix(name), rules.scope(block));
        if (undeclared.isEmpty() && literal && "http://www.w3.org/1999/XSL/Transform"
                .equals(rules.scope(block).get(prefix(name)))) {
            return reason("instructionName", name);
        }
        return undeclared;
    }

    /** @param value {@code null} to remove the attribute */
    public static Optional<String> setAttribute(XsltBlockTree tree, XsltBlock block, String name, String value) {
        XsltBlockRules rules = new XsltBlockRules(tree);
        if (!block.isElement()) {
            return reason("noAttributes");
        }
        if (value == null) {
            return Optional.empty();
        }
        if (!NAME.matcher(name).matches()) {
            return reason("badName", name);
        }
        if (!name.startsWith("xmlns:")) {
            Optional<String> undeclared = rules.undeclared(prefix(name), rules.scope(block));
            if (undeclared.isPresent()) {
                return undeclared;
            }
        }
        if (name.equals("select") && !block.children().stream().allMatch(XsltBlockRules::isNeutral) && rules.selectReplacesContent(block)) {
            return reason("selectAndContent", block.name());
        }
        return characters(value);
    }

    /** @param text the text, the comment, or the new source of a code block */
    public static Optional<String> setText(XsltBlockTree tree, XsltBlock block, String text) {
        XsltBlockRules rules = new XsltBlockRules(tree);
        return switch (block.kind()) {
            case TEXT -> characters(text);
            case COMMENT -> text.contains("--") || text.endsWith("-") ? reason("commentDashes") : characters(text);
            case CODE -> {
                XsltBlock parent = rules.parentOf(block);
                if (parent == null || text.isBlank()) {
                    yield reason("noText", block.name());
                }
                NewBlock code = NewBlock.code(text);
                yield rules.fragment(BlockSource.styleOf(tree), code, rules.scope(parent)).or(() ->
                        rules.place(block, Place.AFTER, rules.parse(BlockSource.styleOf(tree), code), List.of(block)).reason());
            }
            default -> reason("noText", block.name());
        };
    }

    // ----- places -----------------------------------------------------------

    /**
     * Where blocks go.
     *
     * @param reason   why they must not
     * @param neighbor the block they are placed beside, or {@code null} for the only content of {@code parent}
     * @param after    whether they go behind the neighbour
     */
    record Placement(Optional<String> reason, XsltBlock parent, XsltBlock neighbor, boolean after) {
    }

    /** @param leaving blocks that will no longer be where they are */
    Placement place(XsltBlock target, Place place, List<XsltBlock> placed, List<XsltBlock> leaving) {
        XsltBlock parent = place == Place.INTO ? target : parentOf(target);
        if (parent == null) {
            return new Placement(reason("root"), null, null, false);
        }
        List<XsltBlock> siblings = new ArrayList<>(parent.children());
        int index;
        if (place == Place.INTO) {
            siblings.removeAll(leaving);
            index = indexInside(siblings, placed);
        } else {
            index = siblings.indexOf(target) + (place == Place.AFTER ? 1 : 0);
            index -= (int) siblings.subList(0, index).stream().filter(leaving::contains).count();
            siblings.removeAll(leaving);
        }
        XsltBlock neighbor = place != Place.INTO ? target
                : siblings.isEmpty() ? null : siblings.get(index > 0 ? index - 1 : 0);
        boolean after = place == Place.AFTER || place == Place.INTO && index > 0;
        siblings.addAll(index, placed);
        return new Placement(violation(parent, siblings, placed), parent, neighbor, after);
    }

    static Placement placement(XsltBlockTree tree, XsltBlock target, Place place, List<XsltBlock> placed,
                               List<XsltBlock> leaving) {
        return new XsltBlockRules(tree).place(target, place, placed, leaving);
    }

    /** Where a block dropped into another one belongs: parameters and sort keys first, the rest at the end. */
    private int indexInside(List<XsltBlock> siblings, List<XsltBlock> placed) {
        XsltBlock block = placed.getFirst();
        int rank = rank(block);
        int index = 0;
        if (block.kind() == BlockKind.ATTRIBUTE) {
            while (index < siblings.size() && (rank(siblings.get(index)) < rank || siblings.get(index).kind() == BlockKind.VARIABLE
                    || siblings.get(index).kind() == BlockKind.ATTRIBUTE)) {
                index++;
            }
            return index;
        }
        if (is(block, "param") && siblings.stream().anyMatch(b -> DECLARATIONS.contains(b.kind()))) {
            rank = CONTENT; // between declarations any place is right
        }
        for (int i = 0; i < siblings.size(); i++) {
            boolean neutral = isNeutral(siblings.get(i));
            if (!neutral && rank(siblings.get(i)) > rank) {
                break;
            }
            if (!neutral || rank == CONTENT) {
                index = i + 1;
            }
        }
        return index;
    }

    // ----- content model ----------------------------------------------------

    private static final int CONTENT = 5;

    /** The order inside a parent: a block never stands before one of a lower rank. */
    private int rank(XsltBlock block) {
        if (block.kind() == BlockKind.PARAM && is(block, "param")) {
            return 1;
        }
        if (block.kind() == BlockKind.PART) {
            return is(block, "sort") ? 3 : 8;
        }
        if (is(block, "context-item")) {
            return 0;
        }
        if (is(block, "on-completion")) {
            return 2;
        }
        return is(block, "otherwise") ? 6 : is(block, "catch") ? 7 : CONTENT;
    }

    private Optional<String> violation(XsltBlock parent, List<XsltBlock> children, List<XsltBlock> placed) {
        Set<XsltBlock> edited = Collections.newSetFromMap(new IdentityHashMap<>());
        edited.addAll(placed);
        for (XsltBlock block : placed) {
            Optional<String> wrong = misplaced(parent, block);
            if (wrong.isPresent()) {
                return wrong;
            }
        }
        boolean ordered = parent.kind() != BlockKind.STYLESHEET && parent.kind() != BlockKind.APPLY
                && parent.kind() != BlockKind.CALL;
        for (int i = 0; ordered && i < children.size(); i++) {
            XsltBlock before = children.get(i);
            for (int j = i + 1; j < children.size() && !isNeutral(before); j++) {
                XsltBlock after = children.get(j);
                if (isNeutral(after) || !edited.contains(before) && !edited.contains(after)) {
                    continue;
                }
                if (rank(before) > rank(after)) {
                    return rank(before) > CONTENT ? reason("last", before.name()) : reason("first", after.name());
                }
                if (after.kind() == BlockKind.ATTRIBUTE && writesContent(before)) {
                    return reason("attributeFirst");
                }
                if (is(before, "otherwise") && is(after, "otherwise")) {
                    return reason("oneOtherwise");
                }
            }
        }
        return Optional.empty();
    }

    /** Whether the parent takes such a block at all, wherever it stands. */
    private Optional<String> misplaced(XsltBlock parent, XsltBlock block) {
        if (parent.kind() == BlockKind.CODE) {
            return reason("code", parent.name());
        }
        if (parent.kind() == BlockKind.TEXT) {
            return block.kind() == BlockKind.TEXT && !block.isElement() && parent.isElement() ? Optional.empty()
                    : reason("noContent", parent.isElement() ? parent.name() : I18n.t("XsltBlockRules.text"));
        }
        if (!parent.isElement() || parent.kind() == BlockKind.VALUE) {
            return reason("noContent", parent.isElement() ? parent.name() : I18n.t("XsltBlockRules.text"));
        }
        if (block.kind() == BlockKind.COMMENT || block.name().equals(XsltBlock.PI_NAME)) {
            return Optional.empty();
        }
        if (parent.attribute("select").isPresent() && selectReplacesContent(parent)) {
            return reason("selectAndContent", parent.name());
        }
        boolean declaration = DECLARATIONS.contains(block.kind())
                || block.kind() == BlockKind.CODE && CODE_DECLARATIONS.stream().anyMatch(name -> is(block, name));
        if (parent.kind() == BlockKind.STYLESHEET) {
            boolean allowed = declaration && block.kind() != BlockKind.STYLESHEET || block.kind() == BlockKind.VARIABLE
                    || is(block, "param") || block.kind() == BlockKind.ELEMENT && isLiteral(block) && block.name().contains(":");
            return allowed ? Optional.empty() : reason("onlyDeclarations", block.isElement() ? block.name()
                    : I18n.t("XsltBlockRules.text"));
        }
        if (declaration) {
            return reason("onlyTopLevel", block.name());
        }
        if (parent.kind() == BlockKind.CHOICE != (block.kind() == BlockKind.BRANCH)) {
            return reason(parent.kind() == BlockKind.CHOICE ? "onlyBranches" : "onlyInChoose", block.name());
        }
        if (parent.kind() == BlockKind.CALL && !is(block, "with-param")
                || parent.kind() == BlockKind.APPLY && !is(block, "with-param") && !is(block, "sort")) {
            return reason("onlyParameters", parent.name());
        }
        return needsParent(parent, block);
    }

    private Optional<String> needsParent(XsltBlock parent, XsltBlock block) {
        boolean allowed = true;
        if (is(block, "with-param")) {
            allowed = parent.kind() == BlockKind.CALL || parent.kind() == BlockKind.APPLY;
        } else if (is(block, "sort")) {
            allowed = is(parent, "for-each") || parent.kind() == BlockKind.GROUP || parent.kind() == BlockKind.APPLY
                    || is(parent, "perform-sort");
        } else if (is(block, "param")) {
            allowed = parent.kind() == BlockKind.TEMPLATE || parent.kind() == BlockKind.FUNCTION || is(parent, "iterate");
        } else if (is(block, "context-item")) {
            allowed = parent.kind() == BlockKind.TEMPLATE;
        } else if (is(block, "on-completion")) {
            allowed = is(parent, "iterate");
        } else if (is(block, "catch")) {
            allowed = is(parent, "try");
        }
        return allowed ? Optional.empty() : reason("notHere", block.name(), parent.name());
    }

    /** Instructions that take their value from {@code select} or from their content, not from both. */
    private boolean selectReplacesContent(XsltBlock block) {
        return switch (block.kind()) {
            case VARIABLE, PARAM, ATTRIBUTE, VALUE, PART -> true;
            default -> is(block, "try") || is(block, "catch") || is(block, "map-entry") || is(block, "value-of")
                    || is(block, "sequence") || is(block, "copy-of");
        };
    }

    /** What surely writes something that is no attribute. {@code copy-of} and {@code sequence} may copy attributes. */
    private boolean writesContent(XsltBlock block) {
        return block.kind() == BlockKind.TEXT || block.kind() == BlockKind.ELEMENT || is(block, "value-of");
    }

    /** Why blocks cannot be taken away. */
    private Optional<String> leaving(List<XsltBlock> blocks) {
        for (XsltBlock block : blocks) {
            XsltBlock parent = parentOf(block);
            if (parent == null) {
                return reason("root");
            }
            if (is(block, "when") && parent.children().stream().noneMatch(b -> is(b, "when") && !blocks.contains(b))) {
                return reason("needsWhen");
            }
        }
        return Optional.empty();
    }

    // ----- new source -------------------------------------------------------

    /** Checks the source of a new block by itself: well-formed, known names, declared prefixes. */
    private Optional<String> fragment(BlockSource style, NewBlock block, Map<String, String> scope) {
        if (tree.xsltPrefix() == null) {
            return reason("noXslt");
        }
        Optional<String> name = names(block);
        if (name.isPresent()) {
            return name;
        }
        XsltBlockTree parsed = parsed(style.write(block, ""));
        if (parsed.error() != null) {
            return Optional.of(mistake(style.write(block, ""), parsed));
        }
        if (parsed.root().children().isEmpty()) {
            return reason("empty");
        }
        for (XsltBlock child : parsed.root().children()) {
            Optional<String> undeclared = undeclaredIn(child, scope);
            if (undeclared.isPresent()) {
                return undeclared;
            }
        }
        return Optional.empty();
    }

    private Optional<String> names(NewBlock block) {
        if (block.name() != null && !NAME.matcher(block.name()).matches()) {
            return reason("badName", block.name());
        }
        if (block.name() != null && !block.instruction() && prefix(block.name()).equals(tree.xsltPrefix())) {
            return reason("instructionName", block.name());
        }
        for (Map.Entry<String, String> attribute : block.attributes().entrySet()) {
            if (!NAME.matcher(attribute.getKey()).matches()) {
                return reason("badName", attribute.getKey());
            }
            Optional<String> value = characters(attribute.getValue());
            if (value.isPresent()) {
                return value;
            }
        }
        return Optional.ofNullable(block.text()).flatMap(XsltBlockRules::characters)
                .or(() -> block.children().stream().map(this::names).flatMap(Optional::stream).findFirst());
    }

    private Optional<String> undeclaredIn(XsltBlock block, Map<String, String> outer) {
        Map<String, String> scope = declare(outer, block);
        Optional<String> wrong = block.isElement() ? undeclared(prefix(block.name()), scope) : Optional.empty();
        for (Attr attribute : block.attributes()) {
            if (wrong.isEmpty() && !attribute.name().startsWith("xmlns")) {
                wrong = undeclared(prefix(attribute.name()), scope);
            }
        }
        return wrong.or(() -> block.children().stream().map(child -> undeclaredIn(child, scope))
                .flatMap(Optional::stream).findFirst());
    }

    /** @return the blocks of the new source; {@link #fragment} has to be asked first */
    private List<XsltBlock> parse(BlockSource style, NewBlock block) {
        return parsed(style.write(block, "")).root().children();
    }

    private XsltBlockTree parsed(String source) {
        return fragmentTree(tree, source);
    }

    /**
     * What is wrong with malformed source. An element left open or closed twice clashes with the element the source is
     * wrapped in for parsing, which the user does not know: the source is then read without its end, or without it.
     */
    private String mistake(String source, XsltBlockTree wrapped) {
        String text = wrapped.text();
        int open = text.indexOf('>') + 1;
        String name = "'" + text.substring(1, text.indexOf(' ')) + "'";
        return Stream.of(wrapped, XsltBlockParser.parse(text.substring(0, open) + source), XsltBlockParser.parse(source))
                .filter(tried -> tried.error() != null).map(tried -> tried.error().message())
                .filter(message -> !message.contains(name)).findFirst().orElse(wrapped.error().message());
    }

    /** @return a tree whose root holds the blocks of {@code source}, with the XSLT prefix of {@code tree} */
    static XsltBlockTree fragmentTree(XsltBlockTree tree, String source) {
        String prefix = tree.xsltPrefix().isEmpty() ? "xmlns" : "xmlns:" + tree.xsltPrefix();
        String name = tree.xsltPrefix().isEmpty() ? "template" : "fragment";
        return XsltBlockParser.parse("<" + name + " " + prefix + "=\"http://www.w3.org/1999/XSL/Transform\">" + source
                + "</" + name + ">");
    }

    // ----- namespaces -------------------------------------------------------

    /** Why blocks would mean something else with the namespaces of another place. */
    private Optional<String> namespaces(List<XsltBlock> blocks, Map<String, String> target) {
        for (XsltBlock block : blocks) {
            Map<String, String> source = scope(parentOf(block));
            if (source.equals(target)) {
                continue;
            }
            Set<String> used = new TreeSet<>();
            usedPrefixes(block, used);
            for (String prefix : used) {
                String uri = source.get(prefix);
                if (uri == null ? prefix.isEmpty() && target.containsKey(prefix) : !uri.equals(target.get(prefix))) {
                    return prefix.isEmpty() ? reason("otherDefaultNamespace") : reason("otherNamespace", prefix);
                }
            }
        }
        return Optional.empty();
    }

    private void usedPrefixes(XsltBlock block, Set<String> used) {
        if (block.isElement()) {
            used.add(prefix(block.name()));
        }
        for (Attr attribute : block.attributes()) {
            if (attribute.name().contains(":")) {
                used.add(prefix(attribute.name()));
            }
            Matcher matcher = PREFIX_IN_TEXT.matcher(attribute.value());
            while (matcher.find()) {
                used.add(matcher.group(1));
            }
        }
        if (block.kind() == BlockKind.CODE) {
            Matcher matcher = PREFIX_IN_TEXT.matcher(block.range().of(tree.text()));
            while (matcher.find()) {
                used.add(matcher.group(1));
            }
        }
        block.children().forEach(child -> usedPrefixes(child, used));
    }

    private Map<String, String> scopeAt(XsltBlock target, Place place) {
        XsltBlock parent = place == Place.INTO ? target : parentOf(target);
        return parent == null ? Map.of() : scope(parent);
    }

    /** @return the namespaces in scope of {@code block}, by prefix */
    private Map<String, String> scope(XsltBlock block) {
        Map<String, String> scope = new HashMap<>();
        for (XsltBlock step : tree.path(block)) {
            scope = declare(scope, step);
        }
        return scope;
    }

    private static Map<String, String> declare(Map<String, String> outer, XsltBlock block) {
        Map<String, String> scope = new HashMap<>(outer);
        for (Attr attribute : block.attributes()) {
            if (attribute.name().equals("xmlns")) {
                scope.put("", attribute.value());
            } else if (attribute.name().startsWith("xmlns:")) {
                scope.put(attribute.name().substring(6), attribute.value());
            }
        }
        return scope;
    }

    private Optional<String> undeclared(String prefix, Map<String, String> scope) {
        return prefix.isEmpty() || prefix.equals("xml") || scope.containsKey(prefix) ? Optional.empty()
                : reason("undeclaredPrefix", prefix);
    }

    // ----- helpers ----------------------------------------------------------

    /** @return what {@link XsltBlockEdits#unwrap} keeps: the content without the sort keys of a loop */
    static List<XsltBlock> unwrapped(XsltBlockTree tree, XsltBlock block) {
        return block.kind() == BlockKind.APPLY || block.kind() == BlockKind.CALL ? block.children()
                : block.children().stream().filter(b -> !b.name().equals(tree.instruction("sort"))).toList();
    }

    /** @return the blocks to delete: a {@code choose} in place of all its branches */
    static List<XsltBlock> deleted(XsltBlockTree tree, List<XsltBlock> blocks) {
        List<XsltBlock> deleted = new ArrayList<>(blocks);
        XsltBlockRules rules = new XsltBlockRules(tree);
        for (XsltBlock block : blocks) {
            XsltBlock parent = block.kind() == BlockKind.BRANCH ? rules.parentOf(block) : null;
            if (parent != null && !deleted.contains(parent) && parent.children().stream()
                    .allMatch(b -> b.kind() != BlockKind.BRANCH || blocks.contains(b))) {
                deleted.removeAll(parent.children());
                deleted.add(parent);
            }
        }
        return deleted;
    }

    private XsltBlock parentOf(XsltBlock block) {
        List<XsltBlock> path = tree.path(block);
        return path.size() < 2 ? null : path.get(path.size() - 2);
    }

    private static XsltBlock first(List<XsltBlock> blocks) {
        return blocks.stream().min(Comparator.comparingInt(b -> b.range().start())).orElseThrow();
    }

    private boolean is(XsltBlock block, String localName) {
        return block.isElement() && block.name().equals(tree.instruction(localName));
    }

    private boolean isLiteral(XsltBlock block) {
        return block.kind() == BlockKind.ELEMENT && !is(block, "element");
    }

    private static boolean isNeutral(XsltBlock block) {
        return block.kind() == BlockKind.COMMENT || block.name().equals(XsltBlock.PI_NAME);
    }

    private static String prefix(String name) {
        return name.contains(":") ? name.substring(0, name.indexOf(':')) : "";
    }

    /** Characters that XML cannot hold in any form. */
    private static Optional<String> characters(String text) {
        boolean valid = text.codePoints().allMatch(c -> c >= 0x20 && c != 0xFFFE && c != 0xFFFF && (c < 0xD800 || c > 0xDFFF)
                || c == '\t' || c == '\n' || c == '\r');
        return valid ? Optional.empty() : reason("badCharacter");
    }

    private static Optional<String> reason(String key, Object... args) {
        return Optional.of(args.length == 0 ? I18n.t("XsltBlockRules." + key) : I18n.t("XsltBlockRules." + key, args));
    }
}
