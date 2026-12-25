package com.easyflow.agent;

import com.easyflow.agent.context.ContextPolicy;
import com.easyflow.agent.hook.AgentHooks;
import com.easyflow.agent.hook.ModelCallContext;
import com.easyflow.agent.hook.TurnSnapshot;
import com.easyflow.audit.AuditPayloads;
import com.easyflow.audit.AuditSinks;
import com.easyflow.budget.BudgetExceededException;
import com.easyflow.budget.CostEstimator;
import com.easyflow.core.FlowContext;
import com.easyflow.core.FlowContextKeys;
import com.easyflow.core.Node;
import com.easyflow.exception.AgentTurnLimitException;
import com.easyflow.guardrail.Guardrail;
import com.easyflow.guardrail.GuardrailChain;
import com.easyflow.observability.EasyFlowMetrics;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * EasyFlow node that invokes an LLM via Spring AI.
 *
 * <p>Reads the shared {@link AgentContext} via {@link AgentContextAccess},
 * calls the configured {@link ChatClient} with the current conversation
 * history, records the assistant message back onto the context, and routes
 * on whether the model requested tool calls.</p>
 *
 * <p>Transitions:</p>
 * <ul>
 *   <li>{@code "call_tool"} — the assistant message contains tool calls;
 *       pair with a {@link ToolExecutorNode}.</li>
 *   <li>{@code "max_turns"} — the configured {@link #setMaxTurns(int)}
 *       limit was reached and a {@code "max_turns"} successor exists;
 *       otherwise an {@link AgentTurnLimitException} is thrown.</li>
 *   <li>{@code "default"} — no tool calls; terminal or next pipeline step.</li>
 * </ul>
 *
 * <p>Internally {@link #exec} is a three-step pipeline so subclasses can
 * customise one stage without duplicating the others:</p>
 * <ol>
 *   <li>{@link #beforeModelCall(FlowContext, AgentContext)} — budget
 *       pre-check, turn-limit guard, PROMPT guardrails, prompt audit.
 *       Returns {@code true} to short-circuit the model call (e.g. when
 *       a {@code "max_turns"} successor is configured).</li>
 *   <li>{@link #invokeModel(FlowContext, AgentContext)} — the actual
 *       Spring AI call. {@link StreamingAgentNode} overrides only this
 *       hook so it inherits the surrounding controls.</li>
 *   <li>{@link #afterModelCall(FlowContext, AgentContext, ChatResponse)}
 *       — RESPONSE guardrails, token / cost metrics, budget post-check,
 *       response audit.</li>
 * </ol>
 *
 * <p>Tool registration with the underlying LLM provider (OpenAI function
 * calling, Anthropic tools, etc.) is provider-specific and is expected to
 * be configured on the {@link ChatClient} by the caller — typically via a
 * {@code ChatClient.Builder.defaultTools(...)} call or an advisor at
 * application wiring time. EasyFlow does not try to abstract over that
 * surface; the {@link AgentContext#getAvailableTools()} list drives
 * dispatch inside {@link ToolExecutorNode} and should be kept in sync with
 * what the model has been told about.</p>
 */
public class AgentNode extends Node<AgentContext, ChatResponse> {
    private static final Logger log = LoggerFactory.getLogger(AgentNode.class);

    /**
     * Routing action used when the configured turn limit is reached and
     * the node has a successor under this key. See
     * {@link #setMaxTurns(int)}.
     */
    public static final String ACTION_MAX_TURNS = "max_turns";

    /** Sentinel stashed on {@link AgentContext#getVariables()} between exec and post. */
    private static final String MAX_TURNS_SIGNAL_KEY = "easyflow.agent.maxTurnsReached";
    /** Slot where {@link #beforeModelCall} parks the exact message list for {@link #invokeModel}. */
    private static final String OUTGOING_MESSAGES_KEY = "easyflow.agent.outgoingMessages";

    private final ChatClient chatClient;
    private GuardrailChain guardrails = new GuardrailChain();
    private CostEstimator costEstimator = CostEstimator.FREE;
    private int maxTurns = 0; // 0 = unlimited
    private AgentHooks hooks = AgentHooks.EMPTY;
    private ContextPolicy contextPolicy = ContextPolicy.keepAll();
    private ToolRegistrationMode toolRegistration = ToolRegistrationMode.NONE;
    private Double temperature;

    public AgentNode(ChatClient chatClient) {
        super(3, 1000); // 3 retries, 1000 ms wait by default on fail
        this.chatClient = chatClient;
    }

    public AgentNode(ChatClient chatClient, long timeoutMs) {
        super(3, 1000, timeoutMs);
        this.chatClient = chatClient;
    }

    public ChatClient getChatClient() {
        return chatClient;
    }

    public GuardrailChain getGuardrails() { return guardrails; }

    public AgentNode setGuardrails(GuardrailChain guardrails) {
        this.guardrails = guardrails != null ? guardrails : new GuardrailChain();
        return this;
    }

    public CostEstimator getCostEstimator() { return costEstimator; }

    public AgentNode setCostEstimator(CostEstimator costEstimator) {
        this.costEstimator = costEstimator != null ? costEstimator : CostEstimator.FREE;
        return this;
    }

    public int getMaxTurns() { return maxTurns; }

    /**
     * Upper bound on the number of reasoning turns this agent may take
     * within a single flow run. Values {@code <= 0} disable the guard.
     *
     * <p>When the limit is reached, the node:</p>
     * <ul>
     *   <li>emits an {@code agent.turnLimit} audit event;</li>
     *   <li>routes on {@link #ACTION_MAX_TURNS} if a successor is
     *       registered under that action;</li>
     *   <li>otherwise throws {@link AgentTurnLimitException}.</li>
     * </ul>
     */
    public AgentNode setMaxTurns(int maxTurns) {
        this.maxTurns = maxTurns;
        return this;
    }

    public AgentHooks getHooks() { return hooks; }

    /** Attach lifecycle hooks. The harness uses this to record trajectories. */
    public AgentNode setHooks(AgentHooks hooks) {
        this.hooks = hooks != null ? hooks : AgentHooks.EMPTY;
        return this;
    }

    public ContextPolicy getContextPolicy() { return contextPolicy; }

    /**
     * Policy that shapes the message list sent to the model for each
     * turn. Defaults to {@link ContextPolicy#keepAll()}.
     */
    public AgentNode setContextPolicy(ContextPolicy contextPolicy) {
        this.contextPolicy = contextPolicy != null ? contextPolicy : ContextPolicy.keepAll();
        return this;
    }

    public ToolRegistrationMode getToolRegistration() { return toolRegistration; }

    /**
     * Controls whether the agent advertises its tools to the model on
     * each call. Defaults to {@link ToolRegistrationMode#NONE}; pick
     * {@link ToolRegistrationMode#DEFINITIONS} to send definition-only
     * callbacks with Spring AI's internal tool execution disabled.
     */
    public AgentNode setToolRegistration(ToolRegistrationMode toolRegistration) {
        this.toolRegistration = toolRegistration != null ? toolRegistration : ToolRegistrationMode.NONE;
        return this;
    }

    public Double getTemperature() { return temperature; }

    /**
     * Sampling temperature sent with every model call; {@code null} (the default) leaves the
     * model's own setting. Lower values make answers more repeatable but never identical.
     */
    public AgentNode setTemperature(Double temperature) {
        this.temperature = temperature;
        return this;
    }

    @Override
    public AgentContext prep(FlowContext<?> shared) {
        AgentContext ctx = AgentContextAccess.get(shared);
        if (ctx == null) {
            throw new IllegalStateException(
                    "AgentNode requires an AgentContext on the FlowContext. "
                    + "Call AgentContextAccess.set(shared, agentContext) before flow.run().");
        }
        return ctx;
    }

    @Override
    public ChatResponse exec(AgentContext context) throws Exception {
        if (log.isDebugEnabled()) {
            log.debug("AgentNode calling ChatClient (history size: {})", context.getMessages().size());
        }
        FlowContext<?> shared = currentShared();
        if (beforeModelCall(shared, context)) {
            // Short-circuit (e.g. turn limit reached with a max_turns successor).
            // post() reads the sentinel and routes.
            return null;
        }
        ChatResponse response = invokeModel(shared, context);
        context.setLastResponse(response);
        afterModelCall(shared, context, response);
        return response;
    }

    /**
     * Budget pre-check, turn-limit guard, PROMPT guardrails, context
     * policy, {@link AgentHooks#beforeModelCall} fan-out, and prompt
     * audit. Returns {@code true} when the model call must be skipped
     * (short-circuit).
     *
     * <p>Subclasses may override but should typically call {@code super}
     * first to retain the safety guards.</p>
     */
    protected boolean beforeModelCall(FlowContext<?> shared, AgentContext context) throws Exception {
        // Turn limit: counted per flow run on the shared context so
        // repeated AgentNode visits accumulate correctly.
        if (shared != null && maxTurns > 0) {
            int turnsSoFar = shared.get(FlowContextKeys.AGENT_TURNS, 0);
            if (turnsSoFar >= maxTurns) {
                AuditSinks.emit(auditEvent(shared, "agent.turnLimit")
                        .put("maxTurns", maxTurns)
                        .put("observedTurns", turnsSoFar)
                        .put("hasMaxTurnsSuccessor", successors.containsKey(ACTION_MAX_TURNS))
                        .build());
                if (successors.containsKey(ACTION_MAX_TURNS)) {
                    context.getVariables().put(MAX_TURNS_SIGNAL_KEY, Boolean.TRUE);
                    return true;
                }
                throw new AgentTurnLimitException(maxTurns, turnsSoFar);
            }
        }

        // Budget pre-check: treat missing cost-spent as 0 so a brand-new
        // flow with a positive budget does not get waved through just
        // because the spent slot hasn't been initialised yet.
        if (shared != null) {
            Long budget = shared.get(FlowContextKeys.BUDGET_CENTS);
            if (budget != null) {
                long spent = shared.get(FlowContextKeys.COST_SPENT_CENTS, 0L);
                if (spent >= budget) {
                    AuditSinks.emit(auditEvent(shared, "budget.exceeded")
                            .put("budgetCents", budget)
                            .put("spentCents", spent)
                            .put("phase", "pre")
                            .build());
                    throw new BudgetExceededException(budget, spent);
                }
            }
        }

        // PROMPT guardrails: rewrites take effect against the full history
        // so memory is stored in its redacted form. The context policy
        // then shapes the subset actually sent to the model.
        applyPromptGuardrails(shared, context);
        List<Message> outgoing = contextPolicy.prepare(context.getMessages(), shared);
        if (outgoing == null) outgoing = new ArrayList<>(context.getMessages());
        context.getVariables().put(OUTGOING_MESSAGES_KEY, outgoing);

        // Increment the turn counter now that we're committed to calling
        // the model.
        int turnIndex;
        if (shared != null && maxTurns > 0) {
            int next = shared.get(FlowContextKeys.AGENT_TURNS, 0) + 1;
            shared.put(FlowContextKeys.AGENT_TURNS, next);
            turnIndex = next;
        } else if (shared != null) {
            turnIndex = shared.get(FlowContextKeys.AGENT_TURNS, 0) + 1;
            shared.put(FlowContextKeys.AGENT_TURNS, turnIndex);
        } else {
            turnIndex = 1;
        }

        AuditSinks.emit(auditEvent(shared, "llm.prompt")
                .put("messages", outgoing.size())
                .put("historyMessages", context.getMessages().size())
                .put("turn", turnIndex)
                .put("promptHash", AuditPayloads.hash(digestMessages(outgoing)))
                .build());

        if (!hooks.isEmpty()) {
            hooks.beforeModelCall(new ModelCallContext(context, shared,
                    Collections.unmodifiableList(outgoing), turnIndex, getName()));
        }
        return false;
    }

    /**
     * Issue the Spring AI call. Subclasses that need streaming or a
     * different ChatClient invocation path override this hook alone so
     * they inherit guardrails, budget, and metric handling.
     *
     * <p>The outgoing message list is the one produced by
     * {@link #beforeModelCall} (context policy + PROMPT guardrails
     * applied); subclasses should read it via
     * {@link #resolveOutgoingMessages(AgentContext)} rather than
     * {@link AgentContext#getMessages()}.</p>
     */
    protected ChatResponse invokeModel(FlowContext<?> shared, AgentContext context) throws Exception {
        List<Message> outgoing = resolveOutgoingMessages(context);
        var spec = chatClient.prompt().messages(outgoing);
        spec = attachToolDefinitions(spec, context);
        return spec.call().chatResponse();
    }

    /**
     * Return the message list previously resolved by
     * {@link #beforeModelCall}, falling back to the full history if the
     * sentinel slot isn't populated.
     */
    @SuppressWarnings("unchecked")
    protected List<Message> resolveOutgoingMessages(AgentContext context) {
        Object slot = context.getVariables().get(OUTGOING_MESSAGES_KEY);
        if (slot instanceof List<?>) return (List<Message>) slot;
        return context.getMessages();
    }

    /**
     * When {@link #toolRegistration} is
     * {@link ToolRegistrationMode#DEFINITIONS}, attach definition-only
     * tool callbacks to the request so the model knows what tools it can
     * ask for while leaving actual dispatch to {@link ToolExecutorNode}.
     * A {@link #setTemperature temperature} is sent with or without tools.
     */
    protected org.springframework.ai.chat.client.ChatClient.ChatClientRequestSpec
            attachToolDefinitions(
                    org.springframework.ai.chat.client.ChatClient.ChatClientRequestSpec spec,
                    AgentContext context) {
        List<Tool> tools = toolRegistration == ToolRegistrationMode.DEFINITIONS ? context.getAvailableTools() : null;
        var callbacks = tools == null || tools.isEmpty() ? List.<org.springframework.ai.tool.ToolCallback>of()
                : ToolDefinitions.asDefinitionCallbacks(tools);
        if (callbacks.isEmpty()) {
            return temperature == null ? spec
                    : spec.options(org.springframework.ai.chat.prompt.ChatOptions.builder().temperature(temperature).build());
        }
        ToolCallingChatOptions options = ToolCallingChatOptions.builder()
                .toolCallbacks(callbacks)
                .internalToolExecutionEnabled(false)
                .temperature(temperature)
                .build();
        return spec.options(options);
    }

    /**
     * RESPONSE guardrails, metrics, cost accounting, budget post-check,
     * response audit, and {@link AgentHooks#afterModelCall} /
     * {@link AgentHooks#onTurnEnd} fan-out. The call is a no-op when
     * {@code response} or its primary generation is null.
     */
    protected void afterModelCall(FlowContext<?> shared,
                                  AgentContext context,
                                  ChatResponse response) throws Exception {
        // Remove the per-turn outgoing-messages slot so the next turn
        // re-evaluates the context policy against the (possibly updated)
        // history.
        context.getVariables().remove(OUTGOING_MESSAGES_KEY);

        if (response == null || response.getResult() == null) {
            emitTurnEnd(shared, context, response, 0L, 0L, 0L);
            return;
        }

        AssistantMessage out = response.getResult().getOutput();
        if (out == null) {
            emitTurnEnd(shared, context, response, 0L, 0L, 0L);
            return;
        }

        // RESPONSE guardrails: if a chain rewrites the assistant text, we
        // replace the AssistantMessage with a copy carrying the new text
        // but the original tool calls / metadata so downstream routing
        // still works.
        AssistantMessage rewritten = applyResponseGuardrails(shared, out);
        if (rewritten != null) out = rewritten;

        context.getMessages().add(out);

        long promptTokens = 0, completionTokens = 0, totalTokens = 0;
        if (response.getMetadata() != null && response.getMetadata().getUsage() != null) {
            Usage usage = response.getMetadata().getUsage();
            promptTokens = nonNullLong(usage.getPromptTokens());
            completionTokens = nonNullLong(usage.getCompletionTokens());
            totalTokens = nonNullLong(usage.getTotalTokens());
            EasyFlowMetrics.getRegistry()
                    .counter("easyflow.llm.tokens.prompt", "node", getName())
                    .increment(promptTokens);
            EasyFlowMetrics.getRegistry()
                    .counter("easyflow.llm.tokens.completion", "node", getName())
                    .increment(completionTokens);
            EasyFlowMetrics.getRegistry()
                    .counter("easyflow.llm.tokens.total", "node", getName())
                    .increment(totalTokens);
        }

        long callCost = costEstimator.estimateCents(promptTokens, completionTokens);
        if (shared != null && callCost > 0) {
            long prior = shared.get(FlowContextKeys.COST_SPENT_CENTS, 0L);
            long updated = prior + callCost;
            shared.put(FlowContextKeys.COST_SPENT_CENTS, updated);
            EasyFlowMetrics.getRegistry()
                    .counter("easyflow.llm.cost.cents", "node", getName())
                    .increment(callCost);
            Long budget = shared.get(FlowContextKeys.BUDGET_CENTS);
            if (budget != null && updated > budget) {
                AuditSinks.emit(auditEvent(shared, "budget.exceeded")
                        .put("budgetCents", budget)
                        .put("spentCents", updated)
                        .put("phase", "post")
                        .build());
                throw new BudgetExceededException(budget, updated);
            }
        }

        AuditSinks.emit(auditEvent(shared, "llm.response")
                .put("hasToolCalls", out.hasToolCalls())
                .put("toolCalls", out.hasToolCalls() ? out.getToolCalls().size() : 0)
                .put("promptTokens", promptTokens)
                .put("completionTokens", completionTokens)
                .put("costCents", callCost)
                .put("responseHash", AuditPayloads.hash(out.getText()))
                .build());

        if (!hooks.isEmpty()) {
            int turnIndex = shared != null ? shared.get(FlowContextKeys.AGENT_TURNS, 0) : 0;
            hooks.afterModelCall(new ModelCallContext(context, shared,
                    Collections.unmodifiableList(resolveOutgoingHistoryForHook(context)),
                    turnIndex, getName()), response);
        }
        emitTurnEnd(shared, context, response, promptTokens, completionTokens, callCost);
    }

    private void emitTurnEnd(FlowContext<?> shared, AgentContext context,
                             ChatResponse response, long promptTokens,
                             long completionTokens, long costCents) {
        if (hooks.isEmpty()) return;
        int turnIndex = shared != null ? shared.get(FlowContextKeys.AGENT_TURNS, 0) : 0;
        hooks.onTurnEnd(new TurnSnapshot(context, shared, response, turnIndex,
                promptTokens, completionTokens, costCents));
    }

    /**
     * For hooks observing afterModelCall we return the history the
     * assistant just saw (post-rewrite, pre-trim) — the stored
     * conversation at this point already includes the new assistant
     * message.
     */
    private List<Message> resolveOutgoingHistoryForHook(AgentContext context) {
        return context.getMessages();
    }

    private void applyPromptGuardrails(FlowContext<?> shared, AgentContext context) {
        if (guardrails == null || guardrails.guardrails().isEmpty()) return;
        List<Message> messages = context.getMessages();
        for (int i = 0; i < messages.size(); i++) {
            Message m = messages.get(i);
            String text = m.getText();
            if (text == null || text.isEmpty()) continue;
            String rewritten = guardrails.apply(Guardrail.Stage.PROMPT, text, shared);
            if (rewritten == null || rewritten.equals(text)) continue;
            Message replacement = rebuildWithText(m, rewritten);
            if (replacement != null) messages.set(i, replacement);
        }
    }

    private AssistantMessage applyResponseGuardrails(FlowContext<?> shared, AssistantMessage out) {
        if (guardrails == null || guardrails.guardrails().isEmpty()) return null;
        String text = out.getText();
        if (text == null || text.isEmpty()) return null;
        String rewritten = guardrails.apply(Guardrail.Stage.RESPONSE, text, shared);
        if (rewritten == null || rewritten.equals(text)) return null;
        // Preserve tool calls + metadata so routing in post() still works
        // off rewritten text.
        Map<String, Object> props = out.getMetadata() != null
                ? out.getMetadata() : Map.of();
        return new AssistantMessage(rewritten, props,
                out.getToolCalls() != null ? out.getToolCalls() : List.of());
    }

    /**
     * Rebuild a message with the same role / media / metadata but new text.
     * Returns null for message types we deliberately leave untouched
     * (tool responses, resource-backed messages, etc.).
     */
    private Message rebuildWithText(Message original, String newText) {
        if (original instanceof UserMessage um) {
            return UserMessage.builder()
                    .text(newText)
                    .media(um.getMedia() != null ? um.getMedia() : new ArrayList<>())
                    .metadata(um.getMetadata() != null ? um.getMetadata() : Map.of())
                    .build();
        }
        if (original instanceof SystemMessage sm) {
            // SystemMessage has no public constructor that preserves metadata
            // for text-based messages beyond the string ctor; that's OK — the
            // SystemMessage superclass copies metadata from the new one.
            return new SystemMessage(newText);
        }
        if (original instanceof AssistantMessage am) {
            Map<String, Object> props = am.getMetadata() != null ? am.getMetadata() : Map.of();
            return new AssistantMessage(newText, props,
                    am.getToolCalls() != null ? am.getToolCalls() : List.of());
        }
        // Tool responses and other message shapes: don't rewrite at PROMPT.
        return null;
    }

    private static long nonNullLong(Number v) {
        return v != null ? v.longValue() : 0L;
    }

    private static String digestMessages(java.util.List<Message> messages) {
        StringBuilder sb = new StringBuilder();
        for (Message m : messages) {
            sb.append(m.getMessageType()).append(':').append(m.getText()).append('\n');
        }
        return sb.toString();
    }

    @Override
    public String post(FlowContext<?> shared, AgentContext context, ChatResponse execRes) {
        if (Boolean.TRUE.equals(context.getVariables().remove(MAX_TURNS_SIGNAL_KEY))) {
            return ACTION_MAX_TURNS;
        }
        if (execRes == null || execRes.getResult() == null) {
            return "default";
        }
        Generation generation = execRes.getResult();
        AssistantMessage output = generation.getOutput();
        if (output == null) {
            return "default";
        }
        if (output.hasToolCalls()) {
            if (log.isDebugEnabled()) {
                log.debug("Agent produced {} tool call(s)", output.getToolCalls().size());
            }
            return "call_tool";
        }
        return "default";
    }
}
