package com.easyflow.serialization;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.io.Serializable;

/**
 * Serializable definition of a directed edge between two nodes in a
 * {@link FlowDefinition}. The {@link #action} is matched against the
 * action string returned by the source node's {@code post(...)} method
 * when the flow decides which successor to visit.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public class EdgeDefinition implements Serializable {

    private static final long serialVersionUID = 1L;

    private String from;
    private String to;
    private String action = "default";

    public EdgeDefinition() {}

    public EdgeDefinition(String from, String to, String action) {
        this.from = from;
        this.to = to;
        this.action = action != null ? action : "default";
    }

    public String getFrom()                 { return from; }
    public void setFrom(String from)        { this.from = from; }

    public String getTo()                   { return to; }
    public void setTo(String to)            { this.to = to; }

    public String getAction()               { return action; }
    public void setAction(String action)    { this.action = action; }
}
