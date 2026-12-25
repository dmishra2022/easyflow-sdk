package com.easyflow.agent.hook;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Decision returned by {@link AgentHook#beforeToolCall(ToolCallContext)}.
 * Encoded as an immutable value so a composite {@link AgentHooks} can
 * inspect each hook's answer and merge them in a predictable way.
 *
 * <p>Actions:</p>
 * <ul>
 *   <li>{@link Action#PROCEED} — run the tool as normal (default).</li>
 *   <li>{@link Action#DENY} — skip this tool call; the response sent back
 *       to the model carries the supplied {@code reason}.</li>
 *   <li>{@link Action#REPLACE_ARGUMENTS} — substitute a new argument map
 *       for the parsed one and then proceed.</li>
 *   <li>{@link Action#SHORT_CIRCUIT} — don't invoke the tool; return the
 *       supplied {@code result} string to the model as the tool
 *       response.</li>
 *   <li>{@link Action#REQUIRE_APPROVAL} — force the call to be treated as
 *       requiring an {@link com.easyflow.autonomy.AutonomyPolicy#actWithApproval
 *       approval} even if the current policy would otherwise allow it.</li>
 * </ul>
 */
public final class ToolCallDecision {

    public enum Action { PROCEED, DENY, REPLACE_ARGUMENTS, SHORT_CIRCUIT, REQUIRE_APPROVAL }

    private static final ToolCallDecision PROCEED = new ToolCallDecision(
            Action.PROCEED, null, Collections.emptyMap(), null);
    private static final ToolCallDecision REQUIRE_APPROVAL = new ToolCallDecision(
            Action.REQUIRE_APPROVAL, null, Collections.emptyMap(), null);

    private final Action action;
    private final String reason;
    private final Map<String, Object> newArguments;
    private final String shortCircuitResult;

    private ToolCallDecision(Action action, String reason,
                             Map<String, Object> newArguments,
                             String shortCircuitResult) {
        this.action = action;
        this.reason = reason;
        this.newArguments = newArguments != null
                ? Collections.unmodifiableMap(new LinkedHashMap<>(newArguments))
                : Collections.emptyMap();
        this.shortCircuitResult = shortCircuitResult;
    }

    public static ToolCallDecision proceed() { return PROCEED; }

    public static ToolCallDecision deny(String reason) {
        return new ToolCallDecision(Action.DENY,
                reason != null ? reason : "denied by hook",
                Collections.emptyMap(), null);
    }

    public static ToolCallDecision replaceArguments(Map<String, Object> newArguments) {
        if (newArguments == null) {
            throw new IllegalArgumentException("newArguments must not be null");
        }
        return new ToolCallDecision(Action.REPLACE_ARGUMENTS, null, newArguments, null);
    }

    public static ToolCallDecision shortCircuit(String result) {
        return new ToolCallDecision(Action.SHORT_CIRCUIT, null,
                Collections.emptyMap(), result != null ? result : "");
    }

    public static ToolCallDecision requireApproval() { return REQUIRE_APPROVAL; }

    public Action action() { return action; }
    public String reason() { return reason; }
    public Map<String, Object> newArguments() { return newArguments; }
    public String shortCircuitResult() { return shortCircuitResult; }
}
