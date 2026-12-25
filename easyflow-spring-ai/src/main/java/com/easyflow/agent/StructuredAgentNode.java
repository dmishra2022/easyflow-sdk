package com.easyflow.agent;

import com.easyflow.audit.AuditSinks;
import com.easyflow.core.FlowContext;
import com.easyflow.core.FlowContextKey;
import com.easyflow.exception.NodeExecutionException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatResponse;

/**
 * {@link AgentNode} variant that expects the LLM to reply with a JSON
 * document matching a POJO shape and stores the parsed value on the
 * shared {@link FlowContext}.
 *
 * <p>Workflow:</p>
 * <ol>
 *   <li>Delegate to {@link AgentNode#exec(AgentContext)} to call the model
 *       and collect a {@link ChatResponse}.</li>
 *   <li>Extract the assistant text and parse it as JSON into
 *       {@link #targetType}.</li>
 *   <li>Store the parsed value under {@link #outputKey outputKey} on the
 *       shared context so downstream nodes can read it with a typed key.</li>
 * </ol>
 *
 * <p>Parsing failures surface as {@link NodeExecutionException} so the
 * surrounding flow's retry / fallback semantics apply.</p>
 */
public class StructuredAgentNode<T> extends AgentNode {

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    private final Class<T> targetType;
    private final FlowContextKey<T> outputKey;

    public StructuredAgentNode(ChatClient chatClient,
                               Class<T> targetType,
                               FlowContextKey<T> outputKey) {
        super(chatClient);
        this.targetType = targetType;
        this.outputKey = outputKey;
    }

    public Class<T> getTargetType() { return targetType; }

    public FlowContextKey<T> getOutputKey() { return outputKey; }

    @Override
    public ChatResponse exec(AgentContext context) throws Exception {
        ChatResponse response = super.exec(context);
        if (response == null || response.getResult() == null) {
            return response;
        }
        String text = response.getResult().getOutput() != null
                ? response.getResult().getOutput().getText() : null;
        if (text == null || text.isBlank()) return response;

        FlowContext<?> shared = currentShared();
        try {
            T parsed = OBJECT_MAPPER.readValue(stripFences(text), targetType);
            if (shared != null && outputKey != null) {
                shared.put(outputKey, parsed);
            }
            AuditSinks.emit(auditEvent(shared, "structured.parsed")
                    .put("type", targetType.getName())
                    .build());
        } catch (Exception parseFailure) {
            AuditSinks.emit(auditEvent(shared, "structured.error")
                    .put("type", targetType.getName())
                    .put("error", parseFailure.getClass().getSimpleName())
                    .put("message", parseFailure.getMessage())
                    .build());
            throw new NodeExecutionException(getName(),
                    "Structured output could not be parsed as " + targetType.getName(),
                    parseFailure);
        }
        return response;
    }

    /** Remove markdown code fences the LLM may wrap JSON in. */
    private static String stripFences(String text) {
        String t = text.trim();
        if (t.startsWith("```")) {
            int firstNewline = t.indexOf('\n');
            if (firstNewline > 0) t = t.substring(firstNewline + 1);
            if (t.endsWith("```")) t = t.substring(0, t.length() - 3);
        }
        return t.trim();
    }
}
