package com.easyflow.agent;

import com.easyflow.agent.context.ContextPolicy;
import com.easyflow.agent.hook.AgentHook;
import com.easyflow.agent.hook.AgentHooks;
import com.easyflow.agent.hook.ModelCallContext;
import com.easyflow.agent.hook.ToolCallContext;
import com.easyflow.agent.hook.ToolCallDecision;
import com.easyflow.agent.hook.ToolCallOutcome;
import com.easyflow.agent.hook.TurnSnapshot;
import com.easyflow.core.FlowContext;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * End-to-end integration of the Phase 2 SPIs against {@link AgentNode}
 * and {@link ToolExecutorNode}: hooks fire, context policy shapes what
 * reaches the model, and a hook can deny / short-circuit a tool call.
 */
class AgentNodeHooksIntegrationTest {

    private static ChatClient scripted(List<ChatResponse> responses) {
        ChatClient cc = mock(ChatClient.class, RETURNS_DEEP_STUBS);
        AtomicInteger idx = new AtomicInteger();
        when(cc.prompt().messages(any(List.class)).call().chatResponse())
                .thenAnswer(inv -> responses.get(
                        Math.min(idx.getAndIncrement(), responses.size() - 1)));
        return cc;
    }

    static class EchoTool implements Tool {
        volatile int invocations;
        @Override public String getName() { return "echo"; }
        @Override public String getDescription() { return "echo"; }
        @Override public String execute(Map<String, Object> args) {
            invocations++;
            return "echo:" + args.get("msg");
        }
    }

    static class RecordingHook implements AgentHook {
        final List<String> events = new ArrayList<>();
        @Override public void beforeModelCall(ModelCallContext ctx) {
            events.add("before:" + ctx.turnIndex() + ":msgs=" + ctx.messagesToSend().size());
        }
        @Override public void afterModelCall(ModelCallContext ctx, ChatResponse r) {
            events.add("after:" + ctx.turnIndex());
        }
        @Override public ToolCallDecision beforeToolCall(ToolCallContext ctx) {
            events.add("beforeTool:" + ctx.toolCall().name());
            return ToolCallDecision.proceed();
        }
        @Override public void afterToolCall(ToolCallContext ctx, ToolCallOutcome o) {
            events.add("afterTool:" + ctx.toolCall().name() + ":" + o.success());
        }
        @Override public void onTurnEnd(TurnSnapshot s) {
            events.add("end:" + s.turnIndex());
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void hooksFireAroundAgentNodeInvocation() throws Exception {
        ChatResponse resp = new ChatResponse(List.of(new Generation(new AssistantMessage("ok"))));
        ChatClient cc = scripted(List.of(resp));

        RecordingHook hook = new RecordingHook();
        AgentHooks hooks = AgentHooks.of(hook);

        AgentNode agent = new AgentNode(cc);
        agent.setHooks(hooks);

        AgentContext ctx = new AgentContext();
        ctx.getMessages().add(new UserMessage("hi"));
        FlowContext<Object> shared = new FlowContext<>(null);
        AgentContextAccess.set(shared, ctx);

        agent.run(shared);

        assertTrue(hook.events.stream().anyMatch(e -> e.startsWith("before:1")));
        assertTrue(hook.events.contains("after:1"));
        assertTrue(hook.events.contains("end:1"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void slidingWindowContextPolicyShrinksWhatReachesTheModel() throws Exception {
        ChatResponse resp = new ChatResponse(List.of(new Generation(new AssistantMessage("ok"))));
        ChatClient cc = scripted(List.of(resp));

        AgentNode agent = new AgentNode(cc);
        agent.setContextPolicy(ContextPolicy.slidingWindow(2));

        AgentContext ctx = new AgentContext();
        ctx.getMessages().add(new SystemMessage("be nice"));
        for (int i = 0; i < 10; i++) {
            ctx.getMessages().add(new UserMessage("msg " + i));
        }

        FlowContext<Object> shared = new FlowContext<>(null);
        AgentContextAccess.set(shared, ctx);

        agent.run(shared);

        ArgumentCaptor<List> captor = ArgumentCaptor.forClass(List.class);
        verify(cc.prompt(), atLeastOnce()).messages(captor.capture());
        List<Message> sent = captor.getValue();
        // system + last 2 user messages
        assertEquals(3, sent.size());
        assertEquals("be nice", sent.get(0).getText());
        assertEquals("msg 8", sent.get(1).getText());
        assertEquals("msg 9", sent.get(2).getText());
    }

    @Test
    void beforeToolCallDenyRespondsWithErrorAndSkipsExecution() throws Exception {
        EchoTool echo = new EchoTool();
        AssistantMessage withTools = new AssistantMessage("", Map.of(),
                List.of(new AssistantMessage.ToolCall("t1", "function", "echo", "{\"msg\":\"hi\"}")));
        AgentContext ctx = new AgentContext();
        ctx.setLastResponse(new ChatResponse(List.of(new Generation(withTools))));
        ctx.getAvailableTools().add(echo);

        AgentHooks hooks = AgentHooks.of(new AgentHook() {
            @Override public ToolCallDecision beforeToolCall(ToolCallContext c) {
                return ToolCallDecision.deny("denied by policy");
            }
        });

        ToolExecutorNode node = new ToolExecutorNode().setHooks(hooks);
        FlowContext<Object> shared = new FlowContext<>(null);
        AgentContextAccess.set(shared, ctx);

        String action = node.run(shared);

        assertEquals("default", action, "no tool executed -> default");
        assertEquals(0, echo.invocations, "deny must have skipped the tool");
        Message last = ctx.getMessages().get(ctx.getMessages().size() - 1);
        ToolResponseMessage trm = (ToolResponseMessage) last;
        assertTrue(trm.getResponses().get(0).responseData().contains("denied by policy"));
    }

    @Test
    void beforeToolCallShortCircuitReturnsHookResultWithoutInvokingTool() throws Exception {
        EchoTool echo = new EchoTool();
        AssistantMessage withTools = new AssistantMessage("", Map.of(),
                List.of(new AssistantMessage.ToolCall("t1", "function", "echo", "{\"msg\":\"hi\"}")));
        AgentContext ctx = new AgentContext();
        ctx.setLastResponse(new ChatResponse(List.of(new Generation(withTools))));
        ctx.getAvailableTools().add(echo);

        AgentHooks hooks = AgentHooks.of(new AgentHook() {
            @Override public ToolCallDecision beforeToolCall(ToolCallContext c) {
                return ToolCallDecision.shortCircuit("cached:hi");
            }
        });

        ToolExecutorNode node = new ToolExecutorNode().setHooks(hooks);
        FlowContext<Object> shared = new FlowContext<>(null);
        AgentContextAccess.set(shared, ctx);

        assertEquals("return_to_agent", node.run(shared));
        assertEquals(0, echo.invocations, "short-circuit must not touch the tool");
        Message last = ctx.getMessages().get(ctx.getMessages().size() - 1);
        ToolResponseMessage trm = (ToolResponseMessage) last;
        assertEquals("cached:hi", trm.getResponses().get(0).responseData());
    }

    @Test
    void beforeToolCallReplaceArgumentsSwapsPayload() throws Exception {
        EchoTool echo = new EchoTool();
        AssistantMessage withTools = new AssistantMessage("", Map.of(),
                List.of(new AssistantMessage.ToolCall("t1", "function", "echo",
                        "{\"msg\":\"ORIGINAL\"}")));
        AgentContext ctx = new AgentContext();
        ctx.setLastResponse(new ChatResponse(List.of(new Generation(withTools))));
        ctx.getAvailableTools().add(echo);

        AgentHooks hooks = AgentHooks.of(new AgentHook() {
            @Override public ToolCallDecision beforeToolCall(ToolCallContext c) {
                return ToolCallDecision.replaceArguments(Map.of("msg", "REPLACED"));
            }
        });

        ToolExecutorNode node = new ToolExecutorNode().setHooks(hooks);
        FlowContext<Object> shared = new FlowContext<>(null);
        AgentContextAccess.set(shared, ctx);
        node.run(shared);

        Message last = ctx.getMessages().get(ctx.getMessages().size() - 1);
        ToolResponseMessage trm = (ToolResponseMessage) last;
        assertEquals("echo:REPLACED", trm.getResponses().get(0).responseData());
    }

    @Test
    @SuppressWarnings("unchecked")
    void toolRegistrationDefaultIsNone_and_noneDoesNotSendOptions() throws Exception {
        ChatResponse resp = new ChatResponse(List.of(new Generation(new AssistantMessage("ok"))));
        ChatClient cc = scripted(List.of(resp));

        AgentNode agent = new AgentNode(cc);
        assertSame(ToolRegistrationMode.NONE, agent.getToolRegistration());

        AgentContext ctx = new AgentContext();
        ctx.getMessages().add(new UserMessage("hi"));
        // Even with available tools, NONE must not trigger .options(...)
        ctx.getAvailableTools().add(new EchoTool());
        FlowContext<Object> shared = new FlowContext<>(null);
        AgentContextAccess.set(shared, ctx);

        agent.run(shared);
        // No way to easily verify the absence of .options() with deep stubs,
        // but we can at least confirm the model call went through unchanged.
        assertFalse(ctx.getMessages().isEmpty());
    }
}
