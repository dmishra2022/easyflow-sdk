package com.easyflow.core;

import java.util.List;

/**
 * Well-known typed keys for commonly-stored {@link FlowContext} attributes.
 *
 * <p>These constants replace magic strings with typed handles. User code
 * should prefer referencing these keys over calling
 * {@link FlowContext#getAttribute(String)} with raw strings.</p>
 *
 * <p>Several of these keys ({@link #TENANT_ID}, {@link #ACTOR_ID},
 * {@link #CORRELATION_ID}, {@link #LOCALE}) are consulted by the runtime
 * and, when present, are automatically mirrored into:</p>
 * <ul>
 *   <li>OpenTelemetry span attributes on every node span,</li>
 *   <li>Micrometer tags on {@code easyflow.node.*} metrics, and</li>
 *   <li>Every {@link com.easyflow.audit.AuditEvent} emitted by the SDK.</li>
 * </ul>
 *
 * <p>The {@link #AGENT_CONTEXT} slot keeps its historical string name for
 * backwards compatibility with code that reaches for the raw attribute.</p>
 */
public final class FlowContextKeys {

    /* ---- Legacy / cross-module ------------------------------------- */

    /**
     * Attribute name used to store an {@code AgentContext} on a
     * {@link FlowContext}. Kept as a string constant so callers in modules
     * that do not depend on {@code com.easyflow.agent} can still address
     * the slot by name.
     */
    public static final String AGENT_CONTEXT_NAME = "agentContext";

    /**
     * Untyped key for the agent context slot. Prefer
     * {@code AgentContextAccess.KEY} from the agent module for a typed key.
     */
    public static final FlowContextKey<Object> AGENT_CONTEXT =
            FlowContextKey.of(AGENT_CONTEXT_NAME);

    /* ---- Run / correlation ----------------------------------------- */

    /**
     * Unique identifier for the current flow run. Automatically populated
     * by {@code Flow#run} when not already set by the caller so audit
     * events, metrics and spans can be joined to a single run.
     */
    public static final FlowContextKey<String> FLOW_ID =
            FlowContextKey.of("easyflow.flowId");

    /* ---- Identity / multi-tenancy ---------------------------------- */

    /**
     * Logical tenant the current flow run belongs to. Used as a tag on
     * metrics and audit events so a single deployment can safely host
     * many customers or business units.
     */
    public static final FlowContextKey<String> TENANT_ID =
            FlowContextKey.of("easyflow.tenantId");

    /**
     * Identity of the end-user (or system account) on whose behalf the
     * flow is executing. Threaded through {@code ToolInvocationContext}
     * and mirrored into audit records.
     */
    public static final FlowContextKey<String> ACTOR_ID =
            FlowContextKey.of("easyflow.actorId");

    /**
     * Scopes / permissions granted to the actor for this flow run. Tools
     * can inspect these via {@code ToolInvocationContext.scopes()} to
     * enforce least privilege.
     */
    public static final FlowContextKey<List<String>> ACTOR_SCOPES =
            FlowContextKey.of("easyflow.actorScopes");

    /**
     * External correlation id, typically propagated from the caller's
     * request ({@code X-Correlation-Id} or {@code traceparent}). Added to
     * every span, metric and audit event so a flow run can be stitched
     * together with upstream and downstream systems.
     */
    public static final FlowContextKey<String> CORRELATION_ID =
            FlowContextKey.of("easyflow.correlationId");

    /**
     * BCP-47 locale for the end-user. Agents and templates can read this
     * to localise responses.
     */
    public static final FlowContextKey<java.util.Locale> LOCALE =
            FlowContextKey.of("easyflow.locale");

    /**
     * Domain-level case / conversation id for cross-run correlation (for
     * example an HR case number or an incident ticket). Mirrored into
     * audit events for easy filtering.
     */
    public static final FlowContextKey<String> CASE_ID =
            FlowContextKey.of("easyflow.caseId");

    /**
     * Opaque session identifier used by the {@code MemoryStore} SPI to
     * scope multi-turn history for the current actor.
     */
    public static final FlowContextKey<String> SESSION_ID =
            FlowContextKey.of("easyflow.sessionId");

    /* ---- Streaming ------------------------------------------------- */

    /**
     * Current {@code StreamHandle<String>} for incremental assistant
     * output, populated by a {@code StreamingAgentNode} so UI layers can
     * subscribe to chunks as the model produces them.
     */
    public static final FlowContextKey<Object> STREAM_HANDLE =
            FlowContextKey.of("easyflow.streamHandle");

    /* ---- Budget / safety ------------------------------------------- */

    /**
     * Per-flow cost budget expressed in whole cents. If present and
     * exceeded (as computed from LLM token usage) the next
     * {@code AgentNode} invocation fails fast with a
     * {@code BudgetExceededException}.
     */
    public static final FlowContextKey<Long> BUDGET_CENTS =
            FlowContextKey.of("easyflow.budgetCents");

    /**
     * Running total of cost consumed by the current flow, in cents. The
     * SDK writes to this slot after each {@code AgentNode} call.
     */
    public static final FlowContextKey<Long> COST_SPENT_CENTS =
            FlowContextKey.of("easyflow.costSpentCents");

    /* ---- Agent-loop counters --------------------------------------- */

    /**
     * How many reasoning turns the current flow has executed. Incremented
     * by {@code AgentNode} at the start of every model call. Compared
     * against {@code AgentNode.getMaxTurns()} to stop runaway loops.
     */
    public static final FlowContextKey<Integer> AGENT_TURNS =
            FlowContextKey.of("easyflow.agentTurns");

    /**
     * Running total of tool invocations in the current flow. Incremented
     * by {@code ToolExecutorNode} on every successful or failed dispatch
     * attempt. Compared against {@code ToolExecutorNode.getMaxToolCalls()}.
     */
    public static final FlowContextKey<Integer> AGENT_TOOL_CALLS =
            FlowContextKey.of("easyflow.agentToolCalls");

    /**
     * Number of consecutive tool errors in the current flow. Reset to
     * {@code 0} on any successful tool call. Compared against
     * {@code ToolExecutorNode.getMaxConsecutiveToolErrors()}.
     */
    public static final FlowContextKey<Integer> AGENT_CONSECUTIVE_TOOL_ERRORS =
            FlowContextKey.of("easyflow.agentConsecutiveToolErrors");

    private FlowContextKeys() {
    }
}
