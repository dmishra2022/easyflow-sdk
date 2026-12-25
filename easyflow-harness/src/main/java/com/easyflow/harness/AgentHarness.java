package com.easyflow.harness;

import com.easyflow.agent.AgentContext;
import com.easyflow.agent.AgentContextAccess;
import com.easyflow.agent.AgentNode;
import com.easyflow.agent.MemoryStoreBridge;
import com.easyflow.agent.Tool;
import com.easyflow.agent.ToolExecutorNode;
import com.easyflow.agent.ToolRegistrationMode;
import com.easyflow.agent.context.ContextPolicy;
import com.easyflow.agent.hook.AgentHook;
import com.easyflow.agent.hook.AgentHooks;
import com.easyflow.audit.AuditEvent;
import com.easyflow.audit.AuditSinks;
import com.easyflow.autonomy.AutonomyPolicy;
import com.easyflow.autonomy.AutonomyViolationException;
import com.easyflow.budget.BudgetExceededException;
import com.easyflow.budget.CostEstimator;
import com.easyflow.core.Flow;
import com.easyflow.core.FlowContext;
import com.easyflow.core.FlowContextKey;
import com.easyflow.core.FlowContextKeys;
import com.easyflow.core.Node;
import com.easyflow.exception.AgentTurnLimitException;
import com.easyflow.exception.ToolCallLimitException;
import com.easyflow.exception.ToolExecutionException;
import com.easyflow.guardrail.GuardrailChain;
import com.easyflow.guardrail.GuardrailViolationException;
import com.easyflow.harness.internal.HarnessSignals;
import com.easyflow.harness.internal.StopConditionHook;
import com.easyflow.harness.internal.StopGateNode;
import com.easyflow.harness.internal.TerminalNode;
import com.easyflow.harness.internal.TrajectoryHook;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatResponse;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Reusable agent runtime that wires the primitives in
 * {@code easyflow-spring-ai} ({@link AgentNode}, {@link ToolExecutorNode},
 * guardrails, autonomy, budget, hooks, context policy) into a single,
 * bounded reason-act loop with a structured result.
 *
 * <p>Build one {@code AgentHarness} per agent configuration at startup
 * and reuse it across runs. Each {@link #run(AgentRequest)} call builds
 * a fresh per-run node graph, {@link FlowContext} and
 * {@link AgentContext} so concurrent runs do not share mutable state.</p>
 *
 * <p>Composition surface:</p>
 * <ul>
 *   <li>{@link #asNode()} — embed the harness as a single reasoning
 *       phase inside a larger {@link Flow}.</li>
 *   <li>{@link #asTool(String, String)} — expose the harness to an
 *       orchestrator agent as a callable tool.</li>
 *   <li>{@link #asSkill(List)} — run the harness as a scoped sub-flow
 *       using {@link com.easyflow.core.ScopedContexts}.</li>
 * </ul>
 */
public final class AgentHarness {

    private static final Logger log = LoggerFactory.getLogger(AgentHarness.class);

    /** Key of the slot where a parent flow can read the current {@link AgentResult}. */
    public static final FlowContextKey<AgentResult> LAST_RESULT =
            FlowContextKey.of("easyflow.harness.lastResult");

    private final String name;
    private final ChatClient chatClient;
    private final String systemPrompt;
    private final List<Tool> tools;
    private final GuardrailChain guardrails;
    private final AutonomyPolicy autonomyPolicy;
    private final Budget budget;
    private final CostEstimator costEstimator;
    private final Limits limits;
    private final ContextPolicy contextPolicy;
    private final StopCondition stopCondition;
    private final MemoryOptions memory;
    private final ApprovalHandler approvalHandler;
    private final List<AgentHook> userHooks;
    private final ToolRegistrationMode toolRegistration;
    private final Double temperature;

    private AgentHarness(Builder b) {
        this.name = Objects.requireNonNullElse(b.name, "agent");
        this.chatClient = Objects.requireNonNull(b.chatClient, "chatClient");
        this.systemPrompt = b.systemPrompt;
        this.tools = List.copyOf(b.tools);
        this.guardrails = b.guardrails != null ? b.guardrails : new GuardrailChain();
        this.autonomyPolicy = b.autonomyPolicy;
        this.budget = b.budget;
        this.costEstimator = b.costEstimator;
        this.limits = b.limits != null ? b.limits : Limits.defaults();
        this.contextPolicy = b.contextPolicy != null ? b.contextPolicy : ContextPolicy.keepAll();
        this.stopCondition = b.stopCondition != null ? b.stopCondition : StopCondition.NEVER;
        this.memory = b.memory != null ? b.memory : MemoryOptions.none();
        this.approvalHandler = b.approvalHandler != null ? b.approvalHandler : ApprovalHandler.pauseForHuman();
        this.userHooks = List.copyOf(b.hooks);
        this.toolRegistration = b.toolRegistration != null ? b.toolRegistration : ToolRegistrationMode.NONE;
        this.temperature = b.temperature;
    }

    public String getName() { return name; }

    /* =====================================================================
     * Builder
     * ===================================================================== */

    public static Builder builder(ChatClient chatClient) {
        return new Builder(Objects.requireNonNull(chatClient, "chatClient"));
    }

    public static final class Builder {
        private String name;
        private final ChatClient chatClient;
        private String systemPrompt;
        private final List<Tool> tools = new ArrayList<>();
        private GuardrailChain guardrails;
        private AutonomyPolicy autonomyPolicy;
        private Budget budget;
        private CostEstimator costEstimator;
        private Limits limits;
        private ContextPolicy contextPolicy;
        private StopCondition stopCondition;
        private MemoryOptions memory;
        private ApprovalHandler approvalHandler;
        private final List<AgentHook> hooks = new ArrayList<>();
        private ToolRegistrationMode toolRegistration;
        private Double temperature;

        private Builder(ChatClient chatClient) { this.chatClient = chatClient; }

        public Builder name(String name) { this.name = name; return this; }

        public Builder systemPrompt(String systemPrompt) {
            this.systemPrompt = systemPrompt;
            return this;
        }

        public Builder tool(Tool tool) {
            if (tool != null) this.tools.add(tool);
            return this;
        }

        public Builder tools(Iterable<? extends Tool> tools) {
            if (tools != null) tools.forEach(this::tool);
            return this;
        }

        public Builder guardrails(GuardrailChain guardrails) {
            this.guardrails = guardrails;
            return this;
        }

        public Builder autonomy(AutonomyPolicy autonomyPolicy) {
            this.autonomyPolicy = autonomyPolicy;
            return this;
        }

        public Builder budget(Budget budget) { this.budget = budget; return this; }

        /**
         * Prices model calls without a budget of its own, so spend is recorded and a budget already in the
         * shared context ({@link FlowContextKeys#BUDGET_CENTS}) is enforced. A {@link #budget} uses its own estimator.
         */
        public Builder costEstimator(CostEstimator costEstimator) { this.costEstimator = costEstimator; return this; }

        public Builder limits(Limits limits) { this.limits = limits; return this; }

        public Builder contextPolicy(ContextPolicy contextPolicy) {
            this.contextPolicy = contextPolicy;
            return this;
        }

        public Builder stopWhen(StopCondition stopCondition) {
            this.stopCondition = stopCondition;
            return this;
        }

        public Builder memory(MemoryOptions memory) { this.memory = memory; return this; }

        public Builder approvals(ApprovalHandler approvalHandler) {
            this.approvalHandler = approvalHandler;
            return this;
        }

        public Builder hook(AgentHook hook) {
            if (hook != null) this.hooks.add(hook);
            return this;
        }

        public Builder toolRegistration(ToolRegistrationMode mode) {
            this.toolRegistration = mode;
            return this;
        }

        /** Sampling temperature for every model call; {@code null} leaves the model's own setting. */
        public Builder temperature(Double temperature) {
            this.temperature = temperature;
            return this;
        }

        public AgentHarness build() { return new AgentHarness(this); }
    }

    /* =====================================================================
     * run()
     * ===================================================================== */

    /** Convenience: run with just a user message. */
    public AgentResult run(String userMessage) {
        return run(AgentRequest.just(userMessage));
    }

    /**
     * Run the agent once. Always returns an {@link AgentResult}; exits
     * via {@link StopReason#ERROR} with {@link AgentResult#error()}
     * populated for unexpected failures. Standing limits
     * ({@link Limits#maxTurns()}, {@link Limits#maxToolCalls()},
     * {@link Limits#maxConsecutiveToolErrors()}, {@link Budget#cents()})
     * surface as their dedicated reasons.
     *
     * <p>The run builds a fresh {@link FlowContext} per invocation; it
     * does <em>not</em> mutate any caller-supplied shared state.</p>
     */
    public AgentResult run(AgentRequest request) {
        Objects.requireNonNull(request, "request");
        FlowContext<Object> shared = new FlowContext<>(null);
        return runInternal(request, shared, null);
    }

    /**
     * Run using a caller-supplied shared context. Used by {@link #asNode()}
     * and {@link com.easyflow.harness.runtime.HarnessRuntime} so identity
     * set on the outer flow stays in place and cost rolls up into the
     * parent's {@link FlowContextKeys#COST_SPENT_CENTS}.
     */
    public AgentResult runOn(AgentRequest request, FlowContext<?> shared, String parentFlowId) {
        return runInternal(request, shared, parentFlowId);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private AgentResult runInternal(AgentRequest request, FlowContext<?> shared, String parentFlowId) {
        Instant start = Instant.now();
        String flowId = shared.get(FlowContextKeys.FLOW_ID);
        if (flowId == null) {
            flowId = UUID.randomUUID().toString();
            ((FlowContext) shared).put(FlowContextKeys.FLOW_ID, flowId);
        }

        // Bounded delegation depth (asNode / asTool / asSkill).
        int depth = HarnessSignals.currentDelegationDepth(shared);
        if (depth > limits.maxDelegationDepth()) {
            Throwable err = new IllegalStateException(
                    "delegation depth " + depth + " exceeds limit " + limits.maxDelegationDepth());
            return failResult(shared, flowId, start, null, StopReason.ERROR, err);
        }

        // Seed identity.
        seedIdentity(shared, request);

        // Seed autonomy + budget.
        if (autonomyPolicy != null) ((FlowContext) shared).put(AutonomyPolicy.KEY, autonomyPolicy);
        long effectiveBudget = -1L;
        if (request.budgetCentsOverride() != null) {
            effectiveBudget = request.budgetCentsOverride();
        } else if (budget != null) {
            effectiveBudget = budget.cents();
        }
        if (effectiveBudget >= 0) {
            ((FlowContext) shared).put(FlowContextKeys.BUDGET_CENTS, effectiveBudget);
        }

        // Baseline cost so sub-agents can compute their own spend.
        long baselineCost = shared.get(FlowContextKeys.COST_SPENT_CENTS, 0L);
        // Agent-loop counters must be per-run. When the shared context is
        // reused across sub-agents (asNode / asSkill / asTool), carrying
        // over a parent's AGENT_TURNS would immediately trip the limit.
        Integer priorTurns = shared.get(FlowContextKeys.AGENT_TURNS);
        Integer priorToolCalls = shared.get(FlowContextKeys.AGENT_TOOL_CALLS);
        Integer priorConsecErrors = shared.get(FlowContextKeys.AGENT_CONSECUTIVE_TOOL_ERRORS);
        ((FlowContext) shared).put(FlowContextKeys.AGENT_TURNS, 0);
        ((FlowContext) shared).put(FlowContextKeys.AGENT_TOOL_CALLS, 0);
        ((FlowContext) shared).put(FlowContextKeys.AGENT_CONSECUTIVE_TOOL_ERRORS, 0);

        // Attributes.
        request.trustedAttributes().forEach(shared::setAttribute);
        request.untrustedAttributes().forEach(shared::setAttributeUntrusted);

        // Build the per-run agent context and plug it in.
        AgentContext agentContext = new AgentContext();
        agentContext.setAvailableTools(new ArrayList<>(tools));
        List<Message> history = agentContext.getMessages();

        // Pre-run memory hydrate (if configured). Hydrate first on an
        // empty history so prior turns land at the start; the system
        // prompt is then inserted at index 0 to stay above them, and the
        // persist-start-index is bumped so the system message is not
        // re-persisted on next end.
        AgentContextAccess.set(shared, agentContext);
        if (memory.enabled()) {
            MemoryStoreBridge.hydrate(memory.store(), agentContext, shared, memory.window());
        }
        if (systemPrompt != null && !systemPrompt.isBlank()) {
            history.add(0, new SystemMessage(systemPrompt));
            if (memory.enabled()) {
                // Keep PERSIST_START_KEY pointing at the first new message
                // added after hydrate, now that we've shifted them by one.
                Object raw = agentContext.getVariables().get(MemoryStoreBridge.PERSIST_START_KEY);
                int startIdx = (raw instanceof Number n) ? n.intValue() : 0;
                agentContext.getVariables().put(
                        MemoryStoreBridge.PERSIST_START_KEY, startIdx + 1);
            }
        }

        // Append the user's turn after hydrate so memory-ordering stays
        // deterministic across runs.
        history.add(new UserMessage(request.input()));

        // Build hooks: trajectory + stop-condition + user hooks + approval adapter.
        Trajectory trajectory = new Trajectory();
        List<String> recentTools = new ArrayList<>();
        AgentHooks composite = new AgentHooks();
        composite.add(new TrajectoryHook(trajectory, recentTools));
        composite.add(new StopConditionHook(stopCondition, recentTools));
        composite.add(new ApprovalDelegateHook(approvalHandler));
        for (AgentHook h : userHooks) composite.add(h);

        emitRunStart(shared, flowId, parentFlowId);

        // Build the per-run graph.
        AgentNode agent = new AgentNode(chatClient)
                .setGuardrails(guardrails)
                .setContextPolicy(contextPolicy)
                .setHooks(composite)
                .setToolRegistration(toolRegistration)
                .setTemperature(temperature)
                .setMaxTurns(limits.maxTurns());
        agent.setName(name + ".reason");
        if (budget != null) agent.setCostEstimator(budget.estimator());
        else if (costEstimator != null) agent.setCostEstimator(costEstimator);

        ToolExecutorNode toolExec = new ToolExecutorNode();
        toolExec.setGuardrails(guardrails);
        toolExec.setHooks(composite);
        toolExec.setMaxToolCalls(limits.maxToolCalls());
        toolExec.setMaxConsecutiveToolErrors(limits.maxConsecutiveToolErrors());
        toolExec.setFailOnToolError(true);
        toolExec.setFailOnMissingTool(false);
        toolExec.setName(name + ".act");

        TerminalNode completed = new TerminalNode(StopReason.COMPLETED, name + ".completed");
        TerminalNode maxTurnsTerm = new TerminalNode(StopReason.MAX_TURNS, name + ".maxTurns");
        TerminalNode stopTerm = new TerminalNode(StopReason.STOP_CONDITION, name + ".stop");
        StopGateNode stopGate = new StopGateNode();

        agent.next(toolExec, "call_tool");
        agent.next(completed, "default");
        agent.next(maxTurnsTerm, AgentNode.ACTION_MAX_TURNS);
        toolExec.next(stopGate, "return_to_agent");
        toolExec.next(completed, "default");
        stopGate.next(agent, "default");
        stopGate.next(stopTerm, "stop");

        Flow flow = new Flow(agent);
        flow.setName("harness:" + name);

        StopReason reason;
        Throwable error = null;
        HarnessSignals.incrementDelegationDepth(shared);
        try {
            flow.run(shared);
            StopReason terminal = HarnessSignals.terminalReason(shared);
            reason = terminal != null ? terminal : StopReason.COMPLETED;
        } catch (AgentTurnLimitException e) {
            reason = StopReason.MAX_TURNS;
            error = e;
        } catch (ToolCallLimitException e) {
            reason = e.getKind() == ToolCallLimitException.Kind.TOTAL_CALLS
                    ? StopReason.MAX_TOOL_CALLS
                    : StopReason.TOOL_ERRORS;
            error = e;
        } catch (BudgetExceededException e) {
            reason = StopReason.BUDGET;
            error = e;
        } catch (GuardrailViolationException e) {
            reason = StopReason.GUARDRAIL_BLOCK;
            error = e;
        } catch (AutonomyViolationException e) {
            // ACT_WITH_APPROVAL + no grant -> needs approval; everything
            // else is a straight block.
            reason = (e.getLevel() == AutonomyPolicy.Level.ACT_WITH_APPROVAL)
                    ? StopReason.NEEDS_APPROVAL
                    : StopReason.AUTONOMY_BLOCK;
            error = e;
        } catch (ToolExecutionException e) {
            // Tool exec failure that wasn't translated to one of the
            // dedicated kinds — surface as generic error.
            reason = StopReason.ERROR;
            error = e;
        } catch (com.easyflow.harness.runtime.CancellationException e) {
            reason = switch (e.kind()) {
                case TIMEOUT -> StopReason.TIMEOUT;
                case CANCELLED -> StopReason.CANCELLED;
            };
            error = e;
        } catch (Exception e) {
            reason = StopReason.ERROR;
            error = e;
        } finally {
            HarnessSignals.decrementDelegationDepth(shared);
            // Clear per-run sentinel so a reused shared context (asNode)
            // doesn't carry the stop/terminal state into the next run.
            ((FlowContext) shared).remove(HarnessSignals.STOP_REQUESTED);
            ((FlowContext) shared).remove(HarnessSignals.TERMINAL_REASON);
            // Restore the parent's loop counters so a surrounding flow's
            // own limits still work after the sub-agent returns.
            restoreOrClear(shared, FlowContextKeys.AGENT_TURNS, priorTurns);
            restoreOrClear(shared, FlowContextKeys.AGENT_TOOL_CALLS, priorToolCalls);
            restoreOrClear(shared, FlowContextKeys.AGENT_CONSECUTIVE_TOOL_ERRORS, priorConsecErrors);
        }

        // Persist memory (if configured).
        if (memory.enabled()) {
            try {
                MemoryStoreBridge.persist(memory.store(), agentContext, shared);
            } catch (RuntimeException persistFail) {
                log.warn("harness '{}' memory persist failed: {}", name, persistFail.getMessage());
            }
        }

        // Build usage from trajectory + context cost snapshots.
        long spentAfter = shared.get(FlowContextKeys.COST_SPENT_CENTS, 0L);
        long runCost = Math.max(0L, spentAfter - baselineCost);
        Usage usage = buildUsage(trajectory, runCost);

        // Final assistant text.
        String finalText = extractFinalText(history, reason);

        Instant end = Instant.now();
        AgentResult result = new AgentResult(
                finalText, reason, trajectory, usage,
                Duration.between(start, end), flowId,
                List.copyOf(history), error);

        ((FlowContext) shared).put(LAST_RESULT, result);

        emitRunEnd(shared, flowId, parentFlowId, result);
        return result;
    }

    private static AgentResult failResult(FlowContext<?> shared, String flowId,
                                          Instant start,
                                          AgentContext agentContext,
                                          StopReason reason,
                                          Throwable error) {
        List<Message> history = agentContext != null
                ? agentContext.getMessages() : List.of();
        return new AgentResult(
                "", reason, new Trajectory(), Usage.zero(),
                Duration.between(start, Instant.now()),
                flowId, history, error);
    }

    private static Usage buildUsage(Trajectory trajectory, long costCents) {
        int turns = trajectory.turnCount();
        int toolCalls = trajectory.toolCallCount();
        long prompt = 0L, completion = 0L, total = 0L;
        for (var t : trajectory.turns()) {
            var mc = t.modelCall();
            if (mc == null) continue;
            prompt += mc.promptTokens();
            completion += mc.completionTokens();
        }
        total = prompt + completion;
        return new Usage(turns, toolCalls, prompt, completion, total, costCents);
    }

    private static String extractFinalText(List<Message> history, StopReason reason) {
        // Walk backwards for the first assistant message with text.
        for (int i = history.size() - 1; i >= 0; i--) {
            Message m = history.get(i);
            if (m instanceof AssistantMessage am) {
                String txt = am.getText();
                if (txt != null && !txt.isEmpty()) return txt;
                // Empty assistant message with tool calls — keep looking.
            }
        }
        return "";
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private void seedIdentity(FlowContext<?> shared, AgentRequest request) {
        if (request.actorId() != null) ((FlowContext) shared).put(FlowContextKeys.ACTOR_ID, request.actorId());
        if (!request.actorScopes().isEmpty()) {
            ((FlowContext) shared).put(FlowContextKeys.ACTOR_SCOPES, new ArrayList<>(request.actorScopes()));
        }
        if (request.tenantId() != null) ((FlowContext) shared).put(FlowContextKeys.TENANT_ID, request.tenantId());
        if (request.correlationId() != null) ((FlowContext) shared).put(FlowContextKeys.CORRELATION_ID, request.correlationId());
        if (request.caseId() != null) ((FlowContext) shared).put(FlowContextKeys.CASE_ID, request.caseId());
        if (request.sessionId() != null) ((FlowContext) shared).put(FlowContextKeys.SESSION_ID, request.sessionId());
    }

    private void emitRunStart(FlowContext<?> shared, String flowId, String parentFlowId) {
        AuditEvent.Builder b = AuditEvent.builder("harness.start")
                .nodeName("harness:" + name)
                .flowId(flowId)
                .actorId(shared.get(FlowContextKeys.ACTOR_ID))
                .tenantId(shared.get(FlowContextKeys.TENANT_ID))
                .correlationId(shared.get(FlowContextKeys.CORRELATION_ID))
                .caseId(shared.get(FlowContextKeys.CASE_ID));
        b.put("agent", name);
        if (parentFlowId != null) b.put("parentFlowId", parentFlowId);
        b.put("maxTurns", limits.maxTurns());
        b.put("maxToolCalls", limits.maxToolCalls());
        AuditSinks.emit(b.build());
    }

    private void emitRunEnd(FlowContext<?> shared, String flowId, String parentFlowId, AgentResult result) {
        AuditEvent.Builder b = AuditEvent.builder("harness.end")
                .nodeName("harness:" + name)
                .flowId(flowId)
                .actorId(shared.get(FlowContextKeys.ACTOR_ID))
                .tenantId(shared.get(FlowContextKeys.TENANT_ID));
        b.put("agent", name);
        b.put("stopReason", result.stopReason().name());
        b.put("turns", result.usage().turns());
        b.put("toolCalls", result.usage().toolCalls());
        b.put("costCents", result.usage().costCents());
        b.put("durationMs", result.duration().toMillis());
        if (parentFlowId != null) b.put("parentFlowId", parentFlowId);
        AuditSinks.emit(b.build());
    }

    /* =====================================================================
     * Composition surface (asNode / asTool / asSkill)
     * ===================================================================== */

    /**
     * Expose the harness as a single {@link Node} so a parent flow can
     * fold it into a larger graph. Reads the user message from the
     * supplied shared context attribute named {@code attribute} (default
     * {@code "input"}) and writes the {@link AgentResult} into the
     * {@link #LAST_RESULT} slot.
     *
     * <p>Routes:</p>
     * <ul>
     *   <li>{@code "completed"} — {@link StopReason#COMPLETED} or
     *       {@link StopReason#STOP_CONDITION}.</li>
     *   <li>{@code "max_turns"} — {@link StopReason#MAX_TURNS}.</li>
     *   <li>{@code "needs_approval"} — {@link StopReason#NEEDS_APPROVAL}.</li>
     *   <li>{@code "blocked"} — any other non-success stop reason (budget,
     *       autonomy, guardrail, timeout, cancelled, error).</li>
     * </ul>
     */
    public HarnessAgentNode asNode() {
        return new HarnessAgentNode(this, "input");
    }

    public HarnessAgentNode asNode(String inputAttribute) {
        return new HarnessAgentNode(this, inputAttribute);
    }

    /**
     * Wrap the harness as a {@link Tool} that an orchestrator agent can
     * call. The tool exposes a single {@code "input"} string argument; the
     * harness's {@link AgentResult#finalText()} is returned as the tool
     * response.
     */
    public HarnessAgentTool asTool(String toolName, String description) {
        return new HarnessAgentTool(this, toolName, description);
    }

    /**
     * Wrap the harness as a scoped sub-flow via
     * {@link com.easyflow.core.ScopedContexts}.
     */
    public HarnessSkill asSkill(List<String> scopes) {
        return new HarnessSkill(this, scopes);
    }

    /* Package-private accessors for the asNode/asTool/asSkill adapters. */
    AgentHooks internalBuildHooks() {
        AgentHooks h = new AgentHooks();
        for (AgentHook hook : userHooks) h.add(hook);
        return h;
    }

    Limits limits() { return limits; }

    /**
     * Return a new {@link AgentHarness} with the given extra hooks
     * appended to this one's hook list. Used by
     * {@link com.easyflow.harness.runtime.HarnessRuntime} to inject
     * per-run cancel / event hooks without mutating the shared harness
     * configuration.
     *
     * <p>Everything else (chat client, tools, guardrails, autonomy,
     * budget, limits, memory, approvals, context policy, tool
     * registration) is copied verbatim so the clone behaves identically
     * except for the additional hook callbacks.</p>
     */
    public AgentHarness withExtraHooks(AgentHook... extraHooks) {
        if (extraHooks == null || extraHooks.length == 0) return this;
        Builder b = new Builder(this.chatClient);
        b.name = this.name;
        b.systemPrompt = this.systemPrompt;
        b.tools.addAll(this.tools);
        b.guardrails = this.guardrails;
        b.autonomyPolicy = this.autonomyPolicy;
        b.budget = this.budget;
        b.costEstimator = this.costEstimator;
        b.limits = this.limits;
        b.contextPolicy = this.contextPolicy;
        b.stopCondition = this.stopCondition;
        b.memory = this.memory;
        b.approvalHandler = this.approvalHandler;
        b.hooks.addAll(this.userHooks);
        for (AgentHook h : extraHooks) if (h != null) b.hooks.add(h);
        b.toolRegistration = this.toolRegistration;
        b.temperature = this.temperature;
        return b.build();
    }

    /* =====================================================================
     * Approval delegation hook
     * ===================================================================== */

    /**
     * Converts the user-supplied {@link ApprovalHandler} into a
     * {@link AgentHook} that fires only for destructive calls under
     * {@link AutonomyPolicy.Level#ACT_WITH_APPROVAL}.
     *
     * <p>The downstream {@link ToolExecutorNode} still runs its autonomy
     * evaluator after hooks, so a bare
     * {@link com.easyflow.agent.hook.ToolCallDecision#proceed() PROCEED}
     * is <strong>not</strong> enough on its own to bypass the approval
     * gate. When the handler decides to proceed we therefore record an
     * explicit {@link com.easyflow.autonomy.AutonomyApprovals grant}
     * before returning, so the autonomy check sees the approval and
     * allows the call. {@link ApprovalHandler#autoApprove()} falls
     * through this path; {@link ApprovalHandler#denyAll()} returns DENY;
     * {@link ApprovalHandler#pauseForHuman()} returns REQUIRE_APPROVAL,
     * which {@link ToolExecutorNode} translates into an
     * {@link AutonomyViolationException} that the harness maps to
     * {@link StopReason#NEEDS_APPROVAL}.</p>
     */
    private static final class ApprovalDelegateHook implements AgentHook {
        private final ApprovalHandler handler;

        ApprovalDelegateHook(ApprovalHandler handler) {
            this.handler = handler;
        }

        @Override
        public com.easyflow.agent.hook.ToolCallDecision beforeToolCall(
                com.easyflow.agent.hook.ToolCallContext ctx) {
            if (handler == null) return com.easyflow.agent.hook.ToolCallDecision.proceed();
            AutonomyPolicy policy = AutonomyPolicy.current(ctx.shared());
            if (policy.level() != AutonomyPolicy.Level.ACT_WITH_APPROVAL) {
                return com.easyflow.agent.hook.ToolCallDecision.proceed();
            }
            String toolName = ctx.toolCall() != null ? ctx.toolCall().name() : null;
            if (toolName == null || !policy.isDestructive(toolName)) {
                return com.easyflow.agent.hook.ToolCallDecision.proceed();
            }
            // Destructive call under ACT_WITH_APPROVAL — consult handler.
            com.easyflow.agent.hook.ToolCallDecision decision = handler.decide(ctx);
            if (decision == null) decision = com.easyflow.agent.hook.ToolCallDecision.proceed();
            if (decision.action() == com.easyflow.agent.hook.ToolCallDecision.Action.PROCEED) {
                // Handler explicitly wants the call to run — grant the
                // approval so the autonomy evaluator that fires right
                // after hooks lets it through.
                com.easyflow.autonomy.AutonomyApprovals.grant(ctx.shared(), toolName);
            }
            return decision;
        }
    }

    /* =====================================================================
     * Deduplicated helpers used by the asTool / asSkill wrappers.
     * ===================================================================== */

    static Map<String, Object> singleStringArg(String key, Object value) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put(key, value);
        return Collections.unmodifiableMap(m);
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static <V> void restoreOrClear(FlowContext<?> shared,
                                           FlowContextKey<V> key,
                                           V value) {
        if (value != null) ((FlowContext) shared).put(key, value);
        else ((FlowContext) shared).remove(key);
    }
}
