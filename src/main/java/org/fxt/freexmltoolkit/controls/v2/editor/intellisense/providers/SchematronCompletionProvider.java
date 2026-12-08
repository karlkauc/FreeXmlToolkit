package org.fxt.freexmltoolkit.controls.v2.editor.intellisense.providers;

import java.util.ArrayList;
import java.util.List;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.fxt.freexmltoolkit.controls.v2.editor.core.EditorMode;
import org.fxt.freexmltoolkit.controls.v2.editor.intellisense.context.XmlContext;
import org.fxt.freexmltoolkit.controls.v2.editor.intellisense.model.CompletionItem;
import org.fxt.freexmltoolkit.controls.v2.editor.intellisense.model.CompletionItemType;

/**
 * Completion provider for Schematron documents.
 * Provides IntelliSense for Schematron elements and attributes.
 *
 * <p>Elements, attributes and values come from {@link SchematronCatalog} (ISO Schematron up to the 2025
 * edition: {@code group}, {@code library}, {@code rules}, {@code @severity}, {@code @visit-each}, … and SQF).</p>
 */
public class SchematronCompletionProvider implements CompletionProvider {

    private static final Logger logger = LogManager.getLogger(SchematronCompletionProvider.class);

    /**
     * Constructs a new SchematronCompletionProvider with default settings.
     * Initializes the provider to supply IntelliSense completions for Schematron documents.
     */
    public SchematronCompletionProvider() {
        // Default constructor
    }

    /** Schematron elements (incl. the SQF quick-fix vocabulary): the catalog's, plus two SQF content elements. */
    private static final List<String> SCHEMATRON_ELEMENTS;

    static {
        List<String> names = new ArrayList<>(SchematronCatalog.elementNames());
        names.add("sqf:keep");
        names.add("sqf:copy-of");
        SCHEMATRON_ELEMENTS = List.copyOf(names);
    }

    @Override
    public boolean canProvideCompletions(XmlContext context, EditorMode mode) {
        // Only provide for SCHEMATRON mode
        return mode == EditorMode.SCHEMATRON;
    }

    @Override
    public List<CompletionItem> getCompletions(XmlContext context) {
        List<CompletionItem> items = new ArrayList<>();

        switch (context.getType()) {
            case ELEMENT:
                items.addAll(getElementCompletions(context));
                break;
            case ATTRIBUTE:
                items.addAll(getAttributeCompletions(context));
                break;
            case ATTRIBUTE_VALUE:
                items.addAll(getAttributeValueCompletions(context));
                break;
            default:
                break;
        }

        logger.debug("SchematronProvider returned {} items for context {}", items.size(), context.getType());
        return items;
    }

    /**
     * Gets element completions.
     */
    private List<CompletionItem> getElementCompletions(XmlContext context) {
        List<CompletionItem> items = new ArrayList<>();

        // the element the caret is inside (getCurrentElement() is the partly typed name here)
        String currentElement = context.getXPathContext() == null ? null
                : context.getXPathContext().getCurrentElement();

        for (String element : SCHEMATRON_ELEMENTS) {
            // Filter based on parent context
            if (isElementValidInContext(element, currentElement)) {
                CompletionItem item = new CompletionItem.Builder(
                    element,
                    "<" + element + "></" + element + ">",
                    CompletionItemType.ELEMENT
                )
                .description(getElementDescription(element))
                .build();

                items.add(item);
            }
        }

        return items;
    }

    /**
     * Gets attribute completions.
     */
    private List<CompletionItem> getAttributeCompletions(XmlContext context) {
        List<CompletionItem> items = new ArrayList<>();

        String currentElement = context.getCurrentElement();
        String[] attributes = getAttributesForElement(currentElement);

        for (String attr : attributes) {
            CompletionItem item = new CompletionItem.Builder(
                attr,
                attr + "=\"\"",
                CompletionItemType.ATTRIBUTE
            )
            .description(getAttributeDescription(currentElement, attr))
            .build();

            items.add(item);
        }

        return items;
    }

    /**
     * Gets attribute value completions.
     */
    private List<CompletionItem> getAttributeValueCompletions(XmlContext context) {
        List<CompletionItem> items = new ArrayList<>();

        String currentAttribute = context.getCurrentAttribute();
        var attribute = SchematronCatalog.element(catalogKey(context.getCurrentElement()))
                .flatMap(e -> SchematronCatalog.attribute(e, currentAttribute));
        if (attribute.isPresent() && !attribute.get().values().isEmpty()) {
            for (String value : attribute.get().values()) {
                items.add(createValueItem(value, attribute.get().description()));
            }
        } else if ("flag".equals(currentAttribute)) {
            items.add(createValueItem("fatal", "Fatal error"));
            items.add(createValueItem("error", "Error"));
            items.add(createValueItem("warning", "Warning"));
        }

        return items;
    }

    /**
     * Checks if an element is valid in the current context.
     */
    private boolean isElementValidInContext(String element, String parentName) {
        String parent = parentName == null || parentName.startsWith("sqf:") ? parentName : catalogKey(parentName);
        // Root element: a schema, or a library of declarations (ISO Schematron 2025)
        if (parent == null || parent.isEmpty()) {
            return "schema".equals(element) || "library".equals(element);
        }

        // Schema and library children
        if ("schema".equals(parent) || "library".equals(parent)) {
            return List.of("pattern", "group", "rules", "title", "p", "ns", "phase", "diagnostics", "properties",
                    "let", "param", "include", "extends", "sqf:fixes").contains(element);
        }

        // Pattern and group children
        if ("pattern".equals(parent) || "group".equals(parent)) {
            return "rule".equals(element) || "title".equals(element) || "p".equals(element) ||
                   "let".equals(element) || "param".equals(element) || "include".equals(element);
        }

        // Container of abstract rules
        if ("rules".equals(parent)) {
            return "rule".equals(element) || "include".equals(element);
        }

        // Phase children
        if ("phase".equals(parent)) {
            return "active".equals(element) || "let".equals(element) || "p".equals(element);
        }

        // Rule children
        if ("rule".equals(parent)) {
            return "assert".equals(element) || "report".equals(element) ||
                   "let".equals(element) || "extends".equals(element) ||
                   "sqf:fix".equals(element) || "sqf:group".equals(element);
        }

        // Assert/Report children
        if ("assert".equals(parent) || "report".equals(parent)) {
            return "value-of".equals(element) || "name".equals(element) ||
                   "diagnostics".equals(element) || "emph".equals(element) ||
                   "span".equals(element) || "dir".equals(element);
        }

        // SQF containers
        if ("sqf:fixes".equals(parent) || "sqf:group".equals(parent)) {
            return "sqf:fix".equals(element) || "sqf:group".equals(element);
        }
        if ("sqf:fix".equals(parent)) {
            return "sqf:description".equals(element) || "sqf:user-entry".equals(element) ||
                   "sqf:param".equals(element) || "sqf:call-fix".equals(element) ||
                   "sqf:add".equals(element) || "sqf:delete".equals(element) ||
                   "sqf:replace".equals(element) || "sqf:stringReplace".equals(element) ||
                   "let".equals(element);
        }
        if ("sqf:description".equals(parent)) {
            return "sqf:title".equals(element) || "sqf:p".equals(element);
        }
        if ("sqf:user-entry".equals(parent)) {
            return "sqf:description".equals(element);
        }
        if ("sqf:call-fix".equals(parent)) {
            return "sqf:with-param".equals(element);
        }
        if ("sqf:add".equals(parent) || "sqf:replace".equals(parent)
                || "sqf:stringReplace".equals(parent)) {
            return "sqf:keep".equals(element) || "sqf:copy-of".equals(element)
                    || "value-of".equals(element);
        }

        return true; // Default: allow all
    }

    /**
     * Gets attributes for a specific element.
     */
    private String[] getAttributesForElement(String element) {
        if ("sqf:copy-of".equals(element) || "sqf:keep".equals(element)) {
            return new String[] {"select"};
        }
        return SchematronCatalog.element(catalogKey(element))
                .map(e -> e.attributes().stream().map(SchematronCatalog.Attribute::name).toArray(String[]::new))
                .orElse(new String[0]);
    }

    /**
     * Gets description for an element.
     */
    /** {@code sch:rule} → {@code rule}; {@code sqf:fix} stays (the catalog's names). */
    private static String catalogKey(String element) {
        if (element == null) {
            return null;
        }
        if (element.startsWith("sqf:")) {
            return element;
        }
        int colon = element.indexOf(':');
        return colon >= 0 ? element.substring(colon + 1) : element;
    }

    private String getElementDescription(String element) {
        var described = SchematronCatalog.element(catalogKey(element));
        if (described.isPresent()) {
            return described.get().description();
        }
        return switch (element) {
            case "schema" -> "Root element of a Schematron schema";
            case "pattern" -> "Group of rules for validation";
            case "rule" -> "Validation rule with context";
            case "assert" -> "Assertion that must be true";
            case "report" -> "Condition that triggers a message";
            case "title" -> "Human-readable title";
            case "ns" -> "Namespace declaration";
            case "let" -> "Variable declaration";
            case "value-of" -> "Insert XPath expression value";
            case "name" -> "Insert element/attribute name";
            case "sqf:fixes" -> "Container for global quick-fix definitions";
            case "sqf:fix" -> "Quick-fix definition (reference via sqf:fix on assert/report)";
            case "sqf:group" -> "Group of quick fixes sharing a use-when condition";
            case "sqf:description" -> "Title and description of a fix or user entry";
            case "sqf:title" -> "Short fix title shown to the user";
            case "sqf:p" -> "Descriptive paragraph";
            case "sqf:add" -> "Quick-fix activity: insert nodes";
            case "sqf:delete" -> "Quick-fix activity: remove the matched nodes";
            case "sqf:replace" -> "Quick-fix activity: replace the matched nodes";
            case "sqf:stringReplace" -> "Quick-fix activity: regex-replace inside text nodes";
            case "sqf:user-entry" -> "Value prompted from the user when the fix runs";
            case "sqf:param" -> "Parameter of a generic fix (bind via sqf:with-param)";
            case "sqf:call-fix" -> "Execute another fix's activities";
            case "sqf:with-param" -> "Parameter value for a called fix";
            case "sqf:keep" -> "Copy the current content (like xsl:copy-of select=\"node()\")";
            case "sqf:copy-of" -> "Copy the selected nodes into the fix content";
            default -> "Schematron element: " + element;
        };
    }

    /**
     * Gets description for an attribute.
     */
    private String getAttributeDescription(String element, String attribute) {
        var described = SchematronCatalog.element(catalogKey(element))
                .flatMap(e -> SchematronCatalog.attribute(e, attribute));
        if (described.isPresent()) {
            return described.get().description() + (described.get().required() ? " [required]" : "");
        }
        if ("context".equals(attribute)) {
            return "XPath expression for rule context";
        } else if ("test".equals(attribute)) {
            return "XPath expression to test";
        } else if ("id".equals(attribute)) {
            return "Unique identifier";
        }
        return attribute + " attribute";
    }

    /**
     * Creates a value completion item.
     */
    private CompletionItem createValueItem(String value, String description) {
        return new CompletionItem.Builder(value, value, CompletionItemType.VALUE)
            .description(description)
            .build();
    }

    @Override
    public int getPriority() {
        return 90; // High priority for Schematron mode
    }

    @Override
    public String getName() {
        return "SchematronCompletionProvider";
    }
}
