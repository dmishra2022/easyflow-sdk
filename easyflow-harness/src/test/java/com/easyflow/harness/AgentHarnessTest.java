package com.easyflow.harness;

import com.easyflow.agent.Tool;
import com.easyflow.autonomy.AutonomyPolicy;
import com.easyflow.budget.CostEstimator;
import com.easyflow.test.FakeChatClient;
import com.easyflow.tool.ToolInvocationContext;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.MessageType;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.metadata.ChatResponseMetadata;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AgentHarnessTest {

    @Test
    void run_returnsCompleted_whenModelRespondsWithText() {
        ChatClient client = FakeChatClient.scripted(FakeChatClient.textResponse("hi there"));
        AgentHarness h = AgentHarness.builder(client)
                .name("greeter")
                .systemPrompt("You are a greeter.")
                .limits(Limits.builder().maxTurns(4).maxToolCalls(0)
                        .maxConsecutiveToolErrors(0)
                        .timeout(Duration.ZERO).maxDelegationDepth(3).build())
                .build();

        AgentResult result = h.run("hello");

        assertAll(
                () -> assertEquals(StopReason.COMPLETED, result.stopReason()),
                () -> assertEquals("hi there", result.finalText()),
                () -> assertTrue(result.isSuccess()),
                () -> assertEquals(1, result.usage().turns()),
                () -> assertEquals(0, result.usage().toolCalls()),
                () -> assertNotNull(result.flowId()),
                () -> assertNull(result.error())
        );
    }

    @Test
    void systemPromptIsAlwaysFirstMessage_evenWithMemoryDisabled() {
        ChatClient client = FakeChatClient.scripted(FakeChatClient.textResponse("ok"));
        AgentHarness h = AgentHarness.builder(client)
                .name("test")
                .systemPrompt("Be concise.")
                .limits(Limits.builder().maxTurns(2).build())
                .build();

        AgentResult result = h.run("tell me more");

        List<Message> t = result.transcript();
        assertTrue(t.size() >= 3,
                "expected at least [system, user, assistant], got " + t.size());
        assertEquals(MessageType.SYSTEM, t.get(0).getMessageType());
        assertEquals("Be concise.", t.get(0).getText());
        assertEquals(MessageType.USER, t.get(1).getMessageType());
    }

    @Test
    void run_reportsMaxTurns_whenTheModelKeepsCallingTools() {
        // Scripted: turn 1 asks for tool, turn 2 asks again — but limit is 1.
        ChatClient client = FakeChatClient.scripted(
                FakeChatClient.toolCallResponse("echo", "{\"m\":\"x\"}"));
        AgentHarness h = AgentHarness.builder(client)
                .name("looper")
                .tool(echoTool())
                .limits(Limits.builder().maxTurns(1).maxToolCalls(10).build())
                .build();

        AgentResult result = h.run("loop");

        assertEquals(StopReason.MAX_TURNS, result.stopReason());
        assertFalse(result.isSuccess());
    }

    @Test
    void run_reportsMaxToolCalls_whenToolCapIsHit() {
        // Model keeps requesting the tool, limit is 1 call.
        ChatClient client = FakeChatClient.scripted(
                FakeChatClient.toolCallResponse("echo", "{\"m\":\"a\"}"),
                FakeChatClient.toolCallResponse("echo", "{\"m\":\"b\"}"),
                FakeChatClient.textResponse("done"));
        AgentHarness h = AgentHarness.builder(client)
                .name("looper")
                .tool(echoTool())
                .limits(Limits.builder().maxTurns(10).maxToolCalls(1).build())
                .build();

        AgentResult result = h.run("loop");

        assertEquals(StopReason.MAX_TOOL_CALLS, result.stopReason());
        assertEquals(1, result.usage().toolCalls());
    }

    @Test
    void run_reportsBudget_whenPreCheckTrips() {
        ChatClient client = FakeChatClient.scripted(FakeChatClient.textResponse("never gets here"));
        AgentHarness h = AgentHarness.builder(client)
                .name("spender")
                .budget(Budget.cents(0L, CostEstimator.FREE)) // spent==0 >= budget 0 -> trip
                .build();

        AgentResult result = h.run("expensive");

        assertEquals(StopReason.BUDGET, result.stopReason());
        assertNotNull(result.error());
    }

    @Test
    void run_rollsUpCost_whenCostEstimatorAttributes() {
        // response reports usage so the pre-attached cost estimator runs
        ChatResponse costly = new ChatResponse(
                List.of(new Generation(new AssistantMessage("ok"))),
                ChatResponseMetadata.builder()
                        .usage(new UsageImpl(10, 20, 30))
                        .build());
        ChatClient client = FakeChatClient.scripted(costly);
        AgentHarness h = AgentHarness.builder(client)
                .name("prices")
                .budget(Budget.cents(1_000_000L, CostEstimator.flat(100.0, 200.0)))
                .limits(Limits.builder().maxTurns(2).build())
                .build();

        AgentResult result = h.run("hello");

        // 10 prompt * 100c/1k = 1c; 20 completion * 200c/1k = 4c -> 5c
        assertEquals(5L, result.usage().costCents());
        assertEquals(10L, result.usage().promptTokens());
        assertEquals(20L, result.usage().completionTokens());
    }

    @Test
    void run_executesToolAndCompletes() {
        AtomicInteger calls = new AtomicInteger();
        Tool t = new Tool() {
            @Override public String getName() { return "echo"; }
            @Override public String getDescription() { return ""; }
            @Override public boolean readOnly() { return true; }
            @Override public String execute(Map<String,Object> a) {
                calls.incrementAndGet();
                return "{\"out\":\"" + a.get("m") + "\"}";
            }
            @Override public String execute(Map<String,Object> a, ToolInvocationContext inv) {
                return execute(a);
            }
        };
        ChatClient client = FakeChatClient.scripted(
                FakeChatClient.toolCallResponse("echo", "{\"m\":\"hi\"}"),
                FakeChatClient.textResponse("got it"));
        AgentHarness h = AgentHarness.builder(client)
                .name("tooluser")
                .tool(t)
                .limits(Limits.builder().maxTurns(4).maxToolCalls(2).build())
                .build();

        AgentResult result = h.run("please echo");

        assertAll(
                () -> assertEquals(StopReason.COMPLETED, result.stopReason()),
                () -> assertEquals("got it", result.finalText()),
                () -> assertEquals(1, calls.get()),
                () -> assertEquals(2, result.usage().turns()),
                () -> assertEquals(1, result.usage().toolCalls()),
                () -> assertEquals(List.of("echo"), result.trajectory().toolNamesInOrder())
        );
    }

    @Test
    void stopCondition_toolCalled_endsRunCleanly() {
        ChatClient client = FakeChatClient.scripted(
                FakeChatClient.toolCallResponse("echo", "{\"m\":\"x\"}"),
                FakeChatClient.textResponse("not reached"));
        AgentHarness h = AgentHarness.builder(client)
                .name("stopper")
                .tool(echoTool())
                .stopWhen(StopCondition.toolCalled("echo"))
                .limits(Limits.builder().maxTurns(4).maxToolCalls(4).build())
                .build();

        AgentResult result = h.run("call it");

        assertEquals(StopReason.STOP_CONDITION, result.stopReason());
        assertTrue(result.isSuccess());
    }

    @Test
    void autonomyBlock_isReported_onObservePolicy() {
        // Destructive tool, OBSERVE policy -> block
        ChatClient client = FakeChatClient.scripted(
                FakeChatClient.toolCallResponse("delete", "{}"));
        Tool destructive = new Tool() {
            @Override public String getName() { return "delete"; }
            @Override public String getDescription() { return ""; }
            @Override public boolean readOnly() { return false; }
            @Override public String execute(Map<String,Object> a) { return "deleted"; }
        };
        AgentHarness h = AgentHarness.builder(client)
                .name("obs")
                .tool(destructive)
                .autonomy(AutonomyPolicy.observe())
                .limits(Limits.builder().maxTurns(2).maxToolCalls(2).build())
                .build();

        AgentResult result = h.run("do it");

        assertEquals(StopReason.AUTONOMY_BLOCK, result.stopReason());
    }

    @Test
    void needsApproval_isReported_whenGateFiresAndHandlerPauses() {
        ChatClient client = FakeChatClient.scripted(
                FakeChatClient.toolCallResponse("destroyAll", "{}"));
        Tool destructive = new Tool() {
            @Override public String getName() { return "destroyAll"; }
            @Override public String getDescription() { return ""; }
            @Override public String execute(Map<String,Object> a) { return "boom"; }
        };
        AgentHarness h = AgentHarness.builder(client)
                .name("gate")
                .tool(destructive)
                .autonomy(AutonomyPolicy.actWithApproval(List.of("destroyAll")))
                .approvals(ApprovalHandler.pauseForHuman())
                .limits(Limits.builder().maxTurns(2).maxToolCalls(2).build())
                .build();

        AgentResult result = h.run("go");

        assertEquals(StopReason.NEEDS_APPROVAL, result.stopReason());
        assertTrue(result.isApprovalGated());
    }

    @Test
    void approvalAutoApprove_letsDestructiveCallThrough() {
        AtomicInteger calls = new AtomicInteger();
        Tool destructive = new Tool() {
            @Override public String getName() { return "destroyAll"; }
            @Override public String getDescription() { return ""; }
            @Override public String execute(Map<String,Object> a) {
                calls.incrementAndGet();
                return "{\"ok\":true}";
            }
        };
        ChatClient client = FakeChatClient.scripted(
                FakeChatClient.toolCallResponse("destroyAll", "{}"),
                FakeChatClient.textResponse("ran"));
        AgentHarness h = AgentHarness.builder(client)
                .name("autoapprove")
                .tool(destructive)
                .autonomy(AutonomyPolicy.actWithApproval(List.of("destroyAll")))
                .approvals(ApprovalHandler.autoApprove())
                .limits(Limits.builder().maxTurns(3).maxToolCalls(2).build())
                .build();

        AgentResult result = h.run("go");

        assertEquals(StopReason.COMPLETED, result.stopReason());
        assertEquals(1, calls.get());
    }

    @Test
    void request_seedsIdentity_ontoFlowContext() {
        ChatClient client = FakeChatClient.scripted(FakeChatClient.textResponse("ok"));
        AgentHarness h = AgentHarness.builder(client)
                .name("identity")
                .limits(Limits.builder().maxTurns(2).build())
                .build();

        AgentResult result = h.run(AgentRequest.of("hi")
                .actor("alice", List.of("read:leave"))
                .tenant("acme")
                .correlation("corr-1")
                .caseId("case-42")
                .session("sess-7")
                .trusted("mode", "normal")
                .untrusted("uploadedText", "<stuff>")
                .build());

        assertEquals(StopReason.COMPLETED, result.stopReason());
        assertNotNull(result.flowId());
    }

    @Test
    void trajectoryRecords_eachTurnAndToolCall() {
        ChatClient client = FakeChatClient.scripted(
                FakeChatClient.toolCallResponse("echo", "{\"m\":\"a\"}"),
                FakeChatClient.toolCallResponse("echo", "{\"m\":\"b\"}"),
                FakeChatClient.textResponse("done"));
        AgentHarness h = AgentHarness.builder(client)
                .name("tj")
                .tool(echoTool())
                .limits(Limits.builder().maxTurns(4).maxToolCalls(4).build())
                .build();

        AgentResult result = h.run("x");

        assertAll(
                () -> assertEquals(StopReason.COMPLETED, result.stopReason()),
                () -> assertEquals(3, result.trajectory().turnCount()),
                () -> assertEquals(2, result.trajectory().toolCallCount()),
                () -> assertEquals(List.of("echo", "echo"), result.trajectory().toolNamesInOrder())
        );
        // Each turn's model call record must be populated
        for (var t : result.trajectory().turns()) {
            assertNotNull(t.modelCall(), "model call recorded for turn " + t.turnIndex());
        }
    }

    @Test
    void run_resetsLoopCounters_whenReused() {
        ChatClient client = FakeChatClient.scripted(
                FakeChatClient.textResponse("one"),
                FakeChatClient.textResponse("two"));
        AgentHarness h = AgentHarness.builder(client)
                .name("reuse")
                .limits(Limits.builder().maxTurns(2).build())
                .build();

        AgentResult first = h.run("a");
        AgentResult second = h.run("b");

        assertEquals(StopReason.COMPLETED, first.stopReason());
        assertEquals(StopReason.COMPLETED, second.stopReason());
    }

    @Test
    void harnessAgentTool_summarisesSubAgentResult() throws Exception {
        ChatClient client = FakeChatClient.scripted(FakeChatClient.textResponse("sub answer"));
        AgentHarness sub = AgentHarness.builder(client)
                .name("sub")
                .limits(Limits.builder().maxTurns(2).maxDelegationDepth(3).build())
                .build();

        HarnessAgentTool tool = sub.asTool("researcher", "Do research.");

        String response = tool.execute(Map.of("input", "research q"), ToolInvocationContext.empty());

        assertEquals("sub answer", response);
        assertEquals("researcher", tool.getName());
        assertTrue(tool.getDescription().contains("Do research"));
        assertNotNull(tool.argumentSchema());
    }

    @Test
    void agentRequest_builderBuildsDefensively() {
        AgentRequest r = AgentRequest.of("hi")
                .actor("a", List.of("s1", "s2"))
                .trusted("k", "v")
                .untrusted("u", "payload")
                .build();
        assertEquals("hi", r.input());
        assertEquals(List.of("s1", "s2"), r.actorScopes());
        assertEquals(Map.of("k", "v"), r.trustedAttributes());
        assertEquals(Map.of("u", "payload"), r.untrustedAttributes());
    }

    @Test
    void usage_zeroAndPlus() {
        Usage z = Usage.zero();
        Usage u = new Usage(1, 2, 3L, 4L, 7L, 10L);
        Usage sum = z.plus(u).plus(u);
        assertEquals(2, sum.turns());
        assertEquals(4, sum.toolCalls());
        assertEquals(6L, sum.promptTokens());
        assertEquals(8L, sum.completionTokens());
        assertEquals(14L, sum.totalTokens());
        assertEquals(20L, sum.costCents());
    }

    /* ------------------------------------------------------------------ */

    private static Tool echoTool() {
        return new Tool() {
            @Override public String getName() { return "echo"; }
            @Override public String getDescription() { return ""; }
            @Override public boolean readOnly() { return true; }
            @Override public String execute(Map<String,Object> a) {
                return "{\"out\":\"" + a.get("m") + "\"}";
            }
        };
    }

    /** Local minimal Usage impl so we don't depend on provider-specific classes. */
    private static final class UsageImpl implements org.springframework.ai.chat.metadata.Usage {
        private final Integer prompt, completion, total;
        UsageImpl(Integer prompt, Integer completion, Integer total) {
            this.prompt = prompt; this.completion = completion; this.total = total;
        }
        @Override public Integer getPromptTokens() { return prompt; }
        @Override public Integer getCompletionTokens() { return completion; }
        @Override public Integer getTotalTokens() { return total; }
        @Override public Map<String, Integer> getNativeUsage() { return Map.of(); }
    }
}
