package com.easyflow.serialization;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Serializable definition of an EasyFlow flow graph. Can be serialized to
 * JSON/YAML and used to reconstruct flows at runtime.
 *
 * <p>Example JSON:</p>
 * <pre>
 * {
 *   "id": "react-agent",
 *   "name": "ReAct Agent",
 *   "nodes": [
 *     {"id": "n1", "name": "think", "type": "AgentNode"},
 *     {"id": "n2", "name": "act", "type": "ToolExecutorNode"}
 *   ],
 *   "edges": [
 *     {"from": "n1", "to": "n2", "action": "call_tool"},
 *     {"from": "n2", "to": "n1", "action": "return_to_agent"}
 *   ]
 * }
 * </pre>
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public class FlowDefinition implements Serializable {

    private static final long serialVersionUID = 1L;

    private String id;
    private String name;
    private String description;
    private List<NodeDefinition> nodes = new ArrayList<>();
    private List<EdgeDefinition> edges = new ArrayList<>();
    private Map<String, Object> metadata = new LinkedHashMap<>();

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public List<NodeDefinition> getNodes() {
        return nodes;
    }

    public void setNodes(List<NodeDefinition> nodes) {
        this.nodes = nodes;
    }

    public List<EdgeDefinition> getEdges() {
        return edges;
    }

    public void setEdges(List<EdgeDefinition> edges) {
        this.edges = edges;
    }

    public Map<String, Object> getMetadata() {
        return metadata;
    }

    public void setMetadata(Map<String, Object> metadata) {
        this.metadata = metadata;
    }

    public void addNode(NodeDefinition node) {
        this.nodes.add(node);
    }

    public void addEdge(EdgeDefinition edge) {
        this.edges.add(edge);
    }
}

