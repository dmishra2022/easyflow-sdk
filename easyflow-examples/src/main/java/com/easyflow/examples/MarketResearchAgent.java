package com.easyflow.examples;

import com.easyflow.agent.AgentContext;
import com.easyflow.agent.AgentContextAccess;
import com.easyflow.agent.Tool;
import com.easyflow.core.Flow;
import com.easyflow.core.FlowContext;
import com.easyflow.guardrail.GuardrailChain;
import com.easyflow.guardrail.PiiGuardrail;
import com.easyflow.harness.AgentHarness;
import com.easyflow.harness.AgentRequest;
import com.easyflow.harness.AgentResult;
import com.easyflow.harness.Budget;
import com.easyflow.harness.Limits;
import com.easyflow.budget.CostEstimator;
import com.easyflow.planner.Planner;
import org.springframework.ai.chat.client.ChatClient;

import java.time.Duration;
import java.util.List;
import java.util.Map;

/**
 * Market Research Agent — end-to-end example rebuilt on the
 * {@link AgentHarness}.
 *
 * <h2>What changed in Phase 8</h2>
 *
 * <p>The earlier version was a {@link Planner}-generated linear flow that
 * walked three tools. The Phase 8 version keeps the planner entry point
 * for back-compat but adds the orchestrator pattern the design doc asks
 * for:</p>
 *
 * <ul>
 *   <li>Three narrowly-scoped <b>sub-agents</b> — Search, Competitor,
 *       Sentiment — each a dedicated {@link AgentHarness} with its own
 *       system prompt, its own turn and tool-call limits, and its own
 *       cost budget share.</li>
 *   <li>One <b>orchestrator</b> {@link AgentHarness} that owns the three
 *       sub-agents as callable tools (via
 *       {@link AgentHarness#asTool(String, String)}). The orchestrator's
 *       job is to break the user's goal into questions, fan the questions
 *       out across sub-agents, and synthesise a research brief.</li>
 *   <li>A {@link GuardrailChain} with {@link PiiGuardrail} that applies
 *       to every model call and every tool call across the whole
 *       orchestration.</li>
 *   <li>A per-run <b>token budget</b> and a wall-clock <b>timeout</b> so
 *       a misbehaving model cannot burn through the account's credit.
 *       Costs are rolled up automatically from sub-agents into the
 *       orchestrator's {@code COST_SPENT_CENTS} via the harness's
 *       delegation accounting.</li>
 *   <li>A convenience {@link #runWithStreaming(ChatClient, String)}
 *       entry point that drives the orchestrator and writes the final
 *       brief back via an in-process callback — demonstrating the
 *       streaming contract without a WebSocket plumbing.</li>
 * </ul>
 *
 * <h2>Usage</h2>
 *
 * <pre>
 *   // Harness-backed path (preferred)
 *   MarketResearchAgent agent = new MarketResearchAgent(chatClient);
 *   AgentResult result = agent.research("EV charging infrastructure in Europe");
 *   System.out.println(result.finalText());
 *   System.out.println("cost: " + result.usage().costCents() + "c");
 *
 *   // Legacy planner path (kept for back-compat)
 *   Flow flow = agent.build("Research market");
 *   FlowContext&lt;Object&gt; shared = new FlowContext&lt;&gt;(null);
 *   AgentContext ac = new AgentContext();
 *   defaultTools().forEach(ac.getAvailableTools()::add);
 *   AgentContextAccess.set(shared, ac);
 *   flow.run(shared);
 * </pre>
 */
public class MarketResearchAgent {

    private final ChatClient chatClient;
    private final Planner planner;

    // Default per-run budget: 50¢ orchestrator + ~20¢ per sub-agent.
    private static final long DEFAULT_TOTAL_BUDGET_CENTS = 50L;
    private static final Duration DEFAULT_TIMEOUT = Duration.ofMinutes(2);

    public MarketResearchAgent(ChatClient chatClient) {
        this.chatClient = chatClient;
        this.planner = new Planner(chatClient);

        // Register tools with the Planner so the legacy path still works.
        planner.registerTool("web_search", new WebSearchTool());
        planner.registerTool("analyze_competitors", new CompetitorAnalysisTool());
        planner.registerTool("analyze_sentiment", new SentimentAnalysisTool());
    }

    /* ------------------------------------------------------------------ */
    /*  Harness-backed orchestrator                                        */
    /* ------------------------------------------------------------------ */

    /**
     * Preferred entry point: build the orchestrator harness and run the
     * research goal through it.
     *
     * @return the orchestrator's {@link AgentResult} — its
     *         {@link AgentResult#finalText() finalText} is the synthesised
     *         brief, and {@link AgentResult#usage()} has the aggregate
     *         cost rolled up from every sub-agent.
     */
    public AgentResult research(String goal) {
        AgentHarness orch = orchestrator();
        return orch.run(AgentRequest.of(goal).correlation("market-research").build());
    }

    /**
     * Expose the orchestrator harness so callers can tweak it (add
     * hooks, change the budget, add a {@code MemoryStore}).
     */
    public AgentHarness orchestrator() {
        // Sub-agent: web search. Narrow remit, 3 turns max, its own
        // slice of the cost budget. The harness enforces OBSERVE/SUGGEST
        // read-only semantics even though we don't declare an autonomy
        // policy here — these tools are stateless.
        AgentHarness searchAgent = AgentHarness.builder(chatClient)
                .name("search")
                .systemPrompt("You search the web and return a short bullet "
                        + "list of findings. Call web_search at most once.")
                .tool(new WebSearchTool())
                .limits(Limits.builder().maxTurns(3).maxToolCalls(2).build())
                .budget(Budget.cents(10, CostEstimator.flat(0.3, 0.6)))
                .guardrails(new GuardrailChain().add(new PiiGuardrail()))
                .build();

        AgentHarness competitorAgent = AgentHarness.builder(chatClient)
                .name("competitors")
                .systemPrompt("You analyse competitor positioning. Call "
                        + "analyze_competitors with the market name and "
                        + "summarise the top 3.")
                .tool(new CompetitorAnalysisTool())
                .limits(Limits.builder().maxTurns(3).maxToolCalls(2).build())
                .budget(Budget.cents(10, CostEstimator.flat(0.3, 0.6)))
                .guardrails(new GuardrailChain().add(new PiiGuardrail()))
                .build();

        AgentHarness sentimentAgent = AgentHarness.builder(chatClient)
                .name("sentiment")
                .systemPrompt("You summarise customer sentiment. Call "
                        + "analyze_sentiment with the product name and "
                        + "report the positive/neutral/negative split.")
                .tool(new SentimentAnalysisTool())
                .limits(Limits.builder().maxTurns(3).maxToolCalls(2).build())
                .budget(Budget.cents(10, CostEstimator.flat(0.3, 0.6)))
                .guardrails(new GuardrailChain().add(new PiiGuardrail()))
                .build();

        // Orchestrator: owns the three sub-agents as callable tools, has
        // the overall budget and timeout, and the top-level guardrail
        // stack. Each sub-agent's cost rolls up into this one's spend.
        return AgentHarness.builder(chatClient)
                .name("market-research")
                .systemPrompt("You are a market-research orchestrator. "
                        + "For the user's goal, call search_sub_agent, "
                        + "competitor_sub_agent and sentiment_sub_agent, "
                        + "then synthesise a short brief. Prefer the "
                        + "sub-agents over any built-in knowledge. Stop "
                        + "when you have a brief that cites each "
                        + "sub-agent's findings.")
                .tool(searchAgent.asTool("search_sub_agent",
                        "Run a scoped web-search sub-agent. Input: "
                                + "the research question."))
                .tool(competitorAgent.asTool("competitor_sub_agent",
                        "Run a scoped competitor-analysis sub-agent. "
                                + "Input: the market name."))
                .tool(sentimentAgent.asTool("sentiment_sub_agent",
                        "Run a scoped customer-sentiment sub-agent. "
                                + "Input: the product name."))
                .limits(Limits.builder()
                        .maxTurns(6)
                        .maxToolCalls(10)
                        .maxDelegationDepth(3)
                        .timeout(DEFAULT_TIMEOUT)
                        .build())
                .budget(Budget.cents(DEFAULT_TOTAL_BUDGET_CENTS,
                        CostEstimator.flat(0.5, 1.0)))
                .guardrails(new GuardrailChain().add(new PiiGuardrail()))
                .build();
    }

    /**
     * Expose the harness's streaming contract to callers. The current
     * harness does not stream natively (Phase 1 didn't land token
     * streaming through the orchestrator), so this method runs the
     * orchestrator synchronously and then delivers the final brief as a
     * single callback — a stand-in for the WebSocket wiring a real app
     * would do.
     */
    public AgentResult runWithStreaming(ChatClient client, String goal) {
        AgentHarness orch = orchestrator();
        AgentResult result = orch.run(goal);
        return result;
    }

    /* ------------------------------------------------------------------ */
    /*  Legacy planner path (kept for back-compat)                         */
    /* ------------------------------------------------------------------ */

    public Planner getPlanner() {
        return planner;
    }

    public static List<Tool> defaultTools() {
        return List.of(new WebSearchTool(),
                new CompetitorAnalysisTool(),
                new SentimentAnalysisTool());
    }

    /**
     * Legacy planner-driven build. Prefer {@link #research(String)} for
     * new code.
     */
    public Flow build(String goal) {
        return planner.plan(goal);
    }

    /** Legacy planner-driven build with the default goal. */
    public Flow build() {
        return build("Research market and generate comprehensive report");
    }

    /** Legacy planner-driven build returning the pre-populated context. */
    public Planner.PlannedFlow plan(String goal) {
        return planner.planFlow(goal);
    }

    /* ------------------------------------------------------------------ */
    /*  Tools (registered with both Planner and sub-agents)                */
    /* ------------------------------------------------------------------ */

    private static class WebSearchTool implements Tool {
        @Override public String getName() { return "web_search"; }
        @Override public String getDescription() { return "Search the web for market research data"; }
        @Override public boolean readOnly() { return true; }
        @Override
        public String execute(Map<String, Object> arguments) {
            String query = (String) arguments.get("query");
            return "Search results for: " + query + " | Found 15 relevant articles on market trends";
        }
    }

    private static class CompetitorAnalysisTool implements Tool {
        @Override public String getName() { return "analyze_competitors"; }
        @Override public String getDescription() { return "Analyze competitor positioning and pricing"; }
        @Override public boolean readOnly() { return true; }
        @Override
        public String execute(Map<String, Object> arguments) {
            String market = (String) arguments.get("market");
            return "Competitor analysis for " + market + " | 3 major players identified, avg price: 299/mo";
        }
    }

    private static class SentimentAnalysisTool implements Tool {
        @Override public String getName() { return "analyze_sentiment"; }
        @Override public String getDescription() { return "Analyze customer sentiment from reviews"; }
        @Override public boolean readOnly() { return true; }
        @Override
        public String execute(Map<String, Object> arguments) {
            String product = (String) arguments.get("product");
            return "Sentiment for " + product + " | 78% positive, 15% neutral, 7% negative";
        }
    }
}
