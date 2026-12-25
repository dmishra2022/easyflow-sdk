package com.easyflow.planner;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * A complete flow plan: a goal plus the ordered steps and edges that make
 * up the execution graph. Produced by {@link Planner} and consumed by the
 * flow builder to create an executable {@link com.easyflow.core.Flow}.
 */
public class FlowPlan implements Serializable {

    private static final long serialVersionUID = 1L;

    private String id;
    private String goal;
    private String description;
    private List<PlanStep> steps = new ArrayList<>();
    private List<PlanEdge> edges = new ArrayList<>();
    private Map<String, Object> metadata = new LinkedHashMap<>();

    public FlowPlan() {
    }

    public FlowPlan(String id, String goal) {
        this.id = id;
        this.goal = goal;
    }

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getGoal() {
        return goal;
    }

    public void setGoal(String goal) {
        this.goal = goal;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public List<PlanStep> getSteps() {
        return steps;
    }

    public void setSteps(List<PlanStep> steps) {
        this.steps = steps;
    }

    public void addStep(PlanStep step) {
        this.steps.add(step);
    }

    public List<PlanEdge> getEdges() {
        return edges;
    }

    public void setEdges(List<PlanEdge> edges) {
        this.edges = edges;
    }

    public void addEdge(PlanEdge edge) {
        this.edges.add(edge);
    }

    public Map<String, Object> getMetadata() {
        return metadata;
    }

    public void setMetadata(Map<String, Object> metadata) {
        this.metadata = metadata;
    }
}

/**
 * A directed edge between two steps in a flow plan.
 */
class PlanEdge implements Serializable {

    private static final long serialVersionUID = 1L;

    private String from;
    private String to;
    private String action = "default";

    public PlanEdge() {
    }

    public PlanEdge(String from, String to, String action) {
        this.from = from;
        this.to = to;
        this.action = action;
    }

    public String getFrom() {
        return from;
    }

    public void setFrom(String from) {
        this.from = from;
    }

    public String getTo() {
        return to;
    }

    public void setTo(String to) {
        this.to = to;
    }

    public String getAction() {
        return action;
    }

    public void setAction(String action) {
        this.action = action;
    }
}
