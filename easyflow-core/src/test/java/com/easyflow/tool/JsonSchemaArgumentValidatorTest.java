package com.easyflow.tool;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class JsonSchemaArgumentValidatorTest {

    @Test
    void acceptsValidPayload() {
        String schema = """
                {"type":"object",
                 "required":["name","age"],
                 "properties":{
                    "name":{"type":"string"},
                    "age":{"type":"integer"},
                    "active":{"type":"boolean"}
                 }}
                """;
        JsonSchemaArgumentValidator.validate(schema,
                Map.of("name", "Alice", "age", 30, "active", true));
    }

    @Test
    void rejectsMissingRequired() {
        String schema = "{\"type\":\"object\",\"required\":[\"name\"]}";
        assertThrows(IllegalArgumentException.class, () ->
                JsonSchemaArgumentValidator.validate(schema, Map.of()));
    }

    @Test
    void rejectsWrongType() {
        String schema = "{\"type\":\"object\",\"properties\":{\"n\":{\"type\":\"integer\"}}}";
        assertThrows(IllegalArgumentException.class, () ->
                JsonSchemaArgumentValidator.validate(schema, Map.of("n", "forty")));
    }

    @Test
    void acceptsArrayAndObject() {
        String schema = """
                {"type":"object","properties":{
                   "items":{"type":"array"},
                   "config":{"type":"object"}}}
                """;
        JsonSchemaArgumentValidator.validate(schema,
                Map.of("items", List.of(1, 2), "config", Map.of("k", "v")));
    }

    @Test
    void nullAndBlankSchemaAccepted() {
        JsonSchemaArgumentValidator.validate(null, Map.of("a", 1));
        JsonSchemaArgumentValidator.validate("   ", Map.of("a", 1));
    }
}
