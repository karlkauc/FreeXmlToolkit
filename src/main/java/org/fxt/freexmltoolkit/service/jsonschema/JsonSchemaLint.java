package org.fxt.freexmltoolkit.service.jsonschema;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import org.fxt.freexmltoolkit.i18n.I18n;
import org.fxt.freexmltoolkit.service.JsonService;

/**
 * The checks of a JSON Schema document: its meta-schema (offline), and what the meta-schema does
 * not say - references without a target, required names without a property, {@code default},
 * {@code const} and {@code examples} that break their own schema, patterns that do not compile,
 * contradicting limits, definitions nobody uses, keywords of another draft, unknown keywords.
 */
public final class JsonSchemaLint {

    /**
     * A finding at a place of the schema document.
     *
     * @param path     the JSON path of the value it concerns
     * @param severity {@code error}, {@code warning} or {@code info} (a hint)
     */
    public record Finding(List<Object> path, String severity, String message, String code) {
    }

    private static final List<String[]> LIMITS = List.of(new String[]{"minimum", "maximum"},
            new String[]{"exclusiveMinimum", "exclusiveMaximum"}, new String[]{"minLength", "maxLength"},
            new String[]{"minItems", "maxItems"}, new String[]{"minProperties", "maxProperties"},
            new String[]{"minContains", "maxContains"});

    private JsonSchemaLint() {
    }

    /**
     * @param text    the schema document
     * @param baseDir the folder relative {@code $ref} files resolve against, or {@code null}
     */
    public static List<Finding> check(String text, Path baseDir) {
        List<Finding> findings = new ArrayList<>();
        JsonElement root;
        try {
            root = new JsonService().parseAuto(text);
        } catch (RuntimeException e) {
            return findings; // not JSON: the JSON check says why
        }
        SchemaStructure structure = SchemaStructure.of(root);
        Set<List<Object>> reported = new HashSet<>();
        for (var error : new JsonService().validateAgainstMetaSchema(text, JsonSchemaKeywords.metaSchema(structure.draft()))) {
            if (reported.add(error.instanceSegments())) { // one per place: the alternatives of an anyOf say the same
                findings.add(new Finding(error.instanceSegments(), "error", I18n.t("JsonSchemaLint.meta", error.message()), "meta"));
            }
        }
        Set<List<Object>> used = new HashSet<>();
        for (SchemaStructure.Ref ref : structure.refs()) {
            List<Object> target = structure.target(ref.value());
            if (SchemaStructure.missing(target)) {
                findings.add(new Finding(ref.path(), "error", I18n.t("JsonSchemaLint.missing-ref", ref.value()), "ref"));
            } else if (target != null) {
                used.add(target);
            } else if (baseDir != null) {
                Path file = localFile(baseDir, ref.value());
                if (file != null && !Files.isRegularFile(file)) {
                    findings.add(new Finding(ref.path(), "warning", I18n.t("JsonSchemaLint.missing-file", ref.value()), "ref"));
                }
            }
        }
        int draft = structure.draft();
        for (var definition : structure.definitions().entrySet()) {
            if (!used.contains(definition.getValue()) && used.stream().noneMatch(u -> startsWith(u, definition.getValue()))) {
                findings.add(new Finding(definition.getValue(), "info",
                        I18n.t("JsonSchemaLint.unused-definition", definition.getKey()), "unused"));
            }
        }
        for (List<Object> path : structure.schemas()) {
            JsonElement schema = structure.at(path);
            if (schema != null && schema.isJsonObject()) {
                checkSchema(path, schema.getAsJsonObject(), draft, findings);
            }
        }
        return findings;
    }

    private static boolean startsWith(List<Object> path, List<Object> prefix) {
        return path.size() >= prefix.size() && path.subList(0, prefix.size()).equals(prefix);
    }

    private static void checkSchema(List<Object> path, JsonObject schema, int draft, List<Finding> findings) {
        // required names without a property
        if (schema.has("required") && schema.get("required").isJsonArray() && schema.has("properties")
                && schema.get("properties").isJsonObject() && !schema.has("patternProperties")
                && !(schema.has("additionalProperties") && !isFalse(schema.get("additionalProperties")))
                && !schema.has("allOf") && !schema.has("anyOf") && !schema.has("oneOf") && !schema.has("$ref")) {
            JsonObject properties = schema.getAsJsonObject("properties");
            JsonArray required = schema.getAsJsonArray("required");
            for (int i = 0; i < required.size(); i++) {
                JsonElement name = required.get(i);
                if (name.isJsonPrimitive() && !properties.has(name.getAsString())) {
                    findings.add(new Finding(child(path, "required", i), "warning",
                            I18n.t("JsonSchemaLint.required-without-property", name.getAsString()), "required"));
                }
            }
        }
        // patterns
        for (String key : List.of("pattern")) {
            if (schema.has(key) && schema.get(key).isJsonPrimitive()) {
                String problem = regexProblem(schema.get(key).getAsString());
                if (problem != null) {
                    findings.add(new Finding(child(path, key), "warning", I18n.t("JsonSchemaLint.pattern", problem), "pattern"));
                }
            }
        }
        if (schema.has("patternProperties") && schema.get("patternProperties").isJsonObject()) {
            for (String regex : schema.getAsJsonObject("patternProperties").keySet()) {
                String problem = regexProblem(regex);
                if (problem != null) {
                    findings.add(new Finding(child(path, "patternProperties", regex), "warning",
                            I18n.t("JsonSchemaLint.pattern", problem), "pattern"));
                }
            }
        }
        // contradicting limits
        for (String[] pair : LIMITS) {
            BigDecimal min = number(schema, pair[0]);
            BigDecimal max = number(schema, pair[1]);
            if (min != null && max != null && min.compareTo(max) > 0) {
                findings.add(new Finding(child(path, pair[0]), "warning",
                        I18n.t("JsonSchemaLint.limits", pair[0], min.toPlainString(), pair[1], max.toPlainString()), "limits"));
            }
        }
        // default, const, examples against the schema's own constraints
        SchemaView view = viewOf(schema);
        for (String key : List.of("default", "const")) {
            if (schema.has(key) && !(key.equals("const") && schema.has("enum"))) {
                String problem = ownProblem(view, schema, schema.get(key), key.equals("const"));
                if (problem != null) {
                    findings.add(new Finding(child(path, key), "warning", I18n.t("JsonSchemaLint.own-value", key, problem), "value"));
                }
            }
        }
        if (schema.has("examples") && schema.get("examples").isJsonArray()) {
            JsonArray examples = schema.getAsJsonArray("examples");
            for (int i = 0; i < examples.size(); i++) {
                String problem = ownProblem(view, schema, examples.get(i), false);
                if (problem != null) {
                    findings.add(new Finding(child(path, "examples", i), "warning",
                            I18n.t("JsonSchemaLint.own-value", "examples", problem), "value"));
                }
            }
        }
        // keywords of another draft, unknown keywords
        for (String key : schema.keySet()) {
            var keyword = JsonSchemaKeywords.keyword(key);
            if (keyword.isEmpty()) {
                if (!key.startsWith("x-") && !key.startsWith("$") && !key.startsWith("_")) {
                    findings.add(new Finding(child(path, key), "info", I18n.t("JsonSchemaLint.unknown-keyword", key), "unknown"));
                }
                continue;
            }
            if (!keyword.get().in(draft)) {
                findings.add(new Finding(child(path, key), "info",
                        I18n.t("JsonSchemaLint.other-draft", key, draftName(draft)), "draft"));
            } else if (key.equals("definitions") && draft != 7 && path.isEmpty()) {
                findings.add(new Finding(child(path, key), "info", I18n.t("JsonSchemaLint.definitions"), "draft"));
            } else if (key.equals("items") && draft == 2020 && schema.get(key).isJsonArray()) {
                findings.add(new Finding(child(path, key), "warning", I18n.t("JsonSchemaLint.items-array"), "draft"));
            }
        }
    }

    private static String draftName(int draft) {
        return draft == 7 ? "draft-07" : draft == 2019 ? "2019-09" : "2020-12";
    }

    private static boolean isFalse(JsonElement value) {
        return value.isJsonPrimitive() && value.getAsJsonPrimitive().isBoolean() && !value.getAsBoolean();
    }

    /** The constraints of the schema itself (not of its references) as a view. */
    private static SchemaView viewOf(JsonObject schema) {
        try {
            return new JsonSchemaResolver(JsonSchemaDocument.of(schema.toString(), java.net.URI.create("mem:/own.json")))
                    .at(List.of(), null);
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static String ownProblem(SchemaView view, JsonObject schema, JsonElement value, boolean isConst) {
        if (schema.has("$ref") || view == null) {
            return null;
        }
        if (!isConst && schema.has("const") && !schema.get("const").equals(value)) {
            return I18n.t("JsonSchemaLint.not-const");
        }
        try {
            return JsonValueCheck.problem(view, value);
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static String regexProblem(String regex) {
        try {
            Pattern.compile(regex);
            return null;
        } catch (PatternSyntaxException e) {
            return e.getDescription() + " (" + e.getIndex() + ")";
        }
    }

    private static BigDecimal number(JsonObject schema, String key) {
        JsonElement value = schema.get(key);
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()) {
            return null;
        }
        try {
            return new BigDecimal(value.getAsString());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static List<Object> child(List<Object> path, Object... segments) {
        List<Object> child = new ArrayList<>(path);
        child.addAll(List.of(segments));
        return child;
    }

    /** @return the local file a relative {@code $ref} names (fragment removed), or {@code null} */
    public static Path localFile(Path baseDir, String ref) {
        if (ref == null || ref.startsWith("#") || ref.matches("(?i)[a-z][a-z0-9+.-]*:.*")) {
            return null;
        }
        String file = ref.contains("#") ? ref.substring(0, ref.indexOf('#')) : ref;
        if (file.isEmpty()) {
            return null;
        }
        try {
            return baseDir.resolve(file).normalize();
        } catch (RuntimeException e) {
            return null;
        }
    }
}
