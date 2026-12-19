package org.fxt.freexmltoolkit.controls.v2.xmleditor.view;

import java.beans.PropertyChangeEvent;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.fxt.freexmltoolkit.controls.v2.xmleditor.commands.ChildOrder;
import org.fxt.freexmltoolkit.controls.v2.xmleditor.commands.CompositeXmlCommand;
import org.fxt.freexmltoolkit.controls.v2.xmleditor.commands.ConvertNodeTypeCommand;
import org.fxt.freexmltoolkit.controls.v2.xmleditor.commands.RenameAttributeCommand;
import org.fxt.freexmltoolkit.controls.v2.xmleditor.commands.RenameNodeCommand;
import org.fxt.freexmltoolkit.controls.v2.xmleditor.commands.SetAttributeCommand;
import org.fxt.freexmltoolkit.controls.v2.xmleditor.commands.SetCDataTextCommand;
import org.fxt.freexmltoolkit.controls.v2.xmleditor.commands.SetCommentTextCommand;
import org.fxt.freexmltoolkit.controls.v2.xmleditor.commands.SetElementTextCommand;
import org.fxt.freexmltoolkit.controls.v2.xmleditor.commands.SetProcessingInstructionCommand;
import org.fxt.freexmltoolkit.controls.v2.xmleditor.commands.SetTextCommand;
import org.fxt.freexmltoolkit.controls.v2.xmleditor.commands.SortElementsCommand;
import org.fxt.freexmltoolkit.controls.v2.xmleditor.editor.XmlEditorContext;
import org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlCData;
import org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlComment;
import org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlDocument;
import org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlElement;
import org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlNode;
import org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlProcessingInstruction;
import org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlText;
import org.fxt.freexmltoolkit.controls.v2.xmleditor.widgets.TypeAwareWidgetFactory;
import org.fxt.freexmltoolkit.i18n.I18n;

/**
 * {@link GridModelAdapter} for the XML instance grid: flattens the {@link XmlDocument} of an
 * {@link XmlEditorContext} via {@link FlatRow#flatten(XmlDocument)}, turns same-name sibling
 * groups into {@link RepeatingElementsTable}s, offers schema-driven type-aware edit widgets
 * and documentation tooltips, and maps inline edits onto the XML command set.
 */
public class XmlGridAdapter implements GridModelAdapter<XmlNode> {

    private static final Logger logger = LogManager.getLogger(XmlGridAdapter.class);

    private final XmlEditorContext context;

    /** Formulas over large contexts are evaluated off the FX thread, once per model state. */
    private final AsyncFormulas formulas;

    /** Filters over large contexts likewise. */
    private final AsyncFilters filters;

    /**
     * Receives the warning when a written value is not valid for the bound schema (values are written anyway).
     * The canvas shows it as a toast; tests replace it.
     */
    private java.util.function.Consumer<String> warningHandler = message -> { };

    public XmlGridAdapter(XmlEditorContext context) {
        this.context = context;
        this.formulas = new AsyncFormulas(() -> context.getCommandManager().getRevision(),
                context::getDocument, org.fxt.freexmltoolkit.FxtGui.executorService);
        this.filters = new AsyncFilters(() -> context.getCommandManager().getRevision(),
                context::getDocument, org.fxt.freexmltoolkit.FxtGui.executorService);
    }

    /** @return the wrapped editor context */
    public XmlEditorContext getContext() {
        return context;
    }

    // ==================== Document → rows ====================

    @Override
    public boolean hasDocument() {
        return context.getDocument() != null;
    }

    @Override
    public List<FlatRow> flatten() {
        return FlatRow.flatten(context.getDocument());
    }

    @Override
    public List<FlatRow> flatten(java.util.function.Predicate<String> groupAsTable) {
        return FlatRow.flatten(context.getDocument(), groupAsTable);
    }

    /**
     * Attaches RepeatingElementsTable instances to FlatRows that represent
     * repeating element groups (2+ siblings with the same tag name).
     */
    @Override
    public String describe(FlatRow row) {
        return nodeOf(row) instanceof org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlElement element
                ? ElementDescriptions.of(element) : null;
    }

    @Override
    public String collapsedPreview(FlatRow row, int maxChars) {
        if (row.isVirtual()) {
            return null;
        }
        return row.getModelNode() instanceof XmlNode node ? XmlNodePreview.of(node, maxChars) : null;
    }

    @Override
    public void attachTables(List<FlatRow> rows, Runnable onLayoutChanged) {
        // The tables of the last rebuild: a new table takes over their unchanged records and widths
        Map<TableKey, RepeatingElementsTable> previous = builtTables;
        Map<TableKey, RepeatingElementsTable> built = new HashMap<>();
        builtTables = built;
        for (FlatRow row : rows) {
            // flatten() already grouped the siblings; rescanning them per row cost tens of ms
            List<XmlElement> group = row.getRepeatingGroup();
            if (group != null && !group.isEmpty()) {
                // Built when the group is first expanded or drawn (FlatRow#setRepeatingTableFactory)
                String label = row.getLabel();
                int depth = row.getDepth();
                TableKey key = new TableKey(group.getFirst().getParent(), label);
                row.setRepeatingTableFactory(() -> {
                    RepeatingElementsTable table = new RepeatingElementsTable(label, group, depth,
                            onLayoutChanged, previous.remove(key));
                    built.put(key, table);
                    return table;
                });
            }
        }
    }

    /** A repeating group's table: the parent holding the group (by identity) and the group's name. */
    private record TableKey(XmlNode parent, String name) {
        @Override
        public boolean equals(Object o) {
            return o instanceof TableKey other && other.parent == parent && other.name.equals(name);
        }

        @Override
        public int hashCode() {
            return System.identityHashCode(parent) * 31 + name.hashCode();
        }
    }

    /** The tables built since the last {@link #attachTables} (handed to the next rebuild's tables). */
    private Map<TableKey, RepeatingElementsTable> builtTables = new HashMap<>();

    @Override
    public void addModelListener(Runnable onModelChanged) {
        context.addPropertyChangeListener("document", evt -> onModelChanged.run());
    }

    @Override
    public void installViewHooks(GridCanvasView<XmlNode> view) {
        context.addPropertyChangeListener("mixedContentDetected", this::onMixedContentDetected);
        warningHandler = message -> {
            javafx.stage.Window window = view.getScene() != null ? view.getScene().getWindow() : null;
            if (window != null) {
                ToastNotification.show(window, message, ToastNotification.Type.WARNING);
            }
        };
        formulas.setOnReady(view::formulasChanged);
        filters.setOnReady(view::rebuildTree);
    }

    /**
     * Handles mixed content detection event.
     */
    @SuppressWarnings("unchecked")
    private void onMixedContentDetected(PropertyChangeEvent evt) {
        List<XmlElement> mixedElements = (List<XmlElement>) evt.getNewValue();
        if (mixedElements == null || mixedElements.isEmpty()) {
            return;
        }

        javafx.application.Platform.runLater(() -> {
            javafx.scene.control.Alert alert = org.fxt.freexmltoolkit.util.DialogHelper.createAlert(
                    javafx.scene.control.Alert.AlertType.WARNING);
            alert.setTitle(I18n.t("XmlGridAdapter.mixed-content-detected"));
            alert.setHeaderText(I18n.t("XmlGridAdapter.this-xml-contains-element-s", mixedElements.size()));

            StringBuilder details = new StringBuilder();
            details.append(I18n.t("XmlGridAdapter.mixed-elements-found"));
            int count = 0;
            for (XmlElement elem : mixedElements) {
                if (count++ >= 5) {
                    details.append(I18n.t("XmlGridAdapter.and-more", String.valueOf(mixedElements.size() - 5)));
                    break;
                }
                details.append("- <").append(elem.getName()).append(">\n");
            }
            details.append(I18n.t("XmlGridAdapter.mixed-may-cause-issues"));

            alert.setContentText(details.toString());
            alert.showAndWait();
        });
    }

    // ==================== Nodes & selection ====================

    @Override
    public XmlNode nodeOf(FlatRow row) {
        if (row == null || row.isVirtual()) {
            return null; // a sibling group is no node: menu actions must not hit the parent
        }
        return row.getModelNode() instanceof XmlNode node ? node : null;
    }

    @Override
    public XmlNode nodeOf(RepeatingElementsTable.TableRow row) {
        return row != null ? row.getElement() : null;
    }

    @Override
    public boolean contains(XmlNode ancestor, XmlNode node) {
        for (XmlNode n = node; n != null; n = n.getParent()) {
            if (n == ancestor) {
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean containsInColumn(XmlNode member, String column, XmlNode node) {
        if (member instanceof XmlElement element && column != null && !column.startsWith("@")) {
            for (XmlElement child : element.getChildElements(column)) {
                if (contains(child, node)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** A child-element cell holding exactly one element of its column stands for that element. */
    @Override
    public XmlNode cellNode(RepeatingElementsTable.TableRow row, String column) {
        XmlElement element = row != null ? row.getElement() : null;
        if (element == null || column == null || column.startsWith("@")) {
            return null;
        }
        List<XmlElement> members = element.getChildElements(column);
        return members.size() == 1 ? members.getFirst() : null;
    }

    @Override
    public void select(XmlNode node) {
        context.getSelectionModel().setSelectedNode(node);
    }

    // ==================== Rendering ====================

    @Override
    public String decorateLeafValue(FlatRow row) {
        return "\"" + row.getValue() + "\"";
    }

    @Override
    public String emptyStateText() {
        return I18n.t("XmlGridAdapter.no-xml-document-loaded");
    }

    // ==================== Inline editing ====================

    @Override
    public boolean canEditName(FlatRow row) {
        return switch (row.getType()) {
            case ELEMENT -> row.getModelNode() instanceof XmlElement && !row.isTableGroupOwner();
            case ATTRIBUTE -> row.getModelNode() instanceof XmlElement;
            case PROCESSING_INSTRUCTION -> row.getModelNode() instanceof XmlProcessingInstruction;
            default -> false;
        };
    }

    @Override
    public boolean canEditValue(FlatRow row) {
        if (row.getType() == FlatRow.RowType.DOCUMENT || row.isVirtual()
                || row.isTableGroupOwner()) {
            return false;
        }
        return !(row.getType() == FlatRow.RowType.ELEMENT
                && row.getModelNode() instanceof XmlElement el && el.hasElementChildren());
    }

    @Override
    public List<String> typeTargets(FlatRow row) {
        if (row.isTableGroupOwner() || row.isVirtual() || GridFormulas.isFormula(
                row.getModelNode() instanceof XmlNode n ? n : null)) {
            return List.of();
        }
        List<ConvertNodeTypeCommand.Kind> kinds;
        if (row.getType() == FlatRow.RowType.ATTRIBUTE) {
            kinds = row.getModelNode() instanceof XmlElement ? ConvertNodeTypeCommand.targetsOfAttribute() : List.of();
        } else if (row.getModelNode() instanceof XmlNode node) {
            kinds = ConvertNodeTypeCommand.targetsOfNode(node);
        } else {
            kinds = List.of();
        }
        return kinds.stream().map(ConvertNodeTypeCommand.Kind::label).toList();
    }

    // ==================== Formulas ====================

    @Override
    public boolean supportsFormulas() {
        return true;
    }

    @Override
    public boolean isFormulaRow(FlatRow row) {
        return row.getType() == FlatRow.RowType.PROCESSING_INSTRUCTION
                && row.getModelNode() instanceof XmlProcessingInstruction pi && GridFormulas.isFormula(pi);
    }

    @Override
    public FormulaView formula(FlatRow row) {
        if (row.getType() != FlatRow.RowType.PROCESSING_INSTRUCTION
                || !(row.getModelNode() instanceof XmlProcessingInstruction pi) || !GridFormulas.isFormula(pi)) {
            return null;
        }
        GridFormulas.Evaluated e = formulas.evaluate(pi);
        return new FormulaView(e.formula().name(), e.formula().expression(), e.result(), e.error(), e.formula().store());
    }

    // ==================== Filters ====================

    @Override
    public boolean supportsFilters() {
        return true;
    }

    @Override
    public java.util.Map<String, String> savedFilters() {
        long revision = context.getCommandManager().getRevision();
        if (savedFiltersCache == null || savedFiltersRevision != revision
                || savedFiltersDocument != context.getDocument()) {
            // Walking every element of a 150-MB document for filter instructions took a second
            // on each rebuild of the grid: once per model state.
            java.util.Map<String, String> result = new java.util.LinkedHashMap<>();
            if (savedFiltersDocument != context.getDocument()) {
                savedFiltersMemo = new GridFilters.Memo();
            }
            GridFilters.savedFilters(context.getDocument(), savedFiltersMemo)
                    .forEach((key, pi) -> result.put(key, GridFilters.parse(pi.getData())));
            savedFiltersCache = java.util.Collections.unmodifiableMap(result);
            savedFiltersRevision = revision;
            savedFiltersDocument = context.getDocument();
        }
        return new java.util.LinkedHashMap<>(savedFiltersCache);
    }

    private java.util.Map<String, String> savedFiltersCache;
    private long savedFiltersRevision;
    private Object savedFiltersDocument;
    private GridFilters.Memo savedFiltersMemo = new GridFilters.Memo();

    @Override
    public boolean supportsSavedFilters() {
        return true;
    }

    @Override
    public boolean isSavedFilter(FlatRow row) {
        return row.getModelNode() instanceof XmlElement element && GridFilters.of(element) != null;
    }

    @Override
    public boolean saveFilter(FlatRow row, String expression) {
        if (!(row.getModelNode() instanceof XmlElement element) || expression == null || expression.isBlank()) {
            return false;
        }
        XmlProcessingInstruction pi = GridFilters.of(element);
        if (pi != null && expression.strip().equals(GridFilters.parse(pi.getData()))) {
            return false;
        }
        // As the element's first child: in the file it stands right after the start tag
        return context.executeCommand(pi == null
                ? new org.fxt.freexmltoolkit.controls.v2.xmleditor.commands.InsertNodeCommand(
                        element, GridFilters.create(expression.strip()), 0)
                : GridFilters.update(pi, expression.strip()));
    }

    @Override
    public boolean removeSavedFilter(FlatRow row) {
        XmlProcessingInstruction pi = row.getModelNode() instanceof XmlElement element ? GridFilters.of(element) : null;
        return pi != null && context.executeCommand(
                new org.fxt.freexmltoolkit.controls.v2.xmleditor.commands.DeleteNodeCommand(pi));
    }

    @Override
    public boolean removeAllSavedFilters() {
        List<org.fxt.freexmltoolkit.controls.v2.xmleditor.commands.XmlCommand> parts = new java.util.ArrayList<>();
        for (XmlProcessingInstruction pi : GridFilters.savedFilters(context.getDocument()).values()) {
            parts.add(new org.fxt.freexmltoolkit.controls.v2.xmleditor.commands.DeleteNodeCommand(pi));
        }
        return !parts.isEmpty() && context.executeCommand(new CompositeXmlCommand("Remove saved filters", parts));
    }

    @Override
    public boolean isFilterPending(FlatRow row, String expression) {
        return row.getModelNode() instanceof XmlElement context && !row.isVirtual()
                && filters.evaluate(context, expression).pending();
    }

    @Override
    public java.util.function.Predicate<Object> filterPredicate(FlatRow row, String expression) {
        if (!(row.getModelNode() instanceof XmlElement context) || row.isVirtual()) {
            return null;
        }
        AsyncFilters.Outcome outcome = filters.evaluate(context, expression);
        if (outcome.error() != null) {
            throw new IllegalArgumentException(outcome.error());
        }
        if (outcome.matches() == null) {
            return null; // first evaluation still running: unfiltered until it is done
        }
        java.util.Set<XmlNode> matches = outcome.matches();
        java.util.Set<XmlNode> ancestors = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        for (XmlNode match : matches) {
            XmlNode current = match.getParent();
            while (current != null && current != context) {
                ancestors.add(current);
                current = current.getParent();
            }
        }
        return candidate -> {
            if (!(candidate instanceof XmlNode node) || node == context) {
                return true;
            }
            if (ancestors.contains(node)) {
                return true;
            }
            XmlNode current = node;
            while (current != null && current != context) {
                if (matches.contains(current)) {
                    return true; // the match itself or a node in its subtree
                }
                current = current.getParent();
            }
            return false;
        };
    }

    @Override
    public String focusFilterExpression(FlatRow root, Object target) {
        if (!(root.getModelNode() instanceof XmlElement rootElement)
                || !(target instanceof XmlNode node) || node == rootElement) {
            return null;
        }
        String rootPath = org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlNodeXPath.positional(rootElement);
        String path = org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlNodeXPath.positional(
                node instanceof XmlElement ? node : node.getParent());
        if (!path.startsWith(rootPath + "/")) {
            return null;
        }
        // Local names only: the expression must not depend on namespace prefixes being declared
        return path.substring(rootPath.length() + 1);
    }

    @Override
    public String valueFilterExpression(Object member, String columnKey, String value) {
        if (!(member instanceof XmlElement element) || columnKey == null || columnKey.isBlank()) {
            return null;
        }
        String step;
        if (XmlGridRecord.TEXT_KEY.equals(columnKey)) {
            step = ".";
        } else if (columnKey.startsWith("@")) {
            step = columnKey;
        } else {
            // The child as written (prefix included), so prefixed documents match too
            List<XmlElement> children = element.getChildElements(columnKey);
            step = children.isEmpty() ? columnKey : children.getFirst().getQualifiedName();
        }
        String text = value != null ? value : "";
        String stripped = text.strip();
        // Surrounding whitespace (indented text) would make an exact comparison fail
        String operand = stripped.equals(text) ? step : "normalize-space(" + step + ")";
        return element.getQualifiedName() + "[" + operand + "=" + stringLiteral(stripped) + "]";
    }

    /** @return {@code text} as an XQuery string literal (apostrophes doubled) */
    static String stringLiteral(String text) {
        return "'" + text.replace("'", "''") + "'";
    }

    // ==================== Validation markers ====================

    @Override
    public int sourceLine(FlatRow row) {
        if (row.isVirtual()) {
            return 0;
        }
        return row.getModelNode() instanceof XmlElement el ? Math.max(0, el.getSourceLineNumber()) : 0;
    }

    @Override
    public int[] memberSourceLines(FlatRow row) {
        List<XmlElement> members = row.getRepeatingGroup();
        if (members == null) {
            return new int[0];
        }
        int[] lines = new int[members.size()];
        for (int i = 0; i < lines.length; i++) {
            lines[i] = Math.max(0, members.get(i).getSourceLineNumber());
        }
        return lines;
    }

    // ==================== Drag & drop ====================

    /** @return the node a row stands for when dragged: attributes and table owners are not draggable */
    private static XmlNode draggableNode(FlatRow row) {
        if (row == null || row.getType() == FlatRow.RowType.ATTRIBUTE || row.isVirtual()
                || row.isTableGroupOwner()) {
            return null;
        }
        return row.getModelNode() instanceof XmlNode node && node.getParent() instanceof XmlElement ? node : null;
    }

    @Override
    public String dragText(FlatRow row) {
        XmlNode node = draggableNode(row);
        return node != null ? node.serialize(0) : null;
    }

    @Override
    public boolean canDrag(FlatRow row) {
        return draggableNode(row) != null;
    }

    @Override
    public boolean canDrop(FlatRow dragged, FlatRow target, DropPosition position) {
        if (target == null || target.getType() == FlatRow.RowType.ATTRIBUTE
                || target.isVirtual()) {
            return false;
        }
        Object targetNode = target.getModelNode();
        if (position == DropPosition.VALUE) {
            return dragged == null && canEditValue(target);
        }
        if (position == DropPosition.INTO) {
            if (!(targetNode instanceof XmlElement el) || target.isTableGroupOwner() || el.hasNonWhitespaceTextContent()) {
                return false;
            }
        } else if (!(targetNode instanceof XmlNode tn) || !(tn.getParent() instanceof XmlElement)) {
            return false; // no siblings of the root / at document level
        }
        if (dragged == null) {
            return true;
        }
        XmlNode node = draggableNode(dragged);
        if (node == null || !(targetNode instanceof XmlNode tn)) {
            return false;
        }
        // Never into itself or one of its descendants
        return tn != node && !tn.isDescendantOf(node);
    }

    @Override
    public boolean dropRow(FlatRow dragged, FlatRow target, DropPosition position, boolean copy) {
        if (!canDrop(dragged, target, position)) {
            return false;
        }
        XmlNode node = draggableNode(dragged);
        XmlNode targetNode = (XmlNode) target.getModelNode();
        XmlElement parent;
        int index;
        if (position == DropPosition.INTO) {
            parent = (XmlElement) targetNode;
            index = -1;
        } else {
            parent = (XmlElement) targetNode.getParent();
            index = parent.indexOf(targetNode) + (position == DropPosition.AFTER ? 1 : 0);
        }
        if (copy) {
            XmlNode duplicate = node.deepCopy("");
            return context.executeCommand(new org.fxt.freexmltoolkit.controls.v2.xmleditor.commands.InsertNodeCommand(
                    parent, duplicate, index));
        }
        // MoveNodeCommand applies the index after removing the node from its old place
        if (index >= 0 && node.getParent() == parent && parent.indexOf(node) < index) {
            index--;
        }
        if (node.getParent() == parent && index == parent.indexOf(node)) {
            return false; // dropped onto its own place
        }
        return context.executeCommand(new org.fxt.freexmltoolkit.controls.v2.xmleditor.commands.MoveNodeCommand(
                node, parent, index));
    }

    @Override
    public boolean dropText(FlatRow target, DropPosition position, String text) {
        if (text == null || !canDrop(null, target, position)) {
            return false;
        }
        if (position == DropPosition.VALUE) {
            return commitRowEdit(target, false, text.strip());
        }
        XmlNode targetNode = (XmlNode) target.getModelNode();
        XmlElement parent = position == DropPosition.INTO ? (XmlElement) targetNode : (XmlElement) targetNode.getParent();
        int index = position == DropPosition.INTO ? -1
                : parent.indexOf(targetNode) + (position == DropPosition.AFTER ? 1 : 0);
        List<XmlNode> nodes = parseFragment(text);
        List<org.fxt.freexmltoolkit.controls.v2.xmleditor.commands.XmlCommand> parts = new java.util.ArrayList<>();
        int at = index;
        for (XmlNode n : nodes) {
            parts.add(new org.fxt.freexmltoolkit.controls.v2.xmleditor.commands.InsertNodeCommand(parent, n, at));
            if (at >= 0) {
                at++;
            }
        }
        return !parts.isEmpty() && context.executeCommand(new CompositeXmlCommand("Drop " + parts.size() + " node(s)", parts));
    }

    /** Parses dropped text as an XML fragment (nodes); plain text becomes one text node. */
    static List<XmlNode> parseFragment(String text) {
        String trimmed = text.strip();
        if (trimmed.startsWith("<")) {
            try {
                org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlDocument doc =
                        new org.fxt.freexmltoolkit.controls.v2.xmleditor.serialization.XmlParser()
                                .parse("<fxt-fragment>" + trimmed + "</fxt-fragment>");
                XmlElement wrapper = doc.getRootElement();
                List<XmlNode> nodes = new java.util.ArrayList<>();
                for (XmlNode child : List.copyOf(wrapper.getChildren())) {
                    if (child instanceof XmlText t && t.isWhitespace()) {
                        continue;
                    }
                    nodes.add(child.deepCopy(""));
                }
                return nodes;
            } catch (Exception e) {
                // not well-formed: fall through to plain text
            }
        }
        return trimmed.isEmpty() ? List.of() : List.of(new XmlText(trimmed));
    }

    @Override
    public boolean changeType(FlatRow row, String targetLabel) {
        ConvertNodeTypeCommand.Kind target = null;
        for (ConvertNodeTypeCommand.Kind kind : ConvertNodeTypeCommand.Kind.values()) {
            if (kind.label().equals(targetLabel)) {
                target = kind;
            }
        }
        if (target == null || !typeTargets(row).contains(targetLabel)) {
            return false;
        }
        ConvertNodeTypeCommand cmd = row.getType() == FlatRow.RowType.ATTRIBUTE
                ? ConvertNodeTypeCommand.ofAttribute((XmlElement) row.getModelNode(), row.getLabel(), target)
                : ConvertNodeTypeCommand.ofNode((XmlNode) row.getModelNode(), target);
        return context.executeCommand(cmd);
    }

    @Override
    public EditSpec editSpec(FlatRow row, boolean nameEdit) {
        if (row.getModelNode() instanceof XmlProcessingInstruction pi && GridFormulas.isFormula(pi)) {
            GridFormulas.Formula f = GridFormulas.parse(pi.getData());
            return EditSpec.plain(nameEdit ? f.name() : f.expression());
        }
        if (nameEdit) {
            return EditSpec.plain(row.getLabel());
        }
        String currentValue = row.getValue() != null ? row.getValue() : "";
        String elementXPath = pathFor(row.getModelNode());
        String attributeName = (row.getType() == FlatRow.RowType.ATTRIBUTE) ? row.getLabel() : null;
        return schemaAwareSpec(currentValue, elementXPath, attributeName);
    }

    @Override
    public EditSpec cellEditSpec(RepeatingElementsTable table, int rowIndex, String columnName) {
        RepeatingElementsTable.TableRow row = table.getRows().get(rowIndex);
        RepeatingElementsTable.TableColumn col = table.getColumn(columnName);
        String currentValue = row.getValue(columnName);
        String elementXPath = pathFor(row.getElement());
        RepeatingElementsTable.ColumnType type = col != null ? col.getType() : null;
        String attributeName = type == RepeatingElementsTable.ColumnType.ATTRIBUTE ? columnName : null;
        if (type == RepeatingElementsTable.ColumnType.CHILD_ELEMENT) {
            // The cell's value is the child element's text: its type is declared at the child
            elementXPath = elementXPath + "/" + columnName;
        }
        return schemaAwareSpec(currentValue, elementXPath, attributeName);
    }

    /**
     * Builds the edit spec for a value: a type-aware widget from the schema (date picker,
     * enumeration combo, …) when a schema is bound and the factory knows the type, otherwise
     * a plain text field carrying the schema documentation as tooltip.
     */
    private EditSpec schemaAwareSpec(String currentValue, String elementXPath, String attributeName) {
        if (!context.hasSchema() || elementXPath == null) {
            return EditSpec.plain(currentValue);
        }
        TypeAwareWidgetFactory factory = context.getWidgetFactory();
        TypeAwareWidgetFactory.EditWidget widget;
        if (attributeName != null) {
            widget = factory.createAttributeWidget(elementXPath, attributeName, currentValue, null);
        } else {
            widget = factory.createElementWidget(elementXPath, currentValue, null);
        }
        if (widget != null) {
            logger.debug("Created type-aware widget for {} (attribute: {})", elementXPath, attributeName);
            return new EditSpec(currentValue, widget, null);
        }
        Optional<String> doc = attributeName != null
                ? context.getSchemaProvider().getAttributeDocumentation(elementXPath, attributeName)
                : context.getSchemaProvider().getElementDocumentation(elementXPath);
        return new EditSpec(currentValue, null, doc.orElse(null));
    }

    /**
     * Builds the schema-lookup XPath ({@code /root/child/leaf}, no positions) of the element
     * behind a model node: the element itself, or the parent element of an attribute-owner,
     * text, comment, CDATA or PI node.
     */
    static String pathFor(Object modelNode) {
        XmlElement element = null;
        if (modelNode instanceof XmlElement el) {
            element = el;
        } else if (modelNode instanceof XmlNode node && node.getParent() instanceof XmlElement parent) {
            element = parent;
        }
        StringBuilder path = new StringBuilder();
        XmlNode current = element;
        while (current instanceof XmlElement el) {
            if (path.length() > 0) {
                path.insert(0, "/");
            }
            path.insert(0, el.getName());
            current = el.getParent();
        }
        return "/" + path;
    }

    @Override
    public boolean commitRowEdit(FlatRow row, boolean nameEdit, String newValue) {
        Object modelNode = row.getModelNode();
        if (modelNode instanceof XmlProcessingInstruction formulaPi && GridFormulas.isFormula(formulaPi)) {
            GridFormulas.Formula f = GridFormulas.parse(formulaPi.getData());
            String text = newValue == null ? "" : newValue.strip();
            if (nameEdit && text.isEmpty()) {
                return true;
            }
            GridFormulas.Formula updated = nameEdit ? f.withName(text) : f.withExpression(text);
            if (!updated.equals(f)) {
                context.executeCommand(GridFormulas.update(formulaPi, updated));
            }
            return true;
        }
        if (nameEdit) {
            String name = newValue == null ? "" : newValue.trim();
            if (name.isEmpty()) {
                return true;
            }
            if (row.getType() == FlatRow.RowType.ATTRIBUTE && modelNode instanceof XmlElement owner) {
                if (!name.equals(row.getLabel())) {
                    context.executeCommand(new RenameAttributeCommand(owner, row.getLabel(), name));
                }
            } else if (modelNode instanceof XmlProcessingInstruction pi) {
                context.executeCommand(new SetProcessingInstructionCommand(pi, name, pi.getData()));
            } else if (modelNode instanceof XmlElement element) {
                context.executeCommand(new RenameNodeCommand(element, name));
            }
            return true;
        }
        if (modelNode instanceof XmlComment comment) {
            context.executeCommand(new SetCommentTextCommand(comment, newValue));
            return true;
        }
        if (modelNode instanceof XmlCData cdata) {
            context.executeCommand(new SetCDataTextCommand(cdata, newValue));
            return true;
        }
        if (modelNode instanceof XmlProcessingInstruction pi) {
            context.executeCommand(new SetProcessingInstructionCommand(pi, pi.getTarget(), newValue));
            return true;
        }
        // Editing value: written even when the schema does not allow it, with a warning
        if (row.getType() == FlatRow.RowType.ATTRIBUTE) {
            if (modelNode instanceof XmlElement element
                    && context.executeCommand(new SetAttributeCommand(element, row.getLabel(), newValue))) {
                warnIfNotAllowed(pathFor(element), row.getLabel(), "@" + row.getLabel(), newValue);
            }
        } else if (row.getType() == FlatRow.RowType.ELEMENT) {
            if (modelNode instanceof XmlElement element
                    && context.executeCommand(new SetElementTextCommand(element, newValue))) {
                warnIfNotAllowed(pathFor(element), null, element.getName(), newValue);
            }
        } else if (row.getType() == FlatRow.RowType.TEXT && modelNode instanceof XmlText text
                && context.executeCommand(new SetTextCommand(text, newValue))
                && text.getParent() instanceof XmlElement owner && isOnlyText(owner)) {
            warnIfNotAllowed(pathFor(owner), null, owner.getName(), newValue);
        }
        return true;
    }

    /** @return {@code true} when the element's content is text only (its value is the edited text node) */
    private static boolean isOnlyText(XmlElement element) {
        return element.getChildren().stream().allMatch(c -> c instanceof XmlText);
    }

    /**
     * Why the schema does not allow {@code value} for the element at {@code elementXPath} (or its attribute), or
     * {@code null} when it does or no schema is bound.
     */
    String schemaProblem(String elementXPath, String attributeName, String value) {
        if (!context.hasSchema() || elementXPath == null) {
            return null;
        }
        var provider = context.getSchemaProvider();
        var result = attributeName != null
                ? provider.validateAttributeValue(elementXPath, attributeName, value)
                : provider.validateElementValue(elementXPath, value);
        boolean problem = !result.isValid()
                || result.severity() != org.fxt.freexmltoolkit.controls.v2.xmleditor.schema.XmlSchemaProvider.ValidationSeverity.INFO;
        return problem && result.errorMessage() != null ? result.errorMessage() : null;
    }

    private void warnIfNotAllowed(String elementXPath, String attributeName, String label, String value) {
        String problem = schemaProblem(elementXPath, attributeName, value);
        if (problem != null) {
            warningHandler.accept(I18n.t("XmlGridAdapter.value-not-allowed", label, problem));
        }
    }

    /** Replaces the receiver of the warnings about values the schema does not allow (tests). */
    void setWarningHandler(java.util.function.Consumer<String> handler) {
        this.warningHandler = handler != null ? handler : message -> { };
    }

    @Override
    public boolean commitCellEdit(RepeatingElementsTable table, int rowIndex, String columnName, String newValue) {
        RepeatingElementsTable.TableRow row = table.getRows().get(rowIndex);
        XmlElement rowElement = row.getElement();
        RepeatingElementsTable.TableColumn col = table.getColumn(columnName);
        if (col == null || rowElement == null) {
            return true;
        }
        boolean written = false;
        if (col.getType() == RepeatingElementsTable.ColumnType.ATTRIBUTE) {
            written = context.executeCommand(new SetAttributeCommand(rowElement, columnName, newValue));
        } else if (col.getType() == RepeatingElementsTable.ColumnType.CHILD_ELEMENT) {
            XmlElement childElement = rowElement.getChildElement(columnName);
            if (childElement != null) {
                written = context.executeCommand(new SetElementTextCommand(childElement, newValue));
            } else if (newValue != null && !newValue.isEmpty()) {
                // The member lacks this column's element: create it with the typed text
                written = context.executeCommand(TableEditOps.createCellChild(rowElement, columnName, newValue,
                        ChildOrder.merge(schemaChildOrder(rowElement), TableEditOps.columnOrder(table))));
            }
        } else if (col.getType() == RepeatingElementsTable.ColumnType.TEXT_CONTENT) {
            written = context.executeCommand(new SetElementTextCommand(rowElement, newValue));
        }
        if (written) {
            CellTarget target = cellTarget(rowElement, col);
            if (target != null) {
                warnIfNotAllowed(target.elementXPath(), target.attributeName(), target.label(), newValue);
            }
        }
        return true;
    }

    /** The child order the schema declares for {@code element} (empty without a schema). */
    List<String> schemaChildOrder(XmlElement element) {
        return context.hasSchema()
                ? ChildOrder.orderFor(context.getSchemaProvider(), pathFor(element), null)
                : List.of();
    }

    /** Where the schema declares a table cell's value: the member, its child or its attribute. */
    private record CellTarget(String elementXPath, String attributeName, String label) {
    }

    private static CellTarget cellTarget(XmlElement member, RepeatingElementsTable.TableColumn col) {
        String memberPath = pathFor(member);
        return switch (col.getType()) {
            case ATTRIBUTE -> new CellTarget(memberPath, col.getName(), member.getName() + "/@" + col.getName());
            case CHILD_ELEMENT -> new CellTarget(memberPath + "/" + col.getName(), null,
                    member.getName() + "/" + col.getName());
            case TEXT_CONTENT -> new CellTarget(memberPath, null, member.getName());
            default -> null;
        };
    }

    @Override
    public boolean pasteCells(RepeatingElementsTable table, int startRow, int startCol,
                              List<List<String>> values) {
        List<String> schemaOrder = table.getElements().isEmpty() ? List.of()
                : schemaChildOrder(table.getElements().get(0));
        CompositeXmlCommand cmd = TableEditOps.pasteCells(table, startRow, startCol, values, schemaOrder);
        boolean written = !cmd.isEmpty() && context.executeCommand(cmd);
        if (written) {
            warnAboutPastedValues(table, startCol, values);
        }
        return written;
    }

    @Override
    public boolean deleteAttributes(List<FlatRow> rows) {
        List<org.fxt.freexmltoolkit.controls.v2.xmleditor.commands.XmlCommand> parts = new java.util.ArrayList<>();
        for (FlatRow row : rows) {
            if (row.getType().isAttribute() && row.getModelNode() instanceof XmlElement element
                    && element.hasAttribute(row.getLabel())) {
                parts.add(new org.fxt.freexmltoolkit.controls.v2.xmleditor.commands.RemoveAttributeCommand(
                        element, row.getLabel()));
            }
        }
        return !parts.isEmpty() && context.executeCommand(new CompositeXmlCommand(
                parts.size() == 1 ? "Delete attribute " + rows.get(0).getLabel() : "Delete attributes", parts));
    }

    @Override
    public boolean supportsCellDelete() {
        return true;
    }

    @Override
    public boolean deleteCells(RepeatingElementsTable table, int r1, int c1, int r2, int c2, boolean wholeRows) {
        CompositeXmlCommand cmd = TableEditOps.deleteCells(table, r1, c1, r2, c2, wholeRows);
        return !cmd.isEmpty() && context.executeCommand(cmd);
    }

    @Override
    public boolean deleteCellRanges(RepeatingElementsTable table, List<int[]> ranges) {
        List<CompositeXmlCommand> parts = new java.util.ArrayList<>();
        for (int[] cell : GridModelAdapter.cellsOf(table, ranges)) {
            CompositeXmlCommand part = TableEditOps.deleteCells(table, cell[0], cell[1], cell[0], cell[1], false);
            if (!part.isEmpty()) {
                parts.add(part);
            }
        }
        return !parts.isEmpty() && context.executeCommand(new CompositeXmlCommand(
                org.fxt.freexmltoolkit.i18n.I18n.t("GridStatistics.delete-cells", parts.size()), parts));
    }

    /** One warning for all pasted values the schema does not allow (they are written anyway). */
    private void warnAboutPastedValues(RepeatingElementsTable table, int startCol, List<List<String>> values) {
        if (!context.hasSchema() || table.getElements().isEmpty()) {
            return;
        }
        XmlElement member = table.getElements().get(0);
        List<RepeatingElementsTable.TableColumn> columns = table.getColumns();
        int count = 0;
        String firstLabel = null;
        String firstProblem = null;
        for (List<String> row : values) {
            for (int j = 0; j < row.size() && startCol + j < columns.size(); j++) {
                CellTarget target = cellTarget(member, columns.get(startCol + j));
                String problem = target == null ? null
                        : schemaProblem(target.elementXPath(), target.attributeName(), row.get(j));
                if (problem != null && count++ == 0) {
                    firstLabel = target.label();
                    firstProblem = problem;
                }
            }
        }
        if (count > 0) {
            warningHandler.accept(I18n.t("XmlGridAdapter.pasted-values-not-allowed", count, firstLabel, firstProblem));
        }
    }

    @Override
    public boolean moveTableColumn(RepeatingElementsTable table, int from, int to, boolean before) {
        var cmd = new org.fxt.freexmltoolkit.controls.v2.xmleditor.commands.MoveTableColumnCommand(table, from, to, before);
        return cmd.isApplicable() && context.executeCommand(cmd);
    }

    @Override
    public void sortTable(RepeatingElementsTable table, String columnName, boolean ascending) {
        context.executeCommand(new SortElementsCommand(table, columnName, ascending));
        table.setSortState(columnName, ascending);
    }

    /**
     * The order is computed on a worker from a copy of the table's rows (their values, not the
     * model); applying it checks that no command, undo or redo ran meanwhile, executes the sort as
     * one undoable command and reorders the table's rows in place.
     */
    @Override
    public java.util.concurrent.Callable<java.util.function.Supplier<SortOutcome>> prepareSort(
            RepeatingElementsTable table, String columnName, boolean ascending) {
        List<RepeatingElementsTable.TableRow> rows = List.copyOf(table.getAllRows()); // hidden rows sort too
        XmlElement first = rows.isEmpty() ? null : rows.getFirst().getElement();
        if (first == null || !(first.getParent() instanceof XmlElement parent)) {
            return GridModelAdapter.super.prepareSort(table, columnName, ascending);
        }
        long revision = context.getCommandManager().getRevision();
        return () -> {
            List<RepeatingElementsTable.TableRow> sorted = SortElementsCommand.sortedRows(rows, columnName, ascending);
            return () -> {
                if (context.getCommandManager().getRevision() != revision) {
                    return SortOutcome.STALE;
                }
                List<XmlElement> elements = new java.util.ArrayList<>(sorted.size());
                for (RepeatingElementsTable.TableRow row : sorted) {
                    if (row.getElement() != null) {
                        elements.add(row.getElement());
                    }
                }
                if (!context.executeCommand(SortElementsCommand.ofOrder(parent, elements, columnName, ascending))) {
                    return SortOutcome.STALE;
                }
                table.setSortState(columnName, ascending);
                return table.reorderRows(sorted) ? SortOutcome.REORDERED : SortOutcome.CHANGED;
            };
        };
    }

    // ==================== Serialization & menu ====================

    @Override
    public String serialize() {
        return context.serializeToString();
    }

    @Override
    public GridContextMenu<XmlNode> createContextMenu(Runnable refresh, GridContextMenu.ViewActions actions) {
        return new XmlGridContextMenu(context, refresh, actions);
    }

    /**
     * The positional XPath of the row's node; attribute rows add {@code /@name}, text,
     * comment, CDATA and PI rows add {@code /#<child index>} under their parent's path.
     */
    /** Set while {@link #withStableKeyCache} runs. */
    private org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlNodeXPath.Cache keyCache;

    @Override
    public void withStableKeyCache(Runnable work) {
        if (keyCache != null) {
            work.run();
            return;
        }
        keyCache = new org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlNodeXPath.Cache();
        try {
            work.run();
        } finally {
            keyCache = null;
        }
    }

    private String positional(XmlNode node) {
        return keyCache != null ? keyCache.positional(node)
                : org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlNodeXPath.positional(node);
    }

    @Override
    public String stableKey(FlatRow row) {
        Object node = row.getModelNode();
        if (node instanceof XmlElement element) {
            String path = positional(element);
            return row.getType() == FlatRow.RowType.ATTRIBUTE ? path + "/@" + row.getLabel() : path;
        }
        if (node instanceof XmlNode xmlNode) {
            XmlNode parent = xmlNode.getParent();
            String parentPath = positional(parent);
            int index = parent instanceof XmlElement pe ? pe.indexOf(xmlNode)
                    : parent instanceof org.fxt.freexmltoolkit.controls.v2.xmleditor.model.XmlDocument doc
                    ? doc.getChildren().indexOf(xmlNode) : -1;
            return parentPath + "/#" + index;
        }
        return GridModelAdapter.super.stableKey(row);
    }
}
