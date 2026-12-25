package com.easyflow.planner;

import java.io.Serializable;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * A single step in a generated flow plan. Describes what the step does,
 * which tool (if any) it uses, and what action to transition to next.
 */
public class PlanStep implements Serializable {

    private static final long serialVersionUID = 1L;

    private String id;
    private String name;
    private String description;
    private String nodeType; // e.g. "AgentNode", "ToolExecutorNode", "ApprovalGateNode"
    private String toolName; // optional — which registered tool to invoke
    private String nextAction = "default";
    private Map<String, Object> config = new LinkedHashMap<>();

    public PlanStep() {
    }

    public PlanStep(String id, String name, String description, String nodeType) {
        this.id = id;
        this.name = name;
        this.description = description;
        this.nodeType = nodeType;
    }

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

    public String getNodeType() {
        return nodeType;
    }

    public void setNodeType(String nodeType) {
        this.nodeType = nodeType;
    }

    public String getToolName() {
        return toolName;
    }

    public void setToolName(String toolName) {
        this.toolName = toolName;
    }

    public String getNextAction() {
        return nextAction;
    }

    public void setNextAction(String nextAction) {
        this.nextAction = nextAction;
    }

    public Map<String, Object> getConfig() {
        return config;
    }

    public void setConfig(Map<String, Object> config) {
        this.config = config;
    }

    public void addConfig(String key, Object value) {
        this.config.put(key, value);
    }
}
