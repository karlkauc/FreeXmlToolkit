package org.fxt.freexmltoolkit.service.jsonschema;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;

import org.junit.jupiter.api.Test;

/** {@link JsonSchemaLint}: the meta-schema (offline) and the checks it does not do. */
class JsonSchemaLintTest {

    private static List<String> codes(String schema) {
        return JsonSchemaLint.check(schema, null).stream()
                .map(f -> f.code() + "@" + SchemaStructure.pointer(f.path())).toList();
    }

    @Test
    void findsWhatIsWrongWithASchema() {
        List<String> codes = codes(SchemaStructureTest.SCHEMA);
        assertTrue(codes.contains("meta@/$defs/item/properties/price/type"), codes.toString());
        assertEquals(1, codes.stream().filter(c -> c.equals("meta@/$defs/item/properties/price/type")).count(),
                "one meta finding per place: " + codes);
        assertTrue(codes.contains("ref@/properties/customer/$ref"), codes.toString());
        assertTrue(codes.contains("required@/required/2"), codes.toString());
        assertTrue(codes.contains("value@/properties/status/default"), codes.toString());
        assertTrue(codes.contains("unused@/$defs/unused"), codes.toString());
        assertTrue(codes.contains("limits@/$defs/unused/minLength"), codes.toString());
        assertTrue(codes.contains("pattern@/$defs/unused/pattern"), codes.toString());
        assertFalse(codes.contains("unused@/$defs/item"), codes.toString());
    }

    @Test
    void keywordsOfAnotherDraftAndUnknownKeywords() {
        List<String> codes = codes("""
                {
                  "$schema": "https://json-schema.org/draft/2020-12/schema",
                  "type": "array",
                  "items": [{ "type": "string" }],
                  "descripton": "typo",
                  "definitions": { "a": { "type": "string" } }
                }
                """);
        assertTrue(codes.contains("draft@/items"), codes.toString());
        assertTrue(codes.contains("unknown@/descripton"), codes.toString());
        assertTrue(codes.contains("draft@/definitions"), codes.toString());
        List<String> seven = codes("""
                { "$schema": "http://json-schema.org/draft-07/schema#", "$defs": {}, "type": "object" }
                """);
        assertTrue(seven.contains("draft@/$defs"), seven.toString());
        assertTrue(codes("""
                { "$schema": "https://json-schema.org/draft/2020-12/schema", "type": "string" }
                """).isEmpty(), "a valid schema has no findings");
    }
}
