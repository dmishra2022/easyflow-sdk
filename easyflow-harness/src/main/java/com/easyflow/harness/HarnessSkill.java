package com.easyflow.harness;

import com.easyflow.core.FlowContext;
import com.easyflow.core.FlowContextKeys;
import com.easyflow.core.Node;
import com.easyflow.core.ScopedContexts;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Wraps an {@link AgentHarness} as a scoped sub-flow, analogous to
 * {@link com.easyflow.skill.SkillFlow} but driven by the harness runtime.
 *
 * <p>The skill runs inside a fresh child {@link FlowContext} built via
 * {@link ScopedContexts#child(FlowContext, java.util.Collection, java.util.Collection, java.util.Collection)}.
 * The child inherits identity and (optionally narrowed) actor scopes; the
 * sub-agent's cost is attributed to the child context and then rolled up
 * onto the parent's {@link FlowContextKeys#COST_SPENT_CENTS} on exit so
 * the parent's budget check still fires.</p>
 */
public final class HarnessSkill extends Node<HarnessSkill.Prep, AgentResult> {

    private final AgentHarness harness;
    private final List<String> scopes;
    private String inputAttribute = "input";

    HarnessSkill(AgentHarness harness, List<String> scopes) {
        super(1, 0);
        this.harness = harness;
        this.scopes = scopes != null ? List.copyOf(scopes) : null;
        setName("harness-skill:" + harness.getName());
    }

    public HarnessSkill inputAttribute(String attribute) {
        this.inputAttribute = attribute != null ? attribute : "input";
        return this;
    }

    public record Prep(String input, FlowContext<?> parent, FlowContext<?> child,
                       long baselineCost, String parentFlowId) {}

    @Override
    public Prep prep(FlowContext<?> shared) {
        Object raw = shared.getAttribute(inputAttribute);
        if (raw == null) {
            throw new IllegalStateException(
                    "HarnessSkill '" + getName() + "' requires attribute '"
                    + inputAttribute + "' on the shared context");
        }
        FlowContext<Object> child = ScopedContexts.child(shared, scopes,
                Collections.emptyList(), Collections.emptyList());
        long baseline = shared.get(FlowContextKeys.COST_SPENT_CENTS, 0L);
        return new Prep(raw.toString(), shared, child, baseline,
                shared.get(FlowContextKeys.FLOW_ID));
    }

    @Override
    public AgentResult exec(Prep prep) {
        AgentRequest request = buildRequest(prep);
        return harness.runOn(request, prep.child(), prep.parentFlowId());
    }

    @Override
    @SuppressWarnings({"unchecked", "rawtypes"})
    public String post(FlowContext<?> shared, Prep prep, AgentResult result) {
        // Roll the child's cost onto the parent so the parent's budget
        // guard still fires on subsequent model calls.
        long childSpent = prep.child().get(FlowContextKeys.COST_SPENT_CENTS, 0L);
        long delta = Math.max(0L, childSpent - prep.baselineCost());
        FlowContext raw = shared;
        if (delta > 0) {
            long parentPrior = shared.get(FlowContextKeys.COST_SPENT_CENTS, 0L);
            raw.put(FlowContextKeys.COST_SPENT_CENTS, parentPrior + delta);
        }
        raw.put(AgentHarness.LAST_RESULT, result);
        return switch (result.stopReason()) {
            case COMPLETED, STOP_CONDITION -> "completed";
            case MAX_TURNS -> "max_turns";
            case NEEDS_APPROVAL -> "needs_approval";
            default -> "blocked";
        };
    }

    private AgentRequest buildRequest(Prep prep) {
        FlowContext<?> parent = prep.parent();
        List<String> parentScopes = parent.get(FlowContextKeys.ACTOR_SCOPES);
        List<String> effective = scopes != null
                ? ScopedContexts.intersectScopes(parentScopes, scopes)
                : (parentScopes != null ? new ArrayList<>(parentScopes) : List.of());
        return AgentRequest.of(prep.input())
                .actor(parent.get(FlowContextKeys.ACTOR_ID), effective)
                .tenant(parent.get(FlowContextKeys.TENANT_ID))
                .correlation(parent.get(FlowContextKeys.CORRELATION_ID))
                .caseId(parent.get(FlowContextKeys.CASE_ID))
                .session(parent.get(FlowContextKeys.SESSION_ID))
                .build();
    }
}
