package com.easyflow.agent;

import com.easyflow.EasyFlow;
import com.easyflow.core.Flow;
import com.easyflow.core.FlowContext;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;

import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * End-to-end test of the ReAct loop: {@link AgentNode} issues a tool call
 * on its first invocation, {@link ToolExecutorNode} dispatches it, and
 * {@link AgentNode} finishes on its second invocation.
 *
 * <p>Uses Mockito deep stubs over the Spring AI {@link ChatClient} fluent
 * API so no live model is contacted.</p>
 */
class ReactLoopEndToEndTest {

    static class RecordingTool implements Tool {
        volatile Map<String, Object> lastArgs;
        volatile int invocations;

        @Override public String getName() { return "echo"; }
        @Override public String getDescription() { return "Echoes an argument"; }
        @Override
        public String execute(Map<String, Object> arguments) {
            invocations++;
            lastArgs = arguments;
            return "echoed:" + arguments.get("msg");
        }
    }

    @Test
    void reactLoopIssuesToolCallThenFinishes() throws Exception {
        AssistantMessage.ToolCall toolCall = new AssistantMessage.ToolCall(
                "call-1", "function", "echo", "{\"msg\":\"hello\"}");
        AssistantMessage toolCallMsg = new AssistantMessage("", Map.of(), List.of(toolCall));
        AssistantMessage finalMsg = new AssistantMessage("done");

        ChatResponse firstResponse = new ChatResponse(List.of(new Generation(toolCallMsg)));
        ChatResponse finalResponse = new ChatResponse(List.of(new Generation(finalMsg)));

        ChatClient chatClient = mock(ChatClient.class, RETURNS_DEEP_STUBS);
        AtomicInteger callCount = new AtomicInteger();
        when(chatClient.prompt().messages(any(List.class)).call().chatResponse())
                .thenAnswer(inv -> callCount.incrementAndGet() == 1 ? firstResponse : finalResponse);

        AgentNode think = new AgentNode(chatClient);
        ToolExecutorNode act = new ToolExecutorNode();

        Flow flow = EasyFlow.flow()
                .start(think)
                .then(act, "call_tool")
                .then(think, "return_to_agent")
                .build();

        RecordingTool tool = new RecordingTool();
        AgentContext agentContext = new AgentContext();
        agentContext.getAvailableTools().add(tool);

        FlowContext<Object> shared = new FlowContext<>(null);
        AgentContextAccess.set(shared, agentContext);

        flow.run(shared);

        assertEquals(1, tool.invocations, "tool should execute exactly once");
        assertEquals("hello", tool.lastArgs.get("msg"));
        assertEquals(2, callCount.get(), "LLM should be called twice (think -> act -> think)");
        assertSame(finalResponse, agentContext.getLastResponse());
        // final response has no tool calls -> the loop exited
        assertTrue(!agentContext.getLastResponse().getResult().getOutput().hasToolCalls());
    }
}
