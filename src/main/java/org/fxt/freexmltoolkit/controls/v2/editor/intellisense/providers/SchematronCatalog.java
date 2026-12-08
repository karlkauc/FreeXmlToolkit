package org.fxt.freexmltoolkit.controls.v2.editor.intellisense.providers;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * The elements and attributes of ISO Schematron up to the 2025 edition (and its Quick Fixes, SQF) with short help texts:
 * what an element does, its attributes, which are required and which values they take. Shared by
 * the completion and the Properties pane.
 */
public final class SchematronCatalog {

    /** ISO Schematron. */
    public static final String ISO_NAMESPACE = "http://purl.oclc.org/dsdl/schematron";
    /** Schematron 1.5. */
    public static final String LEGACY_NAMESPACE = "http://www.ascc.net/xml/schematron";
    /** Schematron Quick Fixes. */
    public static final String SQF_NAMESPACE = "http://www.schematron-quickfix.com/validator/process";

    /** Attributes whose value is an XPath expression (checked by the Properties pane). */
    public static final Set<String> EXPRESSION_ATTRIBUTES = Set.of("test", "select", "value", "use-when", "match",
            "visit-each", "documents", "from", "to", "when");

    /**
     * One attribute.
     *
     * @param name        the attribute name
     * @param required    whether the element needs it
     * @param description short help text
     * @param values      the allowed values (empty for free text such as XPath)
     */
    public record Attribute(String name, boolean required, String description, List<String> values) {
    }

    /** One element: its local name (with {@code sqf:} for Quick Fix elements), help text and attributes. */
    public record Element(String name, String description, List<Attribute> attributes) {
    }

    private static final Map<String, Element> ELEMENTS = new LinkedHashMap<>();

    private static Attribute req(String name, String description) {
        return new Attribute(name, true, description, List.of());
    }

    private static Attribute opt(String name, String description) {
        return new Attribute(name, false, description, List.of());
    }

    private static Attribute opt(String name, String description, List<String> values) {
        return new Attribute(name, false, description, values);
    }

    private static void el(String name, String description, Attribute... attributes) {
        ELEMENTS.put(name, new Element(name, description, List.of(attributes)));
    }

    private static final Attribute ID = opt("id", "Unique identifier, referenced by phases, diagnostics and reports");
    private static final List<String> ROLES = List.of("error", "warning", "info", "fatal");
    /** {@code @severity} of ISO Schematron 2025 (a {@code $variable} is allowed as well). */
    private static final List<String> SEVERITIES = List.of("info", "warning", "error", "fatal");
    private static final Attribute SEVERITY = opt("severity",
            "How serious the finding is (ISO Schematron 2025; also a $variable)", SEVERITIES);

    static {
        el("schema", "The Schematron schema: patterns of rules with assertions over a document",
                opt("queryBinding", "The query language of all expressions",
                        List.of("xslt2", "xslt3", "xslt3.1", "xslt", "xpath2", "xpath31")),
                opt("schematronEdition", "The edition of ISO Schematron the schema uses", List.of("2025")),
                opt("defaultPhase", "The phase used when none is chosen ('#ALL' for every pattern)"),
                opt("schemaVersion", "Version of this schema"), ID,
                opt("see", "URI of further documentation"), opt("icon", "URI of an icon"), opt("fpi", "Formal public identifier"));
        el("ns", "Binds a namespace prefix for the expressions",
                req("prefix", "The prefix used in the expressions"), req("uri", "The namespace URI"));
        el("let", "A variable, usable as $name in the expressions below it",
                req("name", "The variable name"), opt("value", "XPath expression giving the value (else the content)"),
                opt("as", "The sequence type of the value"));
        el("pattern", "A set of rules; in each pattern a node is checked only by the first rule whose context matches",
                ID, opt("abstract", "An abstract pattern is a template for patterns with is-a", List.of("true", "false")),
                opt("is-a", "The abstract pattern this pattern instantiates (with param)"),
                opt("documents", "XPath selecting other documents to check with this pattern"), opt("see", "URI of documentation"));
        el("group", "A set of rules where every rule fires, as if each were in its own pattern (ISO Schematron 2025)",
                ID, opt("abstract", "An abstract group is a template for groups with is-a", List.of("true", "false")),
                opt("is-a", "The abstract group this group instantiates (with param)"),
                opt("documents", "XPath selecting other documents to check with this group"), opt("see", "URI of documentation"));
        el("library", "A library of declarations (rules, patterns, groups, functions) for schemas that include it "
                + "with extends href (ISO Schematron 2025)", ID, opt("see", "URI of documentation"));
        el("rules", "A container of abstract rules, used with extends rule (ISO Schematron 2025)");
        el("rule", "Assertions and reports about the nodes matching the context (in a pattern the first matching "
                        + "rule wins, in a group every rule fires)",
                opt("context", "XSLT pattern selecting the nodes the rule checks (required unless abstract)"), ID,
                opt("visit-each", "XPath relative to the context: the checks run once for each node it selects "
                        + "(ISO Schematron 2025)"),
                opt("abstract", "An abstract rule is included by others with extends", List.of("true", "false")),
                opt("role", "Severity or role of the findings", ROLES), opt("flag", "A flag set when the rule fires"),
                opt("subject", "XPath giving the node a finding is about"));
        el("assert", "A condition that must hold: its message is reported when the test is false",
                req("test", "XPath that must be true for the context node"), ID, SEVERITY,
                opt("role", "Role of the finding (before 2025 also its severity)", ROLES), opt("flag", "A flag set when the assertion fails"),
                opt("diagnostics", "IDs of sch:diagnostic elements added to the message"),
                opt("properties", "IDs of sch:property elements reported with the finding"),
                opt("subject", "XPath giving the node the finding is about"),
                opt("sqf:fix", "IDs of the Quick Fixes offered for the finding"),
                opt("sqf:default-fix", "The Quick Fix applied by default"));
        el("report", "A condition that is reported: its message is reported when the test is true",
                req("test", "XPath that triggers the report when true"), ID, SEVERITY,
                opt("role", "Role of the finding (before 2025 also its severity)", ROLES), opt("flag", "A flag set when the report fires"),
                opt("diagnostics", "IDs of sch:diagnostic elements added to the message"),
                opt("properties", "IDs of sch:property elements reported with the finding"),
                opt("subject", "XPath giving the node the finding is about"),
                opt("sqf:fix", "IDs of the Quick Fixes offered for the finding"),
                opt("sqf:default-fix", "The Quick Fix applied by default"));
        el("extends", "Includes the assertions of an abstract rule, or (at the top level) a library or schema",
                opt("rule", "ID of the abstract rule"), opt("href", "URI of a library or schema whose declarations are included"));
        el("include", "Includes a part of a schema from another file", req("href", "URI of the included file"));
        el("param", "A parameter: of an abstract pattern instance, or of the schema (ISO Schematron 2025: a value "
                        + "the caller may override)",
                req("name", "The parameter name, used as $name"), req("value", "The replacement text or default value"),
                opt("as", "The sequence type of the value"));
        el("phase", "A named set of active patterns, chosen when the schema is run", req("id", "The phase name"),
                opt("from", "XPath: validate only the parts of the document it selects (ISO Schematron 2025)"),
                opt("when", "XPath: the phase is chosen when true (ISO Schematron 2025)"));
        el("active", "Makes a pattern or group active in its phase", req("pattern", "ID of the pattern or group"));
        el("diagnostics", "Container of diagnostic messages");
        el("diagnostic", "Extra detail for a finding, referenced from assert/report diagnostics", req("id", "The diagnostic's ID"));
        el("properties", "Container of properties");
        el("property", "A value reported with a finding, referenced from assert/report properties", req("id", "The property's ID"),
                opt("role", "The property's role"), opt("scheme", "The scheme of the value"));
        el("title", "A title of the schema, a pattern or a phase");
        el("p", "A paragraph of documentation", ID, opt("class", "Class of the paragraph"), opt("icon", "URI of an icon"));
        el("value-of", "Inserts the value of an expression into the message", req("select", "XPath giving the inserted value"));
        el("name", "Inserts the name of the context node (or of path) into the message", opt("path", "XPath of the node to name"));
        el("emph", "Emphasized text in a message");
        el("dir", "Text in a writing direction", opt("value", "The direction", List.of("ltr", "rtl")));
        el("span", "A span of text with a class", req("class", "The class"));
        el("sqf:fixes", "Global Quick Fixes, usable from every rule");
        el("sqf:fix", "A Quick Fix: changes the document to remove the finding",
                req("id", "The fix's ID, referenced by sqf:fix on assert/report"), opt("role", "replace, add, delete, …"),
                opt("use-when", "XPath: offer the fix only when true"), opt("use-for-each", "XPath: one fix per item"));
        el("sqf:group", "A group of Quick Fixes", ID, opt("use-when", "XPath: offer the group only when true"));
        el("sqf:description", "The description shown for a Quick Fix");
        el("sqf:title", "The title of a Quick Fix");
        el("sqf:p", "A paragraph of a Quick Fix description");
        el("sqf:add", "Adds a node",
                opt("match", "XPath selecting where to add (default: the context node)"),
                opt("node-type", "Kind of the new node", List.of("element", "attribute", "comment", "processing-instruction", "keep")),
                opt("target", "Name of the new node"),
                opt("position", "Where to add it", List.of("before", "after", "first-child", "last-child")),
                opt("select", "XPath giving the content"), opt("use-when", "XPath: apply only when true"));
        el("sqf:delete", "Deletes nodes", opt("match", "XPath selecting the nodes to delete"),
                opt("use-when", "XPath: apply only when true"));
        el("sqf:replace", "Replaces nodes", opt("match", "XPath selecting the nodes to replace"),
                opt("node-type", "Kind of the new node", List.of("element", "attribute", "comment", "processing-instruction", "keep")),
                opt("target", "Name of the new node"), opt("select", "XPath giving the content"),
                opt("use-when", "XPath: apply only when true"));
        el("sqf:stringReplace", "Replaces text matching a regular expression",
                opt("match", "XPath selecting the text nodes"), req("regex", "The regular expression"),
                opt("flags", "Regular expression flags"), opt("select", "XPath giving the replacement"),
                opt("use-when", "XPath: apply only when true"));
        el("sqf:user-entry", "A value the user enters when applying the fix", req("name", "The entry's name ($name)"),
                opt("default", "XPath giving the default"), opt("type", "The value's type"));
        el("sqf:param", "A parameter of a reusable fix", req("name", "The parameter name"), opt("default", "The default"),
                opt("type", "The type"), opt("required", "Whether it is required", List.of("yes", "no")),
                opt("abstract", "Whether it has no default", List.of("true", "false")));
        el("sqf:call-fix", "Calls another fix", req("ref", "ID of the called fix"));
        el("sqf:with-param", "A parameter value for a called fix", req("name", "The parameter"),
                opt("select", "XPath giving the value"));
    }

    private SchematronCatalog() {
    }

    /** @return whether the namespace is Schematron's or SQF's */
    public static boolean isSchematronNamespace(String uri) {
        return ISO_NAMESPACE.equals(uri) || LEGACY_NAMESPACE.equals(uri) || SQF_NAMESPACE.equals(uri);
    }

    /**
     * @param namespaceUri the element's namespace
     * @param localName    its local name
     * @return the catalog element ({@code sqf:} names for Quick Fix elements)
     */
    public static Optional<Element> element(String namespaceUri, String localName) {
        if (localName == null) {
            return Optional.empty();
        }
        String key = SQF_NAMESPACE.equals(namespaceUri) ? "sqf:" + localName : localName;
        return isSchematronNamespace(namespaceUri) ? Optional.ofNullable(ELEMENTS.get(key)) : Optional.empty();
    }

    /** @return every element's catalog name ({@code rule}, {@code sqf:fix}, …) in catalog order */
    public static List<String> elementNames() {
        return List.copyOf(ELEMENTS.keySet());
    }

    /** @return the element with this catalog name ({@code rule}, {@code sqf:fix}, …) */
    public static Optional<Element> element(String catalogName) {
        return Optional.ofNullable(catalogName == null ? null : ELEMENTS.get(catalogName));
    }

    /** @return the attribute of an element, by its name as written ({@code sqf:fix} for the SQF attribute) */
    public static Optional<Attribute> attribute(Element element, String name) {
        return element.attributes().stream().filter(a -> a.name().equals(name)).findFirst();
    }
}
