package org.fxt.freexmltoolkit.service.jsonschema;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;

import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;

import org.junit.jupiter.api.Test;

/** {@link JsonValueCheck}: one scalar against what the schema says about its place. */
class JsonValueCheckTest {

    private static SchemaView view(String schema, Object... path) {
        return new JsonSchemaResolver(JsonSchemaDocument.of(schema, java.net.URI.create("file:///s.json"))).at(List.of(path), null);
    }

    private static final String SCHEMA = """
            {"type": "object", "properties": {
              "age": {"type": "integer", "minimum": 0, "exclusiveMaximum": 150, "multipleOf": 1},
              "price": {"type": "number", "multipleOf": 0.05},
              "code": {"type": "string", "minLength": 2, "maxLength": 3, "pattern": "^[A-Z]+$"},
              "size": {"enum": ["S", "M", 1]},
              "kind": {"const": "fixed"},
              "any": {}}}
            """;

    @Test
    void fittingValuesHaveNoProblem() {
        assertNull(JsonValueCheck.problem(view(SCHEMA, "age"), new JsonPrimitive(30)));
        assertNull(JsonValueCheck.problem(view(SCHEMA, "price"), new JsonPrimitive(new java.math.BigDecimal("1.15"))));
        assertNull(JsonValueCheck.problem(view(SCHEMA, "code"), new JsonPrimitive("AB")));
        assertNull(JsonValueCheck.problem(view(SCHEMA, "size"), new JsonPrimitive(1.0)), "1 and 1.0 are the same number");
        assertNull(JsonValueCheck.problem(view(SCHEMA, "any"), JsonNull.INSTANCE));
        assertNull(JsonValueCheck.problem(SchemaView.UNKNOWN, new JsonPrimitive("x")));
    }

    @Test
    void typesAllowedValuesAndLimits() {
        assertTrue(JsonValueCheck.problem(view(SCHEMA, "age"), new JsonPrimitive("30")).contains("integer"));
        assertTrue(JsonValueCheck.problem(view(SCHEMA, "age"), new JsonPrimitive(1.5)).contains("integer"));
        assertTrue(JsonValueCheck.problem(view(SCHEMA, "age"), new JsonPrimitive(-1)).contains("at least 0"));
        assertTrue(JsonValueCheck.problem(view(SCHEMA, "age"), new JsonPrimitive(150)).contains("less than 150"));
        assertTrue(JsonValueCheck.problem(view(SCHEMA, "price"), new JsonPrimitive(new java.math.BigDecimal("1.12")))
                .contains("multiple of 0.05"));
        assertTrue(JsonValueCheck.problem(view(SCHEMA, "code"), new JsonPrimitive("A")).contains("at least 2"));
        assertTrue(JsonValueCheck.problem(view(SCHEMA, "code"), new JsonPrimitive("ABCD")).contains("at most 3"));
        assertTrue(JsonValueCheck.problem(view(SCHEMA, "code"), new JsonPrimitive("ab")).contains("pattern"));
        JsonElement l = JsonParser.parseString("\"L\"");
        assertTrue(JsonValueCheck.problem(view(SCHEMA, "size"), l).contains("\"S\", \"M\", 1"));
        assertTrue(JsonValueCheck.problem(view(SCHEMA, "kind"), new JsonPrimitive("other")).contains("\"fixed\""));
    }
}
