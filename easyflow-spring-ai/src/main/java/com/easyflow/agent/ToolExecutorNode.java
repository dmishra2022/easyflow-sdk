package com.easyflow.agent;

import com.easyflow.agent.hook.AgentHooks;
import com.easyflow.agent.hook.ToolCallContext;
import com.easyflow.agent.hook.ToolCallDecision;
import com.easyflow.agent.hook.ToolCallOutcome;
import com.easyflow.audit.AuditPayloads;
import com.easyflow.audit.AuditSinks;
import com.easyflow.autonomy.AutonomyApprovals;
import com.easyflow.autonomy.AutonomyPolicy;
import com.easyflow.autonomy.AutonomyViolationException;
import com.easyflow.core.FlowContext;
import com.easyflow.core.FlowContextKeys;
import com.easyflow.core.Node;
import com.easyflow.exception.ToolCallLimitException;
import com.easyflow.exception.ToolExecutionException;
import com.easyflow.guardrail.Guardrail;
import com.easyflow.guardrail.GuardrailChain;
import com.easyflow.tool.JsonSchemaArgumentValidator;
import com.easyflow.tool.ToolInvocationContext;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.chat.model.ChatResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Executes tool calls requested by an {@link AgentNode}.
 *
 * <p>Reads the last {@link ChatResponse} from the shared {@link AgentContext},
 * iterates every tool call reported by the LLM, resolves each one by name
 * against the tools registered on the context, parses the JSON argument
 * payload into a {@code Map<String, Object>}, runs it through the
 * {@code TOOL_ARGS} guardrail chain, optionally validates the arguments
 * against the tool's {@link Tool#argumentSchema() JSON Schema}, enforces
 * the current {@link AutonomyPolicy}, invokes
 * {@link Tool#execute(Map, ToolInvocationContext)} with the caller's
 * identity, runs the result through the {@code TOOL_RESULT} guardrail
 * chain, and appends a {@link ToolResponseMessage} back to the
 * conversation so the agent can continue reasoning.</p>
 *
 * <p>Routing: {@code "return_to_agent"} if at least one tool executed,
 * else {@code "default"}. Behaviour on failure is controlled by
 * {@link #setFailOnMissingTool(boolean)} and
 * {@link #setFailOnToolError(boolean)}.</p>
 *
 * <p>Safety limits:</p>
 * <ul>
 *   <li>{@link #setMaxToolCalls(int)} — hard cap on total tool
 *       invocations per flow run (counted across visits to this node).</li>
 *   <li>{@link #setMaxConsecutiveToolErrors(int)} — stops a runaway loop
 *       where a tool keeps failing and the agent keeps retrying.</li>
 * </ul>
 */
public class ToolExecutorNode extends Node<ToolExecutorNode.Prep, Boolean> {
    private static final Logger log = LoggerFactory.getLogger(ToolExecutorNode.class);

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();
    private static final TypeReference<Map<String, Object>> MAP_TYPE =
            new TypeReference<>() {};

    private boolean failOnMissingTool = false;
    private boolean failOnToolError = true;
    private ToolArgumentValidator argumentValidator = JsonSchemaArgumentValidator::validate;
    private GuardrailChain guardrails = new GuardrailChain();
    private int maxToolCalls = 0; // 0 = unlimited
    private int maxConsecutiveToolErrors = 0; // 0 = unlimited
    private AgentHooks hooks = AgentHooks.EMPTY;

    /**
     * Internal prep payload bundling the per-run agent context with the
     * caller's invocation context and the flow id snapshot used by
     * {@link #exec(Prep)} for audit emission.
     */
    public record Prep(AgentContext agentContext, ToolInvocationContext invocation, String flowId) {}

    /**
     * Pluggable argument validator used when a tool exposes a
     * {@link Tool#argumentSchema()}. Supply a JSON-Schema-aware
     * implementation to enforce schemas; the default is a no-op.
     */
    @FunctionalInterface
    public interface ToolArgumentValidator {
        /** No-op validator; accepts every argument map. */
        ToolArgumentValidator NOOP = (schema, args) -> {};

        /**
         * Throw {@link ToolExecutionException} (or any {@link RuntimeException})
         * when the arguments do not match the schema.
         */
        void validate(String schema, Map<String, Object> arguments);
    }

    public boolean isFailOnMissingTool() { return failOnMissingTool; }

    public void setFailOnMissingTool(boolean failOnMissingTool) {
        this.failOnMissingTool = failOnMissingTool;
    }

    public boolean isFailOnToolError() { return failOnToolError; }

    public void setFailOnToolError(boolean failOnToolError) {
        this.failOnToolError = failOnToolError;
    }

    public ToolArgumentValidator getArgumentValidator() { return argumentValidator; }

    public void setArgumentValidator(ToolArgumentValidator argumentValidator) {
        this.argumentValidator = argumentValidator != null
                ? argumentValidator
                : ToolArgumentValidator.NOOP;
    }

    public GuardrailChain getGuardrails() { return guardrails; }

    /** Guardrail chain applied to tool arguments and results. Never null. */
    public ToolExecutorNode setGuardrails(GuardrailChain guardrails) {
        this.guardrails = guardrails != null ? guardrails : new GuardrailChain();
        return this;
    }

    public int getMaxToolCalls() { return maxToolCalls; }

    /**
     * Hard cap on total tool invocations the enclosing flow may make.
     * {@code <= 0} disables the limit. The counter lives on the shared
     * {@link FlowContext} so it accumulates across repeated visits to
     * this node within a single flow run.
     */
    public ToolExecutorNode setMaxToolCalls(int maxToolCalls) {
        this.maxToolCalls = maxToolCalls;
        return this;
    }

    public int getMaxConsecutiveToolErrors() { return maxConsecutiveToolErrors; }

    /**
     * Hard cap on back-to-back tool errors. A successful tool invocation
     * resets the counter. {@code <= 0} disables the limit.
     */
    public ToolExecutorNode setMaxConsecutiveToolErrors(int maxConsecutiveToolErrors) {
        this.maxConsecutiveToolErrors = maxConsecutiveToolErrors;
        return this;
    }

    public AgentHooks getHooks() { return hooks; }

    /** Attach lifecycle hooks (shared with the surrounding {@link AgentNode}). */
    public ToolExecutorNode setHooks(AgentHooks hooks) {
        this.hooks = hooks != null ? hooks : AgentHooks.EMPTY;
        return this;
    }

    @Override
    public Prep prep(FlowContext<?> shared) {
        return new Prep(
                AgentContextAccess.get(shared),
                ToolInvocationContext.from(shared),
                shared != null ? shared.get(FlowContextKeys.FLOW_ID) : null);
    }

    @Override
    public Boolean exec(Prep prep) throws Exception {
        AgentContext context = prep.agentContext();
        ToolInvocationContext invocation = prep.invocation();
        if (context == null) {
            log.warn("ToolExecutorNode invoked with no AgentContext on the FlowContext; nothing to do");
            return false;
        }

        ChatResponse lastResp = context.getLastResponse();
        if (lastResp == null || lastResp.getResult() == null) {
            return false;
        }

        AssistantMessage output = lastResp.getResult().getOutput();
        if (output == null || !output.hasToolCalls()) {
            return false;
        }

        FlowContext<?> shared = currentShared();
        Map<String, Tool> toolRegistry = buildRegistry(context);
        List<AssistantMessage.ToolCall> toolCalls = output.getToolCalls();

        List<ToolResponseMessage.ToolResponse> responses = new ArrayList<>(toolCalls.size());
        boolean anyExecuted = false;

        for (int callIdx = 0; callIdx < toolCalls.size(); callIdx++) {
            AssistantMessage.ToolCall call = toolCalls.get(callIdx);
            String name = call.name();
            String id = call.id();

            // Pre-flight: have we exceeded the total tool-call cap?
            if (maxToolCalls > 0 && shared != null) {
                int priorCalls = shared.get(FlowContextKeys.AGENT_TOOL_CALLS, 0);
                if (priorCalls >= maxToolCalls) {
                    emitToolAudit(prep, "tool.callLimit", name,
                            "callId", id,
                            "limit", maxToolCalls,
                            "observed", priorCalls);
                    throw new ToolCallLimitException(
                            ToolCallLimitException.Kind.TOTAL_CALLS, maxToolCalls, priorCalls);
                }
            }

            Tool tool = toolRegistry.get(name);

            if (tool == null) {
                String msg = "Tool '" + name + "' is not registered on the AgentContext";
                log.warn(msg);
                if (failOnMissingTool) {
                    throw new ToolExecutionException(name, "Tool not found", null);
                }
                responses.add(new ToolResponseMessage.ToolResponse(id, name,
                        "{\"error\":\"" + msg + "\"}"));
                continue;
            }

            Map<String, Object> arguments = parseArguments(name, call.arguments());

            // TOOL_ARGS guardrails: serialize args, run chain, parse back.
            // Rewrites take effect so a chain can redact PII before the
            // tool ever sees the argument payload.
            arguments = applyToolArgsGuardrails(shared, name, arguments);

            // beforeToolCall hook — may deny / rewrite / short-circuit.
            boolean forceApproval = false;
            if (!hooks.isEmpty()) {
                ToolCallContext hctx = new ToolCallContext(
                        context, shared, call, tool, arguments, callIdx);
                ToolCallDecision decision = hooks.beforeToolCall(hctx);
                if (decision == null) decision = ToolCallDecision.proceed();
                switch (decision.action()) {
                    case DENY -> {
                        emitToolAudit(prep, "hook.deny", name,
                                "callId", id, "reason", decision.reason());
                        String errJson = "{\"error\":\"" + safeStr(decision.reason()) + "\"}";
                        responses.add(new ToolResponseMessage.ToolResponse(id, name, errJson));
                        hooks.afterToolCall(hctx,
                                new ToolCallOutcome(false, errJson,
                                        new ToolExecutionException(name, decision.reason(), null),
                                        0L, false));
                        continue;
                    }
                    case SHORT_CIRCUIT -> {
                        emitToolAudit(prep, "hook.shortCircuit", name,
                                "callId", id,
                                "resultHash", AuditPayloads.hash(decision.shortCircuitResult()));
                        String guarded = applyToolResultGuardrails(shared, name,
                                decision.shortCircuitResult());
                        responses.add(new ToolResponseMessage.ToolResponse(id, name,
                                guarded != null ? guarded : ""));
                        anyExecuted = true;
                        resetConsecutiveErrorCounter(shared);
                        hooks.afterToolCall(hctx, ToolCallOutcome.shortCircuited(guarded));
                        continue;
                    }
                    case REPLACE_ARGUMENTS -> {
                        emitToolAudit(prep, "hook.replaceArgs", name, "callId", id);
                        arguments = new LinkedHashMap<>(decision.newArguments());
                    }
                    case REQUIRE_APPROVAL -> forceApproval = true;
                    case PROCEED -> { /* no-op */ }
                }
            }

            // Autonomy policy check.
            AutonomyPolicy policy = AutonomyPolicy.current(shared);
            AutonomyDecision ad = forceApproval
                    ? (AutonomyApprovals.isGranted(shared, name)
                            ? AutonomyDecision.ALLOW : AutonomyDecision.NEEDS_APPROVAL)
                    : evaluateAutonomy(policy, name, tool, shared);
            if (ad == AutonomyDecision.BLOCK) {
                emitToolAudit(prep, "autonomy.block", name,
                        "callId", id, "level", policy.level().name(),
                        "readOnly", tool.readOnly());
                if (failOnToolError) {
                    throw new AutonomyViolationException(policy.level(), name,
                            "autonomy level " + policy.level() + " denies this tool");
                }
                responses.add(new ToolResponseMessage.ToolResponse(id, name,
                        "{\"error\":\"autonomy level " + policy.level()
                                + " denies this tool\"}"));
                continue;
            }
            if (ad == AutonomyDecision.NEEDS_APPROVAL) {
                emitToolAudit(prep, "autonomy.needsApproval", name,
                        "callId", id);
                if (failOnToolError) {
                    throw new AutonomyViolationException(policy.level(), name,
                            "destructive tool requires explicit approval");
                }
                responses.add(new ToolResponseMessage.ToolResponse(id, name,
                        "{\"error\":\"destructive tool requires approval\"}"));
                continue;
            }

            if (tool.trustedOnly()) {
                String tainted = findTaintedArgument(shared, arguments,
                        tool.untrustedAwareArguments());
                if (tainted != null) {
                    log.warn("Tool '{}' is trustedOnly but received untrusted content via argument '{}'",
                            name, tainted);
                    emitToolAudit(prep, "taint.block", name,
                            "callId", id,
                            "argument", tainted);
                    if (failOnToolError) {
                        throw new ToolExecutionException(name,
                                "Untrusted content blocked for trustedOnly tool argument '" + tainted + "'",
                                null);
                    }
                    responses.add(new ToolResponseMessage.ToolResponse(id, name,
                            "{\"error\":\"untrusted content blocked for trustedOnly tool\"}"));
                    continue;
                }
            }

            String schema = tool.argumentSchema();
            if (schema != null && !schema.isBlank()) {
                try {
                    argumentValidator.validate(schema, arguments);
                } catch (RuntimeException ve) {
                    log.warn("Tool '{}' argument schema violation: {}", name, ve.getMessage());
                    if (failOnToolError) {
                        throw new ToolExecutionException(name, "Argument schema violation", ve);
                    }
                    responses.add(new ToolResponseMessage.ToolResponse(id, name,
                            "{\"error\":\"schema: " + safeMsg(ve) + "\"}"));
                    continue;
                }
            }

            // From this point on we count the tool call against the cap:
            // even a failure counts because it still cost us a round-trip.
            incrementToolCallCounter(shared);

            emitToolAudit(prep, "tool.call", name,
                    "callId", id,
                    "argsHash", AuditPayloads.hash(call.arguments()));

            ToolCallContext hookCtx = hooks.isEmpty() ? null
                    : new ToolCallContext(context, shared, call, tool, arguments, callIdx);

            long startNs = System.nanoTime();
            try {
                String result = tool.execute(arguments, invocation);
                long durationMs = (System.nanoTime() - startNs) / 1_000_000L;
                if (log.isDebugEnabled()) {
                    log.debug("Tool '{}' executed with args {} -> {}", name, arguments, result);
                }

                // TOOL_RESULT guardrails. Allow redaction / truncation of
                // tool output before it goes back into the agent's context.
                String guardedResult = applyToolResultGuardrails(shared, name, result);

                responses.add(new ToolResponseMessage.ToolResponse(id, name,
                        guardedResult != null ? guardedResult : ""));
                anyExecuted = true;
                resetConsecutiveErrorCounter(shared);
                emitToolAudit(prep, "tool.result", name,
                        "callId", id,
                        "resultHash", AuditPayloads.hash(guardedResult));
                if (hookCtx != null) {
                    hooks.afterToolCall(hookCtx,
                            ToolCallOutcome.success(guardedResult, durationMs));
                }
            } catch (Exception e) {
                long durationMs = (System.nanoTime() - startNs) / 1_000_000L;
                log.error("Tool '{}' execution failed", name, e);
                emitToolAudit(prep, "tool.error", name,
                        "callId", id,
                        "error", e.getClass().getSimpleName(),
                        "message", e.getMessage());
                if (hookCtx != null) {
                    hooks.afterToolCall(hookCtx, ToolCallOutcome.error(e, durationMs));
                }
                int consecutive = incrementConsecutiveErrorCounter(shared);
                if (maxConsecutiveToolErrors > 0 && consecutive >= maxConsecutiveToolErrors) {
                    emitToolAudit(prep, "tool.errorLimit", name,
                            "callId", id,
                            "limit", maxConsecutiveToolErrors,
                            "observed", consecutive);
                    throw new ToolCallLimitException(
                            ToolCallLimitException.Kind.CONSECUTIVE_ERRORS,
                            maxConsecutiveToolErrors, consecutive);
                }
                if (failOnToolError) {
                    throw new ToolExecutionException(name, "Tool execution failed", e);
                }
                responses.add(new ToolResponseMessage.ToolResponse(id, name,
                        "{\"error\":\"" + safeMsg(e) + "\"}"));
            }
        }

        if (!responses.isEmpty()) {
            context.getMessages().add(new ToolResponseMessage(responses));
        }

        return anyExecuted;
    }

    @Override
    public String post(FlowContext<?> shared, Prep prep, Boolean executed) {
        return Boolean.TRUE.equals(executed) ? "return_to_agent" : "default";
    }

    /** Decision returned by the autonomy evaluator. */
    private enum AutonomyDecision { ALLOW, BLOCK, NEEDS_APPROVAL }

    /**
     * Encode the 4-tier autonomy ladder:
     * <ul>
     *   <li>{@code FULL_AUTONOMY} — any tool.</li>
     *   <li>{@code ACT_WITH_APPROVAL} — destructive tools need
     *       {@link AutonomyApprovals} approval, everything else runs.</li>
     *   <li>{@code SUGGEST} — destructive tools blocked, everything else
     *       runs.</li>
     *   <li>{@code OBSERVE} — read-only, non-destructive tools only;
     *       everything else blocked. Read-only is determined by
     *       {@link Tool#readOnly()}.</li>
     * </ul>
     */
    private static AutonomyDecision evaluateAutonomy(AutonomyPolicy policy,
                                                     String name,
                                                     Tool tool,
                                                     FlowContext<?> shared) {
        boolean destructive = policy.isDestructive(name);
        boolean readOnly = tool != null && tool.readOnly();
        return switch (policy.level()) {
            case FULL_AUTONOMY -> AutonomyDecision.ALLOW;
            case ACT_WITH_APPROVAL -> {
                if (!destructive) yield AutonomyDecision.ALLOW;
                yield AutonomyApprovals.isGranted(shared, name)
                        ? AutonomyDecision.ALLOW
                        : AutonomyDecision.NEEDS_APPROVAL;
            }
            case SUGGEST -> destructive
                    ? AutonomyDecision.BLOCK
                    : AutonomyDecision.ALLOW;
            case OBSERVE -> (readOnly && !destructive)
                    ? AutonomyDecision.ALLOW
                    : AutonomyDecision.BLOCK;
        };
    }

    private Map<String, Object> applyToolArgsGuardrails(FlowContext<?> shared,
                                                        String toolName,
                                                        Map<String, Object> arguments) {
        if (guardrails == null || guardrails.guardrails().isEmpty() || arguments == null) {
            return arguments;
        }
        String serialized;
        try {
            serialized = OBJECT_MAPPER.writeValueAsString(arguments);
        } catch (Exception serFail) {
            // Can't guardrail what we can't serialize; let the arguments
            // through unmodified rather than error out of a safety check.
            log.debug("Could not serialise arguments for tool '{}' for TOOL_ARGS guardrails", toolName);
            return arguments;
        }
        String rewritten = guardrails.apply(Guardrail.Stage.TOOL_ARGS, serialized, shared);
        if (rewritten == null || rewritten.equals(serialized)) return arguments;
        try {
            return OBJECT_MAPPER.readValue(rewritten, MAP_TYPE);
        } catch (Exception parseFail) {
            // If the guardrail chain produced something we can't re-parse,
            // wrap the rewritten text so the tool still sees *something*
            // (and the author can spot the mismatch).
            log.warn("TOOL_ARGS guardrail produced non-JSON output for tool '{}'; " +
                    "wrapping in _raw", toolName);
            Map<String, Object> fallback = new LinkedHashMap<>();
            fallback.put("_raw", rewritten);
            return fallback;
        }
    }

    private String applyToolResultGuardrails(FlowContext<?> shared,
                                             String toolName,
                                             String result) {
        if (guardrails == null || guardrails.guardrails().isEmpty()) return result;
        if (result == null || result.isEmpty()) return result;
        return guardrails.apply(Guardrail.Stage.TOOL_RESULT, result, shared);
    }

    private static void incrementToolCallCounter(FlowContext<?> shared) {
        if (shared == null) return;
        int prior = shared.get(FlowContextKeys.AGENT_TOOL_CALLS, 0);
        shared.put(FlowContextKeys.AGENT_TOOL_CALLS, prior + 1);
    }

    private static void resetConsecutiveErrorCounter(FlowContext<?> shared) {
        if (shared == null) return;
        shared.put(FlowContextKeys.AGENT_CONSECUTIVE_TOOL_ERRORS, 0);
    }

    private static int incrementConsecutiveErrorCounter(FlowContext<?> shared) {
        if (shared == null) return 1;
        int prior = shared.get(FlowContextKeys.AGENT_CONSECUTIVE_TOOL_ERRORS, 0);
        int updated = prior + 1;
        shared.put(FlowContextKeys.AGENT_CONSECUTIVE_TOOL_ERRORS, updated);
        return updated;
    }

    private static Map<String, Tool> buildRegistry(AgentContext context) {
        Map<String, Tool> registry = new LinkedHashMap<>();
        List<Tool> tools = context.getAvailableTools();
        if (tools != null) {
            for (Tool tool : tools) {
                registry.put(tool.getName(), tool);
            }
        }
        return registry;
    }

    private static Map<String, Object> parseArguments(String toolName, String arguments) {
        if (arguments == null || arguments.isBlank()) {
            return Collections.emptyMap();
        }
        try {
            return OBJECT_MAPPER.readValue(arguments, MAP_TYPE);
        } catch (Exception e) {
            log.warn("Could not parse arguments for tool '{}' as JSON object: {}",
                    toolName, arguments);
            Map<String, Object> fallback = new LinkedHashMap<>();
            fallback.put("_raw", arguments);
            return fallback;
        }
    }

    /**
     * Return the name of the first argument whose value matches an
     * untrusted attribute stored on {@code shared}; {@code null} when all
     * argument values look safe or {@code shared} has no taint markers.
     */
    private static String findTaintedArgument(FlowContext<?> shared,
                                              Map<String, Object> arguments,
                                              java.util.List<String> allowedUntrusted) {
        if (shared == null) return null;
        java.util.Set<String> taintedKeys = shared.untrustedKeys();
        if (taintedKeys == null || taintedKeys.isEmpty()) return null;

        java.util.Set<String> allowed = allowedUntrusted != null
                ? new java.util.HashSet<>(allowedUntrusted)
                : java.util.Collections.emptySet();

        // Collect the tainted values so we can compare argument values against them.
        java.util.List<Object> taintedValues = new java.util.ArrayList<>();
        for (String k : taintedKeys) {
            Object v = shared.getAttribute(k);
            if (v != null) taintedValues.add(v);
        }
        if (taintedValues.isEmpty()) return null;

        for (Map.Entry<String, Object> arg : arguments.entrySet()) {
            if (allowed.contains(arg.getKey())) continue;
            Object v = arg.getValue();
            if (v == null) continue;
            String s = String.valueOf(v);
            for (Object t : taintedValues) {
                String ts = String.valueOf(t);
                if (!ts.isEmpty() && s.contains(ts)) return arg.getKey();
            }
        }
        return null;
    }

    private static String safeMsg(Exception e) {
        String m = e.getMessage();
        if (m == null) return e.getClass().getSimpleName();
        return m.replace("\"", "'");
    }

    private static String safeStr(String s) {
        return s != null ? s.replace("\"", "'") : "";
    }

    private void emitToolAudit(Prep prep, String type, String toolName, Object... kv) {
        com.easyflow.audit.AuditEvent.Builder b = com.easyflow.audit.AuditEvent.builder(type)
                .nodeName(getName())
                .flowId(prep.flowId());
        ToolInvocationContext inv = prep.invocation();
        if (inv != null) {
            inv.actorId().ifPresent(b::actorId);
            inv.tenantId().ifPresent(b::tenantId);
            inv.correlationId().ifPresent(b::correlationId);
            inv.caseId().ifPresent(b::caseId);
        }
        b.put("tool", toolName);
        for (int i = 0; i + 1 < kv.length; i += 2) {
            if (kv[i] != null) b.put(kv[i].toString(), kv[i + 1]);
        }
        AuditSinks.emit(b.build());
    }
}
