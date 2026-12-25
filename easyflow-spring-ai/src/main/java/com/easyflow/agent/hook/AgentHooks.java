package com.easyflow.agent.hook;

import com.easyflow.exception.EasyFlowException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.model.ChatResponse;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Ordered composite of {@link AgentHook}s. Observational callbacks fan
 * out to every hook in insertion order; failures in one hook are logged
 * and do not stop subsequent hooks from running.
 *
 * <p>{@link #beforeToolCall(ToolCallContext)} runs each hook in order
 * and returns the first non-{@link ToolCallDecision.Action#PROCEED}
 * decision. This lets a composite like {@code [budgetHook, approvalHook,
 * trajectoryHook]} deny a call without the remaining hooks also having
 * to agree; trajectory-style hooks that only observe should always
 * return {@link ToolCallDecision#proceed()}.</p>
 */
public final class AgentHooks implements AgentHook {

    private static final Logger log = LoggerFactory.getLogger(AgentHooks.class);

    /** Empty composite. Immutable. */
    public static final AgentHooks EMPTY = new AgentHooks(Collections.emptyList());

    private final List<AgentHook> hooks;

    public AgentHooks() {
        this.hooks = new ArrayList<>();
    }

    private AgentHooks(List<AgentHook> fixed) {
        this.hooks = fixed;
    }

    public static AgentHooks of(AgentHook... hooks) {
        if (hooks == null || hooks.length == 0) return EMPTY;
        return new AgentHooks(new ArrayList<>(Arrays.asList(hooks)));
    }

    public AgentHooks add(AgentHook hook) {
        if (hook != null) hooks.add(hook);
        return this;
    }

    public List<AgentHook> hooks() {
        return Collections.unmodifiableList(hooks);
    }

    public boolean isEmpty() {
        return hooks.isEmpty();
    }

    @Override
    public void beforeModelCall(ModelCallContext ctx) {
        for (AgentHook h : hooks) {
            try {
                h.beforeModelCall(ctx);
            } catch (EasyFlowException propagate) {
                // Hooks that raise EasyFlowException subclasses
                // (cancellation, budget, autonomy, ...) are signalling
                // intent, not throwing transient faults. Let them
                // short-circuit the pipeline the same way Node._exec
                // propagates them from a node body.
                throw propagate;
            } catch (Throwable t) {
                log.warn("agent hook threw on beforeModelCall: {}",
                        h.getClass().getSimpleName(), t);
            }
        }
    }

    @Override
    public void afterModelCall(ModelCallContext ctx, ChatResponse response) {
        for (AgentHook h : hooks) {
            try {
                h.afterModelCall(ctx, response);
            } catch (EasyFlowException propagate) {
                throw propagate;
            } catch (Throwable t) {
                log.warn("agent hook threw on afterModelCall: {}",
                        h.getClass().getSimpleName(), t);
            }
        }
    }

    @Override
    public ToolCallDecision beforeToolCall(ToolCallContext ctx) {
        for (AgentHook h : hooks) {
            ToolCallDecision decision;
            try {
                decision = h.beforeToolCall(ctx);
            } catch (EasyFlowException propagate) {
                throw propagate;
            } catch (Throwable t) {
                log.warn("agent hook threw on beforeToolCall: {}",
                        h.getClass().getSimpleName(), t);
                decision = ToolCallDecision.proceed();
            }
            if (decision == null) continue;
            if (decision.action() != ToolCallDecision.Action.PROCEED) return decision;
        }
        return ToolCallDecision.proceed();
    }

    @Override
    public void afterToolCall(ToolCallContext ctx, ToolCallOutcome outcome) {
        for (AgentHook h : hooks) {
            try {
                h.afterToolCall(ctx, outcome);
            } catch (EasyFlowException propagate) {
                throw propagate;
            } catch (Throwable t) {
                log.warn("agent hook threw on afterToolCall: {}",
                        h.getClass().getSimpleName(), t);
            }
        }
    }

    @Override
    public void onTurnEnd(TurnSnapshot snapshot) {
        for (AgentHook h : hooks) {
            try {
                h.onTurnEnd(snapshot);
            } catch (EasyFlowException propagate) {
                throw propagate;
            } catch (Throwable t) {
                log.warn("agent hook threw on onTurnEnd: {}",
                        h.getClass().getSimpleName(), t);
            }
        }
    }
}
