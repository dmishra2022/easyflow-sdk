package com.easyflow.guardrail;

import com.easyflow.core.FlowContext;

/**
 * Policy check that can inspect and optionally rewrite or block content
 * flowing through a flow — typically LLM prompts, LLM responses, or tool
 * arguments / results.
 *
 * <p>Guardrails are chained via {@link GuardrailChain} in a configurable
 * order. Each guardrail receives the current {@link FlowContext} so it
 * can look up tenant policies, actor scopes, or budget flags before
 * deciding.</p>
 */
@FunctionalInterface
public interface Guardrail {

    /** Stage at which a guardrail is applied. */
    enum Stage { PROMPT, RESPONSE, TOOL_ARGS, TOOL_RESULT }

    GuardrailDecision check(Stage stage, String content, FlowContext<?> shared);

    /** Human-readable name used in audit events. */
    default String name() {
        return getClass().getSimpleName();
    }
}
