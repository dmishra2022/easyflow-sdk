package com.easyflow.eval.agent;

import com.easyflow.harness.AgentHarness;
import com.easyflow.harness.AgentRequest;
import com.easyflow.harness.AgentResult;

import java.util.Objects;

/**
 * {@link AgentUnderTest} that runs every scenario through an
 * {@link AgentHarness}. Instantiate once per suite and reuse across
 * scenarios.
 *
 * <pre>
 *   AgentHarness harness = AgentHarness.builder(chatClient)
 *       .systemPrompt("You are a helpful assistant.")
 *       .tool(myTool)
 *       .build();
 *   AgentUnderTest sut = new HarnessAgentUnderTest(harness);
 *   AgentEvalReport report = AgentEvalRunner.run("myAgent", scenarios, sut);
 * </pre>
 */
public final class HarnessAgentUnderTest implements AgentUnderTest {

    private final AgentHarness harness;
    private final RequestFactory requestFactory;

    public HarnessAgentUnderTest(AgentHarness harness) {
        this(harness, RequestFactory.DEFAULT);
    }

    public HarnessAgentUnderTest(AgentHarness harness, RequestFactory factory) {
        this.harness = Objects.requireNonNull(harness, "harness");
        this.requestFactory = Objects.requireNonNullElse(factory, RequestFactory.DEFAULT);
    }

    @Override
    public AgentResult run(AgentScenario scenario) {
        AgentRequest request = requestFactory.build(scenario, nextTrialIndex());
        return harness.run(request);
    }

    private int nextTrialIndex() {
        // AgentEvalRunner passes the trial index via the thread-local
        // slot below; see AgentEvalRunner#trialIndex.
        Integer v = AgentEvalRunner.currentTrialIndex();
        return v != null ? v : 0;
    }

    public AgentHarness harness() { return harness; }
}
