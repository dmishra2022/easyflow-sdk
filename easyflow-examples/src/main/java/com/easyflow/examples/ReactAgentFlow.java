package com.easyflow.examples;

import com.easyflow.EasyFlow;
import com.easyflow.agent.AgentContext;
import com.easyflow.agent.AgentContextAccess;
import com.easyflow.agent.AgentNode;
import com.easyflow.agent.Tool;
import com.easyflow.agent.ToolExecutorNode;
import com.easyflow.core.Flow;
import com.easyflow.core.FlowContext;
import com.easyflow.harness.AgentHarness;
import com.easyflow.harness.AgentRequest;
import com.easyflow.harness.AgentResult;
import com.easyflow.harness.HarnessAgentNode;
import com.easyflow.harness.Limits;
import org.springframework.ai.chat.client.ChatClient;

import java.util.Arrays;
import java.util.List;

/**
 * Example: ReAct (Reason + Act) Agent Flow.
 *
 * <p>Phase 8 rebuilds this example on top of {@link AgentHarness}: the
 * canonical ReAct reason/act loop is now what the harness runs by
 * default, so the whole example collapses into a single
 * {@link HarnessAgentNode} wrapped in a trivial {@link Flow}. The
 * pre-harness {@link #build(AgentNode, ToolExecutorNode)} entry point
 * is kept for backwards compatibility — no existing caller breaks — but
 * all control knobs (turn limits, guardrails, cost budget, context
 * policy, autonomy) are now on the harness builder.</p>
 *
 * <pre>
 *   thinkNode --post-&gt; "call_tool" --&gt; toolNode --post-&gt; "return_to_agent" --&gt; thinkNode
 *                      \-------------- "default" ----------------------------&gt; END
 * </pre>
 */
public class ReactAgentFlow {

    /**
     * Build a ReAct agent flow using the fluent DSL.
     *
     * <p>Kept as a compatibility shim; new code should prefer
     * {@link #harness(ChatClient, Tool...)} which gives you the same
     * loop but with every harness control (guardrails, budget, limits)
     * available on the builder.</p>
     */
    public static Flow build(AgentNode thinkNode, ToolExecutorNode toolNode) {
        return EasyFlow.flow()
            .start(thinkNode)
            .then(toolNode, "call_tool")
            .then(thinkNode, "return_to_agent")
            .build();
    }

    /**
     * Build a ReAct agent flow with a tool and return a fully-prepared
     * {@link AgentContext} containing that tool. Callers should attach the
     * returned context to the shared {@link FlowContext} via
     * {@link AgentContextAccess#set(FlowContext, AgentContext)} before
     * invoking {@link Flow#run(FlowContext)}.
     */
    public static Prepared buildWithTool(AgentNode thinkNode,
                                         ToolExecutorNode toolNode,
                                         Tool searchTool) {
        AgentContext context = new AgentContext();
        context.getAvailableTools().add(searchTool);
        Flow flow = build(thinkNode, toolNode);
        return new Prepared(flow, context);
    }

    /* ------------------------------------------------------------------ */
    /*  Harness-backed entry points                                        */
    /* ------------------------------------------------------------------ */

    /**
     * Preferred entry point: build a {@link AgentHarness} that runs the
     * ReAct loop with the supplied tools. Defaults to {@link Limits#defaults()}
     * (8 turns, 40 tool calls, 3 consecutive errors) — override with
     * {@link #harness(ChatClient, List, Limits)} for tighter bounds.
     */
    public static AgentHarness harness(ChatClient chatClient, Tool... tools) {
        return harness(chatClient, Arrays.asList(tools), Limits.defaults());
    }

    /**
     * Build a ReAct {@link AgentHarness} with explicit {@link Limits}
     * (useful for tests that want to prove the turn / tool-call caps
     * fire without waiting for the defaults).
     */
    public static AgentHarness harness(ChatClient chatClient,
                                       List<? extends Tool> tools,
                                       Limits limits) {
        return AgentHarness.builder(chatClient)
                .name("react")
                .systemPrompt(SYSTEM_PROMPT)
                .tools(tools)
                .limits(limits)
                .build();
    }

    /**
     * Convenience: run a one-shot ReAct conversation and return the
     * agent's final text. Delegates to
     * {@link AgentHarness#run(String)} — see {@link AgentResult} for the
     * full structured response (trajectory, usage, stop reason).
     */
    public static AgentResult run(ChatClient chatClient,
                                  String userInput,
                                  Tool... tools) {
        return harness(chatClient, tools).run(userInput);
    }

    /**
     * Expose the harness as a {@link HarnessAgentNode} so callers can
     * embed the full ReAct loop inside a larger {@link Flow} — this is
     * the replacement path for {@link #build(AgentNode, ToolExecutorNode)}
     * when the surrounding flow wants the limits / budget / guardrails
     * the harness supplies.
     */
    public static HarnessAgentNode asFlowNode(ChatClient chatClient, Tool... tools) {
        return harness(chatClient, tools).asNode();
    }

    /**
     * A ReAct {@link Flow} together with its pre-built {@link AgentContext}.
     *
     * @param flow         the executable flow
     * @param agentContext an agent context pre-populated with the configured tools
     */
    public record Prepared(Flow flow, AgentContext agentContext) {

        /** Install the context and run the flow. */
        public String run(FlowContext<?> shared) throws Exception {
            AgentContextAccess.set(shared, agentContext);
            return flow.run(shared);
        }
    }

    /**
     * System prompt used by the harness entry points. Short and
     * deliberately generic — ReAct is the pattern, not the domain.
     */
    private static final String SYSTEM_PROMPT =
            "You are a ReAct agent. Think step-by-step and call tools when "
            + "they help answer the user's question. When you have enough "
            + "information, stop calling tools and give the final answer.";

    /**
     * Light convenience to drive a request through the harness-backed
     * entry point with explicit identity. Useful in demos / smoke tests
     * where the surrounding host app wants the trajectory and cost
     * surfaced alongside the final text.
     */
    public static AgentResult run(AgentHarness harness,
                                  AgentRequest request) {
        return harness.run(request);
    }
}
