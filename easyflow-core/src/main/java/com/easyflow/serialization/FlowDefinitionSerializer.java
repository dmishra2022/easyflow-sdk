package com.easyflow.serialization;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;

import java.io.File;
import java.io.IOException;

/**
 * Serializes and deserializes {@link FlowDefinition} to/from JSON.
 *
 * <p>Example usage:</p>
 * <pre>
 *   FlowDefinitionSerializer serializer = new FlowDefinitionSerializer();
 *   String json = serializer.serialize(definition);
 *   FlowDefinition def = serializer.deserialize(json);
 *   serializer.saveToFile(definition, new File("flow.json"));
 * </pre>
 */
public class FlowDefinitionSerializer {

    private final ObjectMapper objectMapper;

    public FlowDefinitionSerializer() {
        this.objectMapper = new ObjectMapper();
        this.objectMapper.enable(SerializationFeature.INDENT_OUTPUT);
    }

    public FlowDefinitionSerializer(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    /**
     * Serialize a flow definition to JSON string.
     */
    public String serialize(FlowDefinition definition) throws IOException {
        return objectMapper.writeValueAsString(definition);
    }

    /**
     * Deserialize a flow definition from JSON string.
     */
    public FlowDefinition deserialize(String json) throws IOException {
        return objectMapper.readValue(json, FlowDefinition.class);
    }

    /**
     * Save a flow definition to a JSON file.
     */
    public void saveToFile(FlowDefinition definition, File file) throws IOException {
        objectMapper.writeValue(file, definition);
    }

    /**
     * Load a flow definition from a JSON file.
     */
    public FlowDefinition loadFromFile(File file) throws IOException {
        return objectMapper.readValue(file, FlowDefinition.class);
    }
}
