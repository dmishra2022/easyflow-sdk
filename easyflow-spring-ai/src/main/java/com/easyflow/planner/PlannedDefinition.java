package com.easyflow.planner;

import com.easyflow.serialization.FlowDefinition;

import java.util.Map;

/**
 * Result of {@link Planner#planDefinition(String, PlannerOptions)}: a
 * serialisable {@link FlowDefinition} (no live nodes), a suggested canvas
 * layout, and the explanation text the model produced alongside the plan.
 *
 * @param definition  flow graph ready to be saved or loaded via {@code FlowLoader}
 * @param layout      {@code {"nodes": {id: {"x": .., "y": ..}}, "viewport": {...}}}
 * @param explanation human-readable reasoning that accompanied the plan
 */
public record PlannedDefinition(FlowDefinition definition,
                                Map<String, Object> layout,
                                String explanation) {}
