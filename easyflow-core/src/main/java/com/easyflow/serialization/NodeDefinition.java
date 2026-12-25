package com.easyflow.serialization;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.io.Serializable;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Serializable definition of a single node inside a {@link FlowDefinition}.
 *
 * <p>Fields are plain data so the shape round-trips cleanly through
 * JSON / YAML; {@link FlowLoader} resolves {@link #type} against a
 * {@link NodeRegistry} to instantiate the matching {@code Node}.</p>
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public class NodeDefinition implements Serializable {

    private static final long serialVersionUID = 1L;

    private String id;
    private String name;
    private String type;
    private Map<String, Object> config = new LinkedHashMap<>();

    public NodeDefinition() {}

    public NodeDefinition(String id, String name, String type) {
        this.id = id;
        this.name = name;
        this.type = type;
    }

    public String getId()                   { return id; }
    public void setId(String id)            { this.id = id; }

    public String getName()                 { return name; }
    public void setName(String name)        { this.name = name; }

    public String getType()                 { return type; }
    public void setType(String type)        { this.type = type; }

    public Map<String, Object> getConfig()  { return config; }
    public void setConfig(Map<String, Object> config) { this.config = config; }
}
