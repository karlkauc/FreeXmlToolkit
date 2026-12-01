package org.fxt.freexmltoolkit.service.jsonschema;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.google.gson.JsonParser;

/** {@link SchemaStructure}: roles of the values of a schema document, references, instance paths. */
public class SchemaStructureTest {

    public static final String SCHEMA = """
            {
              "$schema": "https://json-schema.org/draft/2020-12/schema",
              "$id": "https://example.org/order.schema.json",
              "title": "Order",
              "type": "object",
              "required": ["id", "items", "missing"],
              "properties": {
                "id": { "type": "string", "pattern": "^O-[0-9]+$", "description": "Order number" },
                "items": { "type": "array", "items": { "$ref": "#/$defs/item" }, "minItems": 1 },
                "status": { "enum": ["new", "paid"], "default": "open" },
                "customer": { "$ref": "#/$defs/nowhere" }
              },
              "$defs": {
                "item": { "type": "object", "properties": { "price": { "type": "numbr", "minimum": 0 } } },
                "unused": { "type": "string", "minLength": 5, "maxLength": 2, "pattern": "([a-z" },
                "anchored": { "$anchor": "here", "anyOf": [{ "type": "string" }, { "type": "null" }] }
              }
            }
            """;

    @Test
    void rolesOfTheValues() {
        SchemaStructure s = SchemaStructure.of(JsonParser.parseString(SCHEMA));
        assertEquals(2020, s.draft());
        var property = s.classify(List.of("properties", "id"));
        assertEquals(SchemaStructure.Role.SCHEMA, property.role());
        assertEquals("property", property.via());
        assertEquals("id", property.name());
        var keyword = s.classify(List.of("properties", "id", "pattern"));
        assertEquals(SchemaStructure.Role.KEYWORD, keyword.role());
        assertEquals("pattern", keyword.keyword());
        assertEquals(List.of("properties", "id"), keyword.schema());
        var required = s.classify(List.of("required", 2));
        assertEquals(SchemaStructure.Role.VALUE, required.role());
        assertEquals(List.of(), required.schema());
        assertEquals("definition", s.classify(List.of("$defs", "item")).via());
        assertEquals("items", s.classify(List.of("properties", "items", "items")).via());
        assertEquals("anyOf", s.classify(List.of("$defs", "anchored", "anyOf", 1)).via());
        assertEquals(SchemaStructure.Role.VALUE, s.classify(List.of("properties", "status", "enum", 0)).role(),
                "enum values are data, not schemas");
    }

    @Test
    void referencesDefinitionsAndInstancePaths() {
        SchemaStructure s = SchemaStructure.of(JsonParser.parseString(SCHEMA));
        assertEquals(List.of("$defs", "item"), s.target("#/$defs/item"));
        assertEquals(List.of("$defs", "item"), s.target("https://example.org/order.schema.json#/$defs/item"));
        assertTrue(SchemaStructure.missing(s.target("#/$defs/nowhere")));
        assertEquals(List.of("$defs", "anchored"), s.target("#here"));
        assertNull(s.target("other.json#/x"), "another document");
        assertEquals(1, s.refsTo(List.of("$defs", "item")).size());
        assertEquals(List.of("item", "unused", "anchored"), List.copyOf(new java.util.LinkedHashMap<>(s.definitions()).keySet())
                .stream().sorted(java.util.Comparator.comparing(SCHEMA::indexOf)).toList());
        assertEquals(List.of("id"), s.instancePath(List.of("properties", "id")));
        assertEquals(List.of("items", 0), s.instancePath(List.of("properties", "items", "items")));
        assertEquals(List.of("items", 0, "price"), s.instancePath(List.of("$defs", "item", "properties", "price")),
                "a definition through its reference");
        assertNull(s.instancePath(List.of("$defs", "unused")));
        assertEquals("/$defs/item", SchemaStructure.pointer(List.of("$defs", "item")));
    }
}
