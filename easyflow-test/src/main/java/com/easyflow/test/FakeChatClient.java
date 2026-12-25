package com.easyflow.test;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatResponse;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Map;

/**
 * Thin static-factory wrapper around {@link ScriptedChatClient}. Kept
 * for backward compatibility with callers that only want a scripted
 * {@link ChatClient} instance plus a cheap way to count invocations.
 *
 * <p>Prefer {@link ScriptedChatClient} directly when you need request
 * recording, streaming scripts, or fluent {@code .options(...)} /
 * {@code .tools(...)} support.</p>
 */
public final class FakeChatClient {

    private FakeChatClient() {}

    /**
     * Build a scripted {@link ChatClient}. The last response is replayed
     * once the queue drains.
     */
    public static ChatClient scripted(ChatResponse... responses) {
        if (responses == null || responses.length == 0) {
            throw new IllegalArgumentException("At least one scripted response is required");
        }
        ScriptedChatClient scripted = ScriptedChatClient.of(responses);
        ChatClient client = scripted.client();
        REGISTRY.put(client, scripted);
        return client;
    }

    /** Convenience: scripted response with a single assistant text turn. */
    public static ChatResponse textResponse(String text) {
        return ScriptedChatClient.responseText(text);
    }

    /** Convenience: scripted response that asks the agent to invoke a tool. */
    public static ChatResponse toolCallResponse(String toolName, String argumentsJson) {
        return ScriptedChatClient.toolCallResponse(toolName, argumentsJson);
    }

    /** Return how many times {@code client} has been invoked (0 for non-fake clients). */
    public static int invocations(ChatClient client) {
        ScriptedChatClient s = REGISTRY.get(client);
        return s != null ? s.invocationCount() : 0;
    }

    /**
     * Access the underlying {@link ScriptedChatClient} for advanced
     * inspection (request recording, streaming counts, etc.). Returns
     * {@code null} for clients not produced by {@link #scripted}.
     */
    public static ScriptedChatClient underlying(ChatClient client) {
        return REGISTRY.get(client);
    }

    private static final Map<ChatClient, ScriptedChatClient> REGISTRY =
            Collections.synchronizedMap(new IdentityHashMap<>());
}
