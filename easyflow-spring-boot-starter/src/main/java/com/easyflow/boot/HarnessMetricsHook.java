package com.easyflow.boot;

import com.easyflow.agent.hook.AgentHook;
import com.easyflow.agent.hook.TurnSnapshot;
import com.easyflow.core.FlowContext;
import com.easyflow.core.FlowContextKeys;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Tag;
import io.micrometer.core.instrument.Tags;

import java.util.ArrayList;
import java.util.List;

/**
 * {@link AgentHook} that stamps tenant / agent / and configurable
 * additional identity tags onto per-turn metrics so operators can slice
 * harness runs by business unit.
 *
 * <p>Emits:</p>
 * <ul>
 *   <li>{@code easyflow.harness.turns} — counter, incremented at every
 *       turn end.</li>
 *   <li>{@code easyflow.harness.tokens.prompt},
 *       {@code .tokens.completion}, {@code .tokens.total} — counters
 *       for token spend attributable to the harness.</li>
 *   <li>{@code easyflow.harness.cost.cents} — cost attributed via the
 *       harness's configured {@code CostEstimator}.</li>
 * </ul>
 *
 * <p>All counters share the same tag set, driven by
 * {@link EasyFlowProperties.HarnessMetrics}.</p>
 */
public final class HarnessMetricsHook implements AgentHook {

    private final MeterRegistry registry;
    private final EasyFlowProperties.HarnessMetrics config;

    public HarnessMetricsHook(MeterRegistry registry,
                              EasyFlowProperties.HarnessMetrics config) {
        this.registry = registry;
        this.config = config != null ? config : new EasyFlowProperties.HarnessMetrics();
    }

    @Override
    public void onTurnEnd(TurnSnapshot snap) {
        Tags tags = buildTags(snap);
        registry.counter("easyflow.harness.turns", tags).increment();
        registry.counter("easyflow.harness.tokens.prompt", tags).increment(snap.promptTokens());
        registry.counter("easyflow.harness.tokens.completion", tags).increment(snap.completionTokens());
        registry.counter("easyflow.harness.tokens.total", tags)
                .increment(snap.promptTokens() + snap.completionTokens());
        if (snap.costCents() > 0) {
            registry.counter("easyflow.harness.cost.cents", tags).increment(snap.costCents());
        }
    }

    private Tags buildTags(TurnSnapshot snap) {
        FlowContext<?> shared = snap.shared();
        List<Tag> tags = new ArrayList<>();
        if (config.isTagAgent()) {
            tags.add(Tag.of("agent", snap.agentContext() != null
                    && snap.agentContext().getClass() != null
                    ? "agent" : "agent"));
            // Prefer the AgentNode name recorded in agent-node-name field
            // on the hook context; TurnSnapshot doesn't carry it, so fall
            // back to a static tag. The ModelCallContext path (at
            // beforeModelCall) is where we'd pick up agentNodeName if we
            // wanted it on the counter dimensionally; for now a flat
            // 'agent' tag keeps cardinality bounded.
        }
        if (config.isTagTenant() && shared != null) {
            String tenant = shared.get(FlowContextKeys.TENANT_ID);
            if (tenant != null) tags.add(Tag.of("tenant", tenant));
        }
        for (String key : config.getAdditionalTagKeys()) {
            if (shared == null) continue;
            Object v = shared.getAttribute(key);
            if (v != null) tags.add(Tag.of(key, v.toString()));
        }
        return Tags.of(tags);
    }
}
