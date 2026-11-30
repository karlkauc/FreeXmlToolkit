package org.fxt.freexmltoolkit.controls.v2.editor.commands;

import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Supplier;

import org.fxt.freexmltoolkit.controls.v2.editor.XsdEditorContext;
import org.fxt.freexmltoolkit.controls.v2.model.XsdNode;

/**
 * Sets one property of a node through a getter / setter pair - for the simple properties that have
 * no command of their own (the base of a restriction or extension, the item type of a list, the
 * member types of a union, the test and type of an alternative, the mode of an open content, a
 * simple type's {@code final}, the {@code ref} of a group reference, …). Undo restores the old value.
 *
 * @param <T> the property's value type
 */
public final class SetNodePropertyCommand<T> implements XsdCommand {

    private final XsdEditorContext editorContext;
    private final XsdNode node;
    private final String property;
    private final Consumer<T> setter;
    private final T oldValue;
    private final T newValue;

    /**
     * @param editorContext the editor context (marks the node dirty), may be {@code null} in tests
     * @param node          the changed node
     * @param property      the property's name for the description ({@code base}, {@code itemType}, …)
     * @param getter        reads the current value (captured now, for undo)
     * @param setter        writes a value
     * @param newValue      the value to set
     */
    public SetNodePropertyCommand(XsdEditorContext editorContext, XsdNode node, String property,
                                  Supplier<T> getter, Consumer<T> setter, T newValue) {
        this.editorContext = editorContext;
        this.node = Objects.requireNonNull(node, "node");
        this.property = property;
        this.setter = Objects.requireNonNull(setter, "setter");
        this.oldValue = getter.get();
        this.newValue = newValue;
    }

    /** @return whether executing would change anything */
    public boolean changesSomething() {
        return !Objects.equals(oldValue, newValue);
    }

    private boolean apply(T value) {
        setter.accept(value);
        if (editorContext != null) {
            editorContext.markNodeDirty(node);
        }
        return true;
    }

    @Override
    public boolean execute() {
        return apply(newValue);
    }

    @Override
    public boolean undo() {
        return apply(oldValue);
    }

    @Override
    public String getDescription() {
        return "Change " + property + " of '" + (node.getName() == null ? node.getNodeType() : node.getName()) + "'";
    }

    @Override
    public boolean canUndo() {
        return true;
    }
}
