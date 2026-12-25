package com.easyflow.guardrail;

import com.easyflow.audit.AuditEvent;
import com.easyflow.audit.AuditSinks;
import com.easyflow.core.FlowContext;
import com.easyflow.core.FlowContextKeys;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;

/**
 * Ordered pipeline of {@link Guardrail} instances applied to content at a
 * specific {@link Guardrail.Stage stage}.
 *
 * <p>Processing semantics:</p>
 * <ol>
 *   <li>Each guardrail is invoked in the order it was registered.</li>
 *   <li>{@link GuardrailDecision.Action#ALLOW} passes the current content
 *       through unchanged.</li>
 *   <li>{@link GuardrailDecision.Action#REWRITE} replaces the current
 *       content with {@link GuardrailDecision#content()}; subsequent
 *       guardrails see the rewritten text.</li>
 *   <li>{@link GuardrailDecision.Action#BLOCK} short-circuits the chain
 *       and raises {@link GuardrailViolationException} (unless the chain
 *       is configured as {@link #setFailFast(boolean) non-fail-fast}, in
 *       which case the method returns the current content and the block
 *       is recorded on the audit sink).</li>
 * </ol>
 */
public class GuardrailChain {
    private static final Logger log = LoggerFactory.getLogger(GuardrailChain.class);

    private final List<Guardrail> guardrails = new ArrayList<>();
    private boolean failFast = true;

    public GuardrailChain() {}

    public GuardrailChain(Collection<? extends Guardrail> initial) {
        if (initial != null) guardrails.addAll(initial);
    }

    public GuardrailChain add(Guardrail g) {
        if (g != null) guardrails.add(g);
        return this;
    }

    public List<Guardrail> guardrails() {
        return Collections.unmodifiableList(guardrails);
    }

    public boolean isFailFast() { return failFast; }

    public GuardrailChain setFailFast(boolean failFast) {
        this.failFast = failFast;
        return this;
    }

    /**
     * Apply the chain to {@code content} at the given stage. Returns the
     * (possibly rewritten) content, or raises
     * {@link GuardrailViolationException} on block when {@link #failFast}.
     */
    public String apply(Guardrail.Stage stage, String content, FlowContext<?> shared) {
        if (content == null) return null;
        String current = content;
        for (Guardrail g : guardrails) {
            GuardrailDecision d;
            try {
                d = g.check(stage, current, shared);
            } catch (Exception e) {
                log.warn("Guardrail '{}' threw at stage {}; treating as ALLOW", g.name(), stage, e);
                continue;
            }
            if (d == null) continue;
            switch (d.action()) {
                case ALLOW -> {}
                case REWRITE -> {
                    emitAudit(shared, "guardrail.rewrite", g.name(), stage, d.reason());
                    current = d.content();
                }
                case BLOCK -> {
                    emitAudit(shared, "guardrail.block", g.name(), stage, d.reason());
                    if (failFast) {
                        throw new GuardrailViolationException(g.name(), stage, d.reason());
                    }
                    return current;
                }
            }
        }
        return current;
    }

    private static void emitAudit(FlowContext<?> shared, String type, String name,
                                  Guardrail.Stage stage, String reason) {
        AuditEvent.Builder b = AuditEvent.builder(type).nodeName(name)
                .put("stage", stage.name())
                .put("reason", reason);
        if (shared != null) {
            b.flowId(shared.get(FlowContextKeys.FLOW_ID))
             .actorId(shared.get(FlowContextKeys.ACTOR_ID))
             .tenantId(shared.get(FlowContextKeys.TENANT_ID))
             .correlationId(shared.get(FlowContextKeys.CORRELATION_ID))
             .caseId(shared.get(FlowContextKeys.CASE_ID));
        }
        AuditSinks.emit(b.build());
    }
}
