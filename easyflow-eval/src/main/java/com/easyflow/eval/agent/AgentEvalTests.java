package com.easyflow.eval.agent;

import org.junit.jupiter.api.DynamicTest;

import java.util.List;
import java.util.stream.Stream;

/**
 * JUnit 5 helper that turns a list of {@link AgentScenario}s into a
 * stream of {@link DynamicTest}s. Each dynamic test runs a single
 * scenario through an {@link AgentUnderTest} and asserts the scenario
 * passes.
 *
 * <p>Usage:</p>
 * <pre>
 *   &#064;TestFactory
 *   Stream&lt;DynamicTest&gt; agentScenarios() {
 *       List&lt;AgentScenario&gt; scenarios = ScenarioLoader.loadFromFile(Path.of("scenarios.json"));
 *       AgentEvalRunner runner = AgentEvalRunner.withHarness(myHarness);
 *       return AgentEvalTests.of(scenarios, runner);
 *   }
 * </pre>
 *
 * <p>JUnit Jupiter is an optional dependency; call sites that use this
 * class must also bring {@code junit-jupiter-api} on their test
 * classpath.</p>
 */
public final class AgentEvalTests {

    private AgentEvalTests() {}

    /** One dynamic test per scenario, using the supplied runner. */
    public static Stream<DynamicTest> of(List<AgentScenario> scenarios, AgentEvalRunner runner) {
        return scenarios.stream().map(scenario ->
                DynamicTest.dynamicTest(
                        scenario.id() + " — " + (scenario.description().isEmpty()
                                ? scenario.category() : scenario.description()),
                        () -> {
                            AgentEvalResult r = runner.runOne(scenario);
                            if (!r.passed()) {
                                throw new AssertionError(renderFailure(r));
                            }
                        }));
    }

    private static String renderFailure(AgentEvalResult r) {
        StringBuilder sb = new StringBuilder();
        sb.append("Scenario '").append(r.scenario().id())
                .append("' failed with pass rate ")
                .append(String.format("%.0f%%", r.passRate() * 100))
                .append(" (threshold ")
                .append(String.format("%.0f%%", r.scenario().passThreshold() * 100))
                .append(")");
        for (var t : r.trials()) {
            if (t.passed()) continue;
            sb.append("\n  trial#").append(t.index())
                    .append(" stop=").append(t.stopReason());
            for (var chk : t.expectationChecks()) {
                if (!chk.passed()) {
                    sb.append("\n    ✗ ").append(chk.name()).append(" — ").append(chk.reason());
                }
            }
            if (t.judgeVerdict() != null && !t.judgeVerdict().passed()) {
                sb.append("\n    ✗ judge: ").append(t.judgeVerdict().reason());
            }
            if (t.error() != null) {
                sb.append("\n    ! error: ").append(t.error().getClass().getSimpleName())
                        .append(": ").append(t.error().getMessage());
            }
        }
        return sb.toString();
    }
}
