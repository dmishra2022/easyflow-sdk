package com.easyflow.planner;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * Options for {@link Planner#planDefinition(String, PlannerOptions)} and
 * {@link Planner#refineDefinition(com.easyflow.serialization.FlowDefinition, String, PlannerOptions)}.
 *
 * <ul>
 *   <li>{@link #nodeTypes()} — node types the model may use, keyed by
 *       type name with a one-line description. Advertised in the planning
 *       prompt. Defaults to the three primitives the planner has always
 *       understood ({@code AgentNode}, {@code ToolExecutorNode},
 *       {@code ApprovalGateNode}).</li>
 *   <li>{@link #nodeTypeMapping()} — rename planner node types to the
 *       caller's registry types (for example {@code AgentNode → AgentHarness})
 *       when building the {@link com.easyflow.serialization.FlowDefinition}.
 *       Unmapped types pass through unchanged.</li>
 *   <li>{@link #explanationListener()} — receives explanation text as it
 *       is produced, so a UI can render it before the definition is
 *       complete. When the chat client supports streaming, the listener
 *       receives raw token chunks.</li>
 *   <li>{@link #strict()} — when {@code true}, a missing model, a failed
 *       model call or an answer without steps raises
 *       {@link PlanningException} instead of returning the built-in
 *       template plan. Defaults to {@code false}.</li>
 * </ul>
 */
public final class PlannerOptions {

    private final Map<String, String> nodeTypes;
    private final Map<String, String> nodeTypeMapping;
    private final Consumer<String> explanationListener;
    private final boolean strict;

    private PlannerOptions(Builder b) {
        this.nodeTypes = Map.copyOf(b.nodeTypes);
        this.nodeTypeMapping = Map.copyOf(b.nodeTypeMapping);
        this.explanationListener = b.explanationListener != null ? b.explanationListener : s -> { };
        this.strict = b.strict;
    }

    public static PlannerOptions defaults() { return builder().build(); }

    public static Builder builder() { return new Builder(); }

    public Map<String, String> nodeTypes()          { return nodeTypes; }
    public Map<String, String> nodeTypeMapping()    { return nodeTypeMapping; }
    public Consumer<String> explanationListener()   { return explanationListener; }
    public boolean strict()                         { return strict; }

    /** The registry type for a type name the model writes. */
    public String mapType(String plannerType) {
        return nodeTypeMapping.getOrDefault(plannerType, plannerType);
    }

    /** The type name the model writes for a registry type. */
    public String unmapType(String registryType) {
        for (Map.Entry<String, String> e : nodeTypeMapping.entrySet()) {
            if (e.getValue().equals(registryType)) return e.getKey();
        }
        return registryType;
    }

    public static final class Builder {
        private final Map<String, String> nodeTypes = new LinkedHashMap<>();
        private final Map<String, String> nodeTypeMapping = new LinkedHashMap<>();
        private Consumer<String> explanationListener;
        private boolean strict;

        private Builder() {
            nodeTypes.put("AgentNode", "an LLM reasoning step that may call tools");
            nodeTypes.put("ToolExecutorNode", "a direct call to one registered tool");
            nodeTypes.put("ApprovalGateNode", "pauses until a human approves or rejects");
        }

        /** Replace the advertised node types. */
        public Builder nodeTypes(Map<String, String> types) {
            Objects.requireNonNull(types, "types");
            nodeTypes.clear();
            nodeTypes.putAll(types);
            return this;
        }

        public Builder mapType(String plannerType, String registryType) {
            nodeTypeMapping.put(plannerType, registryType);
            return this;
        }

        public Builder explanationListener(Consumer<String> listener) {
            this.explanationListener = listener;
            return this;
        }

        public Builder strict(boolean strict) {
            this.strict = strict;
            return this;
        }

        public PlannerOptions build() { return new PlannerOptions(this); }
    }
}
