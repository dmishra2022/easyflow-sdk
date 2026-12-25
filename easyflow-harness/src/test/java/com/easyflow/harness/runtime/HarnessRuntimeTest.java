package com.easyflow.harness.runtime;

import com.easyflow.agent.Tool;
import com.easyflow.autonomy.AutonomyPolicy;
import com.easyflow.harness.AgentHarness;
import com.easyflow.harness.AgentRequest;
import com.easyflow.harness.AgentResult;
import com.easyflow.harness.Limits;
import com.easyflow.harness.StopReason;
import com.easyflow.persistence.InMemoryFlowPersistence;
import com.easyflow.test.FakeChatClient;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HarnessRuntimeTest {

    @Test
    void submit_runsHarnessAsync_andReturnsResult() throws Exception {
        try (HarnessRuntime runtime = HarnessRuntime.defaults()) {
            ChatClient client = FakeChatClient.scripted(FakeChatClient.textResponse("hi"));
            AgentHarness h = AgentHarness.builder(client)
                    .name("async")
                    .limits(Limits.builder().maxTurns(2).build())
                    .build();

            AgentRun run = runtime.submit(h, AgentRequest.just("hello"));
            AgentResult result = run.await(Duration.ofSeconds(5));

            assertAll(
                    () -> assertEquals(StopReason.COMPLETED, result.stopReason()),
                    () -> assertEquals("hi", result.finalText()),
                    () -> assertEquals(AgentRunStatus.COMPLETED, run.status()),
                    () -> assertTrue(run.isDone())
            );
        }
    }

    @Test
    void events_fireInOrder_forStartedTurnAndCompleted() throws Exception {
        try (HarnessRuntime runtime = HarnessRuntime.defaults()) {
            ChatClient client = FakeChatClient.scripted(FakeChatClient.textResponse("ok"));
            AgentHarness h = AgentHarness.builder(client)
                    .name("events")
                    .limits(Limits.builder().maxTurns(2).build())
                    .build();

            List<AgentRunEvent> events = new CopyOnWriteArrayList<>();
            CountDownLatch done = new CountDownLatch(1);
            AgentRun run = runtime.submit(h, AgentRequest.just("hi"));
            run.addListener(ev -> {
                events.add(ev);
                if (ev instanceof AgentRunEvent.Completed) done.countDown();
            });

            assertTrue(done.await(5, TimeUnit.SECONDS));
            run.await(Duration.ofSeconds(2));

            // Last event must be Completed; the sequence must contain
            // Started + TurnStarted + Completed.
            assertTrue(events.stream().anyMatch(e -> e instanceof AgentRunEvent.Started));
            assertTrue(events.stream().anyMatch(e -> e instanceof AgentRunEvent.TurnStarted));
            assertTrue(events.get(events.size() - 1) instanceof AgentRunEvent.Completed);
        }
    }

    @Test
    void addListenerAfterCompletion_replaysBufferedEvents() throws Exception {
        try (HarnessRuntime runtime = HarnessRuntime.defaults()) {
            ChatClient client = FakeChatClient.scripted(FakeChatClient.textResponse("ok"));
            AgentHarness h = AgentHarness.builder(client)
                    .name("late")
                    .limits(Limits.builder().maxTurns(2).build())
                    .build();
            AgentRun run = runtime.submit(h, AgentRequest.just("hi"));
            run.await(Duration.ofSeconds(5));

            List<AgentRunEvent> events = new CopyOnWriteArrayList<>();
            run.addListener(events::add);
            assertFalse(events.isEmpty(), "late listener should receive buffered events");
            assertTrue(events.get(0) instanceof AgentRunEvent.Started);
        }
    }

    @Test
    void cancel_shortCircuitsTheRun() throws Exception {
        try (HarnessRuntime runtime = HarnessRuntime.defaults()) {
            // Scripted: every response says "call the tool"; a blocking tool
            // gives us a window to cancel. Use a real latch.
            CountDownLatch gotFirstCall = new CountDownLatch(1);
            CountDownLatch allowProceed = new CountDownLatch(1);
            Tool blocking = new Tool() {
                @Override public String getName() { return "wait"; }
                @Override public String getDescription() { return ""; }
                @Override public String execute(Map<String,Object> a) throws InterruptedException {
                    gotFirstCall.countDown();
                    allowProceed.await(5, TimeUnit.SECONDS);
                    return "{}";
                }
            };
            ChatClient client = FakeChatClient.scripted(
                    FakeChatClient.toolCallResponse("wait", "{}"),
                    FakeChatClient.textResponse("never"));
            AgentHarness h = AgentHarness.builder(client)
                    .name("cancellable")
                    .tool(blocking)
                    .limits(Limits.builder().maxTurns(4).maxToolCalls(4).build())
                    .build();

            AgentRun run = runtime.submit(h, AgentRequest.just("go"));
            assertTrue(gotFirstCall.await(5, TimeUnit.SECONDS));
            runtime.cancel(run.runId());
            allowProceed.countDown();
            AgentResult result = run.await(Duration.ofSeconds(5));

            assertEquals(StopReason.CANCELLED, result.stopReason());
            assertEquals(AgentRunStatus.COMPLETED, run.status(),
                    "runtime treats CANCELLED stop reason as a normal terminal result");
        }
    }

    @Test
    void timeout_cancelsTheRun() throws Exception {
        try (HarnessRuntime runtime = HarnessRuntime.defaults()) {
            CountDownLatch toolEntered = new CountDownLatch(1);
            Tool slow = new Tool() {
                @Override public String getName() { return "slow"; }
                @Override public String getDescription() { return ""; }
                @Override public String execute(Map<String,Object> a) throws InterruptedException {
                    toolEntered.countDown();
                    Thread.sleep(500);
                    return "{}";
                }
            };
            ChatClient client = FakeChatClient.scripted(
                    FakeChatClient.toolCallResponse("slow", "{}"),
                    FakeChatClient.toolCallResponse("slow", "{}"),
                    FakeChatClient.textResponse("never"));
            AgentHarness h = AgentHarness.builder(client)
                    .name("timeouter")
                    .tool(slow)
                    .limits(Limits.builder().maxTurns(10).maxToolCalls(10).build())
                    .build();

            AgentRun run = runtime.submit(h, AgentRequest.just("go"), Duration.ofMillis(200));
            AgentResult result = run.await(Duration.ofSeconds(5));
            assertTrue(toolEntered.await(1, TimeUnit.SECONDS));
            assertEquals(StopReason.TIMEOUT, result.stopReason());
        }
    }

    @Test
    void needsApproval_moves_to_awaitingApproval_status() throws Exception {
        try (HarnessRuntime runtime = HarnessRuntime.defaults()) {
            AgentHarness h = buildApprovalHarness();
            AgentRun run = runtime.submit(h, AgentRequest.just("go"));
            waitForStatus(run, AgentRunStatus.AWAITING_APPROVAL, Duration.ofSeconds(5));
            assertEquals("destroyAll", run.pendingApprovalToolName);
            assertTrue(runtime.getPausedRun(run.runId()).isPresent());
        }
    }

    @Test
    void approve_resumesAndCompletes_with_originalToolAllowed() throws Exception {
        try (HarnessRuntime runtime = HarnessRuntime.defaults()) {
            AgentHarness h = buildApprovalHarness();
            AgentRun run = runtime.submit(h, AgentRequest.just("go"));
            waitForStatus(run, AgentRunStatus.AWAITING_APPROVAL, Duration.ofSeconds(5));

            runtime.approve(run.runId(), "destroyAll");
            AgentResult result = run.await(Duration.ofSeconds(5));

            assertEquals(StopReason.COMPLETED, result.stopReason());
            assertTrue(runtime.getPausedRun(run.runId()).isEmpty());
        }
    }

    @Test
    void reject_terminatesRunWithAutonomyBlock() throws Exception {
        try (HarnessRuntime runtime = HarnessRuntime.defaults()) {
            AgentHarness h = buildApprovalHarness();
            AgentRun run = runtime.submit(h, AgentRequest.just("go"));
            waitForStatus(run, AgentRunStatus.AWAITING_APPROVAL, Duration.ofSeconds(5));

            runtime.reject(run.runId(), "destroyAll");
            AgentResult result = run.await(Duration.ofSeconds(5));

            assertEquals(StopReason.AUTONOMY_BLOCK, result.stopReason());
            assertEquals(AgentRunStatus.COMPLETED, run.status());
        }
    }

    @Test
    void pausedRun_isPersisted_viaFlowPersistence() throws Exception {
        InMemoryFlowPersistence store = new InMemoryFlowPersistence();
        try (HarnessRuntime runtime = HarnessRuntime.builder()
                .persistence(store).build()) {
            AgentHarness h = buildApprovalHarness();
            AgentRun run = runtime.submit(h, AgentRequest.just("go"));
            waitForStatus(run, AgentRunStatus.AWAITING_APPROVAL, Duration.ofSeconds(5));
            assertFalse(store.listCheckpoints(run.runId()).isEmpty(),
                    "paused checkpoint must be persisted");
            runtime.reject(run.runId(), "destroyAll");
            run.await(Duration.ofSeconds(5));
            assertTrue(store.listCheckpoints(run.runId()).isEmpty(),
                    "paused checkpoint must be deleted on reject");
        }
    }

    @Test
    void transcriptCodec_roundTripsMessages() {
        var encoded = TranscriptCodec.encode(List.of(
                new org.springframework.ai.chat.messages.SystemMessage("sys"),
                new org.springframework.ai.chat.messages.UserMessage("hi"),
                new org.springframework.ai.chat.messages.AssistantMessage("hello"),
                new org.springframework.ai.chat.messages.AssistantMessage("", Map.of(),
                        List.of(new org.springframework.ai.chat.messages.AssistantMessage.ToolCall(
                                "id1", "function", "echo", "{}")))));
        var decoded = TranscriptCodec.decode(encoded);
        assertEquals(4, decoded.size());
        assertEquals("sys", decoded.get(0).getText());
        assertTrue(decoded.get(3) instanceof org.springframework.ai.chat.messages.AssistantMessage am
                && am.hasToolCalls()
                && am.getToolCalls().get(0).name().equals("echo"));
    }

    @Test
    void withExtraHooks_buildsCloneWith_additionalHook() throws Exception {
        try (HarnessRuntime runtime = HarnessRuntime.defaults()) {
            ChatClient client = FakeChatClient.scripted(FakeChatClient.textResponse("ok"));
            AgentHarness h = AgentHarness.builder(client)
                    .name("clone")
                    .limits(Limits.builder().maxTurns(2).build())
                    .build();
            AtomicInteger seen = new AtomicInteger();
            AgentHarness cloned = h.withExtraHooks(new com.easyflow.agent.hook.AgentHook() {
                @Override public void beforeModelCall(com.easyflow.agent.hook.ModelCallContext ctx) {
                    seen.incrementAndGet();
                }
            });
            cloned.run(AgentRequest.just("hi"));
            assertEquals(1, seen.get());
            // Original harness not affected.
            assertSame(h, h.withExtraHooks(/* empty */));
        }
    }

    @Test
    void approve_rejectsUnknownOrNonPausedRuns() throws Exception {
        try (HarnessRuntime runtime = HarnessRuntime.defaults()) {
            assertThrows(IllegalStateException.class,
                    () -> runtime.approve("does-not-exist", "x"));

            ChatClient client = FakeChatClient.scripted(FakeChatClient.textResponse("ok"));
            AgentHarness h = AgentHarness.builder(client).name("c")
                    .limits(Limits.builder().maxTurns(2).build()).build();
            AgentRun run = runtime.submit(h, AgentRequest.just("hi"));
            run.await(Duration.ofSeconds(5));
            assertThrows(IllegalStateException.class,
                    () -> runtime.approve(run.runId(), "x"));
        }
    }

    @Test
    void getById_returnsRegisteredRun() throws Exception {
        try (HarnessRuntime runtime = HarnessRuntime.defaults()) {
            ChatClient client = FakeChatClient.scripted(FakeChatClient.textResponse("ok"));
            AgentHarness h = AgentHarness.builder(client).name("r")
                    .limits(Limits.builder().maxTurns(2).build()).build();
            AgentRun run = runtime.submit(h, AgentRequest.just("x"));
            assertSame(run, runtime.get(run.runId()).orElseThrow());
            run.await(Duration.ofSeconds(5));
        }
    }

    /* ------------------------------------------------------------------ */

    private static AgentHarness buildApprovalHarness() {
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
                FakeChatClient.textResponse("done"));
        return AgentHarness.builder(client)
                .name("approval")
                .tool(destructive)
                .autonomy(AutonomyPolicy.actWithApproval(List.of("destroyAll")))
                .limits(Limits.builder().maxTurns(3).maxToolCalls(2).build())
                .build();
    }

    private static void waitForStatus(AgentRun run,
                                      AgentRunStatus target,
                                      Duration timeout) throws InterruptedException {
        long deadline = System.currentTimeMillis() + timeout.toMillis();
        while (System.currentTimeMillis() < deadline) {
            if (run.status() == target) return;
            Thread.sleep(10);
        }
        assertEquals(target, run.status(),
                "run did not reach " + target + " within " + timeout);
    }
}
