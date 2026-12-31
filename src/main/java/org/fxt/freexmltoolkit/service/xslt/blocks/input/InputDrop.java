package org.fxt.freexmltoolkit.service.xslt.blocks.input;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.fxt.freexmltoolkit.service.xslt.blocks.BlockKind;
import org.fxt.freexmltoolkit.service.xslt.blocks.NewBlock;
import org.fxt.freexmltoolkit.service.xslt.blocks.XsltBlock;
import org.fxt.freexmltoolkit.service.xslt.blocks.XsltBlockEdits;
import org.fxt.freexmltoolkit.service.xslt.blocks.XsltBlockEdits.Place;
import org.fxt.freexmltoolkit.service.xslt.blocks.XsltBlockRules;
import org.fxt.freexmltoolkit.service.xslt.blocks.XsltBlockTree;

/** What a node of the input becomes when it is dropped on a place of the stylesheet. */
public final class InputDrop {

    /** What it can become. */
    public enum Choice {
        VALUE, LOOP, TEMPLATE, GROUP, COUNT
    }

    /** What stands around the values of a row. */
    public enum Row {
        TABLE("tr", "td"), LIST("li", null), PLAIN("p", null);

        private final String row;
        private final String cell;

        Row(String row, String cell) {
            this.row = row;
            this.cell = cell;
        }
    }

    /** Columns offered at most. */
    private static final int MAX_COLUMNS = 12;
    private static final int CHECKED_COLUMNS = 4;

    private final XsltBlockTree tree;
    private final InputPaths paths;
    private final InputNode node;
    private final XsltBlock target;
    private final Place place;
    private final XsltBlock container;

    /** @param target the block the place is seen from */
    public InputDrop(XsltBlockTree tree, InputPaths paths, InputNode node, XsltBlock target, Place place) {
        this.tree = tree;
        this.paths = paths;
        this.node = node;
        this.target = target;
        this.place = place;
        List<XsltBlock> path = tree.path(target);
        this.container = place == Place.INTO || path.size() < 2 ? target : path.get(path.size() - 2);
    }

    /** @return the blocks the drop belongs to; for others it does not fit */
    public XsltBlockTree tree() {
        return tree;
    }

    public InputNode node() {
        return node;
    }

    /** @return the block the node was dropped in */
    public XsltBlock container() {
        return container;
    }

    /** @return whether the place has a context item to start a path from */
    public boolean hasContext() {
        return isTopLevel() || paths.hasContext(container);
    }

    private boolean isTopLevel() {
        return container.kind() == BlockKind.STYLESHEET;
    }

    /** @return the likeliest choice first */
    public List<Choice> choices() {
        if (isTopLevel()) {
            return node.isAttribute() ? List.of() : List.of(Choice.TEMPLATE);
        }
        List<Choice> choices = new ArrayList<>();
        if (node.isLeaf() && !node.repeats()) {
            choices.add(Choice.VALUE);
        }
        if (!node.isAttribute()) {
            choices.add(Choice.LOOP);
            choices.add(Choice.TEMPLATE);
            if (node.count() > 1 && groupBy().isPresent()) {
                choices.add(Choice.GROUP);
            }
        }
        if (node.isLeaf() && node.repeats()) {
            choices.add(Choice.VALUE);
        }
        choices.add(Choice.COUNT);
        return choices;
    }

    /** @return the row the place asks for: a table row in a table, an item in a list, else a paragraph */
    public Row row() {
        for (XsltBlock block : tree.path(container).reversed()) {
            switch (block.localName() == null ? "" : block.localName().toLowerCase(Locale.ROOT)) {
                case "table", "tbody", "thead", "tfoot" -> {
                    return Row.TABLE;
                }
                case "ul", "ol" -> {
                    return Row.LIST;
                }
                default -> {
                    if (block.kind() == BlockKind.ELEMENT) {
                        return Row.PLAIN;
                    }
                }
            }
        }
        return Row.PLAIN;
    }

    // ----- columns ------------------------------------------------------------------

    /** @return the values of the node that can become columns: its leaves, also those of children that do not repeat */
    public List<InputNode> columns() {
        List<InputNode> columns = new ArrayList<>();
        leaves(node, columns, 0);
        return columns.size() > MAX_COLUMNS ? columns.subList(0, MAX_COLUMNS) : columns;
    }

    private static void leaves(InputNode from, List<InputNode> found, int depth) {
        for (InputNode child : from.children()) {
            if (child.isAttribute() && depth > 0 || child.repeats()) {
                continue;
            }
            if (child.isLeaf()) {
                found.add(child);
            } else if (depth < 2) {
                leaves(child, found, depth + 1);
            }
        }
    }

    /** @return the columns chosen at first: those that have a value */
    public List<InputNode> suggestedColumns() {
        List<InputNode> all = columns();
        List<InputNode> filled = all.stream().filter(c -> !c.isAttribute() && !c.firstValue().isEmpty()).toList();
        List<InputNode> best = filled.isEmpty() ? all : filled;
        return best.subList(0, Math.min(CHECKED_COLUMNS, best.size()));
    }

    /** @return the name of a column: with the element around it where the last name alone is not unique */
    public String columnName(InputNode column) {
        String own = (column.isAttribute() ? "@" : "") + column.name();
        boolean unique = columns().stream().filter(c -> c.name().equals(column.name())).count() == 1;
        return unique || column.parent() == node ? own : column.parent().name() + "/" + own;
    }

    /** @return the value to group by: one that most nodes have, no number, with few different values but more than one */
    public Optional<InputNode> groupBy() {
        List<InputNode> candidates = columns();
        return candidates.stream()
                .filter(c -> c.differentValues() > 1 && c.differentValues() < c.count() && c.count() * 2 >= node.count())
                .min(Comparator.comparing(InputNode::isNumeric).thenComparingInt(InputNode::differentValues))
                .or(() -> candidates.stream().min(Comparator.comparing(InputNode::count).reversed()
                        .thenComparing(InputNode::isNumeric).thenComparingInt(InputNode::differentValues)));
    }

    // ----- the edit -----------------------------------------------------------------

    /** @return the blocks at the place of the drop; for {@link Choice#TEMPLATE} the call of the template */
    public NewBlock block(Choice choice, Collection<InputNode> columns) {
        String path = paths.path(container, node);
        return switch (choice) {
            case VALUE -> NewBlock.value(path);
            case COUNT -> NewBlock.value("count(" + path + ")");
            case LOOP -> NewBlock.loop(path, rowOf(columns));
            case TEMPLATE -> isTopLevel() ? template(columns) : NewBlock.applyTemplates(path);
            case GROUP -> {
                Map<String, String> attributes = new LinkedHashMap<>();
                attributes.put("select", path);
                attributes.put("group-by", paths.below(container, node, groupBy().orElseThrow()));
                yield NewBlock.instruction("for-each-group", attributes,
                        rowWith(List.of(NewBlock.value("current-grouping-key()"), NewBlock.value("count(current-group())"))));
            }
        };
    }

    private NewBlock template(Collection<InputNode> columns) {
        return NewBlock.template(paths.name(tree.root(), node), rowOf(columns));
    }

    private NewBlock rowOf(Collection<InputNode> columns) {
        List<NewBlock> values = columns.stream().map(c -> NewBlock.value(paths.below(container, node, c))).toList();
        return rowWith(values.isEmpty() ? List.of(NewBlock.value(".")) : values);
    }

    private NewBlock rowWith(List<NewBlock> values) {
        Row row = row();
        List<NewBlock> cells = new ArrayList<>();
        for (NewBlock value : values) {
            if (row.cell != null) {
                cells.add(NewBlock.element(row.cell, value));
            } else {
                if (!cells.isEmpty()) {
                    cells.add(NewBlock.text(" "));
                }
                cells.add(value);
            }
        }
        return NewBlock.element(row.row, cells.toArray(NewBlock[]::new));
    }

    /** @return whether a template for the node's name exists, which {@link Choice#TEMPLATE} then uses */
    public boolean templateExists() {
        String name = paths.name(tree.root(), node);
        return tree.root().children().stream().filter(b -> b.kind() == BlockKind.TEMPLATE && b.attribute("mode").isEmpty())
                .flatMap(b -> b.attribute("match").stream()).flatMap(m -> java.util.Arrays.stream(m.value().split("\\|")))
                .map(String::strip).anyMatch(m -> m.equals(name) || Set.of(m.split("/")).contains(name) && m.endsWith("/" + name));
    }

    /** @return why nothing can be put here, or empty */
    public Optional<String> blocked() {
        List<Choice> choices = choices();
        return choices.isEmpty() ? Optional.of("") : blocked(choices.getFirst(), List.of());
    }

    public Optional<String> blocked(Choice choice, Collection<InputNode> columns) {
        return XsltBlockRules.insert(tree, target, place, block(choice, columns));
    }

    /** @return the edit; for {@link Choice#TEMPLATE} the call and the new template in one step */
    public XsltBlockEdits.Edit edit(Choice choice, Collection<InputNode> columns) {
        NewBlock block = block(choice, columns);
        if (choice != Choice.TEMPLATE || isTopLevel() || templateExists()) {
            return XsltBlockEdits.insert(tree, target, place, block);
        }
        return XsltBlockEdits.insertBoth(tree, target, place, block, template(columns));
    }
}
