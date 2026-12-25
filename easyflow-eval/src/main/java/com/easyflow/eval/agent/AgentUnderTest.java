package com.easyflow.eval.agent;

import com.easyflow.harness.AgentHarness;
import com.easyflow.harness.AgentRequest;
import com.easyflow.harness.AgentResult;

/**
 * Adapter the {@link AgentEvalRunner} uses to invoke whichever agent is
 * being evaluated. Swap in {@link HarnessAgentUnderTest} for a
 * ready-made wrapper over {@link AgentHarness}.
 */
@FunctionalInterface
public interface AgentUnderTest {

    /** Run the agent for one trial and return the raw harness result. */
    AgentResult run(AgentScenario scenario) throws Exception;

    /** Called before the first trial. Default: no-op. */
    default void beforeAll() throws Exception {}

    /** Called after the last trial. Default: no-op. */
    default void afterAll() throws Exception {}

    /**
     * Factory that builds a fresh {@link AgentRequest} for every trial
     * from a scenario. Centralises identity / correlation / case-id
     * mapping so the eval harness stays agent-shape agnostic.
     */
    @FunctionalInterface
    interface RequestFactory {
        AgentRequest build(AgentScenario scenario, int trialIndex);

        /** Default: single-field request with just the scenario input. */
        RequestFactory DEFAULT = (s, i) -> AgentRequest.of(s.input())
                .correlation("eval-" + s.id() + "-" + i)
                .caseId("eval-" + s.id())
                .build();
    }
}
