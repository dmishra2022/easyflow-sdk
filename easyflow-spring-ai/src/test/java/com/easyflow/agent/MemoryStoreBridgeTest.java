package com.easyflow.agent;

import com.easyflow.core.FlowContext;
import com.easyflow.core.FlowContextKeys;
import com.easyflow.memory.InMemoryMemoryStore;
import com.easyflow.memory.MemoryMessage;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.chat.messages.UserMessage;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * {@link MemoryStoreBridge#persist} must append every message added
 * between {@code hydrate} and {@code persist}, not just the last one.
 */
class MemoryStoreBridgeTest {

    @Test
    void persistWritesAllMessagesAddedAfterHydrate() {
        InMemoryMemoryStore store = new InMemoryMemoryStore();
        FlowContext<Object> shared = new FlowContext<>(null);
        shared.put(FlowContextKeys.SESSION_ID, "s1");

        // Seed the store with a prior turn so hydrate pulls something in.
        store.appendMessage("s1", MemoryMessage.user("hi"));
        store.appendMessage("s1", MemoryMessage.assistant("hello"));

        AgentContext ctx = new AgentContext();
        MemoryStoreBridge.hydrate(store, ctx, shared, 10);
        assertEquals(2, ctx.getMessages().size());

        // Add a new turn: user ask + assistant answer + tool response
        ctx.getMessages().add(new UserMessage("what time is it"));
        ctx.getMessages().add(new AssistantMessage("I called a tool"));
        ctx.getMessages().add(new ToolResponseMessage(List.of(
                new ToolResponseMessage.ToolResponse("t1", "clock", "12:00"))));
        ctx.getMessages().add(new AssistantMessage("it's noon"));

        MemoryStoreBridge.persist(store, ctx, shared);

        // Original 2 + 4 new = 6 messages for this session in the store.
        List<MemoryMessage> stored = store.recentMessages("s1", 100);
        assertEquals(6, stored.size(),
                "persist should have appended every new message, not just the last");
    }

    @Test
    void repeatedPersistIsIdempotent() {
        InMemoryMemoryStore store = new InMemoryMemoryStore();
        FlowContext<Object> shared = new FlowContext<>(null);
        shared.put(FlowContextKeys.SESSION_ID, "s2");

        AgentContext ctx = new AgentContext();
        MemoryStoreBridge.hydrate(store, ctx, shared, 10);

        ctx.getMessages().add(new UserMessage("q1"));
        ctx.getMessages().add(new AssistantMessage("a1"));
        MemoryStoreBridge.persist(store, ctx, shared);
        MemoryStoreBridge.persist(store, ctx, shared);
        MemoryStoreBridge.persist(store, ctx, shared);

        assertEquals(2, store.recentMessages("s2", 100).size(),
                "second and third persist should be no-ops");
    }

    @Test
    void persistWithoutHydrateStillAppendsEverything() {
        InMemoryMemoryStore store = new InMemoryMemoryStore();
        FlowContext<Object> shared = new FlowContext<>(null);
        shared.put(FlowContextKeys.SESSION_ID, "s3");

        AgentContext ctx = new AgentContext();
        ctx.getMessages().add(new UserMessage("ask"));
        ctx.getMessages().add(new AssistantMessage("answer"));

        MemoryStoreBridge.persist(store, ctx, shared);
        assertEquals(2, store.recentMessages("s3", 100).size());
    }
}
