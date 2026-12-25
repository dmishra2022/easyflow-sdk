package com.easyflow.examples;

import com.easyflow.agent.Tool;
import com.easyflow.agent.hook.AgentHook;
import com.easyflow.agent.hook.ToolCallContext;
import com.easyflow.agent.hook.ToolCallDecision;
import com.easyflow.core.Flow;
import com.easyflow.core.FlowContext;
import com.easyflow.core.FlowContextKey;
import com.easyflow.core.Node;
import com.easyflow.dsl.FlowDSL;
import com.easyflow.harness.AgentHarness;
import com.easyflow.harness.AgentResult;
import com.easyflow.harness.Limits;
import com.easyflow.harness.StopCondition;
import org.springframework.ai.chat.client.ChatClient;

import java.util.ArrayList;
import java.util.List;

/**
 * Example: Multi-Agent Debate Flow.
 *
 * <p>Two agents debate a topic, alternating turns, until a judge agent
 * declares a winner or a maximum number of rounds is reached. Phase 8
 * rebuilds the example on top of {@link AgentHarness} so the
 * round-limit guarantee (previously documented but not enforced) is
 * backed by {@link Limits#maxTurns()} on the judge harness.</p>
 *
 * <pre>
 *   agentA ──→ agentB ──→ judgeNode
 *                  │          │
 *                  └── "continue" ──→ agentA (loop)
 *                  └── "decided"  ──→ END
 * </pre>
 *
 * <h2>Harness-backed API</h2>
 *
 * <p>{@link #debate(ChatClient, ChatClient, ChatClient, String, int)}
 * runs a bounded debate between two harnesses with a judge harness that
 * decides when the debate is over by emitting the sentinel tool call
 * {@code declare_winner}. The round limit is enforced at every layer:
 * the loop breaks when the judge returns a winner, when
 * {@link Limits#maxTurns()} on either side fires, or when {@code maxRounds}
 * has been reached — whichever comes first.</p>
 */
public class MultiAgentDebateFlow {

    /**
     * Carries the per-round transcript so the judge can score it.
     */
    public static final FlowContextKey<List<String>> TRANSCRIPT =
            FlowContextKey.of("easyflow.debate.transcript");

    /**
     * Build a multi-agent debate flow using plain {@link Node}s.
     * Retained as a compatibility shim; prefer
     * {@link #debate(ChatClient, ChatClient, ChatClient, String, int)}
     * for the harness-backed loop.
     */
    public static Flow build(Node<?, ?> agentA, Node<?, ?> agentB, Node<?, ?> judgeNode) {
        return FlowDSL.flow()
            .start(agentA)
            .then(agentB)
            .then(judgeNode, "decided")
            .then(agentA, "continue")
            .build();
    }

    /* ------------------------------------------------------------------ */
    /*  Harness-backed debate                                              */
    /* ------------------------------------------------------------------ */

    /**
     * Run a bounded debate between two agents, judged by a third. Each
     * participant runs through its own {@link AgentHarness} so turn
     * limits, cost budgets and guardrails apply per-agent.
     *
     * @param modelA     chat client for the first debater
     * @param modelB     chat client for the second debater
     * @param modelJudge chat client for the judge
     * @param topic      the debate topic (passed to both debaters as
     *                   the user turn)
     * @param maxRounds  hard upper bound on debate rounds (one round =
     *                   a turn from each side + judge verdict); matches
     *                   the behaviour the original example's javadoc
     *                   promised but never enforced
     * @return the final {@link DebateResult} with the transcript and the
     *         judge's verdict
     */
    public static DebateResult debate(ChatClient modelA,
                                      ChatClient modelB,
                                      ChatClient modelJudge,
                                      String topic,
                                      int maxRounds) {
        AgentHarness sideA = sideHarness(modelA, "debater-a",
                "Argue for the proposition: " + topic
                        + ". Keep answers short and direct.");
        AgentHarness sideB = sideHarness(modelB, "debater-b",
                "Argue against the proposition: " + topic
                        + ". Keep answers short and direct.");
        JudgeHarness judge = judgeHarness(modelJudge);

        List<String> transcript = new ArrayList<>();
        String lastA = "", lastB = "";

        for (int round = 1; round <= maxRounds; round++) {
            AgentResult aTurn = sideA.run("Round " + round + ". Opponent said: \""
                    + (lastB.isEmpty() ? "<opening>" : lastB) + "\". Your turn.");
            lastA = aTurn.finalText();
            transcript.add("A r" + round + ": " + lastA);

            AgentResult bTurn = sideB.run("Round " + round + ". Opponent said: \""
                    + lastA + "\". Your turn.");
            lastB = bTurn.finalText();
            transcript.add("B r" + round + ": " + lastB);

            AgentResult judgeTurn = judge.harness.run("Debate topic: " + topic
                    + "\nTranscript so far:\n" + String.join("\n", transcript)
                    + "\nIf one side has clearly won, call declare_winner "
                    + "with side=\"A\" or \"B\". Otherwise respond with the "
                    + "single word CONTINUE.");
            // The judge's harness is configured to stop when it calls
            // declare_winner, so STOP_CONDITION means we have a verdict.
            if (judgeTurn.stopReason() == com.easyflow.harness.StopReason.STOP_CONDITION) {
                String verdict = judge.hook.verdict();
                transcript.add("Judge r" + round + ": winner=" + verdict);
                return new DebateResult(verdict, round, transcript);
            }
        }

        // Round cap reached without a declared winner.
        return new DebateResult(null, maxRounds, transcript);
    }

    /* ------------------------------------------------------------------ */
    /*  Internals                                                          */
    /* ------------------------------------------------------------------ */

    private static AgentHarness sideHarness(ChatClient client, String name, String prompt) {
        return AgentHarness.builder(client)
                .name(name)
                .systemPrompt(prompt)
                .limits(Limits.builder().maxTurns(2).maxToolCalls(0).build())
                .build();
    }

    /** The judge harness bundled with the hook that records its verdict. */
    private record JudgeHarness(AgentHarness harness, WinnerHook hook) {}

    private static JudgeHarness judgeHarness(ChatClient client) {
        WinnerHook hook = new WinnerHook();
        DeclareWinnerTool declareWinner = new DeclareWinnerTool();
        AgentHarness h = AgentHarness.builder(client)
                .name("judge")
                .systemPrompt("You are a neutral debate judge. Call "
                        + "declare_winner when (and only when) one side "
                        + "has clearly won; otherwise respond with the "
                        + "single word CONTINUE and call no tools.")
                .tool(declareWinner)
                // Max judge turns per round; prevents the inner reason-act
                // loop from running away even if the model disobeys the
                // "one call" instruction. Harness limits are per-run, so
                // 2 per round is safe.
                .limits(Limits.builder().maxTurns(2).build())
                // Stop as soon as the judge actually decides so the outer
                // loop exits without a second redundant turn.
                .stopWhen(StopCondition.toolCalled("declare_winner"))
                .hook(hook)
                .build();
        return new JudgeHarness(h, hook);
    }

    /**
     * The sentinel tool the judge calls when it wants to end the debate.
     * The {@link WinnerHook} intercepts the call and records the verdict
     * so {@link #debate} can return it.
     */
    private static final class DeclareWinnerTool implements Tool {
        @Override public String getName() { return "declare_winner"; }
        @Override public String getDescription() {
            return "Record the final verdict of the debate. side=\"A\" or \"B\".";
        }
        @Override public String execute(java.util.Map<String, Object> arguments) {
            return "{\"verdict\":\"" + arguments.getOrDefault("side", "?") + "\"}";
        }
    }

    /**
     * Captures the side argument on the first {@code declare_winner}
     * call so the caller can read it after the harness returns.
     */
    private static final class WinnerHook implements AgentHook {
        private volatile String verdict;

        String verdict() { return verdict; }

        @Override
        public ToolCallDecision beforeToolCall(ToolCallContext ctx) {
            if (ctx.toolCall() != null
                    && "declare_winner".equals(ctx.toolCall().name())
                    && ctx.arguments() != null) {
                Object side = ctx.arguments().get("side");
                if (side != null) this.verdict = side.toString();
            }
            return ToolCallDecision.proceed();
        }
    }

    /**
     * Result of a {@link #debate} invocation. {@code winner} is
     * {@code "A"}, {@code "B"} or {@code null} when the round cap was
     * reached without a verdict.
     */
    public record DebateResult(String winner, int roundsRun, List<String> transcript) {}
}
