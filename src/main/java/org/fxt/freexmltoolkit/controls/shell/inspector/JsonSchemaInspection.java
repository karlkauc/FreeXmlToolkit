package org.fxt.freexmltoolkit.controls.shell.inspector;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import org.fxt.freexmltoolkit.controls.shell.inspector.QueryInspection.Link;
import org.fxt.freexmltoolkit.controls.shell.inspector.QueryInspection.Links;
import org.fxt.freexmltoolkit.controls.shell.inspector.QueryInspection.Row;
import org.fxt.freexmltoolkit.i18n.I18n;
import org.fxt.freexmltoolkit.service.jsonschema.JsonSchemaDocument;
import org.fxt.freexmltoolkit.service.jsonschema.JsonSchemaKeywords;
import org.fxt.freexmltoolkit.service.jsonschema.JsonSchemaLint;
import org.fxt.freexmltoolkit.service.jsonschema.JsonSchemaResolver;
import org.fxt.freexmltoolkit.service.jsonschema.JsonSchemaSampleGenerator;
import org.fxt.freexmltoolkit.service.jsonschema.SchemaStructure;
import org.fxt.freexmltoolkit.util.JsonPointerLocator;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/**
 * What the Properties pane shows for a value of a JSON Schema document, without UI: the role of the
 * value (a property schema, a definition, the items' schema, a keyword, a {@code required} name …),
 * the description of the keyword or the schema's title and description, the schema's keywords as
 * editable rows with the keywords that fit its type as suggestions, whether a property is required,
 * the connections ({@code $ref} targets, who uses a definition, the property a required name means),
 * a sample instance of the schema, and on the root an overview of the document.
 */
final class JsonSchemaInspection {

    /** A keyword of the schema as a row: its value as text, help, choices; {@code editable} for simple values. */
    record Keyword(String name, String value, String description, List<String> choices, boolean editable) {
    }

    /**
     * The result.
     *
     * @param schemaPath the path of the schema the value belongs to (its keywords are shown)
     * @param keywords   the schema's keywords as rows
     * @param missing    keywords that fit the schema's type and are not set
     * @param required   for a property schema: whether it is required, else {@code null}
     * @param sample     a sample instance, or {@code null}
     * @param pointer    the value's JSON Pointer as a {@code $ref} ({@code #/properties/id})
     */
    record Result(String name, String kind, String type, String description, List<Object> schemaPath,
                  List<Keyword> keywords, List<String> missing, Boolean required, List<QueryInspection.Item> items,
                  String sample, String pointer, boolean overview) {
    }

    /** Keywords whose value is shown elsewhere (subschemas) and not as a row. */
    private static final Set<String> STRUCTURAL = Set.of("properties", "patternProperties", "$defs", "definitions",
            "dependentSchemas", "allOf", "anyOf", "oneOf", "not", "if", "then", "else", "prefixItems", "contains",
            "propertyNames", "additionalItems", "unevaluatedItems", "unevaluatedProperties", "contentSchema",
            "dependencies", "$vocabulary");

    private final SchemaStructure structure;
    private final String text;
    private final Path file;
    private final List<QueryInspection.Item> items = new ArrayList<>();
    private JsonPointerLocator locator;

    private JsonSchemaInspection(SchemaStructure structure, String text, Path file) {
        this.structure = structure;
        this.text = text;
        this.file = file;
    }

    /**
     * @param root the parsed schema document
     * @param text its text (lines of the links)
     * @param path the JSON path of the selected value
     * @param file the document's file (external references), or {@code null}
     */
    static Result inspect(JsonElement root, String text, List<Object> path, Path file) {
        return new JsonSchemaInspection(SchemaStructure.of(root), text, file).inspect(path);
    }

    private int line(List<Object> path) {
        if (locator == null) {
            locator = new JsonPointerLocator(text);
        }
        return Math.max(1, locator.lineOf(path));
    }

    private Result inspect(List<Object> path) {
        SchemaStructure.Place place = structure.classify(path);
        String pointer = "#" + SchemaStructure.pointer(path);
        if (place == null) {
            return new Result(String.valueOf(path.isEmpty() ? "$" : path.get(path.size() - 1)), "JSON", null, "",
                    null, List.of(), List.of(), null, List.of(), null, pointer, false);
        }
        List<Object> schemaPath = place.schema();
        JsonElement schemaValue = structure.at(schemaPath);
        JsonObject schema = schemaValue != null && schemaValue.isJsonObject() ? schemaValue.getAsJsonObject() : new JsonObject();
        String types = typesOf(schema);
        Boolean required = requiredFlag(schemaPath, place).orElse(null);
        List<Keyword> keywords = keywords(schema);
        List<String> missing = missing(schema, types);
        String sample = schemaPath.isEmpty() || place.role() == SchemaStructure.Role.SCHEMA ? sample(schemaPath) : null;
        return switch (place.role()) {
            case SCHEMA -> {
                schemaLinks(schemaPath, schema, place);
                if (schemaPath.isEmpty()) {
                    overview(schema);
                }
                String name = schemaPath.isEmpty() ? text(schema, "title", I18n.t("InspectorPanel.js-root"))
                        : place.name() != null ? place.name() : String.valueOf(schemaPath.get(schemaPath.size() - 1));
                String kind = I18n.or("InspectorPanel.js-via-" + place.via(), place.via())
                        + (Boolean.TRUE.equals(required) ? " · " + I18n.t("InspectorPanel.js-required") : "");
                yield new Result(name, kind, types.isEmpty() ? refType(schema) : types, schemaDescription(schema), schemaPath,
                        keywords, missing, required, List.copyOf(items), sample, pointer, schemaPath.isEmpty());
            }
            case KEYWORD, VALUE -> {
                keywordLinks(path, place, schema);
                var keyword = JsonSchemaKeywords.keyword(place.keyword());
                String description = keyword.map(JsonSchemaKeywords.Keyword::description)
                        .orElse(I18n.t("JsonSchemaLint.unknown-keyword", place.keyword()));
                if (keyword.isPresent() && !keyword.get().in(structure.draft())) {
                    description += "\n\n" + I18n.t("JsonSchemaLint.other-draft", place.keyword(), draftName());
                }
                String owner = schemaPath.isEmpty() ? I18n.t("InspectorPanel.js-root")
                        : place.name() != null ? place.name() : String.valueOf(schemaPath.get(schemaPath.size() - 1));
                JsonElement value = structure.at(path);
                String name = place.role() == SchemaStructure.Role.KEYWORD ? place.keyword()
                        : value != null && value.isJsonPrimitive() ? value.getAsString()
                        : place.keyword() + "[" + path.get(path.size() - 1) + "]";
                String kind = place.role() == SchemaStructure.Role.KEYWORD
                        ? I18n.t("InspectorPanel.js-keyword-of", owner)
                        : I18n.t("InspectorPanel.js-value-of", place.keyword(), owner);
                yield new Result(name, kind, null, description, schemaPath, keywords, missing, required,
                        List.copyOf(items), null, pointer, false);
            }
        };
    }

    private String draftName() {
        return structure.draft() == 7 ? "draft-07" : structure.draft() == 2019 ? "2019-09" : "2020-12";
    }

    private static String text(JsonObject object, String key, String fallback) {
        return object.has(key) && object.get(key).isJsonPrimitive() ? object.get(key).getAsString() : fallback;
    }

    private static String typesOf(JsonObject schema) {
        JsonElement type = schema.get("type");
        if (type == null) {
            if (schema.has("properties")) {
                return "object";
            }
            return "";
        }
        if (type.isJsonArray()) {
            List<String> names = new ArrayList<>();
            type.getAsJsonArray().forEach(t -> names.add(t.getAsString()));
            return String.join(" | ", names);
        }
        return type.isJsonPrimitive() ? type.getAsString() : "";
    }

    private static String refType(JsonObject schema) {
        return schema.has("$ref") ? "→ " + schema.get("$ref").getAsString() : null;
    }

    private String schemaDescription(JsonObject schema) {
        StringBuilder text = new StringBuilder();
        if (schema.has("title") && schema.get("title").isJsonPrimitive()) {
            text.append(schema.get("title").getAsString());
        }
        if (schema.has("description") && schema.get("description").isJsonPrimitive()) {
            text.append(text.isEmpty() ? "" : "\n\n").append(schema.get("description").getAsString());
        }
        return text.toString();
    }

    /** Whether the property schema at the path is in its parent's {@code required}; empty for another schema. */
    private java.util.Optional<Boolean> requiredFlag(List<Object> schemaPath, SchemaStructure.Place place) {
        if (!"property".equals(place.via()) || schemaPath.size() < 2) {
            return java.util.Optional.empty();
        }
        JsonElement parent = structure.at(schemaPath.subList(0, schemaPath.size() - 2));
        if (parent == null || !parent.isJsonObject()) {
            return java.util.Optional.empty();
        }
        JsonElement required = parent.getAsJsonObject().get("required");
        if (required == null || !required.isJsonArray()) {
            return java.util.Optional.of(false);
        }
        for (JsonElement name : required.getAsJsonArray()) {
            if (name.isJsonPrimitive() && name.getAsString().equals(place.name())) {
                return java.util.Optional.of(true);
            }
        }
        return java.util.Optional.of(false);
    }

    /** The schema's keywords that hold simple values, as rows. */
    private List<Keyword> keywords(JsonObject schema) {
        List<Keyword> rows = new ArrayList<>();
        for (var entry : schema.entrySet()) {
            String key = entry.getKey();
            JsonElement value = entry.getValue();
            if (STRUCTURAL.contains(key) || key.equals("items") && (value.isJsonObject() || value.isJsonArray())
                    || key.equals("additionalProperties") && value.isJsonObject()) {
                continue;
            }
            var keyword = JsonSchemaKeywords.keyword(key);
            String shown = value.isJsonPrimitive() ? value.getAsString() : value.toString();
            List<String> choices = keyword.map(k -> switch (k.kind()) {
                case TYPE -> JsonSchemaKeywords.TYPES;
                case BOOLEAN, SCHEMA -> List.of("true", "false");
                default -> key.equals("format") ? JsonSchemaKeywords.FORMATS : List.<String>of();
            }).orElse(List.of());
            boolean editable = value.isJsonPrimitive() || key.equals("enum") || key.equals("required")
                    || key.equals("examples") || key.equals("type");
            rows.add(new Keyword(key, shown, keyword.map(JsonSchemaKeywords.Keyword::description)
                    .orElse(I18n.t("JsonSchemaLint.unknown-keyword", key)), choices, editable));
        }
        return rows;
    }

    /** Keywords that fit the schema's type and are not set (all common ones without a type). */
    private List<String> missing(JsonObject schema, String types) {
        List<String> names = new ArrayList<>();
        for (String common : List.of("type", "title", "description")) {
            if (!schema.has(common)) {
                names.add(common);
            }
        }
        if (types.isEmpty() && !schema.has("$ref")) {
            return names;
        }
        for (String type : types.split(" \\| ")) {
            for (var keyword : JsonSchemaKeywords.forType(type.trim(), structure.draft())) {
                String name = keyword.name();
                if (!schema.has(name) && !names.contains(name) && !Set.of("dependencies", "additionalItems", "contentSchema",
                        "unevaluatedItems", "unevaluatedProperties", "prefixItems", "dependentSchemas", "propertyNames",
                        "patternProperties", "contentEncoding", "contentMediaType", "maxContains", "minContains").contains(name)) {
                    names.add(name);
                }
            }
        }
        for (String common : List.of("default", "enum", "examples")) {
            if (!schema.has(common) && !names.contains(common)) {
                names.add(common);
            }
        }
        return names;
    }

    // ----- connections --------------------------------------------------------------------------

    private void schemaLinks(List<Object> schemaPath, JsonObject schema, SchemaStructure.Place place) {
        if (schema.has("$ref") && schema.get("$ref").isJsonPrimitive()) {
            items.add(new Links(I18n.t("InspectorPanel.js-refers-to"), List.of(refLink(schema.get("$ref").getAsString())), false));
        }
        List<SchemaStructure.Ref> users = structure.refsTo(schemaPath);
        if ("definition".equals(place.via()) || !users.isEmpty()) {
            items.add(new Links(I18n.t("InspectorPanel.js-used-by"), users.stream()
                    .map(r -> new Link(label(r.schema()), line(r.path()), null)).toList(), false));
        }
        if ("property".equals(place.via()) && schemaPath.size() >= 2) {
            List<Object> parent = schemaPath.subList(0, schemaPath.size() - 2);
            JsonElement owner = structure.at(parent);
            JsonElement required = owner != null && owner.isJsonObject() ? owner.getAsJsonObject().get("required") : null;
            if (required != null && required.isJsonArray()) {
                List<Link> links = new ArrayList<>();
                JsonArray names = required.getAsJsonArray();
                for (int i = 0; i < names.size(); i++) {
                    if (names.get(i).isJsonPrimitive() && names.get(i).getAsString().equals(place.name())) {
                        List<Object> at = new ArrayList<>(parent);
                        at.add("required");
                        at.add(i);
                        links.add(new Link("required[" + i + "]", line(at), null));
                    }
                }
                if (!links.isEmpty()) {
                    items.add(new Links(I18n.t("InspectorPanel.js-required-in"), links, false));
                }
            }
        }
    }

    private void keywordLinks(List<Object> path, SchemaStructure.Place place, JsonObject schema) {
        if (place.keyword().equals("$ref") && schema.has("$ref")) {
            items.add(new Links(I18n.t("InspectorPanel.js-refers-to"), List.of(refLink(schema.get("$ref").getAsString())), false));
        }
        if (place.keyword().equals("required") && place.role() == SchemaStructure.Role.VALUE) {
            JsonElement name = structure.at(path);
            JsonElement properties = schema.get("properties");
            if (name != null && name.isJsonPrimitive()) {
                List<Object> property = new ArrayList<>(place.schema());
                property.add("properties");
                property.add(name.getAsString());
                boolean exists = properties != null && properties.isJsonObject() && properties.getAsJsonObject().has(name.getAsString());
                items.add(new Links(I18n.t("InspectorPanel.js-property"), List.of(exists
                        ? new Link(name.getAsString(), line(property), null)
                        : new Link(I18n.t("JsonSchemaLint.required-without-property", name.getAsString()), 0, null)), !exists));
            }
        }
    }

    /** A reference as a link: a local target (or a warning), or a file next to the schema. */
    private Link refLink(String ref) {
        List<Object> target = structure.target(ref);
        if (SchemaStructure.missing(target)) {
            return new Link(I18n.t("JsonSchemaLint.missing-ref", ref), 0, null);
        }
        if (target != null) {
            return new Link(label(target), line(target), null);
        }
        Path base = file == null ? null : file.toAbsolutePath().getParent();
        Path other = base == null ? null : JsonSchemaLint.localFile(base, ref);
        if (other != null) {
            return Files.isRegularFile(other) ? new Link(ref, 0, other) : new Link(I18n.t("JsonSchemaLint.missing-file", ref), 0, null);
        }
        return ref.matches("(?i)https?:.*") ? new Link(ref, 0, null, ref) : new Link(ref, -1, null);
    }

    /** "#/$defs/item" as a readable label. */
    private static String label(List<Object> path) {
        return path.isEmpty() ? "#" : "#" + SchemaStructure.pointer(path);
    }

    // ----- sample, overview ----------------------------------------------------------------------

    /** A sample instance of the schema (through the instance path it describes), pretty, ≤ 2,000 characters. */
    private String sample(List<Object> schemaPath) {
        List<Object> instance = structure.instancePath(schemaPath);
        if (instance == null || structure.root() == null || !structure.root().isJsonObject()) {
            return null;
        }
        try {
            var resolver = new JsonSchemaResolver(JsonSchemaDocument.of(structure.root().toString(),
                    file != null ? file.toUri() : java.net.URI.create("mem:/schema.json")));
            JsonElement sample = JsonSchemaSampleGenerator.generateAt(resolver, instance,
                    new JsonSchemaSampleGenerator.Options(false, 4, 1));
            String json = new GsonBuilder().setPrettyPrinting().serializeNulls().disableHtmlEscaping().create().toJson(sample);
            return json.length() > 2000 ? json.substring(0, 1999) + "…" : json;
        } catch (RuntimeException e) {
            return null;
        }
    }

    private void overview(JsonObject root) {
        items.add(new Row(I18n.t("InspectorPanel.js-draft"), draftName()));
        if (root.has("$id") && root.get("$id").isJsonPrimitive()) {
            items.add(new Row("$id", root.get("$id").getAsString()));
        }
        JsonElement properties = root.get("properties");
        if (properties != null && properties.isJsonObject()) {
            Set<String> required = new java.util.HashSet<>();
            if (root.has("required") && root.get("required").isJsonArray()) {
                root.getAsJsonArray("required").forEach(n -> required.add(n.getAsString()));
            }
            List<Link> links = new ArrayList<>();
            for (var entry : properties.getAsJsonObject().entrySet()) {
                String type = entry.getValue().isJsonObject() ? typesOf(entry.getValue().getAsJsonObject()) : "";
                if (type.isEmpty() && entry.getValue().isJsonObject()) {
                    String ref = refType(entry.getValue().getAsJsonObject());
                    type = ref == null ? "" : ref;
                }
                links.add(new Link(entry.getKey() + (required.contains(entry.getKey()) ? " *" : "") + (type.isEmpty() ? "" : " · " + type),
                        line(List.of("properties", entry.getKey())), null));
            }
            items.add(new Links(I18n.t("InspectorPanel.js-properties"), links, false));
        }
        if (!structure.definitions().isEmpty()) {
            List<Link> links = new ArrayList<>();
            for (var entry : structure.definitions().entrySet().stream()
                    .sorted(java.util.Comparator.comparing(e -> line(e.getValue()))).toList()) {
                int uses = structure.refsTo(entry.getValue()).size();
                links.add(new Link(entry.getKey() + " · " + I18n.t("InspectorPanel.js-uses", uses), line(entry.getValue()), null));
            }
            items.add(new Links(I18n.t("InspectorPanel.js-definitions"), links, false));
        }
    }
}
