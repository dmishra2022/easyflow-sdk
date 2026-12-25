package com.easyflow.tool;

import com.easyflow.core.FlowContext;
import com.easyflow.core.FlowContextKeys;

import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Metadata handed to a tool at invocation time: identity, scopes, tenancy
 * and correlation. Replaces the "just pass in {@code Map<String,Object>}"
 * contract so tools can enforce least privilege without reaching into the
 * {@link FlowContext} themselves.
 *
 * <p>Instances are populated by {@code ToolExecutorNode} from the typed
 * keys declared on {@link FlowContextKeys}
 * ({@link FlowContextKeys#ACTOR_ID}, {@link FlowContextKeys#ACTOR_SCOPES},
 * {@link FlowContextKeys#TENANT_ID}, {@link FlowContextKeys#CORRELATION_ID},
 * {@link FlowContextKeys#CASE_ID}).</p>
 *
 * <p>This type lives in the core module so plain Java tools can accept it
 * without a Spring AI dependency.</p>
 */
public final class ToolInvocationContext {

    private final String actorId;
    private final List<String> scopes;
    private final String tenantId;
    private final String correlationId;
    private final String caseId;

    private ToolInvocationContext(String actorId,
                                  List<String> scopes,
                                  String tenantId,
                                  String correlationId,
                                  String caseId) {
        this.actorId = actorId;
        this.scopes = scopes == null ? List.of() : List.copyOf(scopes);
        this.tenantId = tenantId;
        this.correlationId = correlationId;
        this.caseId = caseId;
    }

    /**
     * Build an invocation context from the typed keys stored on a
     * {@link FlowContext}. Missing values are left as {@code null} / empty.
     */
    public static ToolInvocationContext from(FlowContext<?> shared) {
        Objects.requireNonNull(shared, "shared");
        List<String> scopes = shared.get(FlowContextKeys.ACTOR_SCOPES);
        return new ToolInvocationContext(
                shared.get(FlowContextKeys.ACTOR_ID),
                scopes != null ? scopes : Collections.emptyList(),
                shared.get(FlowContextKeys.TENANT_ID),
                shared.get(FlowContextKeys.CORRELATION_ID),
                shared.get(FlowContextKeys.CASE_ID));
    }

    /**
     * An empty invocation context (no identity, no scopes). Used when a
     * tool is called outside the normal flow pipeline (e.g. tests).
     */
    public static ToolInvocationContext empty() {
        return new ToolInvocationContext(null, List.of(), null, null, null);
    }

    public Optional<String> actorId()       { return Optional.ofNullable(actorId); }
    public List<String> scopes()            { return scopes; }
    public Optional<String> tenantId()      { return Optional.ofNullable(tenantId); }
    public Optional<String> correlationId() { return Optional.ofNullable(correlationId); }
    public Optional<String> caseId()        { return Optional.ofNullable(caseId); }

    /** Returns {@code true} if the actor's scopes include every required scope. */
    public boolean hasScopes(String... required) {
        if (required == null || required.length == 0) return true;
        for (String s : required) {
            if (!scopes.contains(s)) return false;
        }
        return true;
    }

    /**
     * Convenience: throw {@link SecurityException} if any required scope
     * is missing. Intended for use at the top of
     * {@code Tool.execute(args, invocation)}.
     */
    public void requireScopes(String... required) {
        if (!hasScopes(required)) {
            throw new SecurityException("Tool invocation missing required scope(s): "
                    + String.join(", ", required)
                    + "; actor '" + actorId + "' has " + scopes);
        }
    }

    /**
     * Derive a <em>narrower</em> context whose scopes are the intersection
     * of this context's scopes and the supplied list. Used by
     * {@code SkillFlow} to sandbox specialist sub-agents.
     */
    public ToolInvocationContext withScopes(List<String> narrowed) {
        if (narrowed == null) return this;
        List<String> intersection = scopes.stream()
                .filter(narrowed::contains)
                .toList();
        return new ToolInvocationContext(actorId, intersection, tenantId, correlationId, caseId);
    }

    @Override
    public String toString() {
        return "ToolInvocationContext{actorId=" + actorId
                + ", tenantId=" + tenantId
                + ", correlationId=" + correlationId
                + ", caseId=" + caseId
                + ", scopes=" + scopes + "}";
    }
}
