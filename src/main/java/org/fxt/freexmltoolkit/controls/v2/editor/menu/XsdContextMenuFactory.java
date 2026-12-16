package org.fxt.freexmltoolkit.controls.v2.editor.menu;

import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Supplier;

import javafx.scene.control.ContextMenu;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.TextInputDialog;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.fxt.freexmltoolkit.controls.icons.IconifyIcon;
import org.fxt.freexmltoolkit.controls.shell.schema.EditRuleDialogs;
import org.fxt.freexmltoolkit.controls.shell.schema.NewNodeDialog;
import org.fxt.freexmltoolkit.controls.shell.schema.NewTypeDialog;
import org.fxt.freexmltoolkit.controls.shell.schema.TypeChoices;
import org.fxt.freexmltoolkit.controls.shell.schema.TypePickerDialog;
import org.fxt.freexmltoolkit.controls.theme.ActionColor;
import org.fxt.freexmltoolkit.controls.theme.SemanticIcon;
import org.fxt.freexmltoolkit.controls.v2.editor.XsdEditorContext;
import org.fxt.freexmltoolkit.controls.v2.editor.clipboard.XsdClipboard;
import org.fxt.freexmltoolkit.controls.v2.editor.commands.AddAttributeCommand;
import org.fxt.freexmltoolkit.controls.v2.editor.commands.AddCommentCommand;
import org.fxt.freexmltoolkit.controls.v2.editor.commands.AddCompositorCommand;
import org.fxt.freexmltoolkit.controls.v2.editor.commands.AddElementCommand;
import org.fxt.freexmltoolkit.controls.v2.editor.commands.AddGlobalTypeCommand;
import org.fxt.freexmltoolkit.controls.v2.editor.commands.ChangeCardinalityCommand;
import org.fxt.freexmltoolkit.controls.v2.editor.commands.ChangeTypeCommand;
import org.fxt.freexmltoolkit.controls.v2.editor.commands.ChangeUseCommand;
import org.fxt.freexmltoolkit.controls.v2.editor.commands.DeleteNodeCommand;
import org.fxt.freexmltoolkit.controls.v2.editor.commands.DuplicateNodeCommand;
import org.fxt.freexmltoolkit.controls.v2.editor.commands.EditCheck;
import org.fxt.freexmltoolkit.controls.v2.editor.commands.EditCommentCommand;
import org.fxt.freexmltoolkit.controls.v2.editor.commands.MoveNodeCommand;
import org.fxt.freexmltoolkit.controls.v2.editor.commands.PasteNodeCommand;
import org.fxt.freexmltoolkit.controls.v2.editor.commands.RenameNodeCommand;
import org.fxt.freexmltoolkit.controls.v2.editor.commands.XsdEditRules;
import org.fxt.freexmltoolkit.controls.v2.model.XsdAttribute;
import org.fxt.freexmltoolkit.controls.v2.model.XsdComment;
import org.fxt.freexmltoolkit.controls.v2.model.XsdComplexType;
import org.fxt.freexmltoolkit.controls.v2.model.XsdElement;
import org.fxt.freexmltoolkit.controls.v2.model.XsdNode;
import org.fxt.freexmltoolkit.controls.v2.model.XsdSimpleType;
import org.fxt.freexmltoolkit.controls.v2.view.TypeFrame;
import org.fxt.freexmltoolkit.controls.v2.view.XsdNodeRenderer.NodeWrapperType;
import org.fxt.freexmltoolkit.controls.v2.view.XsdNodeRenderer.VisualNode;
import org.fxt.freexmltoolkit.i18n.I18n;
import org.fxt.freexmltoolkit.util.DialogHelper;

/**
 * Factory for creating context-sensitive context menus for XSD editor nodes.
 * <p>
 * Creates appropriate menu items based on node type and context:
 * - Element nodes: Add child elements, attributes, change type, delete, duplicate
 * - ComplexType nodes: Add elements, attributes, compositors, convert to SimpleType, edit in Type Editor
 * - SimpleType nodes: Edit restrictions, facets, convert to ComplexType, edit in Type Editor
 * - Attribute nodes: Change type, make required/optional, delete
 * - Compositor nodes: Change type (sequence/choice/all), add elements
 *
 * @since 2.0
 */
public class XsdContextMenuFactory {

    private static final Logger logger = LogManager.getLogger(XsdContextMenuFactory.class);

    private final XsdEditorContext editorContext;
    private Consumer<XsdComplexType> openComplexTypeEditorCallback;
    private Consumer<XsdSimpleType> openSimpleTypeEditorCallback;

    /**
     * Creates a new context menu factory.
     *
     * @param editorContext the editor context
     */
    public XsdContextMenuFactory(XsdEditorContext editorContext) {
        this.editorContext = editorContext;
    }

    /**
     * Sets the callback for opening ComplexType in Type Editor.
     *
     * @param callback the callback to invoke when "Edit Type" is selected
     */
    public void setOpenComplexTypeEditorCallback(Consumer<XsdComplexType> callback) {
        this.openComplexTypeEditorCallback = callback;
    }

    /**
     * Sets the callback for opening SimpleType in Type Editor.
     *
     * @param callback the callback to invoke when "Edit Type" is selected
     */
    public void setOpenSimpleTypeEditorCallback(Consumer<XsdSimpleType> callback) {
        this.openSimpleTypeEditorCallback = callback;
    }

    /**
     * Creates a context menu for the given node.
     *
     * @param node the node to create the menu for
     * @return the context menu
     */
    public ContextMenu createContextMenu(VisualNode node) {
        if (node == null) {
            return createEmptyCanvasMenu();
        }
        if (node.getModelObject() == null) {
            return new ContextMenu(); // A placeholder for something unresolved: nothing to edit
        }
        if (node.getModelObject() instanceof org.fxt.freexmltoolkit.controls.v2.model.XsdAny
                || node.getModelObject() instanceof org.fxt.freexmltoolkit.controls.v2.model.XsdAnyAttribute) {
            return createReferenceMenu(node); // A wildcard has no name or type to edit
        }

        ContextMenu menu = switch (node.getType()) {
            case ELEMENT -> createElementMenu(node);
            case ATTRIBUTE -> createAttributeMenu(node);
            case COMPLEX_TYPE -> createComplexTypeMenu(node);
            case SIMPLE_TYPE -> createSimpleTypeMenu(node);
            case SEQUENCE, CHOICE, ALL -> createCompositorMenu(node);
            case SCHEMA -> createSchemaMenu(node);
            case GROUP -> createReferenceMenu(node);
            case ENUMERATION -> createEnumerationMenu(node);
            case COMMENT -> createCommentMenu(node);
            default -> createDefaultMenu(node);
        };

        TypeFrame frame = node.lockingFrame();
        if (frame != null) {
            lockToType(menu, frame);
        } else if ((frame = node.contentLockingFrame()) != null) {
            lockContentToType(menu, frame);
        }

        // Apply uniform font styling to match XML Editor
        menu.setStyle("-fx-font-family: 'Segoe UI', Arial, sans-serif;");

        return menu;
    }

    /** Marks a menu item that reads or navigates only: it stays enabled inside a type frame. */
    private static final String READ_ONLY_SAFE = "fxt.readOnlySafe";
    /** Marks a menu item that adds content under the node (Add submenu, Paste). */
    private static final String ADDS_CONTENT = "fxt.addsContent";

    /**
     * Turns the menu of a node inside a type frame read-only: every changing item is disabled and
     * "Edit Type 'X'" leads to the type, which is where the node is changed.
     */
    private void lockToType(ContextMenu menu, TypeFrame frame) {
        disableChangingItems(menu.getItems());
        MenuItem editType = createMenuItemAlwaysEnabled(I18n.t("XsdContextMenuFactory.edit-type-named", frame.typeName()),
                "bi-pencil-square", ActionColor.MODIFY, () -> {
                    if (openComplexTypeEditorCallback != null && frame.type() != null) {
                        openComplexTypeEditorCallback.accept(frame.type());
                    }
                });
        editType.setId("xsd-menu-edit-frame-type");
        editType.setDisable(openComplexTypeEditorCallback == null || frame.type() == null);
        MenuItem note = new MenuItem(I18n.t("XsdContextMenuFactory.part-of-type-read-only", frame.typeName()));
        note.setGraphic(createColoredIcon("bi-lock", ActionColor.NEUTRAL));
        note.setDisable(true);
        menu.getItems().addAll(0, java.util.List.of(editType, note, new SeparatorMenuItem()));
    }

    /**
     * The card itself is editable, but its content is a named type's frame: what would be added
     * under it would go into that type, so adding and pasting are disabled.
     */
    private static void lockContentToType(ContextMenu menu, TypeFrame frame) {
        for (MenuItem item : menu.getItems()) {
            if (item.getProperties().containsKey(ADDS_CONTENT)) {
                item.setDisable(true);
                if (item instanceof Menu submenu) {
                    submenu.getItems().forEach(child -> child.setDisable(true));
                }
                item.setText(I18n.t("XsdContextMenuFactory.in-type-suffix", item.getText(), frame.typeName()));
            }
        }
    }

    private static void disableChangingItems(java.util.List<MenuItem> items) {
        for (MenuItem item : items) {
            if (item instanceof SeparatorMenuItem || item.getProperties().containsKey(READ_ONLY_SAFE)) {
                continue;
            }
            if (item instanceof Menu submenu) {
                disableChangingItems(submenu.getItems());
            }
            item.setDisable(true);
        }
    }

    /**
     * Creates a menu for empty canvas (no node selected).
     */
    private ContextMenu createEmptyCanvasMenu() {
        ContextMenu menu = new ContextMenu();

        menu.getItems().addAll(
                createMenuItem(I18n.t("XsdContextMenuFactory.add-root-element"), "bi-plus-circle", ActionColor.CREATE, () -> {
                    org.fxt.freexmltoolkit.controls.v2.model.XsdSchema schema = editorContext.getSchema();
                    if (schema != null) {
                        handleAddRootElement(schema);
                    }
                }),
                createMenuItem(I18n.t("XsdContextMenuFactory.add-complex-type"), "bi-diagram-3", ActionColor.CREATE,
                        () -> handleNewType(AddGlobalTypeCommand.Kind.COMPLEX)),
                createMenuItem(I18n.t("XsdContextMenuFactory.add-simple-type"), "bi-type", ActionColor.CREATE,
                        () -> handleNewType(AddGlobalTypeCommand.Kind.SIMPLE))
        );
        return menu;
    }

    /**
     * Creates a context menu for element nodes.
     */
    private ContextMenu createElementMenu(VisualNode node) {
        ContextMenu menu = new ContextMenu();

        // Add submenu with icon
        Menu addMenu = new Menu(I18n.t("XsdContextMenuFactory.add"));
        addMenu.getProperties().put(ADDS_CONTENT, Boolean.TRUE);
        addMenu.setGraphic(createColoredIcon("bi-plus-circle", ActionColor.CREATE));
        addMenu.getItems().addAll(
                createMenuItemConditional(I18n.t("XsdContextMenuFactory.element"), "bi-plus", ActionColor.CREATE,
                        () -> handleAddElement(node), () -> canAddElement(node)),
                createMenuItemConditional(I18n.t("XsdContextMenuFactory.attribute"), "bi-at", ActionColor.CREATE,
                        () -> handleAddAttribute(node), () -> canAddAttribute(node)),
                new SeparatorMenuItem(),
                createMenuItemConditional(I18n.t("XsdContextMenuFactory.sequence"), "bi-list-ol", ActionColor.CREATE,
                        () -> handleAddSequence(node), () -> canAddCompositor(node)),
                createMenuItemConditional(I18n.t("XsdContextMenuFactory.choice"), "bi-card-list", ActionColor.CREATE,
                        () -> handleAddChoice(node), () -> canAddCompositor(node)),
                createMenuItemConditional(I18n.t("XsdContextMenuFactory.all"), "bi-grid-3x3", ActionColor.CREATE,
                        () -> handleAddAll(node), () -> canAddCompositor(node)),
                new SeparatorMenuItem(),
                createMenuItem(I18n.t("XsdContextMenuFactory.comment"), "bi-chat-left-quote", ActionColor.CREATE, () -> handleAddComment(node))
        );

        // Check if element has a ComplexType or SimpleType reference - if so, add "Edit Type in Editor" option
        boolean hasComplexTypeReference = hasComplexTypeReference(node);
        boolean hasSimpleTypeReference = hasSimpleTypeReference(node);

        // Create Move submenu
        Menu moveMenu = createMoveMenu(node);

        // Create clipboard menu items
        MenuItem copyItem = createMenuItem(I18n.t("XsdContextMenuFactory.copy-node"), "bi-clipboard", ActionColor.NEUTRAL, () -> handleCopy(node));
        copyItem.getProperties().put(READ_ONLY_SAFE, Boolean.TRUE); // copying changes nothing
        MenuItem cutItem = createMenuItem(I18n.t("XsdContextMenuFactory.cut-node"), "bi-scissors", ActionColor.DELETE, () -> handleCut(node));
        MenuItem pasteItem = createPasteMenuItem(node);

        if (hasComplexTypeReference) {
            menu.getItems().addAll(
                    createMenuItemAlwaysEnabled(I18n.t("XsdContextMenuFactory.edit-referenced-type-in-editor"), "bi-box-arrow-up-right", ActionColor.NAVIGATE,
                            () -> handleEditReferencedComplexType(node)),
                    new SeparatorMenuItem(),
                    addMenu,
                    new SeparatorMenuItem(),
                    createMenuItem(I18n.t("XsdContextMenuFactory.change-type"), "bi-arrow-left-right", ActionColor.STRUCTURE, () -> handleChangeType(node)),
                    createMenuItem(I18n.t("XsdContextMenuFactory.rename"), "bi-pencil", ActionColor.MODIFY, () -> handleRename(node)),
                    createMenuItem(I18n.t("XsdContextMenuFactory.edit-cardinality"), "bi-hash", ActionColor.STRUCTURE, () -> handleChangeCardinality(node)),
                    new SeparatorMenuItem(),
                    moveMenu,
                    copyItem,
                    cutItem,
                    pasteItem,
                    createMenuItem(I18n.t("XsdContextMenuFactory.duplicate"), "bi-files", ActionColor.CREATE, () -> handleDuplicate(node)),
                    createMenuItem(I18n.t("XsdContextMenuFactory.delete"), "bi-trash", ActionColor.DELETE, () -> handleDelete(node)),
                    new SeparatorMenuItem(),
                    createMenuItemAlwaysEnabled(I18n.t("XsdContextMenuFactory.copy-xpath"), "bi-signpost-2", ActionColor.NEUTRAL, () -> handleCopyXPath(node))
            );
        } else if (hasSimpleTypeReference) {
            // Element references a SimpleType - show Edit Type option without Add submenu
            menu.getItems().addAll(
                    createMenuItemAlwaysEnabled(I18n.t("XsdContextMenuFactory.edit-referenced-type-in-editor"), "bi-box-arrow-up-right", ActionColor.NAVIGATE,
                            () -> handleEditReferencedSimpleType(node)),
                    new SeparatorMenuItem(),
                    createMenuItem(I18n.t("XsdContextMenuFactory.change-type"), "bi-arrow-left-right", ActionColor.STRUCTURE, () -> handleChangeType(node)),
                    createMenuItem(I18n.t("XsdContextMenuFactory.rename"), "bi-pencil", ActionColor.MODIFY, () -> handleRename(node)),
                    createMenuItem(I18n.t("XsdContextMenuFactory.edit-cardinality"), "bi-hash", ActionColor.STRUCTURE, () -> handleChangeCardinality(node)),
                    new SeparatorMenuItem(),
                    moveMenu,
                    copyItem,
                    cutItem,
                    pasteItem,
                    createMenuItem(I18n.t("XsdContextMenuFactory.duplicate"), "bi-files", ActionColor.CREATE, () -> handleDuplicate(node)),
                    createMenuItem(I18n.t("XsdContextMenuFactory.delete"), "bi-trash", ActionColor.DELETE, () -> handleDelete(node)),
                    new SeparatorMenuItem(),
                    createMenuItemAlwaysEnabled(I18n.t("XsdContextMenuFactory.copy-xpath"), "bi-signpost-2", ActionColor.NEUTRAL, () -> handleCopyXPath(node))
            );
        } else {
            menu.getItems().addAll(
                    addMenu,
                    new SeparatorMenuItem(),
                    createMenuItem(I18n.t("XsdContextMenuFactory.change-type"), "bi-arrow-left-right", ActionColor.STRUCTURE, () -> handleChangeType(node)),
                    createMenuItem(I18n.t("XsdContextMenuFactory.rename"), "bi-pencil", ActionColor.MODIFY, () -> handleRename(node)),
                    createMenuItem(I18n.t("XsdContextMenuFactory.edit-cardinality"), "bi-hash", ActionColor.STRUCTURE, () -> handleChangeCardinality(node)),
                    new SeparatorMenuItem(),
                    moveMenu,
                    copyItem,
                    cutItem,
                    pasteItem,
                    createMenuItem(I18n.t("XsdContextMenuFactory.duplicate"), "bi-files", ActionColor.CREATE, () -> handleDuplicate(node)),
                    createMenuItem(I18n.t("XsdContextMenuFactory.delete"), "bi-trash", ActionColor.DELETE, () -> handleDelete(node)),
                    new SeparatorMenuItem(),
                    createMenuItemAlwaysEnabled(I18n.t("XsdContextMenuFactory.copy-xpath"), "bi-signpost-2", ActionColor.NEUTRAL, () -> handleCopyXPath(node))
            );
        }

        return menu;
    }

    /**
     * Creates a context menu for attribute nodes.
     */
    private ContextMenu createAttributeMenu(VisualNode node) {
        ContextMenu menu = new ContextMenu();

        // Check if attribute references a custom SimpleType
        boolean hasSimpleTypeReference = hasAttributeSimpleTypeReference(node);

        if (hasSimpleTypeReference) {
            menu.getItems().add(
                    createMenuItemAlwaysEnabled(I18n.t("XsdContextMenuFactory.edit-referenced-type-in-editor"), "bi-box-arrow-up-right", ActionColor.NAVIGATE,
                            () -> handleEditReferencedAttributeSimpleType(node))
            );
            menu.getItems().add(new SeparatorMenuItem());
        }

        menu.getItems().addAll(
                createMenuItem(I18n.t("XsdContextMenuFactory.change-type"), "bi-arrow-left-right", ActionColor.STRUCTURE,
                        () -> handleChangeType(node)),
                createMenuItem(I18n.t("XsdContextMenuFactory.rename"), "bi-pencil", ActionColor.MODIFY, () -> handleRename(node)),
                createMenuItem(I18n.t("XsdContextMenuFactory.toggle-required-optional"), "bi-toggle-on", ActionColor.STRUCTURE,
                        () -> handleToggleUse(node)),
                new SeparatorMenuItem(),
                createMenuItem(I18n.t("XsdContextMenuFactory.delete"), "bi-trash", ActionColor.DELETE, () -> handleDelete(node)),
                new SeparatorMenuItem(),
                createMenuItemAlwaysEnabled(I18n.t("XsdContextMenuFactory.copy-xpath"), "bi-signpost-2", ActionColor.NEUTRAL, () -> handleCopyXPath(node))
        );

        return menu;
    }

    /**
     * Creates a context menu for complex type nodes.
     */
    private ContextMenu createComplexTypeMenu(VisualNode node) {
        ContextMenu menu = new ContextMenu();

        // Add submenu
        Menu addMenu = new Menu(I18n.t("XsdContextMenuFactory.add"));
        addMenu.getProperties().put(ADDS_CONTENT, Boolean.TRUE);
        addMenu.setGraphic(createColoredIcon("bi-plus-circle", ActionColor.CREATE));
        addMenu.getItems().addAll(
                createMenuItem(I18n.t("XsdContextMenuFactory.element"), "bi-plus", ActionColor.CREATE, () -> handleAddElement(node)),
                createMenuItem(I18n.t("XsdContextMenuFactory.attribute"), "bi-at", ActionColor.CREATE, () -> handleAddAttribute(node)),
                new SeparatorMenuItem(),
                createMenuItem(I18n.t("XsdContextMenuFactory.sequence"), "bi-list-ol", ActionColor.CREATE, () -> handleAddCompositorToComplexType(node, "sequence")),
                createMenuItem(I18n.t("XsdContextMenuFactory.choice"), "bi-card-list", ActionColor.CREATE, () -> handleAddCompositorToComplexType(node, "choice")),
                createMenuItem(I18n.t("XsdContextMenuFactory.all"), "bi-grid-3x3", ActionColor.CREATE, () -> handleAddCompositorToComplexType(node, "all")),
                new SeparatorMenuItem(),
                createMenuItem(I18n.t("XsdContextMenuFactory.comment"), "bi-chat-left-quote", ActionColor.CREATE, () -> handleAddComment(node))
        );

        menu.getItems().addAll(
                createMenuItemAlwaysEnabled(I18n.t("XsdContextMenuFactory.edit-type-in-editor"), "bi-box-arrow-up-right", ActionColor.NAVIGATE, () -> handleEditComplexType(node)),
                new SeparatorMenuItem(),
                addMenu,
                new SeparatorMenuItem(),
                createMenuItem(I18n.t("XsdContextMenuFactory.rename"), "bi-pencil", ActionColor.MODIFY, () -> handleRename(node)),
                new SeparatorMenuItem(),
                createMenuItem(I18n.t("XsdContextMenuFactory.delete"), "bi-trash", ActionColor.DELETE, () -> handleDelete(node)),
                new SeparatorMenuItem(),
                createMenuItemAlwaysEnabled(I18n.t("XsdContextMenuFactory.copy-xpath"), "bi-signpost-2", ActionColor.NEUTRAL, () -> handleCopyXPath(node))
        );

        return menu;
    }

    /**
     * Creates a context menu for simple type nodes.
     */
    private ContextMenu createSimpleTypeMenu(VisualNode node) {
        ContextMenu menu = new ContextMenu();

        menu.getItems().addAll(
                createMenuItemAlwaysEnabled(I18n.t("XsdContextMenuFactory.edit-type-in-editor"), "bi-box-arrow-up-right", ActionColor.NAVIGATE, () -> handleEditSimpleType(node)),
                new SeparatorMenuItem(),
                createMenuItem(I18n.t("XsdContextMenuFactory.rename"), "bi-pencil", ActionColor.MODIFY, () -> handleRename(node)),
                new SeparatorMenuItem(),
                createMenuItem(I18n.t("XsdContextMenuFactory.delete"), "bi-trash", ActionColor.DELETE, () -> handleDelete(node)),
                new SeparatorMenuItem(),
                createMenuItemAlwaysEnabled(I18n.t("XsdContextMenuFactory.copy-xpath"), "bi-signpost-2", ActionColor.NEUTRAL, () -> handleCopyXPath(node))
        );

        return menu;
    }

    /**
     * Creates a context menu for compositor nodes (sequence, choice, all).
     */
    private ContextMenu createCompositorMenu(VisualNode node) {
        ContextMenu menu = new ContextMenu();

        // Add Element submenu with icon
        Menu addMenu = new Menu(I18n.t("XsdContextMenuFactory.add"));
        addMenu.getProperties().put(ADDS_CONTENT, Boolean.TRUE);
        addMenu.setGraphic(createColoredIcon("bi-plus-circle", ActionColor.CREATE));
        addMenu.getItems().addAll(
                createMenuItemConditional(I18n.t("XsdContextMenuFactory.element"), "bi-plus", ActionColor.CREATE,
                        () -> handleAddElement(node), () -> canAddElement(node)),
                new SeparatorMenuItem(),
                createMenuItem(I18n.t("XsdContextMenuFactory.comment"), "bi-chat-left-quote", ActionColor.CREATE, () -> handleAddComment(node))
        );

        // Change Type submenu with icon
        Menu changeTypeMenu = new Menu(I18n.t("XsdContextMenuFactory.change-type"));
        changeTypeMenu.setGraphic(createColoredIcon("bi-arrow-repeat", ActionColor.STRUCTURE));

        if (node.getType() != NodeWrapperType.SEQUENCE) {
            changeTypeMenu.getItems().add(
                    createMenuItem(I18n.t("XsdContextMenuFactory.sequence"), "bi-list-ol", ActionColor.STRUCTURE,
                            () -> handleChangeCompositorType(node, "sequence"))
            );
        }

        if (node.getType() != NodeWrapperType.CHOICE) {
            changeTypeMenu.getItems().add(
                    createMenuItem(I18n.t("XsdContextMenuFactory.choice"), "bi-card-list", ActionColor.STRUCTURE,
                            () -> handleChangeCompositorType(node, "choice"))
            );
        }

        if (node.getType() != NodeWrapperType.ALL) {
            changeTypeMenu.getItems().add(
                    createMenuItem(I18n.t("XsdContextMenuFactory.all"), "bi-grid-3x3", ActionColor.STRUCTURE,
                            () -> handleChangeCompositorType(node, "all"))
            );
        }

        // Edit Cardinality
        MenuItem editCardinalityItem = createMenuItem(I18n.t("XsdContextMenuFactory.edit-cardinality"), "bi-hash", ActionColor.STRUCTURE,
                () -> handleChangeCardinality(node));

        // Delete
        MenuItem deleteItem = createMenuItem(I18n.t("XsdContextMenuFactory.delete"), "bi-trash", ActionColor.DELETE,
                () -> handleDelete(node));

        menu.getItems().addAll(
                addMenu,
                changeTypeMenu,
                editCardinalityItem,
                new SeparatorMenuItem(),
                deleteItem,
                new SeparatorMenuItem(),
                createMenuItemAlwaysEnabled(I18n.t("XsdContextMenuFactory.copy-xpath"), "bi-signpost-2", ActionColor.NEUTRAL, () -> handleCopyXPath(node))
        );

        return menu;
    }

    /**
     * Creates a context menu for schema root node.
     */
    private ContextMenu createSchemaMenu(VisualNode node) {
        ContextMenu menu = new ContextMenu();

        menu.getItems().addAll(
                createMenuItem(I18n.t("XsdContextMenuFactory.add-root-element"), "bi-plus-circle", ActionColor.CREATE, () -> {
                    Object modelObject = node.getModelObject();
                    if (modelObject instanceof XsdNode parentNode) {
                        handleAddRootElement(parentNode);
                    }
                }),
                createMenuItem(I18n.t("XsdContextMenuFactory.add-complex-type"), "bi-diagram-3", ActionColor.CREATE,
                        () -> handleNewType(AddGlobalTypeCommand.Kind.COMPLEX)),
                createMenuItem(I18n.t("XsdContextMenuFactory.add-simple-type"), "bi-type", ActionColor.CREATE,
                        () -> handleNewType(AddGlobalTypeCommand.Kind.SIMPLE)),
                createMenuItem(I18n.t("XsdContextMenuFactory.add-comment"), "bi-chat-left-quote", ActionColor.CREATE, () -> handleAddComment(node)),
                new SeparatorMenuItem(),
                createMenuItemAlwaysEnabled(I18n.t("XsdContextMenuFactory.copy-xpath"), "bi-signpost-2", ActionColor.NEUTRAL, () -> handleCopyXPath(node))
        );

        return menu;
    }

    /**
     * Asks for kind and name of a new top-level type, declares it and opens it in the type editor
     * (the diagram itself shows global elements only).
     *
     * @param kind the preselected kind
     */
    private void handleNewType(AddGlobalTypeCommand.Kind kind) {
        org.fxt.freexmltoolkit.controls.v2.model.XsdSchema schema = editorContext.getSchema();
        if (schema == null) {
            return;
        }
        NewTypeDialog.ask(null, schema, kind).ifPresent(answer -> {
            AddGlobalTypeCommand command = new AddGlobalTypeCommand(schema, answer.kind(), answer.name());
            if (!editorContext.getCommandManager().executeCommand(command)) {
                return;
            }
            logger.info("Added {} type '{}'", answer.kind(), answer.name());
            if (command.getAddedType() instanceof XsdComplexType complexType && openComplexTypeEditorCallback != null) {
                openComplexTypeEditorCallback.accept(complexType);
            } else if (command.getAddedType() instanceof XsdSimpleType simpleType && openSimpleTypeEditorCallback != null) {
                openSimpleTypeEditorCallback.accept(simpleType);
            }
        });
    }

    /**
     * Creates a context menu for cards with nothing to edit in place. Group cards are references: only
     * the reference itself can go, the content belongs to the shared definition.
     */
    private ContextMenu createReferenceMenu(VisualNode node) {
        ContextMenu menu = new ContextMenu();

        menu.getItems().addAll(
                createMenuItem(I18n.t("XsdContextMenuFactory.delete"), "bi-trash", ActionColor.DELETE, () -> handleDelete(node)),
                new SeparatorMenuItem(),
                createMenuItemAlwaysEnabled(I18n.t("XsdContextMenuFactory.copy-xpath"), "bi-signpost-2", ActionColor.NEUTRAL, () -> handleCopyXPath(node))
        );

        return menu;
    }

    /**
     * Creates a context menu for enumeration nodes.
     */
    private ContextMenu createEnumerationMenu(VisualNode node) {
        ContextMenu menu = new ContextMenu();

        menu.getItems().addAll(
                createMenuItem(I18n.t("XsdContextMenuFactory.edit-value"), "bi-pencil", ActionColor.MODIFY, () -> handleEditEnumerationValue(node)),
                createMenuItem(I18n.t("XsdContextMenuFactory.delete"), "bi-trash", ActionColor.DELETE, () -> handleDelete(node)),
                new SeparatorMenuItem(),
                createMenuItemAlwaysEnabled(I18n.t("XsdContextMenuFactory.copy-xpath"), "bi-signpost-2", ActionColor.NEUTRAL, () -> handleCopyXPath(node))
        );

        return menu;
    }

    /**
     * Creates a context menu for comment nodes.
     */
    private ContextMenu createCommentMenu(VisualNode node) {
        ContextMenu menu = new ContextMenu();

        menu.getItems().addAll(
                createMenuItem(I18n.t("XsdContextMenuFactory.edit-comment"), "bi-pencil", ActionColor.MODIFY, () -> handleEditComment(node)),
                createMenuItem(I18n.t("XsdContextMenuFactory.delete"), "bi-trash", ActionColor.DELETE, () -> handleDelete(node))
        );

        return menu;
    }

    /**
     * Creates a default context menu for unknown node types.
     */
    private ContextMenu createDefaultMenu(VisualNode node) {
        ContextMenu menu = new ContextMenu();

        menu.getItems().addAll(
                createMenuItemAlwaysEnabled(I18n.t("XsdContextMenuFactory.copy-xpath"), "bi-signpost-2", ActionColor.NEUTRAL, () -> handleCopyXPath(node))
        );

        return menu;
    }

    /**
     * Creates a menu item with icon and action.
     *
     * @param text        the menu item text
     * @param iconLiteral the icon literal (e.g., "bi-plus-circle")
     * @param iconColor   the icon color (e.g., ActionColor.CREATE)
     * @param action      the action to execute
     * @return the menu item
     */
    private MenuItem createMenuItem(String text, String iconLiteral, ActionColor iconColor, Runnable action) {
        MenuItem item = new MenuItem(text);
        item.setOnAction(e -> {
            if (!editorContext.isEditMode()) {
                logger.warn("Cannot execute action '{}' in view mode", text);
                return;
            }
            action.run();
        });

        // Disable menu items when not in edit mode
        item.setDisable(!editorContext.isEditMode());

        item.setGraphic(createColoredIcon(iconLiteral, iconColor));
        return item;
    }

    /**
     * Creates a menu item with icon that is always enabled (regardless of edit mode).
     * Used for navigation actions like "Edit Type in Editor".
     *
     * @param text        the menu item text
     * @param iconLiteral the icon literal (e.g., "bi-box-arrow-up-right")
     * @param iconColor   the icon color (e.g., ActionColor.CREATE)
     * @param action      the action to execute
     * @return the menu item
     */
    private MenuItem createMenuItemAlwaysEnabled(String text, String iconLiteral, ActionColor iconColor, Runnable action) {
        MenuItem item = new MenuItem(text);
        item.getProperties().put(READ_ONLY_SAFE, Boolean.TRUE);
        item.setOnAction(e -> action.run());
        item.setGraphic(createColoredIcon(iconLiteral, iconColor));
        return item;
    }

    /**
     * Creates a conditional menu item with icon.
     * The menu item is enabled/disabled based on a condition.
     *
     * @param text              the menu item text
     * @param iconLiteral       the icon literal (e.g., "bi-list-ol")
     * @param iconColor         the icon color (e.g., ActionColor.CREATE)
     * @param action            the action to execute
     * @param enabledCondition  supplier that returns true if item should be enabled
     * @return the menu item
     */
    private MenuItem createMenuItemConditional(String text, String iconLiteral, ActionColor iconColor,
                                               Runnable action, Supplier<Boolean> enabledCondition) {
        MenuItem item = createMenuItem(text, iconLiteral, iconColor, action);
        item.setDisable(!enabledCondition.get());
        return item;
    }

    /**
     * Handles delete operation for a node.
     *
     * @param node the node to delete
     */
    private void handleDelete(VisualNode node) {
        // Extract XsdNode from VisualNode for the command
        Object modelObject = node.getModelObject();
        if (modelObject instanceof XsdNode xsdNode) {
            DeleteNodeCommand command = new DeleteNodeCommand(xsdNode);
            editorContext.getCommandManager().executeCommand(command);
            logger.info("Executed delete command for node: {}", node.getLabel());
        } else {
            logger.warn("Cannot delete node - model object is not an XsdNode: {}",
                    modelObject != null ? modelObject.getClass() : "null");
        }
    }

    /**
     * Handles adding a new comment to a node.
     */
    private void handleAddComment(VisualNode node) {
        TextInputDialog dialog = DialogHelper.createTextInputDialog("");
        dialog.setTitle(I18n.t("XsdContextMenuFactory.add-comment"));
        dialog.setHeaderText(I18n.t("XsdContextMenuFactory.enter-comment-text"));
        dialog.setContentText(I18n.t("XsdContextMenuFactory.comment-label"));

        dialog.showAndWait().ifPresent(content -> {
            Object modelObject = node.getModelObject();
            if (modelObject instanceof XsdNode parentNode) {
                AddCommentCommand cmd = new AddCommentCommand(parentNode, content);
                editorContext.getCommandManager().executeCommand(cmd);
                logger.info("Added comment to node: {}", node.getLabel());
            }
        });
    }

    /**
     * Handles editing an existing comment.
     */
    private void handleEditComment(VisualNode node) {
        if (node.getModelObject() instanceof XsdComment comment) {
            TextInputDialog dialog = DialogHelper.createTextInputDialog(comment.getContent());
            dialog.setTitle(I18n.t("XsdContextMenuFactory.edit-comment"));
            dialog.setHeaderText(I18n.t("XsdContextMenuFactory.edit-comment-text"));
            dialog.setContentText(I18n.t("XsdContextMenuFactory.comment-label"));

            dialog.showAndWait().ifPresent(content -> {
                EditCommentCommand cmd = new EditCommentCommand(comment, content);
                editorContext.getCommandManager().executeCommand(cmd);
                logger.info("Edited comment");
            });
        }
    }

    /**
     * Handles rename operation for a node.
     *
     * @param node the node to rename
     */
    private void handleRename(VisualNode node) {
        TextInputDialog dialog = DialogHelper.createTextInputDialog(node.getLabel());
        dialog.setTitle(I18n.t("XsdContextMenuFactory.rename-node-title"));
        dialog.setHeaderText(I18n.t("XsdContextMenuFactory.rename-named", node.getLabel()));
        dialog.setContentText(I18n.t("XsdContextMenuFactory.new-name"));

        Optional<String> result = dialog.showAndWait();
        result.ifPresent(newName -> {
            if (!newName.trim().isEmpty() && !newName.equals(node.getLabel())) {
                // Extract XsdNode from VisualNode for the command
                Object modelObject = node.getModelObject();
                if (modelObject instanceof XsdNode xsdNode) {
                    RenameNodeCommand command = new RenameNodeCommand(xsdNode, newName);
                    editorContext.getCommandManager().executeCommand(command);
                    logger.info("Executed rename command: '{}' -> '{}'", node.getLabel(), newName);
                } else {
                    logger.warn("Cannot rename node - model object is not an XsdNode: {}",
                            modelObject != null ? modelObject.getClass() : "null");
                }
            }
        });
    }

    /**
     * Handles duplicate operation for a node.
     *
     * @param node the node to duplicate
     */
    private void handleDuplicate(VisualNode node) {
        // Extract XsdNode from VisualNode for the command
        Object modelObject = node.getModelObject();
        if (modelObject instanceof XsdNode xsdNode) {
            DuplicateNodeCommand command = new DuplicateNodeCommand(xsdNode);
            editorContext.getCommandManager().executeCommand(command);
            logger.info("Executed duplicate command for node: {}", node.getLabel());
        } else {
            logger.warn("Cannot duplicate node - model object is not an XsdNode: {}",
                    modelObject != null ? modelObject.getClass() : "null");
        }
    }

    /**
     * Handles change type operation for a node.
     *
     * @param node the node whose type to change
     */
    private void handleChangeType(VisualNode node) {
        Object current = node.getModelObject();
        String currentType = current instanceof XsdElement el ? el.getType()
                : current instanceof XsdAttribute at ? at.getType() : null;
        Optional<String> result = TypePickerDialog.show(null, I18n.t("XsdContextMenuFactory.change-type"),
                I18n.t("XsdContextMenuFactory.change-type-of", node.getLabel()), currentType,
                () -> TypeChoices.of(editorContext.getSchema()));
        result.ifPresent(newType -> {
            if (!newType.trim().isEmpty()) {
                // Extract XsdNode from VisualNode for the command
                Object modelObject = node.getModelObject();
                if (modelObject instanceof XsdNode xsdNode) {
                    String type = newType.trim();
                    var resolved = EditRuleDialogs.resolve(null, I18n.t("XsdContextMenuFactory.change-type"),
                            XsdEditRules.changeType(xsdNode, type));
                    if (resolved.isEmpty()) {
                        return;
                    }
                    ChangeTypeCommand command = resolved.get()
                            ? ChangeTypeCommand.replacingInlineType(editorContext, xsdNode, type)
                            : new ChangeTypeCommand(editorContext, xsdNode, type);
                    editorContext.getCommandManager().executeCommand(command);
                    logger.info("Executed change type command for node: {}", node.getLabel());
                } else {
                    logger.warn("Cannot change type - model object is not an XsdNode: {}",
                            modelObject != null ? modelObject.getClass() : "null");
                }
            }
        });
    }

    /**
     * Handles change cardinality operation for a node.
     *
     * @param node the node whose cardinality to change
     */
    private void handleChangeCardinality(VisualNode node) {
        // Create a simple dialog for cardinality input
        // In a more complete implementation, this would be a custom dialog
        // with spinners for minOccurs/maxOccurs

        TextInputDialog dialog = DialogHelper.createTextInputDialog("1..1");
        dialog.setTitle(I18n.t("XsdContextMenuFactory.change-cardinality-title"));
        dialog.setHeaderText(I18n.t("XsdContextMenuFactory.change-cardinality-of", node.getLabel()));
        dialog.setContentText(I18n.t("XsdContextMenuFactory.enter-cardinality"));

        Optional<String> result = dialog.showAndWait();
        result.ifPresent(cardinality -> {
            if (!cardinality.trim().isEmpty()) {
                try {
                    // Parse cardinality string [min..max]
                    String cleaned = cardinality.trim().replaceAll("[\\[\\]]", "");
                    String[] parts = cleaned.split("\\.\\.");

                    if (parts.length == 2) {
                        int minOccurs = Integer.parseInt(parts[0].trim());
                        int maxOccurs;

                        if (parts[1].trim().equals("*") || parts[1].trim().equalsIgnoreCase("unbounded")) {
                            maxOccurs = ChangeCardinalityCommand.UNBOUNDED;
                        } else {
                            maxOccurs = Integer.parseInt(parts[1].trim());
                        }

                        // Extract XsdNode from VisualNode for the command
                        Object modelObject = node.getModelObject();
                        if (modelObject instanceof XsdNode xsdNode) {
                            ChangeCardinalityCommand command = new ChangeCardinalityCommand(xsdNode, minOccurs, maxOccurs);
                            editorContext.getCommandManager().executeCommand(command);
                            logger.info("Executed change cardinality command for node: {}", node.getLabel());
                        } else {
                            logger.warn("Cannot change cardinality - model object is not an XsdNode: {}",
                                    modelObject != null ? modelObject.getClass() : "null");
                        }
                    } else {
                        logger.warn("Invalid cardinality format: {}", cardinality);
                    }
                } catch (IllegalArgumentException e) {
                    // not a number, a negative minOccurs or maxOccurs below minOccurs: the user's input
                    logger.warn("Invalid cardinality: {}", cardinality, e);
                }
            }
        });
    }

    /**
     * Handles add element operation for a node: asks for name, type, cardinality and the other
     * properties ({@link NewNodeDialog}) and adds the element in one undo step.
     *
     * @param node the parent node
     */
    private void handleAddElement(VisualNode node) {
        if (!(node.getModelObject() instanceof XsdNode parentNode)) {
            logger.warn("Cannot add element - model object is not an XsdNode: {}",
                    node.getModelObject() != null ? node.getModelObject().getClass() : "null");
            return;
        }
        if (!permits(I18n.t("XsdContextMenuFactory.add-element-title"), XsdEditRules.addElement(parentNode))) {
            return;
        }
        NewNodeDialog.askElement(null, parentNode, editorContext::getSchema, "newElement").ifPresent(spec -> {
            if (editorContext.getCommandManager().executeCommand(AddElementCommand.of(parentNode, spec))) {
                logger.info("Added element '{}' to '{}'", spec.name(), node.getLabel());
            }
        });
    }

    /**
     * Handles add attribute operation for a node: asks for name, type, use and the other
     * properties ({@link NewNodeDialog}) and adds the attribute in one undo step.
     *
     * @param node the parent node
     */
    private void handleAddAttribute(VisualNode node) {
        if (!(node.getModelObject() instanceof XsdNode parentNode)) {
            logger.warn("Cannot add attribute - model object is not an XsdNode: {}",
                    node.getModelObject() != null ? node.getModelObject().getClass() : "null");
            return;
        }
        if (!permits(I18n.t("XsdContextMenuFactory.add-attribute-title"), XsdEditRules.addAttribute(parentNode))) {
            return;
        }
        NewNodeDialog.askAttribute(null, parentNode, editorContext::getSchema, "newAttribute").ifPresent(spec -> {
            if (editorContext.getCommandManager().executeCommand(AddAttributeCommand.of(parentNode, spec))) {
                logger.info("Added attribute '{}' to '{}'", spec.name(), node.getLabel());
            }
        });
    }

    /**
     * Handles toggling the use attribute of an XSD attribute between "required" and "optional".
     *
     * @param node the attribute node
     */
    private void handleToggleUse(VisualNode node) {
        Object modelObject = node.getModelObject();
        if (modelObject instanceof XsdAttribute attribute) {
            String currentUse = attribute.getUse();
            String newUse = "required".equals(currentUse) ? "optional" : "required";
            ChangeUseCommand command = new ChangeUseCommand(editorContext, attribute, newUse);
            editorContext.getCommandManager().executeCommand(command);
            logger.info("Toggled attribute '{}' use to '{}'", node.getLabel(), newUse);
        }
    }

    /**
     * Handles adding a compositor (sequence/choice/all) to a ComplexType node.
     * Navigates to the parent Element and uses AddCompositorCommand.
     *
     * @param node           the ComplexType visual node
     * @param compositorType the type of compositor ("sequence", "choice", or "all")
     */
    private void handleAddCompositorToComplexType(VisualNode node, String compositorType) {
        Object modelObject = node.getModelObject();
        if (modelObject instanceof XsdComplexType complexType) {
            XsdNode parent = complexType.getParent();
            if (parent instanceof XsdElement element) {
                if (runCompositor(element, compositorType)) {
                    logger.info("Added {} to ComplexType '{}'", compositorType, node.getLabel());
                }
            } else {
                logger.warn("Cannot add compositor: ComplexType '{}' has no parent Element", node.getLabel());
            }
        }
    }

    /**
     * Handles changing a compositor node's type (e.g., sequence to choice).
     * Navigates up to the parent Element and uses AddCompositorCommand which replaces existing compositors.
     *
     * @param node       the compositor visual node
     * @param targetType the target compositor type ("sequence", "choice", or "all")
     */
    private void handleChangeCompositorType(VisualNode node, String targetType) {
        Object modelObject = node.getModelObject();
        if (modelObject instanceof XsdNode compositorNode) {
            XsdNode complexType = compositorNode.getParent();
            if (complexType != null) {
                XsdNode element = complexType.getParent();
                if (element instanceof XsdElement xsdElement && runCompositor(xsdElement, targetType)) {
                    logger.info("Changed compositor to {} in '{}'", targetType, xsdElement.getName());
                }
            }
        }
    }

    /**
     * Adds (or switches to) a compositor after checking {@link XsdEditRules#addCompositor}; a typed
     * element drops its type once the user agreed.
     *
     * @return whether the command ran
     */
    private boolean runCompositor(XsdElement element, String kind) {
        var resolved = EditRuleDialogs.resolve(null, I18n.t("XsdContextMenuFactory.add-compositor", kind), XsdEditRules.addCompositor(element, kind));
        if (resolved.isEmpty()) {
            return false;
        }
        boolean replace = resolved.get();
        AddCompositorCommand<?> command = switch (kind) {
            case "choice" -> AddCompositorCommand.choice(element);
            case "all" -> AddCompositorCommand.all(element);
            default -> AddCompositorCommand.sequence(element);
        };
        return editorContext.getCommandManager().executeCommand(replace ? command.replacingType() : command);
    }

    /** @return whether an edit with this verdict may run (shows the reason when it is blocked). */
    private static boolean permits(String title, EditCheck check) {
        if (check.isBlocked()) {
            EditRuleDialogs.showBlocked(null, title, check);
            return false;
        }
        return true;
    }

    /**
     * Handles editing an enumeration value.
     * Uses RenameNodeCommand since the enumeration value is stored as the node name.
     *
     * @param node the enumeration visual node
     */
    private void handleEditEnumerationValue(VisualNode node) {
        TextInputDialog dialog = DialogHelper.createTextInputDialog(node.getLabel());
        dialog.setTitle(I18n.t("XsdContextMenuFactory.edit-enumeration-title"));
        dialog.setHeaderText(I18n.t("XsdContextMenuFactory.edit-enumeration-header"));
        dialog.setContentText(I18n.t("XsdContextMenuFactory.new-value"));

        Optional<String> result = dialog.showAndWait();
        result.ifPresent(newValue -> {
            if (!newValue.trim().isEmpty() && !newValue.equals(node.getLabel())) {
                Object modelObject = node.getModelObject();
                if (modelObject instanceof XsdNode xsdNode) {
                    RenameNodeCommand command = new RenameNodeCommand(xsdNode, newValue.trim());
                    editorContext.getCommandManager().executeCommand(command);
                    logger.info("Changed enumeration value from '{}' to '{}'", node.getLabel(), newValue.trim());
                }
            }
        });
    }

    /**
     * Handles add root element operation for the schema.
     * Creates a new element directly under the schema.
     *
     * @param parentNode the parent node (schema)
     */
    private void handleAddRootElement(XsdNode parentNode) {
        NewNodeDialog.askElement(null, parentNode, editorContext::getSchema, "newElement").ifPresent(spec -> {
            if (editorContext.getCommandManager().executeCommand(AddElementCommand.of(parentNode, spec))) {
                logger.info("Added root element '{}' to schema", spec.name());
            }
        });
    }

    /**
     * Handles add sequence operation for an element.
     * Creates an inline complexType with a sequence if needed.
     *
     * @param node the element node
     */
    private void handleAddSequence(VisualNode node) {
        Object modelObject = node.getModelObject();
        if (modelObject instanceof XsdElement element) {
            if (runCompositor(element, "sequence")) {
                logger.info("Added sequence to element '{}'", element.getName());
            }
        } else {
            logger.warn("Cannot add sequence - model object is not an XsdElement: {}",
                    modelObject != null ? modelObject.getClass() : "null");
        }
    }

    /**
     * Handles add choice operation for an element.
     * Creates an inline complexType with a choice if needed.
     *
     * @param node the element node
     */
    private void handleAddChoice(VisualNode node) {
        Object modelObject = node.getModelObject();
        if (modelObject instanceof XsdElement element) {
            if (runCompositor(element, "choice")) {
                logger.info("Added choice to element '{}'", element.getName());
            }
        } else {
            logger.warn("Cannot add choice - model object is not an XsdElement: {}",
                    modelObject != null ? modelObject.getClass() : "null");
        }
    }

    /**
     * Handles add all operation for an element.
     * Creates an inline complexType with an all compositor if needed.
     *
     * @param node the element node
     */
    private void handleAddAll(VisualNode node) {
        Object modelObject = node.getModelObject();
        if (modelObject instanceof XsdElement element) {
            if (runCompositor(element, "all")) {
                logger.info("Added all to element '{}'", element.getName());
            }
        } else {
            logger.warn("Cannot add all - model object is not an XsdElement: {}",
                    modelObject != null ? modelObject.getClass() : "null");
        }
    }

    /**
     * Creates a Move submenu with Move Up and Move Down options.
     * Menu items are enabled/disabled based on node position.
     *
     * @param node the node to create move menu for
     * @return the Move menu
     */
    private Menu createMoveMenu(VisualNode node) {
        Menu moveMenu = new Menu(I18n.t("XsdContextMenuFactory.move"));
        moveMenu.setGraphic(createColoredIcon("bi-arrows-move", ActionColor.STRUCTURE));

        // Determine if Move Up/Down should be enabled
        Object modelObject = node.getModelObject();
        boolean canMoveUp = false;
        boolean canMoveDown = false;

        if (modelObject instanceof XsdNode xsdNode) {
            XsdNode parent = xsdNode.getParent();
            if (parent != null) {
                int index = parent.getChildren().indexOf(xsdNode);
                canMoveUp = index > 0;
                canMoveDown = index >= 0 && index < parent.getChildren().size() - 1;
            }
        }

        MenuItem moveUpItem = createMenuItem(I18n.t("XsdContextMenuFactory.move-up"), "bi-arrow-up", ActionColor.STRUCTURE, () -> handleMoveUp(node));
        MenuItem moveDownItem = createMenuItem(I18n.t("XsdContextMenuFactory.move-down"), "bi-arrow-down", ActionColor.STRUCTURE, () -> handleMoveDown(node));

        // Override enabled state based on position
        if (!canMoveUp) {
            moveUpItem.setDisable(true);
        }
        if (!canMoveDown) {
            moveDownItem.setDisable(true);
        }

        moveMenu.getItems().addAll(moveUpItem, moveDownItem);
        return moveMenu;
    }

    /**
     * Handles move up operation for a node.
     * Moves the node one position up among its siblings.
     *
     * @param node the node to move up
     */
    private void handleMoveUp(VisualNode node) {
        Object modelObject = node.getModelObject();
        if (modelObject instanceof XsdNode xsdNode) {
            XsdNode parent = xsdNode.getParent();
            if (parent != null) {
                int index = parent.getChildren().indexOf(xsdNode);
                if (index > 0) {
                    MoveNodeCommand command = new MoveNodeCommand(xsdNode, parent, index - 1);
                    editorContext.getCommandManager().executeCommand(command);
                    logger.info("Moved node '{}' up in '{}'", node.getLabel(), parent.getName());
                } else {
                    logger.warn("Cannot move up: node '{}' is already at the top", node.getLabel());
                }
            }
        } else {
            logger.warn("Cannot move up - model object is not an XsdNode: {}",
                    modelObject != null ? modelObject.getClass() : "null");
        }
    }

    /**
     * Handles move down operation for a node.
     * Moves the node one position down among its siblings.
     *
     * @param node the node to move down
     */
    private void handleMoveDown(VisualNode node) {
        Object modelObject = node.getModelObject();
        if (modelObject instanceof XsdNode xsdNode) {
            XsdNode parent = xsdNode.getParent();
            if (parent != null) {
                int index = parent.getChildren().indexOf(xsdNode);
                if (index >= 0 && index < parent.getChildren().size() - 1) {
                    MoveNodeCommand command = new MoveNodeCommand(xsdNode, parent, index + 1);
                    editorContext.getCommandManager().executeCommand(command);
                    logger.info("Moved node '{}' down in '{}'", node.getLabel(), parent.getName());
                } else {
                    logger.warn("Cannot move down: node '{}' is already at the bottom", node.getLabel());
                }
            }
        } else {
            logger.warn("Cannot move down - model object is not an XsdNode: {}",
                    modelObject != null ? modelObject.getClass() : "null");
        }
    }

    /**
     * Handles copy operation for a node.
     * Copies the node to the internal clipboard (for paste within editor) and
     * additionally copies the XSD definition to the system clipboard (for paste in other applications).
     *
     * @param node the node to copy
     */
    private void handleCopy(VisualNode node) {
        Object modelObject = node.getModelObject();
        if (modelObject instanceof XsdNode xsdNode) {
            // Copy to internal clipboard for paste within editor
            editorContext.getClipboard().copy(xsdNode);

            // Also copy XSD definition to system clipboard
            copyXsdDefinitionToSystemClipboard(xsdNode);

            logger.info("Copied node '{}' to clipboard", node.getLabel());
        } else {
            logger.warn("Cannot copy - model object is not an XsdNode: {}",
                    modelObject != null ? modelObject.getClass() : "null");
        }
    }

    /**
     * Serializes the XSD node and copies its definition to the system clipboard.
     * This allows users to paste the XSD code in other applications.
     *
     * @param xsdNode the node to serialize and copy
     */
    private void copyXsdDefinitionToSystemClipboard(XsdNode xsdNode) {
        try {
            org.fxt.freexmltoolkit.controls.v2.editor.serialization.XsdSerializer serializer =
                    new org.fxt.freexmltoolkit.controls.v2.editor.serialization.XsdSerializer();
            String xsdDefinition = serializer.serializeNodeOnly(xsdNode);

            if (xsdDefinition != null && !xsdDefinition.isEmpty()) {
                Clipboard clipboard = Clipboard.getSystemClipboard();
                ClipboardContent content = new ClipboardContent();
                content.putString(xsdDefinition);
                clipboard.setContent(content);
                logger.debug("XSD definition copied to system clipboard: {} characters", xsdDefinition.length());
            }
        } catch (Exception e) {
            logger.warn("Failed to copy XSD definition to system clipboard: {}", e.getMessage());
        }
    }

    /**
     * Handles cut operation for a node.
     * Cuts the node to the clipboard (will be deleted on paste).
     *
     * @param node the node to cut
     */
    private void handleCut(VisualNode node) {
        Object modelObject = node.getModelObject();
        if (modelObject instanceof XsdNode xsdNode) {
            editorContext.getClipboard().cut(xsdNode);
            logger.info("Cut node '{}' to clipboard", node.getLabel());
        } else {
            logger.warn("Cannot cut - model object is not an XsdNode: {}",
                    modelObject != null ? modelObject.getClass() : "null");
        }
    }

    /**
     * Creates a Paste menu item with proper enabled state.
     * Paste is enabled only when clipboard has content.
     *
     * @param node the target parent node for paste
     * @return the configured Paste menu item
     */
    private MenuItem createPasteMenuItem(VisualNode node) {
        XsdClipboard clipboard = editorContext.getClipboard();
        MenuItem pasteItem = createMenuItem(I18n.t("XsdContextMenuFactory.paste-node"), "bi-clipboard-check", ActionColor.CREATE, () -> handlePaste(node));
        pasteItem.getProperties().put(ADDS_CONTENT, Boolean.TRUE);

        // Disable paste if clipboard is empty or the node cannot hold the clipboard's node
        if (!clipboard.hasContent() || !(node.getModelObject() instanceof XsdNode target)
                || XsdEditRules.paste(target, clipboard.getClipboardNode()).isBlocked()) {
            pasteItem.setDisable(true);
        }

        return pasteItem;
    }

    /**
     * Handles paste operation for a node.
     * Pastes the clipboard content as a child of the target node.
     *
     * @param node the target parent node
     */
    private void handlePaste(VisualNode node) {
        XsdClipboard clipboard = editorContext.getClipboard();
        if (!clipboard.hasContent()) {
            logger.warn("Cannot paste: clipboard is empty");
            return;
        }

        Object modelObject = node.getModelObject();
        if (modelObject instanceof XsdNode targetParent) {
            if (!permits(I18n.t("XsdContextMenuFactory.paste-title"), XsdEditRules.paste(targetParent, clipboard.getClipboardNode()))) {
                return;
            }
            PasteNodeCommand command = new PasteNodeCommand(clipboard, targetParent);
            editorContext.getCommandManager().executeCommand(command);
            logger.info("Pasted node to '{}'", node.getLabel());
        } else {
            logger.warn("Cannot paste - target is not an XsdNode: {}",
                    modelObject != null ? modelObject.getClass() : "null");
        }
    }

    /**
     * Copies the XPath of the selected node to the system clipboard.
     * This operation is always available (view and edit mode).
     *
     * @param node the node whose XPath to copy
     */
    private void handleCopyXPath(VisualNode node) {
        if (node == null) {
            logger.warn("Cannot copy XPath: node is null");
            return;
        }

        Object modelObject = node.getModelObject();
        if (!(modelObject instanceof XsdNode xsdNode)) {
            logger.warn("Cannot copy XPath: model object is not an XsdNode: {}",
                    modelObject != null ? modelObject.getClass() : "null");
            return;
        }

        String xpath = xsdNode.getXPath();
        if (xpath != null && !xpath.isEmpty()) {
            Clipboard clipboard = Clipboard.getSystemClipboard();
            ClipboardContent content = new ClipboardContent();
            content.putString(xpath);
            clipboard.setContent(content);
            logger.debug("XPath copied to clipboard: {}", xpath);
        } else {
            logger.warn("Cannot copy XPath: XPath is null or empty for node '{}'", node.getLabel());
        }
    }

    /**
     * Handles opening a ComplexType in the Type Editor.
     *
     * @param node the ComplexType node to edit
     */
    private void handleEditComplexType(VisualNode node) {
        Object modelObject = node.getModelObject();
        if (modelObject instanceof XsdComplexType complexType) {
            if (openComplexTypeEditorCallback != null) {
                logger.info("Opening ComplexType '{}' in Type Editor", node.getLabel());
                openComplexTypeEditorCallback.accept(complexType);
            } else {
                logger.warn("Cannot open Type Editor - callback not set");
            }
        } else {
            logger.warn("Cannot edit type - model object is not a ComplexType: {}",
                    modelObject != null ? modelObject.getClass() : "null");
        }
    }

    /**
     * Handles opening a SimpleType in the Type Editor.
     *
     * @param node the SimpleType node to edit
     */
    private void handleEditSimpleType(VisualNode node) {
        Object modelObject = node.getModelObject();
        if (modelObject instanceof XsdSimpleType simpleType) {
            if (openSimpleTypeEditorCallback != null) {
                logger.info("Opening SimpleType '{}' in Type Editor", node.getLabel());
                openSimpleTypeEditorCallback.accept(simpleType);
            } else {
                logger.warn("Cannot open Type Editor - callback not set");
            }
        } else {
            logger.warn("Cannot edit type - model object is not a SimpleType: {}",
                    modelObject != null ? modelObject.getClass() : "null");
        }
    }

    /**
     * Checks if an element node references a ComplexType.
     *
     * @param node the element node to check
     * @return true if element references a ComplexType
     */
    private boolean hasComplexTypeReference(VisualNode node) {
        Object modelObject = node.getModelObject();
        if (modelObject instanceof XsdElement element) {
            String typeName = element.getType();
            if (typeName != null && !typeName.isEmpty() && !typeName.startsWith("xs:")) {
                // Element references a custom type - check if it's a ComplexType
                XsdComplexType complexType = findComplexTypeInSchema(typeName);
                return complexType != null;
            }
        }
        return false;
    }

    /**
     * Checks if an element node references a SimpleType.
     *
     * @param node the element node to check
     * @return true if element references a SimpleType
     */
    private boolean hasSimpleTypeReference(VisualNode node) {
        Object modelObject = node.getModelObject();
        if (modelObject instanceof XsdElement element) {
            String typeName = element.getType();
            if (typeName != null && !typeName.isEmpty() && !typeName.startsWith("xs:")) {
                // Element references a custom type - check if it's a SimpleType
                XsdSimpleType simpleType = findSimpleTypeInSchema(typeName);
                return simpleType != null;
            }
        }
        return false;
    }

    /**
     * Checks if an attribute node references a SimpleType.
     *
     * @param node the attribute node to check
     * @return true if attribute references a SimpleType
     */
    private boolean hasAttributeSimpleTypeReference(VisualNode node) {
        Object modelObject = node.getModelObject();
        if (modelObject instanceof XsdAttribute attribute) {
            String typeName = attribute.getType();
            if (typeName != null && !typeName.isEmpty() && !typeName.startsWith("xs:")) {
                // Attribute references a custom type - check if it's a SimpleType
                XsdSimpleType simpleType = findSimpleTypeInSchema(typeName);
                return simpleType != null;
            }
        }
        return false;
    }

    /**
     * Checks if a compositor (Sequence/Choice/All) can be added to an element.
     * Returns false if element has a type or ref attribute set.
     * Following XSD standard: element can have either a type OR child compositors, not both.
     *
     * @param node the element node to check
     * @return true if compositor can be added (element has no type/ref)
     */
    private boolean canAddCompositor(VisualNode node) {
        return node.getModelObject() instanceof XsdNode xsdNode && !XsdEditRules.addCompositor(xsdNode, "sequence").isBlocked();
    }

    /**
     * Checks if child elements can be added to a node.
     * According to XSD standard, child elements can only be added to:
     * - Compositor nodes (Sequence/Choice/All) directly
     * - Element nodes that have a compositor child
     *
     * Returns false if:
     * - Node is an Element with a SimpleType
     * - Node is an Element without a compositor child
     *
     * @param node the node to check (element or compositor)
     * @return true if child elements can be added to this node
     */
    private boolean canAddElement(VisualNode node) {
        return node.getModelObject() instanceof XsdNode xsdNode && !XsdEditRules.addElement(xsdNode).isBlocked();
    }

    /**
     * Checks if attributes can be added to an element.
     * According to XSD standard, attributes cannot coexist with compositor children
     * (Sequence/Choice/All) in the same complexType.
     *
     * Returns false if:
     * - Element has a SimpleType
     * - Element has a compositor child (Sequence/Choice/All)
     *
     * @param node the element node to check
     * @return true if attributes can be added to the element
     */
    private boolean canAddAttribute(VisualNode node) {
        return node.getModelObject() instanceof XsdNode xsdNode && !XsdEditRules.addAttribute(xsdNode).isBlocked();
    }

    /**
     * Handles opening the ComplexType that an element references.
     *
     * @param node the element node
     */
    private void handleEditReferencedComplexType(VisualNode node) {
        logger.info("handleEditReferencedComplexType called for node: {}", node.getLabel());

        Object modelObject = node.getModelObject();
        logger.debug("Model object type: {}", modelObject != null ? modelObject.getClass().getSimpleName() : "null");

        if (modelObject instanceof XsdElement element) {
            String typeName = element.getType();
            logger.info("Element '{}' has type attribute: '{}'", node.getLabel(), typeName);

            if (typeName != null && !typeName.isEmpty()) {
                // Find the ComplexType in the schema
                XsdComplexType complexType = findComplexTypeInSchema(typeName);

                if (complexType != null) {
                    if (openComplexTypeEditorCallback != null) {
                        logger.info("Opening referenced ComplexType '{}' in Type Editor", typeName);
                        openComplexTypeEditorCallback.accept(complexType);
                    } else {
                        logger.error("Cannot open Type Editor - openComplexTypeEditorCallback is NOT SET!");
                    }
                } else {
                    logger.warn("Referenced type '{}' not found or is not a ComplexType", typeName);
                }
            } else {
                logger.warn("Element '{}' has no type attribute or empty type", node.getLabel());
            }
        } else {
            logger.warn("Model object is not an XsdElement: {}", modelObject);
        }
    }

    /**
     * Handles opening the SimpleType that an element references.
     *
     * @param node the element node
     */
    private void handleEditReferencedSimpleType(VisualNode node) {
        logger.info("handleEditReferencedSimpleType called for node: {}", node.getLabel());

        Object modelObject = node.getModelObject();
        logger.debug("Model object type: {}", modelObject != null ? modelObject.getClass().getSimpleName() : "null");

        if (modelObject instanceof XsdElement element) {
            String typeName = element.getType();
            logger.info("Element '{}' has type attribute: '{}'", node.getLabel(), typeName);

            if (typeName != null && !typeName.isEmpty()) {
                // Find the SimpleType in the schema
                XsdSimpleType simpleType = findSimpleTypeInSchema(typeName);

                if (simpleType != null) {
                    if (openSimpleTypeEditorCallback != null) {
                        logger.info("Opening referenced SimpleType '{}' in Type Editor", typeName);
                        openSimpleTypeEditorCallback.accept(simpleType);
                    } else {
                        logger.error("Cannot open Type Editor - openSimpleTypeEditorCallback is NOT SET!");
                    }
                } else {
                    logger.warn("Referenced type '{}' not found or is not a SimpleType", typeName);
                }
            } else {
                logger.warn("Element '{}' has no type attribute or empty type", node.getLabel());
            }
        } else {
            logger.warn("Model object is not an XsdElement: {}", modelObject);
        }
    }

    /**
     * Handles opening the SimpleType that an attribute references.
     *
     * @param node the attribute node
     */
    private void handleEditReferencedAttributeSimpleType(VisualNode node) {
        logger.info("handleEditReferencedAttributeSimpleType called for node: {}", node.getLabel());

        Object modelObject = node.getModelObject();
        logger.debug("Model object type: {}", modelObject != null ? modelObject.getClass().getSimpleName() : "null");

        if (modelObject instanceof XsdAttribute attribute) {
            String typeName = attribute.getType();
            logger.info("Attribute '{}' has type attribute: '{}'", node.getLabel(), typeName);

            if (typeName != null && !typeName.isEmpty()) {
                // Find the SimpleType in the schema
                XsdSimpleType simpleType = findSimpleTypeInSchema(typeName);

                if (simpleType != null) {
                    if (openSimpleTypeEditorCallback != null) {
                        logger.info("Opening referenced SimpleType '{}' in Type Editor", typeName);
                        openSimpleTypeEditorCallback.accept(simpleType);
                    } else {
                        logger.error("Cannot open Type Editor - openSimpleTypeEditorCallback is NOT SET!");
                    }
                } else {
                    logger.warn("Referenced type '{}' not found or is not a SimpleType", typeName);
                }
            } else {
                logger.warn("Attribute '{}' has no type attribute or empty type", node.getLabel());
            }
        } else {
            logger.warn("Model object is not an XsdAttribute: {}", modelObject);
        }
    }

    /**
     * Finds a ComplexType by name in the schema.
     * Handles namespace prefixes (e.g., "tns:MyType" matches "MyType").
     *
     * @param typeName the name of the type to find
     * @return the ComplexType, or null if not found
     */
    private XsdComplexType findComplexTypeInSchema(String typeName) {
        if (editorContext == null || editorContext.getSchema() == null) {
            logger.warn("Cannot find ComplexType '{}' - editorContext or schema is null", typeName);
            return null;
        }

        // Remove namespace prefix if present (e.g., "tns:MyType" -> "MyType")
        String localTypeName = typeName;
        if (typeName.contains(":")) {
            localTypeName = typeName.substring(typeName.indexOf(':') + 1);
            logger.debug("Stripped namespace prefix: '{}' -> '{}'", typeName, localTypeName);
        }

        logger.debug("Searching for ComplexType '{}' in schema with {} children",
                localTypeName, editorContext.getSchema().getChildren().size());

        // Search for ComplexType in schema's children
        for (XsdNode child : editorContext.getSchema().getChildren()) {
            if (child instanceof XsdComplexType complexType) {
                String complexTypeName = complexType.getName();
                logger.trace("Checking ComplexType: '{}' against '{}'", complexTypeName, localTypeName);

                // Match exact name or local name after prefix stripping
                if (localTypeName.equals(complexTypeName)) {
                    logger.info("Found ComplexType '{}' in schema", localTypeName);
                    return complexType;
                }
            }
        }

        logger.warn("ComplexType '{}' not found in schema children. Available types: {}",
                localTypeName,
                editorContext.getSchema().getChildren().stream()
                    .filter(c -> c instanceof XsdComplexType)
                    .map(c -> c.getName())
                    .toList());
        return null;
    }

    /**
     * Finds a SimpleType by name in the schema.
     * Handles namespace prefixes (e.g., "tns:MyType" matches "MyType").
     *
     * @param typeName the name of the type to find
     * @return the SimpleType, or null if not found
     */
    private XsdSimpleType findSimpleTypeInSchema(String typeName) {
        if (editorContext == null || editorContext.getSchema() == null) {
            logger.warn("Cannot find SimpleType '{}' - editorContext or schema is null", typeName);
            return null;
        }

        // Remove namespace prefix if present (e.g., "tns:MyType" -> "MyType")
        String localTypeName = typeName;
        if (typeName.contains(":")) {
            localTypeName = typeName.substring(typeName.indexOf(':') + 1);
            logger.debug("Stripped namespace prefix: '{}' -> '{}'", typeName, localTypeName);
        }

        logger.debug("Searching for SimpleType '{}' in schema with {} children",
                localTypeName, editorContext.getSchema().getChildren().size());

        // Search for SimpleType in schema's children
        for (XsdNode child : editorContext.getSchema().getChildren()) {
            if (child instanceof XsdSimpleType simpleType) {
                String simpleTypeName = simpleType.getName();
                logger.trace("Checking SimpleType: '{}' against '{}'", simpleTypeName, localTypeName);

                // Match exact name or local name after prefix stripping
                if (localTypeName.equals(simpleTypeName)) {
                    logger.info("Found SimpleType '{}' in schema", localTypeName);
                    return simpleType;
                }
            }
        }

        logger.warn("SimpleType '{}' not found in schema children. Available types: {}",
                localTypeName,
                editorContext.getSchema().getChildren().stream()
                    .filter(c -> c instanceof XsdSimpleType)
                    .map(c -> c.getName())
                    .toList());
        return null;
    }

    /**
     * Creates a colored IconifyIcon for menu items.
     * Matches the style from XmlGraphicEditor for consistent look & feel.
     *
     * @param iconLiteral the icon literal (e.g., "bi-plus-circle")
     * @param color the hex color code (e.g., ActionColor.CREATE)
     * @return the configured IconifyIcon
     */
    private IconifyIcon createColoredIcon(String iconLiteral, ActionColor color) {
        IconifyIcon icon = new IconifyIcon(iconLiteral);
        icon.setIconSize(12);
        return SemanticIcon.paint(icon, color);
    }
}
