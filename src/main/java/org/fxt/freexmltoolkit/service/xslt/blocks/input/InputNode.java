package org.fxt.freexmltoolkit.service.xslt.blocks.input;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/** All elements or attributes of one name at one place of the input: siblings of the same name are one node. */
public final class InputNode {

    /** Different values counted per node; more of them make it no candidate for groups. */
    static final int MAX_VALUES = 50;

    private static final Pattern NUMBER = Pattern.compile("[-+]?[0-9.,]+");

    private final InputNode parent;
    private final String name;
    private final String namespace;
    private final boolean attribute;
    private final List<InputNode> children = new ArrayList<>();
    private final Set<String> values = new LinkedHashSet<>();
    private boolean numbers = true;
    int count;
    boolean repeats;
    boolean text;
    String firstValue;

    InputNode(InputNode parent, String name, String namespace, boolean attribute) {
        this.parent = parent;
        this.name = name;
        this.namespace = namespace == null ? "" : namespace;
        this.attribute = attribute;
    }

    /** @return the node around this one; {@code null} for the document */
    public InputNode parent() {
        return parent;
    }

    /** @return the local name; empty for the document */
    public String name() {
        return name;
    }

    public String namespace() {
        return namespace;
    }

    public boolean isAttribute() {
        return attribute;
    }

    /** @return attributes first, then elements in the order of their first occurrence */
    public List<InputNode> children() {
        return children;
    }

    /** @return how often it occurs in the whole input */
    public int count() {
        return count;
    }

    /** @return whether there is more than one of it in one parent */
    public boolean repeats() {
        return repeats;
    }

    /** @return whether it has a value and no child elements */
    public boolean isLeaf() {
        return attribute || children.stream().allMatch(InputNode::isAttribute);
    }

    /** @return the first value that is not blank, shortened; empty when there is none */
    public String firstValue() {
        return firstValue == null ? "" : firstValue;
    }

    /** @return whether it holds text of its own */
    public boolean hasOwnText() {
        return text;
    }

    void addValue(String value) {
        if (firstValue == null && !value.isBlank()) {
            firstValue = value.length() > 200 ? value.substring(0, 200) + "…" : value;
        }
        if (value.isBlank()) {
            return;
        }
        numbers = numbers && NUMBER.matcher(value.strip()).matches();
        if (values.size() <= MAX_VALUES) {
            values.add(value.length() > 200 ? value.substring(0, 200) : value);
        }
    }

    /** @return whether all its values are numbers, which rarely make sensible groups */
    boolean isNumeric() {
        return numbers;
    }

    /** @return the number of different values that are not blank, or {@link Integer#MAX_VALUE} when they are too many to count */
    int differentValues() {
        return values.size() > MAX_VALUES ? Integer.MAX_VALUE : values.size();
    }

    /** @return its different values when there are at least two and not more than {@code most}, else nothing */
    public List<String> choices(int most) {
        return values.size() < 2 || values.size() > most || values.stream().anyMatch(v -> v.length() >= 200) ? List.of()
                : values.stream().sorted().toList();
    }

    InputNode child(String childName, String childNamespace, boolean childAttribute) {
        for (InputNode child : children) {
            if (child.attribute == childAttribute && child.name.equals(childName)
                    && child.namespace.equals(childNamespace == null ? "" : childNamespace)) {
                return child;
            }
        }
        return null;
    }

    InputNode addChild(String childName, String childNamespace, boolean childAttribute) {
        InputNode child = new InputNode(this, childName, childNamespace, childAttribute);
        int at = children.size();
        if (childAttribute) {
            at = (int) children.stream().filter(InputNode::isAttribute).count();
        }
        children.add(at, child);
        return child;
    }

    /** @return the nodes from the root element to this one; empty for the document */
    public List<InputNode> path() {
        List<InputNode> path = new ArrayList<>();
        for (InputNode node = this; node.parent != null; node = node.parent) {
            path.addFirst(node);
        }
        return path;
    }

    /** @return the place, the same for the same place of another input: names from the root element on */
    public String key() {
        StringBuilder key = new StringBuilder();
        path().forEach(n -> key.append(n.attribute ? "/@" : "/").append('{').append(n.namespace).append('}').append(n.name));
        return key.toString();
    }

    @Override
    public String toString() {
        return key();
    }
}
