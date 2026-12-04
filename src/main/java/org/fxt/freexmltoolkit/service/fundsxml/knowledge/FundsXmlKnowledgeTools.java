package org.fxt.freexmltoolkit.service.fundsxml.knowledge;

import java.io.IOException;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

import org.fxt.freexmltoolkit.plugin.PluginAiTool;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * The FundsXML schema knowledge as tools for AI agents ({@code fxt-cli mcp}): overview, find an element by
 * meaning, describe a path, map a FinDatEx datapoint, modelling rules, changes between versions and a validated
 * skeleton document, and how completely a document fills its regulatory templates. They answer from the knowledge pack of one schema
 * version ({@link FundsXmlKnowledgeStore}), by default the active FundsXML schema version. Read-only; the
 * packs are downloaded with the FundsXML content, never by a tool.
 */
public final class FundsXmlKnowledgeTools {

    static final String CONTEXT = " FundsXML is the XML standard for fund data (fund master data, NAVs and prices, "
            + "portfolios, asset master data, transactions, regulatory templates such as EMT, EET, TPT, EPT); the "
            + "fundsxml_ tools answer from its published schema, for one version; only fundsxml_coverage reads a "
            + "document. For FundsXML questions prefer them to the generic schema tools: they know every path, "
            + "accept a path tail and search by meaning.";

    private static final String VERSION_DOC = "FundsXML schema version, e.g. 4.2.11 (default: the active FundsXML "
            + "schema version; fundsxml_overview lists the installed ones).";

    private final FundsXmlKnowledgeStore store;
    private final Supplier<String> activeSchemaVersion;
    private final BooleanSupplier enabled;
    private final FundsXmlSkeletonCheck.Check skeletonCheck;

    /**
     * @param activeSchemaVersion the FundsXML schema version chosen in the application, or {@code null}
     * @param enabled             whether the FundsXML extension is on (the tools are offered only then)
     */
    public FundsXmlKnowledgeTools(FundsXmlKnowledgeStore store, Supplier<String> activeSchemaVersion,
                                  BooleanSupplier enabled) {
        this(store, activeSchemaVersion, enabled,
                FundsXmlSkeletonCheck.against(store.dir().resolveSibling("schema")));
    }

    /** @param skeletonCheck validates what {@code fundsxml_skeleton} generates */
    public FundsXmlKnowledgeTools(FundsXmlKnowledgeStore store, Supplier<String> activeSchemaVersion,
                                  BooleanSupplier enabled, FundsXmlSkeletonCheck.Check skeletonCheck) {
        this.store = store;
        this.activeSchemaVersion = activeSchemaVersion;
        this.enabled = enabled;
        this.skeletonCheck = skeletonCheck;
    }

    public List<PluginAiTool> tools() {
        return List.of(new Overview(), new Find(), new Describe(), new MapField(), new Guide(), new Changes(),
                new Skeleton(), new Coverage());
    }

    // ------------------------------------------------------------------- base

    private abstract class Tool implements PluginAiTool {
        private final Set<String> allowed;

        Tool(String... allowed) {
            this.allowed = Set.of(allowed);
        }

        @Override
        public boolean available() {
            return enabled.getAsBoolean();
        }

        @Override
        public final Result call(String argumentsJson) {
            JsonObject args = parse(argumentsJson);
            Optional<String> requested = string(args, "schema_version");
            Optional<String> version = requested.isPresent() ? requested
                    : store.defaultVersion(activeSchemaVersion.get());
            if (version.isPresent() && !store.installed().containsKey(version.get())
                    && store.installed().containsKey(version.get() + "-unreleased")) {
                version = Optional.of(version.get() + "-unreleased"); // the version in development, by its number
            }
            if (version.isEmpty()) {
                return Result.failed("No FundsXML knowledge pack is installed. FreeXmlToolkit downloads it with the "
                        + "FundsXML content: switch the FundsXML extension on (Settings > Extensions) and start the "
                        + "application once with network access.");
            }
            if (!store.installed().containsKey(version.get())) {
                return Result.failed("No FundsXML knowledge pack for schema version " + version.get()
                        + ". Installed: " + String.join(", ", store.installed().keySet()) + ".");
            }
            FundsXmlKnowledge knowledge;
            try {
                knowledge = store.load(version.get());
            } catch (IOException | RuntimeException e) {
                return Result.failed("The FundsXML knowledge pack " + version.get() + " cannot be read: "
                        + e.getMessage());
            }
            JsonObject result = run(knowledge, args);
            boolean failed = result.has("error");
            // compact: a model reads it as well as an indented one, at half the tokens
            String text = new GsonBuilder().disableHtmlEscaping().create().toJson(result);
            return new Result(text, result.toString(), failed);
        }

        abstract JsonObject run(FundsXmlKnowledge knowledge, JsonObject args);

        private JsonObject parse(String json) {
            JsonElement parsed;
            try {
                parsed = JsonParser.parseString(json == null || json.isBlank() ? "{}" : json);
            } catch (RuntimeException e) {
                throw new IllegalArgumentException("the arguments are not JSON: " + e.getMessage(), e);
            }
            if (!parsed.isJsonObject()) {
                throw new IllegalArgumentException("the arguments must be a JSON object");
            }
            JsonObject args = parsed.getAsJsonObject();
            for (String key : args.keySet()) {
                if (!allowed.contains(key)) {
                    throw new IllegalArgumentException("unknown argument " + key + "; allowed: "
                            + String.join(", ", allowed.stream().sorted().toList()));
                }
            }
            return args;
        }

        Optional<String> string(JsonObject args, String name) {
            JsonElement e = args.get(name);
            if (e == null || e.isJsonNull()) {
                return Optional.empty();
            }
            if (!e.isJsonPrimitive()) {
                throw new IllegalArgumentException(name + " must be a string");
            }
            String s = e.getAsString().strip();
            return s.isEmpty() ? Optional.empty() : Optional.of(s);
        }

        int integer(JsonObject args, String name, int fallback) {
            if (!args.has(name) || args.get(name).isJsonNull()) {
                return fallback;
            }
            try {
                return args.get(name).getAsInt();
            } catch (RuntimeException e) {
                throw new IllegalArgumentException(name + " must be an integer", e);
            }
        }

        String lang(JsonObject args) {
            String lang = string(args, "lang").orElse("en");
            if (!List.of("en", "de", "fr").contains(lang)) {
                throw new IllegalArgumentException("lang must be en, de or fr");
            }
            return lang;
        }
    }

    /** A JSON Schema for the arguments; {@code props} alternate name and property schema, in this order. */
    private static String schema(List<String> required, Object... props) {
        JsonObject s = new JsonObject();
        s.addProperty("type", "object");
        JsonObject p = new JsonObject();
        for (int i = 0; i < props.length; i += 2) {
            p.add((String) props[i], (JsonObject) props[i + 1]);
        }
        s.add("properties", p);
        if (!required.isEmpty()) {
            JsonArray r = new JsonArray();
            required.forEach(r::add);
            s.add("required", r);
        }
        s.addProperty("additionalProperties", false);
        return s.toString();
    }

    private static JsonObject prop(String type, String description) {
        JsonObject o = new JsonObject();
        o.addProperty("type", type);
        o.addProperty("description", description);
        return o;
    }

    private static JsonObject langProp() {
        JsonObject o = prop("string", "Language of the documentation: en, de or fr (falls back to en).");
        JsonArray values = new JsonArray();
        List.of("en", "de", "fr").forEach(values::add);
        o.add("enum", values);
        o.addProperty("default", "en");
        return o;
    }

    // ------------------------------------------------------------------ tools

    final class Overview extends Tool {
        Overview() {
            super("schema_version");
        }

        @Override
        public String name() {
            return "fundsxml_overview";
        }

        @Override
        public String description() {
            return "Overview of the FundsXML schema: version, top-level structure, regulatory templates with their versions "
                    + "and container paths, the schema versions that introduced elements, and the versions installed. "
                    + "Call it once to orient before the other fundsxml_ tools." + CONTEXT;
        }

        @Override
        public String inputSchema() {
            return schema(List.of(), "schema_version", prop("string", VERSION_DOC));
        }

        @Override
        JsonObject run(FundsXmlKnowledge knowledge, JsonObject args) {
            JsonObject out = knowledge.overview();
            JsonArray installed = new JsonArray();
            store.installed().keySet().forEach(installed::add);
            out.add("installed_schema_versions", installed);
            return out;
        }
    }

    final class Find extends Tool {
        Find() {
            super("query", "lang", "under", "limit", "schema_version");
        }

        @Override
        public String name() {
            return "fundsxml_find_element";
        }

        @Override
        public String description() {
            return "Find FundsXML elements by meaning: words in English or German are matched against element "
                    + "names and documentation (\"initial margin future\", \"Rücknahmepreis\", \"LEI management "
                    + "company\"). Returns the canonical path of each hit, how many places it occurs in, its type, "
                    + "documentation, @since and datapoint codes; an element used in many places lists other_places. "
                    + "'under' restricts to a subtree such as /FundsXML4/AssetMasterData. Search with the words of "
                    + "the question (\"LEI fund\", not just \"LEI\"). Then call fundsxml_describe on the path you "
                    + "want." + CONTEXT;
        }

        @Override
        public String inputSchema() {
            JsonObject limit = prop("integer", "Most results (1-50).");
            limit.addProperty("default", 10);
            limit.addProperty("minimum", 1);
            limit.addProperty("maximum", FundsXmlKnowledge.MAX_RESULTS);
            return schema(List.of("query"), 
                    "query", prop("string", "What the value means, in English or German."),
                    "lang", langProp(),
                    "under", prop("string", "Only elements below this path, e.g. /FundsXML4/AssetMasterData."),
                    "limit", limit,
                    "schema_version", prop("string", VERSION_DOC));
        }

        @Override
        JsonObject run(FundsXmlKnowledge knowledge, JsonObject args) {
            String query = string(args, "query").orElseThrow(() -> new IllegalArgumentException("query is required"));
            int limit = 10;
            if (args.has("limit") && !args.get("limit").isJsonNull()) {
                try {
                    limit = args.get("limit").getAsInt();
                } catch (RuntimeException e) {
                    throw new IllegalArgumentException("limit must be an integer", e);
                }
            }
            return knowledge.findElement(query, lang(args), string(args, "under").orElse(null), limit);
        }
    }

    final class Describe extends Tool {
        Describe() {
            super("path", "attribute", "lang", "schema_version");
        }

        @Override
        public String name() {
            return "fundsxml_describe";
        }

        @Override
        public String description() {
            return "What the FundsXML schema allows at one element path: type and built-in base, min/max/required, "
                    + "choice alternatives, facets and enumeration codes, documentation, @since/@deprecated, "
                    + "attributes, children with their cardinality (and codes with their meaning, where they have "
                    + "a code list), "
                    + "key/keyref constraints, datapoints, and other places the same declaration is used. Give a "
                    + "full path from /FundsXML4 or a unique tail (Position/Future/InitialMargin, "
                    + "RedemptionAllowance/Period), you need not know the full path; 'attribute' (or a trailing "
                    + "/@name) describes an attribute. "
                    + "A guessed path whose names all occur, in order, in one element's path (Bond/Issuer/LEI) "
                    + "describes that element and says so in "
                    + "'requested_path'; otherwise 'found' is false and the nearest existing path is returned with "
                    + "its children and 'similar_paths' (the nearest path is also found from a wrong start, such "
                    + "as /FundsXML4/Portfolios/...); when no element has the last name, 'named_like' lists "
                    + "elements found by searching for it." + CONTEXT;
        }

        @Override
        public String inputSchema() {
            return schema(List.of("path"), 
                    "path", prop("string", "Element path from /FundsXML4, or a unique tail of one."),
                    "attribute", prop("string", "Name of an attribute of the element to describe instead."),
                    "lang", langProp(),
                    "schema_version", prop("string", VERSION_DOC));
        }

        @Override
        JsonObject run(FundsXmlKnowledge knowledge, JsonObject args) {
            String path = string(args, "path").orElseThrow(() -> new IllegalArgumentException("path is required"));
            return knowledge.describe(path, string(args, "attribute").orElse(null), lang(args));
        }
    }

    final class MapField extends Tool {
        MapField() {
            super("template", "code", "version", "path", "schema_version");
        }

        @Override
        public String name() {
            return "fundsxml_map_field";
        }

        @Override
        public String description() {
            return "Map a regulatory datapoint (EMT, EET, TPT, EPT …) to its FundsXML element, or an element to its datapoints. "
                    + "template: EMT, EET, TPT (Solvency II), EPT (PRIIPs), EFT, KIID, EMIR; code: the datapoint "
                    + "number as in the template (TPT \"12\", EMT \"00096\", EET \"20040\"); version: the template "
                    + "version, e.g. \"4.3\", \"8\", \"1.1.3\" (default: the newest in the schema). Or give path to "
                    + "list the datapoints of an element. EET indicators are documented only as code ranges of a "
                    + "group element: those come back as within_ranges. A datapoint whose element has a code list "
                    + "comes with its allowed values. Where the core data can feed a datapoint "
                    + "(TPT, EMT, EET), core_sources names those elements and how to convert, and a core path lists "
                    + "the datapoints it feeds as feeds_datapoints." + CONTEXT;
        }

        @Override
        public String inputSchema() {
            return schema(List.of(), 
                    "template", prop("string", "Template: EMT, EET, TPT, EPT, EFT, KIID, EMIR."),
                    "code", prop("string", "Datapoint number as in the template."),
                    "version", prop("string", "Template version (not the schema version)."),
                    "path", prop("string", "An element path, to list its datapoints instead."),
                    "schema_version", prop("string", VERSION_DOC));
        }

        @Override
        JsonObject run(FundsXmlKnowledge knowledge, JsonObject args) {
            return knowledge.mapField(string(args, "template").orElse(null), string(args, "code").orElse(null),
                    string(args, "version").orElse(null), string(args, "path").orElse(null));
        }
    }

    final class Guide extends Tool {
        Guide() {
            super("topic", "schema_version");
        }

        @Override
        public String name() {
            return "fundsxml_modelling_guide";
        }

        @Override
        public String description() {
            return "How FundsXML models what the element documentation alone does not explain: document structure, "
                    + "single fund vs umbrella, references (UniqueID/IDREF, benchmark keyref), amounts and currencies, "
                    + "look-through of target funds, core data vs regulatory templates, versions and @deprecated. "
                    + "Give a topic id or a few words in English or German; without topic the list of topics. Read "
                    + "the matching rule before designing a document or a schema change." + CONTEXT;
        }

        @Override
        public String inputSchema() {
            return schema(List.of(),
                    "topic", prop("string", "A topic id (e.g. look-through) or a few words."),
                    "schema_version", prop("string", VERSION_DOC));
        }

        @Override
        JsonObject run(FundsXmlKnowledge knowledge, JsonObject args) {
            return knowledge.guide(string(args, "topic").orElse(null));
        }
    }

    final class Changes extends Tool {
        Changes() {
            super("version", "since", "limit", "schema_version");
        }

        @Override
        public String name() {
            return "fundsxml_changes";
        }

        @Override
        public String description() {
            return "What changed in the FundsXML schema: the elements added in one version (default: the newest), or "
                    + "in all versions after 'since' (e.g. since \"4.2.9\"), with their paths and the CHANGELOG "
                    + "sections, plus the deprecated elements and what replaces them. Use it before upgrading "
                    + "documents or mappings." + CONTEXT;
        }

        @Override
        public String inputSchema() {
            JsonObject limit = prop("integer", "Most elements listed per version (1-500).");
            limit.addProperty("default", 60);
            limit.addProperty("minimum", 1);
            limit.addProperty("maximum", 500);
            return schema(List.of(),
                    "version", prop("string", "The schema version whose additions to list, e.g. 4.2.11."),
                    "since", prop("string", "List the additions of every version after this one."),
                    "limit", limit,
                    "schema_version", prop("string", VERSION_DOC));
        }

        @Override
        JsonObject run(FundsXmlKnowledge knowledge, JsonObject args) {
            return knowledge.changes(string(args, "version").orElse(null), string(args, "since").orElse(null),
                    integer(args, "limit", 60));
        }
    }

    final class Skeleton extends Tool {
        Skeleton() {
            super("include", "schema_version");
        }

        @Override
        public String name() {
            return "fundsxml_skeleton";
        }

        @Override
        public String description() {
            return "A minimal FundsXML document to start from, validated: the required elements, plus every element "
                    + "on the way to each path in 'include' (full paths or unique tails, e.g. "
                    + "/FundsXML4/RegulatoryReportings/DirectReporting/EMT_V4_3, ShareClass/Prices/Price/NavPrice, or "
                    + "/FundsXML4/Funds/Fund/FundDynamicData/Portfolios/Portfolio/Positions/Position together with "
                    + "/FundsXML4/AssetMasterData/Asset) and their required children. Choices follow the include "
                    + "paths. Values are placeholders of the right type (listed in 'values'); 'validation' is the "
                    + "result against the installed FundsXML schema of that version. Replace the values, then "
                    + "validate again." + CONTEXT;
        }

        @Override
        public String inputSchema() {
            JsonObject include = new JsonObject();
            include.addProperty("type", "array");
            include.add("items", prop("string", "An element path from /FundsXML4, or a unique tail of one."));
            include.addProperty("description", "The paths the document must contain.");
            return schema(List.of(),
                    "include", include,
                    "schema_version", prop("string", VERSION_DOC));
        }

        @Override
        JsonObject run(FundsXmlKnowledge knowledge, JsonObject args) {
            List<String> include = new java.util.ArrayList<>();
            JsonElement e = args.get("include");
            if (e != null && !e.isJsonNull()) {
                if (!e.isJsonArray()) {
                    throw new IllegalArgumentException("include must be an array of paths");
                }
                for (JsonElement x : e.getAsJsonArray()) {
                    if (!x.isJsonPrimitive()) {
                        throw new IllegalArgumentException("include must be an array of paths");
                    }
                    include.add(x.getAsString());
                }
            }
            JsonObject out = knowledge.skeleton(include);
            if (!out.has("error")) {
                JsonObject check;
                try {
                    check = skeletonCheck.validate(knowledge.version(), out.get("xml").getAsString());
                } catch (RuntimeException ex) {
                    check = FundsXmlSkeletonCheck.notValidated("validation failed: " + ex.getMessage());
                }
                out.add("validation", check);
            }
            return out;
        }
    }

    final class Coverage extends Tool {
        Coverage() {
            super("xml", "path", "template", "version", "schema_version");
        }

        @Override
        public String name() {
            return "fundsxml_coverage";
        }

        @Override
        public String description() {
            return "How completely a FundsXML document is filled. Without path or template: every kind of core record "
                    + "in it (funds, share classes, prices, total asset values, positions, assets, transactions, "
                    + "earnings ...) with its number of instances, fields used of those the schema offers, and "
                    + "required elements missing in some instances, plus the regulatory templates it contains. With "
                    + "path (a record or any element, full or a unique tail such as Asset/AssetDetails/Bond): per "
                    + "field how many instances fill it, the required gaps and the optional fields never used. With "
                    + "template (EMT, EET, TPT, EPT, EFT …) and optional version (the template version, e.g. "
                    + "\"4.3\"): the datapoints filled, empty or missing, required gaps first. Give the document as "
                    + "xml_path or xml_content. It does not validate: use validate for that." + CONTEXT;
        }

        @Override
        public List<String> documentInputs() {
            return List.of("xml");
        }

        @Override
        public String inputSchema() {
            return schema(List.of(),
                    "path", prop("string", "A record or element to look at in detail, e.g. "
                            + "/FundsXML4/AssetMasterData/Asset or Position/Bond."),
                    "template", prop("string", "A regulatory template: EMT, EET, TPT, EPT, EFT, KIID, EMIR."),
                    "version", prop("string", "Only this template version (not the schema version)."),
                    "schema_version", prop("string", VERSION_DOC));
        }

        @Override
        JsonObject run(FundsXmlKnowledge knowledge, JsonObject args) {
            JsonElement doc = args.get("xml");
            if (doc == null || !doc.isJsonObject() || !doc.getAsJsonObject().has("text")) {
                throw new IllegalArgumentException("give the document as xml_path or xml_content");
            }
            java.util.Map<String, FundsXmlKnowledge.Occurrence> occurrences;
            try {
                occurrences = occurrences(doc.getAsJsonObject().get("text").getAsString());
            } catch (Exception e) {
                JsonObject err = new JsonObject();
                err.addProperty("error", "the document is not well-formed XML: " + e.getMessage());
                return err;
            }
            if (!occurrences.containsKey(FundsXmlKnowledge.ROOT)) {
                JsonObject err = new JsonObject();
                err.addProperty("error", "the document is not FundsXML: its root element is not FundsXML4");
                return err;
            }
            Optional<String> template = string(args, "template");
            Optional<String> path = string(args, "path");
            if (template.isPresent() && path.isPresent()) {
                throw new IllegalArgumentException("give path or template, not both");
            }
            if (template.isEmpty() && string(args, "version").isPresent()) {
                throw new IllegalArgumentException("version is the version of a template: give template too");
            }
            JsonObject out = template.isPresent()
                    ? knowledge.coverage(occurrences, template.get(), string(args, "version").orElse(null))
                    : knowledge.coreCoverage(occurrences, path.orElse(null));
            if (doc.getAsJsonObject().has("path")) {
                out.addProperty("document", doc.getAsJsonObject().get("path").getAsString());
            }
            return out;
        }
    }

    /** Element path → occurrences with and without content, in one streaming pass (no DTD, no entities). */
    static java.util.Map<String, FundsXmlKnowledge.Occurrence> occurrences(String xml) throws Exception {
        java.util.Map<String, int[]> counts = new java.util.HashMap<>();
        javax.xml.parsers.SAXParserFactory factory = org.fxt.freexmltoolkit.util.SecureXmlFactory
                .createSecureSAXParserFactory();
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true); // FundsXML has no DTD
        javax.xml.parsers.SAXParser parser = factory.newSAXParser();
        parser.parse(new org.xml.sax.InputSource(new java.io.StringReader(xml)), new org.xml.sax.helpers.DefaultHandler() {
            private final java.util.ArrayDeque<String> paths = new java.util.ArrayDeque<>();
            private final java.util.ArrayDeque<boolean[]> content = new java.util.ArrayDeque<>();

            @Override
            public void startElement(String uri, String localName, String qName, org.xml.sax.Attributes atts) {
                String name = qName.contains(":") ? qName.substring(qName.indexOf(':') + 1) : qName;
                if (!content.isEmpty()) {
                    content.peek()[0] = true;
                }
                paths.push((paths.isEmpty() ? "" : paths.peek()) + "/" + name);
                content.push(new boolean[] {false});
            }

            @Override
            public void characters(char[] ch, int start, int length) {
                if (!content.isEmpty() && !content.peek()[0]) {
                    for (int i = start; i < start + length; i++) {
                        if (!Character.isWhitespace(ch[i])) {
                            content.peek()[0] = true;
                            break;
                        }
                    }
                }
            }

            @Override
            public void endElement(String uri, String localName, String qName) {
                int[] c = counts.computeIfAbsent(paths.pop(), k -> new int[2]);
                c[0]++;
                c[1] += content.pop()[0] ? 1 : 0;
            }
        });
        java.util.Map<String, FundsXmlKnowledge.Occurrence> out = new java.util.HashMap<>();
        counts.forEach((k, v) -> out.put(k, new FundsXmlKnowledge.Occurrence(v[0], v[1])));
        return out;
    }
}
