package org.fxt.freexmltoolkit.service.jsonschema;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/**
 * The structure of a JSON Schema document: which values are (sub)schemas and how they are reached
 * (the root, a property, a definition, the items of an array, a branch of {@code allOf} …), which
 * are keywords of a schema and which are data inside a keyword ({@code enum} values, {@code
 * required} names, {@code default}). Also the {@code $ref}s with their local targets, the
 * definitions and anchors, and for a subschema the instance path it describes (for a sample).
 * Paths are lists of keys (String) and array indices (Integer), as JSON Pointers.
 */
public final class SchemaStructure {

    /** What a place of the document is. */
    public enum Role { SCHEMA, KEYWORD, VALUE }

    /**
     * A place.
     *
     * @param schema  the path of the schema it belongs to (for a SCHEMA: itself)
     * @param via     how that schema is reached: {@code root}, {@code property}, {@code patternProperty},
     *                {@code definition}, {@code items}, {@code prefixItem}, {@code allOf} … (the keyword)
     * @param name    the property / definition name, or {@code null}
     * @param keyword for KEYWORD / VALUE: the keyword
     */
    public record Place(Role role, List<Object> schema, String via, String name, String keyword) {
    }

    /** A {@code $ref} (or {@code $dynamicRef}) of a schema. */
    public record Ref(List<Object> schema, String keyword, String value) {

        /** @return the path of the keyword itself */
        public List<Object> path() {
            List<Object> p = new ArrayList<>(schema);
            p.add(keyword);
            return p;
        }
    }

    private final JsonElement root;
    private final int draft;
    private final List<List<Object>> schemas = new ArrayList<>();
    private final List<Ref> refs = new ArrayList<>();
    private final Map<String, List<Object>> anchors = new LinkedHashMap<>();
    private final Map<String, List<Object>> definitions = new LinkedHashMap<>();

    private SchemaStructure(JsonElement root) {
        this.root = root;
        String schemaUri = root != null && root.isJsonObject() && root.getAsJsonObject().has("$schema")
                && root.getAsJsonObject().get("$schema").isJsonPrimitive()
                ? root.getAsJsonObject().get("$schema").getAsString() : null;
        draft = JsonSchemaKeywords.draft(schemaUri);
        visit(new ArrayList<>(), root, 0);
    }

    /** @return the structure of a parsed schema document */
    public static SchemaStructure of(JsonElement root) {
        return new SchemaStructure(root);
    }

    public JsonElement root() {
        return root;
    }

    /** @return {@code 7}, {@code 2019} or {@code 2020} */
    public int draft() {
        return draft;
    }

    /** @return the paths of all (sub)schemas in document order */
    public List<List<Object>> schemas() {
        return List.copyOf(schemas);
    }

    public List<Ref> refs() {
        return List.copyOf(refs);
    }

    /** @return the definitions ({@code $defs} and {@code definitions} of the root): name → path */
    public Map<String, List<Object>> definitions() {
        return Map.copyOf(definitions);
    }

    private void visit(List<Object> path, JsonElement schema, int depth) {
        if (schema == null || depth > 64 || !(schema.isJsonObject() || schema.isJsonPrimitive() && schema.getAsJsonPrimitive().isBoolean())) {
            return;
        }
        schemas.add(List.copyOf(path));
        if (!schema.isJsonObject()) {
            return;
        }
        JsonObject object = schema.getAsJsonObject();
        for (String ref : List.of("$ref", "$dynamicRef", "$recursiveRef")) {
            if (object.has(ref) && object.get(ref).isJsonPrimitive()) {
                refs.add(new Ref(List.copyOf(path), ref, object.get(ref).getAsString()));
            }
        }
        if (object.has("$anchor") && object.get("$anchor").isJsonPrimitive()) {
            anchors.put(object.get("$anchor").getAsString(), List.copyOf(path));
        }
        if (object.has("$id") && object.get("$id").isJsonPrimitive() && object.get("$id").getAsString().startsWith("#")) {
            anchors.put(object.get("$id").getAsString().substring(1), List.copyOf(path)); // draft-07 plain-name $id
        }
        for (var entry : object.entrySet()) {
            String key = entry.getKey();
            JsonElement value = entry.getValue();
            Kind kind = kindOf(key, value);
            List<Object> next = new ArrayList<>(path);
            next.add(key);
            switch (kind) {
                case SCHEMA -> visit(next, value, depth + 1);
                case SCHEMA_MAP -> {
                    if (value.isJsonObject()) {
                        for (var member : value.getAsJsonObject().entrySet()) {
                            List<Object> child = new ArrayList<>(next);
                            child.add(member.getKey());
                            if (path.isEmpty() && (key.equals("$defs") || key.equals("definitions"))) {
                                definitions.put(member.getKey(), List.copyOf(child));
                            }
                            visit(child, member.getValue(), depth + 1);
                        }
                    }
                }
                case SCHEMA_ARRAY -> {
                    if (value.isJsonArray()) {
                        for (int i = 0; i < value.getAsJsonArray().size(); i++) {
                            List<Object> child = new ArrayList<>(next);
                            child.add(i);
                            visit(child, value.getAsJsonArray().get(i), depth + 1);
                        }
                    }
                }
                default -> {
                    // a keyword with data
                }
            }
        }
    }

    private enum Kind { SCHEMA, SCHEMA_MAP, SCHEMA_ARRAY, DATA }

    /** How the value of a keyword holds subschemas ({@code items} and {@code dependencies} decide by the value). */
    private Kind kindOf(String keyword, JsonElement value) {
        var known = JsonSchemaKeywords.keyword(keyword);
        if (known.isEmpty()) {
            return Kind.DATA;
        }
        return switch (known.get().kind()) {
            case SCHEMA -> Kind.SCHEMA;
            case SCHEMA_MAP -> Kind.SCHEMA_MAP;
            case SCHEMA_ARRAY -> Kind.SCHEMA_ARRAY;
            case SCHEMA_OR_ARRAY -> value != null && value.isJsonArray() ? Kind.SCHEMA_ARRAY : Kind.SCHEMA;
            case OBJECT -> keyword.equals("dependencies") ? Kind.SCHEMA_MAP : Kind.DATA;
            default -> Kind.DATA;
        };
    }

    /** @return the value at a path, or {@code null} */
    public JsonElement at(List<Object> path) {
        JsonElement current = root;
        for (Object segment : path) {
            if (current == null) {
                return null;
            }
            if (segment instanceof Integer i && current.isJsonArray()) {
                current = i < current.getAsJsonArray().size() ? current.getAsJsonArray().get(i) : null;
            } else if (current.isJsonObject()) {
                current = current.getAsJsonObject().get(String.valueOf(segment));
            } else {
                return null;
            }
        }
        return current;
    }

    /** @return what the place at a path is, or {@code null} outside the document */
    public Place classify(List<Object> path) {
        if (schemas.contains(path)) {
            return schemaPlace(path);
        }
        // the longest schema path that is a prefix of the path
        List<Object> owner = null;
        for (List<Object> schema : schemas) {
            if (schema.size() < path.size() && path.subList(0, schema.size()).equals(schema)
                    && (owner == null || schema.size() > owner.size())) {
                owner = schema;
            }
        }
        if (owner == null) {
            return null;
        }
        String keyword = String.valueOf(path.get(owner.size()));
        Place schema = schemaPlace(owner);
        return new Place(path.size() == owner.size() + 1 ? Role.KEYWORD : Role.VALUE, owner, schema.via(), schema.name(), keyword);
    }

    private Place schemaPlace(List<Object> path) {
        if (path.isEmpty()) {
            return new Place(Role.SCHEMA, path, "root", null, null);
        }
        Object last = path.get(path.size() - 1);
        Object before = path.size() >= 2 ? path.get(path.size() - 2) : null;
        if (last instanceof Integer i && before instanceof String keyword) {
            return new Place(Role.SCHEMA, path, keyword.equals("items") ? "prefixItem" : keyword, Integer.toString(i), null);
        }
        if (before instanceof String keyword && path.size() >= 2 && schemas.contains(path.subList(0, path.size() - 2))
                && kindOf(keyword, at(path.subList(0, path.size() - 1))) == Kind.SCHEMA_MAP) {
            String via = switch (keyword) {
                case "properties" -> "property";
                case "patternProperties" -> "patternProperty";
                case "$defs", "definitions" -> "definition";
                default -> keyword;
            };
            return new Place(Role.SCHEMA, path, via, String.valueOf(last), null);
        }
        return new Place(Role.SCHEMA, path, String.valueOf(last), null, null);
    }

    /**
     * @return the local target of a reference ({@code #}, {@code #/json/pointer}, {@code #anchor},
     *         or the root's {@code $id} followed by one of those), or {@code null} for another document
     */
    public List<Object> target(String ref) {
        if (ref == null) {
            return null;
        }
        String local = ref;
        String id = root != null && root.isJsonObject() && root.getAsJsonObject().has("$id")
                ? root.getAsJsonObject().get("$id").getAsString() : null;
        if (id != null && !id.startsWith("#") && local.startsWith(id.replaceFirst("#$", ""))) {
            local = local.substring(id.replaceFirst("#$", "").length());
        }
        if (local.isEmpty() || local.equals("#")) {
            return List.of();
        }
        if (!local.startsWith("#")) {
            return null;
        }
        String fragment = local.substring(1);
        if (!fragment.startsWith("/")) {
            List<Object> anchor = anchors.get(fragment);
            return anchor == null ? List.of("#missing") : anchor;
        }
        List<Object> path = new ArrayList<>();
        JsonElement current = root;
        for (String raw : fragment.substring(1).split("/", -1)) {
            String segment = java.net.URLDecoder.decode(raw.replace("+", "%2B"), java.nio.charset.StandardCharsets.UTF_8)
                    .replace("~1", "/").replace("~0", "~");
            if (current != null && current.isJsonArray()) {
                try {
                    path.add(Integer.parseInt(segment));
                } catch (NumberFormatException e) {
                    return List.of("#missing");
                }
            } else {
                path.add(segment);
            }
            current = at(path);
            if (current == null) {
                return List.of("#missing");
            }
        }
        return path;
    }

    /** @return whether a target found by {@link #target} does not exist */
    public static boolean missing(List<Object> target) {
        return target != null && target.size() == 1 && "#missing".equals(target.get(0));
    }

    /** @return the references whose local target is the schema at the path */
    public List<Ref> refsTo(List<Object> schema) {
        return refs.stream().filter(r -> schema.equals(target(r.value()))).toList();
    }

    /**
     * @return the instance path a subschema describes ({@code properties/a/items} → {@code [a, 0]});
     *         a definition through the first reference to it; {@code null} when it describes none
     *         (a pattern property, additional properties, an unused definition)
     */
    public List<Object> instancePath(List<Object> schema) {
        return instancePath(schema, 0);
    }

    private List<Object> instancePath(List<Object> schema, int depth) {
        if (depth > 8) {
            return null;
        }
        List<Object> instance = new ArrayList<>();
        int i = 0;
        while (i < schema.size()) {
            Object segment = schema.get(i);
            String keyword = String.valueOf(segment);
            switch (keyword) {
                case "properties" -> {
                    if (i + 1 >= schema.size()) {
                        return null;
                    }
                    instance.add(schema.get(i + 1));
                    i += 2;
                }
                case "items" -> {
                    if (i + 1 < schema.size() && schema.get(i + 1) instanceof Integer index) {
                        instance.add(index);
                        i += 2;
                    } else {
                        instance.add(0);
                        i++;
                    }
                }
                case "prefixItems" -> {
                    if (i + 1 >= schema.size()) {
                        return null;
                    }
                    instance.add(schema.get(i + 1));
                    i += 2;
                }
                case "allOf", "anyOf", "oneOf" -> i += 2;
                case "if", "then", "else", "not" -> i++;
                case "$defs", "definitions" -> {
                    if (i != 0 || i + 1 >= schema.size()) {
                        return null;
                    }
                    List<Object> definition = schema.subList(0, 2);
                    for (Ref ref : refsTo(definition)) {
                        List<Object> base = instancePath(ref.schema(), depth + 1);
                        if (base != null) {
                            instance = new ArrayList<>(base);
                            i += 2;
                            break;
                        }
                    }
                    if (i == 0) {
                        return null;
                    }
                }
                default -> {
                    return null;
                }
            }
        }
        return instance;
    }

    /** @return the JSON Pointer of a path ({@code /properties/id}) */
    public static String pointer(List<Object> path) {
        StringBuilder pointer = new StringBuilder();
        for (Object segment : path) {
            pointer.append('/').append(String.valueOf(segment).replace("~", "~0").replace("/", "~1"));
        }
        return pointer.toString();
    }
}
