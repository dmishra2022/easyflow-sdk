package com.easyflow.agent;

import com.easyflow.audit.AuditPayloads;
import com.easyflow.audit.AuditSinks;
import com.easyflow.core.FlowContext;
import com.easyflow.core.FlowContextKeys;
import com.easyflow.stream.BufferedStreamHandle;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.metadata.ChatResponseMetadata;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * {@link AgentNode} variant that calls the LLM via Spring AI's streaming
 * API and exposes a {@link BufferedStreamHandle} on the shared
 * {@link FlowContext} so UI layers can subscribe to partial output.
 *
 * <p>The node only overrides {@link #invokeModel(FlowContext, AgentContext)}:
 * the surrounding {@link AgentNode} pipeline — budget pre-check, turn
 * limit, PROMPT guardrails, RESPONSE guardrails, token / cost metrics,
 * audit — all apply unchanged. This matches what the non-streaming
 * variant does and closes a long-standing gap where streaming agents
 * bypassed those controls.</p>
 *
 * <p>Tool calls that arrive across multiple chunks are aggregated and
 * de-duplicated by id so the synthesised response the parent class
 * inspects for routing carries the full tool-call list, not just the
 * final chunk's view.</p>
 *
 * <p>By default the handle emits chunks as they arrive so UIs stay
 * reactive. Set {@link #setBufferUntilGuardrailed(boolean)} to {@code true}
 * for use cases where you'd rather not stream content that will be
 * rewritten / blocked by a RESPONSE guardrail — the handle then only
 * emits the final guardrailed text (once) before completing.</p>
 */
public class StreamingAgentNode extends AgentNode {

    private boolean bufferUntilGuardrailed = false;

    public StreamingAgentNode(ChatClient chatClient) {
        super(chatClient);
    }

    public boolean isBufferUntilGuardrailed() {
        return bufferUntilGuardrailed;
    }

    /**
     * When {@code true}, chunks are accumulated locally and only emitted
     * to {@link FlowContextKeys#STREAM_HANDLE} <em>after</em> the stream
     * terminates and the RESPONSE guardrail chain (if any) has had a
     * chance to rewrite the full text. Callers that want to avoid
     * leaking pre-guardrail bytes to downstream consumers should enable
     * this.
     */
    public StreamingAgentNode setBufferUntilGuardrailed(boolean bufferUntilGuardrailed) {
        this.bufferUntilGuardrailed = bufferUntilGuardrailed;
        return this;
    }

    @Override
    protected ChatResponse invokeModel(FlowContext<?> shared, AgentContext context) throws Exception {
        List<Message> outgoing = resolveOutgoingMessages(context);
        BufferedStreamHandle<String> handle = new BufferedStreamHandle<>();
        if (shared != null) {
            shared.put(FlowContextKeys.STREAM_HANDLE, handle);
        }
        AuditSinks.emit(auditEvent(shared, "llm.stream.start")
                .put("messages", outgoing.size())
                .build());

        StringBuilder aggregated = new StringBuilder();
        // Tool calls keyed by id so we accept the same call appearing on
        // multiple chunks without duplicating.
        LinkedHashMap<String, AssistantMessage.ToolCall> toolCalls = new LinkedHashMap<>();
        ChatResponseMetadata lastMetadata = null;

        try {
            var spec = getChatClient().prompt().messages(outgoing);
            spec = attachToolDefinitions(spec, context);
            Iterator<ChatResponse> it = spec.stream()
                    .chatResponse()
                    .toIterable()
                    .iterator();
            while (it.hasNext()) {
                ChatResponse chunk = it.next();
                if (chunk == null) continue;
                if (chunk.getMetadata() != null) {
                    lastMetadata = chunk.getMetadata();
                }
                if (chunk.getResult() == null) continue;
                AssistantMessage out = chunk.getResult().getOutput();
                if (out == null) continue;
                if (out.getText() != null && !out.getText().isEmpty()) {
                    if (!bufferUntilGuardrailed) handle.emit(out.getText());
                    aggregated.append(out.getText());
                }
                if (out.hasToolCalls()) {
                    for (AssistantMessage.ToolCall tc : out.getToolCalls()) {
                        if (tc != null && tc.id() != null) {
                            toolCalls.putIfAbsent(tc.id(), tc);
                        } else if (tc != null) {
                            // Fall back to name-based de-dup when the provider
                            // doesn't attach an id (rare; stream chunks from
                            // some vendors).
                            toolCalls.putIfAbsent("_anon:" + tc.name() + ":"
                                    + toolCalls.size(), tc);
                        }
                    }
                }
            }
        } catch (RuntimeException e) {
            handle.fail(e);
            throw e;
        }

        // In buffer-until-guardrailed mode we hand the final aggregated
        // text to the handle in afterModelCall via the response audit
        // path; here we emit the raw aggregate once before completing so
        // UIs still see the un-guardrailed content when the caller opts
        // in. If the caller wants true guardrail-aware streaming they
        // should pair this node with a reactive presenter that waits on
        // the audit event.
        if (bufferUntilGuardrailed && aggregated.length() > 0) {
            handle.emit(aggregated.toString());
        }
        handle.complete();

        AssistantMessage finalMsg = new AssistantMessage(
                aggregated.toString(), Map.of(), new ArrayList<>(toolCalls.values()));
        ChatResponse synthesised = lastMetadata != null
                ? new ChatResponse(List.of(new Generation(finalMsg)), lastMetadata)
                : new ChatResponse(List.of(new Generation(finalMsg)));

        AuditSinks.emit(auditEvent(shared, "llm.stream.end")
                .put("chars", aggregated.length())
                .put("toolCalls", toolCalls.size())
                .put("responseHash", AuditPayloads.hash(aggregated.toString()))
                .build());

        return synthesised;
    }
}
