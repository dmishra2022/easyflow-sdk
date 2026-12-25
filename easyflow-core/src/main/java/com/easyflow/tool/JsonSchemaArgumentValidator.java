package com.easyflow.tool;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.Iterator;
import java.util.Map;

/**
 * Minimal JSON-Schema-shape validator for tool arguments.
 *
 * <p>Supports a deliberately small subset of JSON Schema (draft-07 /
 * 2020-12) that is sufficient for the vast majority of EasyFlow tool
 * argument contracts:</p>
 * <ul>
 *   <li>Top-level {@code "type": "object"} with a {@code "properties"} map.</li>
 *   <li>Primitive {@code "type"} checks on each property: {@code string},
 *       {@code number}, {@code integer}, {@code boolean}, {@code array},
 *       {@code object}.</li>
 *   <li>A {@code "required"} list of property names.</li>
 * </ul>
 *
 * <p>Everything else is intentionally ignored so a partial schema still
 * provides useful validation without pulling in a full JSON-Schema
 * engine. If richer validation is needed, callers can plug in their own
 * {@code ToolExecutorNode.ToolArgumentValidator} backed by a
 * JSON-Schema library.</p>
 */
public final class JsonSchemaArgumentValidator {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private JsonSchemaArgumentValidator() {}

    public static void validate(String schemaJson, Map<String, Object> arguments) {
        if (schemaJson == null || schemaJson.isBlank()) return;
        JsonNode schema;
        try {
            schema = MAPPER.readTree(schemaJson);
        } catch (Exception e) {
            throw new IllegalArgumentException("Invalid JSON Schema: " + e.getMessage(), e);
        }
        JsonNode required = schema.get("required");
        if (required != null && required.isArray()) {
            for (JsonNode r : required) {
                String name = r.asText();
                if (!arguments.containsKey(name)) {
                    throw new IllegalArgumentException("missing required argument '" + name + "'");
                }
            }
        }
        JsonNode properties = schema.get("properties");
        if (properties != null && properties.isObject()) {
            Iterator<Map.Entry<String, JsonNode>> it = properties.fields();
            while (it.hasNext()) {
                Map.Entry<String, JsonNode> e = it.next();
                String name = e.getKey();
                if (!arguments.containsKey(name)) continue;
                JsonNode expected = e.getValue().get("type");
                if (expected == null) continue;
                Object value = arguments.get(name);
                checkType(name, expected.asText(), value);
            }
        }
    }

    private static void checkType(String name, String expectedType, Object value) {
        switch (expectedType) {
            case "string" -> {
                if (value != null && !(value instanceof String)) {
                    throw new IllegalArgumentException("argument '" + name + "' expected string");
                }
            }
            case "number" -> {
                if (value != null && !(value instanceof Number)) {
                    throw new IllegalArgumentException("argument '" + name + "' expected number");
                }
            }
            case "integer" -> {
                if (value != null && !(value instanceof Integer || value instanceof Long
                        || value instanceof Short || value instanceof Byte)) {
                    throw new IllegalArgumentException("argument '" + name + "' expected integer");
                }
            }
            case "boolean" -> {
                if (value != null && !(value instanceof Boolean)) {
                    throw new IllegalArgumentException("argument '" + name + "' expected boolean");
                }
            }
            case "array" -> {
                if (value != null && !(value instanceof java.util.Collection<?>
                        || value.getClass().isArray())) {
                    throw new IllegalArgumentException("argument '" + name + "' expected array");
                }
            }
            case "object" -> {
                if (value != null && !(value instanceof Map<?, ?>)) {
                    throw new IllegalArgumentException("argument '" + name + "' expected object");
                }
            }
            default -> { /* unsupported type -> ignore */ }
        }
    }
}
