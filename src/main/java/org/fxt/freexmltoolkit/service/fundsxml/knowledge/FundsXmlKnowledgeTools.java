package org.fxt.freexmltoolkit.service.fundsxml.knowledge;

import java.io.IOException;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.fxt.freexmltoolkit.plugin.PluginAiTool;

/**
 * The FundsXML schema knowledge as tools for AI agents ({@code fxt-cli mcp}): overview, find an element by
 * meaning, describe a path, map a FinDatEx datapoint. They answer from the knowledge pack of one schema
 * version ({@link FundsXmlKnowledgeStore}), by default the active FundsXML schema version. Read-only; the
 * packs are downloaded with the FundsXML content, never by a tool.
 */
public final class FundsXmlKnowledgeTools {

    static final String CONTEXT = " FundsXML is the XML standard for fund data (fund master data, NAVs and prices, "
            + "portfolios, asset master data, transactions, regulatory templates such as EMT, EET, TPT, EPT); the "
            + "fundsxml_ tools answer from its published schema, for one version, and read no documents.";

    private static final String VERSION_DOC = "FundsXML schema version, e.g. 4.2.11 (default: the active FundsXML "
            + "schema version; fundsxml_overview lists the installed ones).";

    private final FundsXmlKnowledgeStore store;
    private final Supplier<String> activeSchemaVersion;
    private final BooleanSupplier enabled;

    /**
     * @param activeSchemaVersion the FundsXML schema version chosen in the application, or {@code null}
     * @param enabled             whether the FundsXML extension is on (the tools are offered only then)
     */
    public FundsXmlKnowledgeTools(FundsXmlKnowledgeStore store, Supplier<String> activeSchemaVersion,
                                  BooleanSupplier enabled) {
        this.store = store;
        this.activeSchemaVersion = activeSchemaVersion;
        this.enabled = enabled;
    }

    public List<PluginAiTool> tools() {
        return List.of(new Overview(), new Find(), new Describe(), new MapField());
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
            String text = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create().toJson(result);
            return new Result(text, result.toString(), failed);
        }

        abstract JsonObject run(FundsXmlKnowledge knowledge, JsonObject args);

        private JsonObject parse(String json) {
            JsonElement parsed;
            try {
                parsed = JsonParser.parseString(json == null || json.isBlank() ? "{}" : json);
            } catch (RuntimeException e) {
                throw new IllegalArgumentException("the arguments are not JSON: " + e.getMessage());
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
                    + "documentation, @since and datapoint codes; 'under' restricts to a subtree such as "
                    + "/FundsXML4/AssetMasterData. Then call fundsxml_describe on the path you want." + CONTEXT;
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
                    throw new IllegalArgumentException("limit must be an integer");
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
                    + "attributes, children with their cardinality, key/keyref constraints, datapoints, and other "
                    + "places the same declaration is used. Give a full path from /FundsXML4 or a unique tail "
                    + "(Position/Future/InitialMargin); 'attribute' (or a trailing /@name) describes an attribute. "
                    + "If the path does not exist, 'found' is false and the nearest existing path is returned with "
                    + "its children." + CONTEXT;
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
                    + "group element: those come back as within_ranges." + CONTEXT;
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
}
