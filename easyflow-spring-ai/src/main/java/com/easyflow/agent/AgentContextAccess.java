package com.easyflow.agent;

import com.easyflow.core.FlowContext;
import com.easyflow.core.FlowContextKey;
import com.easyflow.core.FlowContextKeys;

/**
 * Strongly-typed access to the {@link AgentContext} stored on a
 * {@link FlowContext}. Prefer these helpers over addressing the
 * {@code "agentContext"} attribute by name directly.
 *
 * <pre>
 *   FlowContext&lt;?&gt; shared = new FlowContext&lt;&gt;(null);
 *   AgentContextAccess.set(shared, new AgentContext());
 *   AgentContext ctx = AgentContextAccess.get(shared);
 * </pre>
 */
public final class AgentContextAccess {

    /**
     * Typed key for the agent context attribute slot. The underlying
     * attribute name is {@link FlowContextKeys#AGENT_CONTEXT_NAME} so this
     * key is interchangeable with string-based access.
     */
    public static final FlowContextKey<AgentContext> KEY =
            FlowContextKey.of(FlowContextKeys.AGENT_CONTEXT_NAME);

    private AgentContextAccess() {
    }

    /**
     * Read the {@link AgentContext} from the shared flow context.
     * Returns {@code null} if none is set.
     */
    public static AgentContext get(FlowContext<?> shared) {
        return shared.get(KEY);
    }

    /**
     * Store an {@link AgentContext} on the shared flow context.
     */
    public static void set(FlowContext<?> shared, AgentContext context) {
        shared.put(KEY, context);
    }

    /**
     * Returns {@code true} if an {@link AgentContext} is present on the
     * shared flow context.
     */
    public static boolean isPresent(FlowContext<?> shared) {
        return shared.has(KEY);
    }
}
