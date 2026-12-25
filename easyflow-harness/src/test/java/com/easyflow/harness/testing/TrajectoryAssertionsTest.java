package com.easyflow.harness.testing;

import com.easyflow.agent.Tool;
import com.easyflow.harness.AgentHarness;
import com.easyflow.harness.AgentRequest;
import com.easyflow.harness.AgentResult;
import com.easyflow.harness.Limits;
import com.easyflow.harness.StopReason;
import com.easyflow.test.FakeChatClient;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

class TrajectoryAssertionsTest {

    @Test
    void stoppedWith_passesOnMatch_failsOnMismatch() {
        AgentResult r = runSimpleAgent();
        TrajectoryAssertions.assertThat(r).stoppedWith(StopReason.COMPLETED);
        assertThrows(AssertionError.class,
                () -> TrajectoryAssertions.assertThat(r).stoppedWith(StopReason.MAX_TURNS));
    }

    @Test
    void succeeded_matchesCompletedOrStopCondition() {
        AgentResult r = runSimpleAgent();
        TrajectoryAssertions.assertThat(r).succeeded();
    }

    @Test
    void finalText_exactAndRegexAndSubstring() {
        AgentResult r = runSimpleAgent();
        TrajectoryAssertions.assertThat(r)
                .finalText("done")
                .finalTextMatches("(?i)^do.*")
                .finalTextContains("one");
        assertThrows(AssertionError.class,
                () -> TrajectoryAssertions.assertThat(r).finalText("nope"));
    }

    @Test
    void usedToolAssertions_passOnObservedTools() {
        AgentResult r = runToolingAgent();
        TrajectoryAssertions.assertThat(r)
                .usedTool("echo")
                .didNotUseTool("destroyAll")
                .toolCallCount(1)
                .toolCallCountAtMost(5);
        assertThrows(AssertionError.class,
                () -> TrajectoryAssertions.assertThat(r).usedTool("destroyAll"));
    }

    @Test
    void usedToolInOrder_checksSubsequence() {
        AgentResult r = runToolingAgent();
        TrajectoryAssertions.assertThat(r).usedToolInOrder("echo");
        assertThrows(AssertionError.class,
                () -> TrajectoryAssertions.assertThat(r)
                        .usedToolInOrder("echo", "echo", "echo"));
    }

    @Test
    void turnCountAssertions_boundsRun() {
        AgentResult r = runToolingAgent();
        TrajectoryAssertions.assertThat(r)
                .turnCountAtLeast(1)
                .turnCountAtMost(4);
    }

    @Test
    void failureMessage_includesTrajectoryTail() {
        AgentResult r = runToolingAgent();
        AssertionError err = assertThrows(AssertionError.class,
                () -> TrajectoryAssertions.assertThat(r).finalText("not-there"));
        String msg = err.getMessage();
        org.junit.jupiter.api.Assertions.assertTrue(msg.contains("toolSequence="));
        org.junit.jupiter.api.Assertions.assertTrue(msg.contains("stopReason=COMPLETED"));
    }

    @Test
    void satisfies_runsCustomPredicate() {
        AgentResult r = runSimpleAgent();
        assertDoesNotThrow(() -> TrajectoryAssertions.assertThat(r)
                .satisfies(x -> x.isSuccess(), "run must be successful"));
    }

    /* ------------------------------------------------------------------ */

    private static AgentResult runSimpleAgent() {
        ChatClient c = FakeChatClient.scripted(FakeChatClient.textResponse("done"));
        AgentHarness h = AgentHarness.builder(c)
                .name("simple")
                .limits(Limits.builder().maxTurns(2).build())
                .build();
        return h.run(AgentRequest.just("hi"));
    }

    private static AgentResult runToolingAgent() {
        Tool echo = new Tool() {
            @Override public String getName() { return "echo"; }
            @Override public String getDescription() { return ""; }
            @Override public boolean readOnly() { return true; }
            @Override public String execute(Map<String, Object> a) { return "{\"ok\":1}"; }
        };
        ChatClient c = FakeChatClient.scripted(
                FakeChatClient.toolCallResponse("echo", "{}"),
                FakeChatClient.textResponse("done one"));
        AgentHarness h = AgentHarness.builder(c)
                .name("tooling")
                .tool(echo)
                .limits(Limits.builder().maxTurns(4).maxToolCalls(4).build())
                .build();
        return h.run(AgentRequest.just("go"));
    }
}
