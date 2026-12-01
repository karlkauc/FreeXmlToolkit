package org.fxt.freexmltoolkit.service.jsonschema;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * The keywords of JSON Schema (draft-07, 2019-09, 2020-12): what each one means, what its value
 * is (a subschema, a map or list of subschemas, a string, a number …), the instance types it
 * constrains, and the drafts that have it. The Properties pane describes keywords with it, and
 * {@link SchemaStructure} knows from it where subschemas sit.
 */
public final class JsonSchemaKeywords {

    /** What a keyword's value is. */
    public enum Kind {
        SCHEMA, SCHEMA_MAP, SCHEMA_ARRAY, SCHEMA_OR_ARRAY, STRING, NUMBER, INTEGER, BOOLEAN, STRING_ARRAY, TYPE,
        ARRAY, ANY, OBJECT
    }

    /**
     * A keyword.
     *
     * @param types  the instance types it constrains ({@code any} for all)
     * @param drafts {@code 7}, {@code 2019}, {@code 2020}
     */
    public record Keyword(String name, Kind kind, String description, Set<String> types, Set<Integer> drafts) {

        public boolean in(int draft) {
            return drafts.contains(draft);
        }
    }

    /** The seven type names. */
    public static final List<String> TYPES = List.of("string", "number", "integer", "boolean", "object", "array", "null");

    /** The formats of the specification. */
    public static final List<String> FORMATS = List.of("date-time", "date", "time", "duration", "email", "idn-email",
            "hostname", "idn-hostname", "ipv4", "ipv6", "uri", "uri-reference", "iri", "iri-reference", "uuid",
            "uri-template", "json-pointer", "relative-json-pointer", "regex");

    private static final Map<String, Keyword> KEYWORDS = new LinkedHashMap<>();
    private static final Set<Integer> ALL = Set.of(7, 2019, 2020);
    private static final Set<Integer> NEW = Set.of(2019, 2020);

    private static void k(String name, Kind kind, String types, Set<Integer> drafts, String description) {
        KEYWORDS.put(name, new Keyword(name, kind, description, Set.of(types.split(",")), drafts));
    }

    static {
        // core
        k("$schema", Kind.STRING, "any", ALL, "The dialect (draft) of this schema, as the meta-schema's URI");
        k("$id", Kind.STRING, "any", ALL, "The URI of this schema; relative $refs inside resolve against it");
        k("$ref", Kind.STRING, "any", ALL, "Uses the schema at this URI (#/$defs/name for a definition of this file)");
        k("$defs", Kind.SCHEMA_MAP, "any", NEW, "Reusable schemas, referenced with $ref: \"#/$defs/name\"");
        k("definitions", Kind.SCHEMA_MAP, "any", ALL, "Reusable schemas (draft-07 name; $defs since 2019-09)");
        k("$anchor", Kind.STRING, "any", NEW, "A name for this schema, referenced as $ref: \"#name\"");
        k("$dynamicRef", Kind.STRING, "any", Set.of(2020), "A reference resolved in the dynamic scope (extensible schemas)");
        k("$dynamicAnchor", Kind.STRING, "any", Set.of(2020), "An anchor $dynamicRef can be resolved to");
        k("$recursiveRef", Kind.STRING, "any", Set.of(2019), "2019-09: recursive reference (replaced by $dynamicRef)");
        k("$recursiveAnchor", Kind.BOOLEAN, "any", Set.of(2019), "2019-09: marks a recursive anchor");
        k("$vocabulary", Kind.OBJECT, "any", NEW, "The vocabularies a meta-schema uses");
        k("$comment", Kind.STRING, "any", ALL, "A comment for schema authors; ignored by validators");
        // applicators
        k("allOf", Kind.SCHEMA_ARRAY, "any", ALL, "The value must be valid against every schema of the list");
        k("anyOf", Kind.SCHEMA_ARRAY, "any", ALL, "The value must be valid against at least one schema of the list");
        k("oneOf", Kind.SCHEMA_ARRAY, "any", ALL, "The value must be valid against exactly one schema of the list");
        k("not", Kind.SCHEMA, "any", ALL, "The value must not be valid against this schema");
        k("if", Kind.SCHEMA, "any", ALL, "When the value is valid against this schema, then applies, else else");
        k("then", Kind.SCHEMA, "any", ALL, "Applies when if holds");
        k("else", Kind.SCHEMA, "any", ALL, "Applies when if does not hold");
        k("dependentSchemas", Kind.SCHEMA_MAP, "object", NEW, "When the property is present, the object must also be valid against the schema");
        k("dependencies", Kind.OBJECT, "object", Set.of(7), "draft-07: required properties or a schema when a property is present");
        k("properties", Kind.SCHEMA_MAP, "object", ALL, "The schema of each named property");
        k("patternProperties", Kind.SCHEMA_MAP, "object", ALL, "The schema of the properties whose names match the regular expression");
        k("additionalProperties", Kind.SCHEMA, "object", ALL, "The schema of the other properties (false: none allowed)");
        k("propertyNames", Kind.SCHEMA, "object", ALL, "The schema every property name must be valid against");
        k("unevaluatedProperties", Kind.SCHEMA, "object", NEW, "The schema of the properties no other keyword (also in allOf, $ref …) evaluated");
        k("items", Kind.SCHEMA_OR_ARRAY, "array", ALL, "The schema of the items (2020-12: of the items after prefixItems; draft-07: a list = per position)");
        k("prefixItems", Kind.SCHEMA_ARRAY, "array", Set.of(2020), "The schemas of the first items, one per position");
        k("additionalItems", Kind.SCHEMA, "array", Set.of(7, 2019), "The schema of the items after the positional items (draft-07, 2019-09)");
        k("contains", Kind.SCHEMA, "array", ALL, "At least one item must be valid against this schema");
        k("unevaluatedItems", Kind.SCHEMA, "array", NEW, "The schema of the items no other keyword evaluated");
        // validation
        k("type", Kind.TYPE, "any", ALL, "The type of the value (or a list of allowed types)");
        k("enum", Kind.ARRAY, "any", ALL, "The value must be one of these");
        k("const", Kind.ANY, "any", ALL, "The value must be exactly this");
        k("multipleOf", Kind.NUMBER, "number,integer", ALL, "The number must be a multiple of this");
        k("maximum", Kind.NUMBER, "number,integer", ALL, "The number must be at most this");
        k("exclusiveMaximum", Kind.NUMBER, "number,integer", ALL, "The number must be less than this");
        k("minimum", Kind.NUMBER, "number,integer", ALL, "The number must be at least this");
        k("exclusiveMinimum", Kind.NUMBER, "number,integer", ALL, "The number must be greater than this");
        k("maxLength", Kind.INTEGER, "string", ALL, "The string must have at most this many characters");
        k("minLength", Kind.INTEGER, "string", ALL, "The string must have at least this many characters");
        k("pattern", Kind.STRING, "string", ALL, "The string must match this regular expression (ECMA 262, not anchored)");
        k("maxItems", Kind.INTEGER, "array", ALL, "The array must have at most this many items");
        k("minItems", Kind.INTEGER, "array", ALL, "The array must have at least this many items");
        k("uniqueItems", Kind.BOOLEAN, "array", ALL, "All items must differ");
        k("maxContains", Kind.INTEGER, "array", NEW, "At most this many items may match contains");
        k("minContains", Kind.INTEGER, "array", NEW, "At least this many items must match contains");
        k("maxProperties", Kind.INTEGER, "object", ALL, "The object must have at most this many properties");
        k("minProperties", Kind.INTEGER, "object", ALL, "The object must have at least this many properties");
        k("required", Kind.STRING_ARRAY, "object", ALL, "The properties that must be present");
        k("dependentRequired", Kind.OBJECT, "object", NEW, "When the property is present, these properties must be too");
        // format, content, metadata
        k("format", Kind.STRING, "string", ALL, "The format of the string (date, email, uri …; checked by some validators)");
        k("contentEncoding", Kind.STRING, "string", ALL, "How the string encodes binary data (base64 …)");
        k("contentMediaType", Kind.STRING, "string", ALL, "The media type of the string's content");
        k("contentSchema", Kind.SCHEMA, "string", NEW, "The schema of the decoded content");
        k("title", Kind.STRING, "any", ALL, "A short title of the value");
        k("description", Kind.STRING, "any", ALL, "What the value means");
        k("default", Kind.ANY, "any", ALL, "The default value (not applied by validators)");
        k("deprecated", Kind.BOOLEAN, "any", NEW, "The value should not be used any more");
        k("readOnly", Kind.BOOLEAN, "any", ALL, "The value is managed by the owner and should not be changed");
        k("writeOnly", Kind.BOOLEAN, "any", ALL, "The value is never returned (e.g. a password)");
        k("examples", Kind.ARRAY, "any", ALL, "Example values");
    }

    private JsonSchemaKeywords() {
    }

    /** @return the keyword, or empty for an unknown one */
    public static Optional<Keyword> keyword(String name) {
        return Optional.ofNullable(name == null ? null : KEYWORDS.get(name));
    }

    /** @return all keywords in catalog order */
    public static List<Keyword> all() {
        return List.copyOf(KEYWORDS.values());
    }

    /** @return the keywords that constrain the type ({@code any} ones excluded), for the draft */
    public static List<Keyword> forType(String type, int draft) {
        String t = "integer".equals(type) ? "number" : type;
        return KEYWORDS.values().stream().filter(k -> k.in(draft) && (k.types().contains(t)
                || "integer".equals(type) && k.types().contains("integer"))).toList();
    }

    /**
     * @param schemaUri the {@code $schema} value, or {@code null}
     * @return {@code 7}, {@code 2019} or {@code 2020} (the default)
     */
    public static int draft(String schemaUri) {
        if (schemaUri == null) {
            return 2020;
        }
        if (schemaUri.contains("draft-07") || schemaUri.contains("draft-06") || schemaUri.contains("draft-04")) {
            return 7;
        }
        if (schemaUri.contains("2019-09")) {
            return 2019;
        }
        return 2020;
    }

    /** @return the meta-schema URI of a draft */
    public static String metaSchema(int draft) {
        return switch (draft) {
            case 7 -> "http://json-schema.org/draft-07/schema#";
            case 2019 -> "https://json-schema.org/draft/2019-09/schema";
            default -> "https://json-schema.org/draft/2020-12/schema";
        };
    }
}
