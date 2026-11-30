package org.fxt.freexmltoolkit.controls.v2.editor.intellisense.providers;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * The vocabulary of XProc 3.0: the core elements (declarations, bindings, compound steps) and the
 * standard step library, each with a short help text, its ports (which one is primary, which take
 * sequences) and options (required ones, allowed values). Used by the Properties pane; kept apart
 * from the UI so a completion can use it too.
 */
public final class XProcCatalog {

    /** The XProc namespace. */
    public static final String NAMESPACE = "http://www.w3.org/ns/xproc";

    /** Attributes every step may carry besides its options. */
    public static final Set<String> COMMON_STEP_ATTRIBUTES = Set.of("name", "depends", "timeout", "message",
            "use-when", "expand-text", "inline-expand-text", "xml:id", "xml:base");

    /** Attributes whose value is an XPath expression. */
    public static final Set<String> EXPRESSION_ATTRIBUTES = Set.of("select", "test", "use-when");

    /** Steps the bundled engine cannot run (they need Saxon-EE or are not in this bundle). */
    public static final Set<String> UNAVAILABLE_STEPS = Set.of("validate-with-xml-schema", "xsl-formatter",
            "validate-with-json-schema");

    /** Steps the default restrictions refuse (they run programs, computed pipelines or HTTP). */
    public static final Set<String> RESTRICTED_STEPS = Set.of("os-exec", "run", "http-request");

    /**
     * A port.
     *
     * @param name     the port name
     * @param primary  whether it is the step's primary port of its kind
     * @param sequence whether it takes / gives a sequence of documents
     */
    public record Port(String name, boolean primary, boolean sequence) {
    }

    /**
     * An option or an attribute of a core element.
     *
     * @param name        its name
     * @param required    whether it must be given
     * @param description short help text
     * @param values      allowed values (empty for free text, expressions, maps)
     */
    public record Option(String name, boolean required, String description, List<String> values) {
    }

    /**
     * An element: a step ({@code step} true; inputs / outputs / options) or a core element
     * (attributes as {@code options}, no ports).
     */
    public record Element(String name, String description, boolean step, List<Port> inputs, List<Port> outputs,
                          List<Option> options) {

        /** @return the primary input port, or {@code null} */
        public Port primaryInput() {
            return primary(inputs);
        }

        /** @return the primary output port, or {@code null} */
        public Port primaryOutput() {
            return primary(outputs);
        }

        private static Port primary(List<Port> ports) {
            return ports.stream().filter(Port::primary).findFirst().orElse(ports.size() == 1 ? ports.get(0) : null);
        }
    }

    private static final Map<String, Element> ELEMENTS = new LinkedHashMap<>();
    private static final List<String> BOOL = List.of("true", "false");

    private static Option req(String name, String description) {
        return new Option(name, true, description, List.of());
    }

    private static Option opt(String name, String description) {
        return new Option(name, false, description, List.of());
    }

    private static Option opt(String name, String description, List<String> values) {
        return new Option(name, false, description, values);
    }

    private static Port in(String name) {
        return new Port(name, false, false);
    }

    private static Port pin(String name, boolean sequence) {
        return new Port(name, true, sequence);
    }

    private static Port out(String name) {
        return new Port(name, false, false);
    }

    private static Port pout(String name, boolean sequence) {
        return new Port(name, true, sequence);
    }

    /** A core element: attributes, no ports. */
    private static void core(String name, String description, Option... attributes) {
        ELEMENTS.put(name, new Element(name, description, false, List.of(), List.of(), List.of(attributes)));
    }

    /** A compound step (its ports come from its subpipeline). */
    private static void compound(String name, String description, Option... attributes) {
        ELEMENTS.put(name, new Element(name, description, true, List.of(), List.of(), List.of(attributes)));
    }

    /** An atomic step: "source" in, "result" out (both primary) unless said otherwise. */
    private static void step(String name, String description, List<Port> inputs, List<Port> outputs, Option... options) {
        ELEMENTS.put(name, new Element(name, description, true, inputs, outputs, List.of(options)));
    }

    private static final List<Port> SOURCE = List.of(pin("source", false));
    private static final List<Port> SOURCES = List.of(pin("source", true));
    private static final List<Port> RESULT = List.of(pout("result", false));
    private static final List<Port> RESULTS = List.of(pout("result", true));
    private static final List<Port> NONE = List.of();

    private static Option match(boolean required) {
        return required ? req("match", "Selection pattern: the nodes the step works on")
                : opt("match", "Selection pattern: the nodes the step works on");
    }

    private static final Option FAIL_ON_ERROR = opt("fail-on-error", "Whether a failure stops the pipeline", BOOL);
    private static final Option PARAMETERS = opt("parameters", "A map of further parameters");
    private static final Option ASSERT_VALID = opt("assert-valid", "Whether an invalid document stops the pipeline", BOOL);
    private static final Option REPORT_FORMAT = opt("report-format", "Format of the report", List.of("xvrl"));

    static {
        // ----- declarations and bindings
        core("declare-step", "Declares a step or pipeline: its ports, options and subpipeline",
                opt("name", "The step's name"), opt("type", "The step type (a QName) under which it can be called"),
                opt("version", "The XProc version", List.of("3.0", "3.1")), opt("psvi-required", "Whether PSVI is needed", BOOL),
                opt("xpath-version", "The XPath version"), opt("exclude-inline-prefixes", "Prefixes not copied into inline documents"),
                opt("visibility", "Whether other pipelines can call it", List.of("public", "private")));
        core("library", "A set of step declarations for p:import", opt("version", "The XProc version", List.of("3.0", "3.1")),
                opt("psvi-required", "Whether PSVI is needed", BOOL), opt("xpath-version", "The XPath version"),
                opt("exclude-inline-prefixes", "Prefixes not copied into inline documents"));
        core("import", "Imports the steps of another pipeline or library", req("href", "URI of the pipeline or library"));
        core("import-functions", "Imports XPath functions", req("href", "URI of the function library"),
                opt("content-type", "Its content type"), opt("namespace", "The namespaces to import"));
        core("input", "Declares an input port of the pipeline (or binds the input of a step)",
                req("port", "The port name"), opt("sequence", "Whether it takes a sequence", BOOL),
                opt("primary", "Whether it is the primary input", BOOL), opt("select", "XPath filtering the documents"),
                opt("content-types", "The accepted content types"), opt("href", "Default document"),
                opt("exclude-inline-prefixes", "Prefixes not copied into inline documents"));
        core("output", "Declares an output port of the pipeline",
                req("port", "The port name"), opt("sequence", "Whether it gives a sequence", BOOL),
                opt("primary", "Whether it is the primary output", BOOL), opt("content-types", "The content types it gives"),
                opt("serialization", "Map of serialization parameters"), opt("pipe", "Shortcut binding: port@step"));
        core("option", "Declares an option of the pipeline", req("name", "The option name ($name)"),
                opt("as", "Its sequence type"), opt("values", "The allowed values"), opt("static", "Whether it is static", BOOL),
                opt("required", "Whether it must be given", BOOL), opt("select", "XPath giving the default"),
                opt("visibility", "Visibility", List.of("public", "private")));
        core("variable", "A variable, usable as $name in later expressions", req("name", "The variable name"),
                opt("as", "Its sequence type"), req("select", "XPath giving the value"),
                opt("collection", "Whether the context is the whole sequence", BOOL), opt("href", "Context document"),
                opt("pipe", "Context: port@step"), opt("exclude-inline-prefixes", "Prefixes not copied into inline documents"));
        core("with-input", "Binds an input port of a step", opt("port", "The port (default: the primary input)"),
                opt("select", "XPath filtering the documents"), opt("href", "A document to read"),
                opt("pipe", "Shortcut binding: port@step (several separated by spaces)"),
                opt("exclude-inline-prefixes", "Prefixes not copied into inline documents"));
        core("with-option", "Sets an option of a step", req("name", "The option name"), opt("as", "Its sequence type"),
                req("select", "XPath giving the value"), opt("collection", "Whether the context is the whole sequence", BOOL),
                opt("href", "Context document"), opt("pipe", "Context: port@step"),
                opt("exclude-inline-prefixes", "Prefixes not copied into inline documents"));
        core("pipe", "Connects to an output port of another step", opt("step", "The step's name (default: the default readable step)"),
                opt("port", "The port (default: its primary output)"));
        core("document", "Reads a document as input", req("href", "URI of the document"), opt("content-type", "Its content type"),
                opt("document-properties", "Map of document properties"), opt("parameters", "Map of load parameters"));
        core("inline", "A document written in place", opt("content-type", "Its content type"),
                opt("document-properties", "Map of document properties"), opt("encoding", "Encoding of the text", List.of("base64")),
                opt("exclude-inline-prefixes", "Prefixes not copied into the document"));
        core("empty", "No documents at all (an empty sequence)");
        core("documentation", "Documentation for people");
        core("pipeinfo", "Information for tools");
        core("when", "A branch of p:choose", req("test", "XPath deciding whether the branch runs"),
                opt("collection", "Whether the context is the whole sequence", BOOL));
        core("otherwise", "The branch of p:choose when no p:when applies");
        core("catch", "Runs when the p:try group failed", opt("code", "The error codes it handles"), opt("name", "Its name"));
        core("finally", "Runs after p:try, failed or not", opt("name", "Its name"));

        // ----- compound steps
        compound("for-each", "Runs its subpipeline once for each document", opt("name", "The step's name"));
        compound("viewport", "Runs its subpipeline for each matching part and puts the results back",
                opt("name", "The step's name"), req("match", "Selection pattern: the parts to process"));
        compound("choose", "Runs the first p:when whose test is true, else p:otherwise", opt("name", "The step's name"));
        compound("if", "Runs its subpipeline only when the test is true", opt("name", "The step's name"),
                req("test", "XPath deciding whether it runs"), opt("collection", "Whether the context is the whole sequence", BOOL));
        compound("group", "Groups steps", opt("name", "The step's name"));
        compound("try", "Runs its group; on an error the matching p:catch", opt("name", "The step's name"));

        // ----- standard step library
        step("add-attribute", "Adds an attribute to the matching elements", SOURCE, RESULT, match(false),
                req("attribute-name", "Name of the attribute"), req("attribute-value", "Value of the attribute"));
        step("add-xml-base", "Adds xml:base attributes", SOURCE, RESULT, opt("all", "On every element", BOOL),
                opt("relative", "Relative URIs", BOOL));
        step("archive", "Creates an archive (zip …)", List.of(pin("source", true), new Port("manifest", false, true)),
                List.of(pout("result", false), out("report")), opt("format", "Archive format", List.of("zip")),
                opt("relative-to", "Base URI of the entries"), PARAMETERS);
        step("archive-manifest", "Lists the entries of an archive", SOURCE, RESULT, opt("format", "Archive format"),
                opt("relative-to", "Base URI of the entries"), PARAMETERS, opt("override-content-types", "Content type overrides"));
        step("cast-content-type", "Converts a document to another content type", SOURCE, RESULT,
                req("content-type", "The target content type"), PARAMETERS);
        step("compare", "Compares two documents", List.of(pin("source", false), in("alternate")),
                List.of(pout("result", false), out("differences")), opt("method", "Comparison method"), PARAMETERS,
                opt("fail-if-not-equal", "Whether a difference stops the pipeline", BOOL));
        step("compress", "Compresses a document", SOURCE, RESULT, opt("format", "Format", List.of("gzip")),
                PARAMETERS, opt("serialization", "Serialization parameters"));
        step("count", "Counts the documents", SOURCES, RESULT, opt("limit", "Stop counting at"));
        step("css-formatter", "Formats with CSS to PDF", List.of(pin("source", true), new Port("stylesheet", false, true)),
                RESULT, opt("content-type", "Output content type"), PARAMETERS);
        step("delete", "Deletes the matching nodes", SOURCE, RESULT, match(true));
        step("directory-list", "Lists a directory", NONE, RESULT, req("path", "The directory"),
                opt("detailed", "With details", BOOL), opt("max-depth", "How deep"), opt("include-filter", "Regex of names to list"),
                opt("exclude-filter", "Regex of names to leave out"), opt("override-content-types", "Content type overrides"));
        step("encode", "Encodes a document (base64)", SOURCE, RESULT, opt("encoding", "Encoding", List.of("base64")),
                opt("serialization", "Serialization parameters"));
        step("error", "Raises an error", List.of(pin("source", true)), RESULTS, req("code", "The error code (QName)"));
        step("file-copy", "Copies a file", NONE, RESULT, req("href", "The file"), req("target", "The copy"),
                FAIL_ON_ERROR, opt("overwrite", "Overwrite the target", BOOL));
        step("file-create-tempfile", "Creates a temporary file", NONE, RESULT, opt("href", "The folder"),
                opt("suffix", "Name suffix"), opt("prefix", "Name prefix"), opt("delete-on-exit", "Delete at the end", BOOL), FAIL_ON_ERROR);
        step("file-delete", "Deletes a file or folder", NONE, RESULT, req("href", "The file"),
                opt("recursive", "With its contents", BOOL), FAIL_ON_ERROR);
        step("file-info", "Describes a file", NONE, RESULT, req("href", "The file"), FAIL_ON_ERROR,
                opt("override-content-types", "Content type overrides"));
        step("file-mkdir", "Creates a folder", NONE, RESULT, req("href", "The folder"), FAIL_ON_ERROR);
        step("file-move", "Moves a file", NONE, RESULT, req("href", "The file"), req("target", "The new place"),
                FAIL_ON_ERROR, opt("overwrite", "Overwrite the target", BOOL));
        step("file-touch", "Sets a file's timestamp (creates it)", NONE, RESULT, req("href", "The file"),
                opt("timestamp", "The time"), FAIL_ON_ERROR);
        step("filter", "Selects parts of a document as documents of their own", SOURCE, RESULTS,
                req("select", "XPath selecting the parts"));
        step("hash", "Computes a hash value", SOURCE, RESULT, req("value", "The text to hash"),
                new Option("algorithm", true, "The algorithm", List.of("crc", "md", "sha")), PARAMETERS, match(false), opt("version", "Algorithm version"));
        step("http-request", "Sends an HTTP request", List.of(pin("source", true)), List.of(pout("result", true), out("report")),
                req("href", "The URL"), opt("method", "HTTP method", List.of("GET", "POST", "PUT", "DELETE", "HEAD")),
                opt("serialization", "Serialization parameters"), opt("headers", "Map of headers"), opt("auth", "Map of authentication"),
                PARAMETERS, opt("assert", "XPath the response must meet"));
        step("identity", "Passes its input on unchanged", SOURCES, RESULTS);
        step("insert", "Inserts documents at the matching nodes", List.of(pin("source", false), new Port("insertion", false, true)),
                RESULT, match(false), opt("position", "Where", List.of("first-child", "last-child", "before", "after")));
        step("json-join", "Joins documents into a JSON array", SOURCES, RESULT, opt("flatten-to-depth", "How deep arrays are flattened"));
        step("json-merge", "Merges documents into a JSON map", SOURCES, RESULT,
                opt("duplicates", "What to do with duplicate keys", List.of("reject", "use-first", "use-last", "use-any", "combine")),
                opt("key", "XPath giving each document's key"));
        step("label-elements", "Adds unique labels to the matching elements", SOURCE, RESULT,
                opt("attribute", "Name of the label attribute"), opt("label", "XPath giving the label"), match(false),
                opt("replace", "Replace existing labels", BOOL));
        step("load", "Loads a document", NONE, RESULT, req("href", "URI of the document"), PARAMETERS,
                opt("content-type", "Its content type"), opt("document-properties", "Map of document properties"));
        step("make-absolute-uris", "Makes the matching URIs absolute", SOURCE, RESULT, match(true), opt("base-uri", "Base URI"));
        step("markdown-to-html", "Converts Markdown to HTML", SOURCE, RESULT, PARAMETERS);
        step("namespace-delete", "Removes namespaces", SOURCE, RESULT, req("prefixes", "Prefixes of the namespaces"));
        step("namespace-rename", "Renames a namespace", SOURCE, RESULT, opt("from", "The old URI"), opt("to", "The new URI"),
                opt("apply-to", "Where", List.of("all", "elements", "attributes")));
        step("os-exec", "Runs an operating system command", List.of(pin("source", true)),
                List.of(pout("result", false), out("error"), out("exit-status")), req("command", "The program"),
                opt("args", "Its arguments"), opt("cwd", "Working folder"), opt("result-content-type", "Content type of the output"),
                opt("error-content-type", "Content type of the error output"), opt("path-separator", "Path separator"),
                opt("failure-threshold", "Exit code from which it fails"), opt("serialization", "Serialization parameters"));
        step("os-info", "Describes the operating system", NONE, RESULT);
        step("pack", "Pairs the documents of two ports", List.of(pin("source", true), new Port("alternate", false, true)),
                RESULTS, req("wrapper", "Name of the wrapping element"));
        step("rename", "Renames the matching nodes", SOURCE, RESULT, match(false), req("new-name", "The new name"));
        step("replace", "Replaces the matching nodes with a document", List.of(pin("source", false), in("replacement")),
                RESULT, match(true));
        step("run", "Runs a pipeline given as input", List.of(in("pipeline")), NONE);
        step("set-attributes", "Sets attributes on the matching elements", SOURCE, RESULT, match(false),
                req("attributes", "Map of the attributes"));
        step("set-properties", "Sets document properties", SOURCE, RESULT, req("properties", "Map of the properties"),
                opt("merge", "Merge with the existing ones", BOOL));
        step("sink", "Discards its input", SOURCES, NONE);
        step("sleep", "Waits", SOURCES, RESULTS, req("duration", "How long"));
        step("split-sequence", "Splits a sequence by a test", SOURCES, List.of(pout("matched", true), new Port("not-matched", false, true)),
                req("test", "XPath deciding where a document goes"), opt("initial-only", "Only the leading matches", BOOL));
        step("store", "Writes a document to a file", SOURCE, List.of(pout("result", false), out("result-uri")),
                req("href", "The file"), opt("serialization", "Serialization parameters"));
        step("string-replace", "Replaces the matching nodes by a string", SOURCE, RESULT, match(true),
                req("replace", "XPath giving the replacement"));
        step("text-count", "Counts the lines of a text", SOURCE, RESULT);
        step("text-head", "The first lines of a text", SOURCE, RESULT, req("count", "How many lines"));
        step("text-join", "Joins texts", SOURCES, RESULT, opt("separator", "Between the texts"), opt("prefix", "Before"),
                opt("suffix", "After"), opt("override-content-type", "Content type of the result"));
        step("text-replace", "Replaces text matching a regular expression", SOURCE, RESULT, req("pattern", "The regular expression"),
                req("replacement", "The replacement"), opt("flags", "Regex flags"));
        step("text-sort", "Sorts the lines of a text", SOURCE, RESULT, opt("sort-key", "XPath giving the sort key"),
                opt("order", "Order", List.of("ascending", "descending")), opt("case-order", "Case order", List.of("upper-first", "lower-first")),
                opt("lang", "Language"), opt("collation", "Collation"), opt("stable", "Stable sort", BOOL));
        step("text-tail", "The last lines of a text", SOURCE, RESULT, req("count", "How many lines"));
        step("unarchive", "Extracts an archive", SOURCE, RESULTS, opt("include-filter", "Regex of entries"),
                opt("exclude-filter", "Regex of entries to leave out"), opt("format", "Archive format"), PARAMETERS,
                opt("relative-to", "Base URI of the entries"), opt("override-content-types", "Content type overrides"));
        step("uncompress", "Uncompresses a document", SOURCE, RESULT, opt("format", "Format", List.of("gzip")), PARAMETERS,
                opt("content-type", "Content type of the result"));
        step("unescape-markup", "Parses escaped markup", SOURCE, RESULT, opt("namespace", "Namespace of the result"),
                opt("content-type", "Content type"), opt("encoding", "Encoding"), opt("charset", "Character set"));
        step("unwrap", "Replaces the matching elements by their children", SOURCE, RESULT, match(true));
        step("uuid", "Puts a UUID into the matching nodes", SOURCE, RESULT, match(false), opt("version", "UUID version"), PARAMETERS);
        step("validate-with-dtd", "Validates with the document's DTD", SOURCE, List.of(pout("result", false), out("report")),
                opt("serialization", "Serialization parameters"), ASSERT_VALID);
        step("validate-with-json-schema", "Validates JSON with a JSON Schema", List.of(pin("source", false), in("schema")),
                List.of(pout("result", false), out("report")), ASSERT_VALID, opt("default-version", "Schema version"), PARAMETERS, REPORT_FORMAT);
        step("validate-with-nvdl", "Validates with NVDL", List.of(pin("source", false), in("nvdl"), new Port("schemas", false, true)),
                List.of(pout("result", false), out("report")), ASSERT_VALID, PARAMETERS, REPORT_FORMAT);
        step("validate-with-relax-ng", "Validates with RELAX NG", List.of(pin("source", false), in("schema")),
                List.of(pout("result", false), out("report")), opt("dtd-attribute-values", "Apply DTD attribute defaults", BOOL),
                opt("dtd-id-idref-warnings", "Warn about ID/IDREF", BOOL), ASSERT_VALID, PARAMETERS, REPORT_FORMAT);
        step("validate-with-schematron", "Validates with Schematron", List.of(pin("source", false), in("schema")),
                List.of(pout("result", false), out("report")), PARAMETERS, opt("phase", "The phase"), ASSERT_VALID, REPORT_FORMAT);
        step("validate-with-xml-schema", "Validates with XML Schema (needs Saxon-EE)",
                List.of(pin("source", false), new Port("schema", false, true)), List.of(pout("result", false), out("report")),
                opt("use-location-hints", "Use xsi:schemaLocation", BOOL), opt("try-namespaces", "Load by namespace", BOOL),
                ASSERT_VALID, PARAMETERS, opt("mode", "Validation mode", List.of("strict", "lax")), opt("version", "XSD version", List.of("1.0", "1.1")),
                REPORT_FORMAT);
        step("wrap", "Wraps the matching nodes in an element", SOURCE, RESULT, match(true), req("wrapper", "The wrapper element"),
                opt("group-adjacent", "XPath grouping adjacent nodes"));
        step("wrap-sequence", "Wraps a sequence of documents in one element", SOURCES, RESULTS,
                req("wrapper", "The wrapper element"), opt("group-adjacent", "XPath grouping adjacent documents"));
        step("www-form-urldecode", "Decodes a form-encoded string", NONE, RESULT, req("value", "The encoded string"));
        step("www-form-urlencode", "Encodes parameters as a form string", SOURCE, RESULT, req("parameters", "Map of the parameters"));
        step("xinclude", "Processes XInclude", SOURCE, RESULT, opt("fixup-xml-base", "Add xml:base", BOOL),
                opt("fixup-xml-lang", "Add xml:lang", BOOL));
        step("xquery", "Runs an XQuery", List.of(pin("source", true), in("query")), RESULTS, PARAMETERS,
                opt("version", "XQuery version", List.of("3.1", "3.0", "1.0")));
        step("xsl-formatter", "Formats XSL-FO (needs Saxon-EE; use the PDF / FOP activity)", SOURCE, RESULT, PARAMETERS,
                opt("content-type", "Output content type"));
        step("xslt", "Transforms with an XSLT stylesheet", List.of(pin("source", true), in("stylesheet")),
                List.of(pout("result", true), new Port("secondary", false, true)), PARAMETERS,
                opt("static-parameters", "Map of static parameters"), opt("global-context-item", "The global context item"),
                opt("populate-default-collection", "Fill the default collection", BOOL), opt("initial-mode", "The initial mode"),
                opt("template-name", "The named template to start with"), opt("output-base-uri", "Base URI of the result"),
                opt("version", "XSLT version", List.of("3.0", "2.0", "1.0")));
    }

    private XProcCatalog() {
    }

    /** @return the element (core element or step) with the local name in the XProc namespace */
    public static Optional<Element> element(String localName) {
        return Optional.ofNullable(localName == null ? null : ELEMENTS.get(localName));
    }

    /** @return the named option / attribute of an element */
    public static Optional<Option> option(Element element, String name) {
        return element.options().stream().filter(o -> o.name().equals(name)).findFirst();
    }

    /** @return the names of all steps (atomic and compound) */
    public static List<String> stepNames() {
        List<String> names = new ArrayList<>();
        ELEMENTS.values().stream().filter(Element::step).forEach(e -> names.add(e.name()));
        return names;
    }
}
