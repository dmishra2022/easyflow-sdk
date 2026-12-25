package com.easyflow.agent;

import com.easyflow.core.FlowContext;
import com.easyflow.core.FlowContextKeys;
import com.easyflow.memory.MemoryMessage;
import com.easyflow.memory.MemoryStore;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;

import java.util.List;

/**
 * Translation layer between EasyFlow's provider-neutral {@link MemoryStore}
 * SPI and Spring AI's {@link Message} hierarchy.
 *
 * <p>Call {@link #hydrate(MemoryStore, AgentContext, FlowContext, int)}
 * at the top of a flow run to prepend the session's recent conversation
 * window to the {@link AgentContext#getMessages() AgentContext messages},
 * and {@link #persist(MemoryStore, AgentContext, FlowContext)} at the end
 * to append new user / assistant / tool turns back to the store.</p>
 *
 * <p>The bridge remembers the pre-existing message count at
 * {@link #hydrate} time in {@link AgentContext#getVariables() AgentContext
 * variables} under {@link #PERSIST_START_KEY}, so {@link #persist} appends
 * <em>every</em> message added during the run (user turn, assistant
 * reasoning, tool responses, final answer) rather than only the final
 * message. The counter is advanced after each persist so repeated calls
 * on the same run — e.g. between agent turns — stay idempotent.</p>
 */
public final class MemoryStoreBridge {

    /**
     * Slot on {@link AgentContext#getVariables()} that remembers the
     * index at which the last {@link #hydrate} ended, so {@link #persist}
     * can append everything added after that point.
     */
    public static final String PERSIST_START_KEY = "easyflow.memory.persistStartIndex";

    private MemoryStoreBridge() {}

    /** Load the last {@code window} messages for the session onto the agent context. */
    public static void hydrate(MemoryStore store,
                               AgentContext context,
                               FlowContext<?> shared,
                               int window) {
        if (store == null || context == null || shared == null) return;
        String sessionId = shared.get(FlowContextKeys.SESSION_ID);
        if (sessionId == null) return;
        List<MemoryMessage> recent = store.recentMessages(sessionId, window);
        List<Message> target = context.getMessages();
        for (int i = recent.size() - 1; i >= 0; i--) {
            MemoryMessage mm = recent.get(i);
            target.add(0, toSpringAi(mm));
        }
        // Mark where live content starts so persist() can append everything
        // added after this point — even if the hydrated window was empty.
        context.getVariables().put(PERSIST_START_KEY, target.size());
    }

    /**
     * Append every message added after the most recent {@link #hydrate}
     * call to the store. Updates the start-index so subsequent calls
     * remain idempotent.
     */
    public static void persist(MemoryStore store,
                               AgentContext context,
                               FlowContext<?> shared) {
        if (store == null || context == null || shared == null) return;
        String sessionId = shared.get(FlowContextKeys.SESSION_ID);
        if (sessionId == null) return;
        List<Message> messages = context.getMessages();
        if (messages.isEmpty()) return;
        int startIndex = readStartIndex(context);
        if (startIndex > messages.size()) startIndex = messages.size();
        for (int i = startIndex; i < messages.size(); i++) {
            MemoryMessage mm = fromSpringAi(messages.get(i));
            if (mm != null) store.appendMessage(sessionId, mm);
        }
        context.getVariables().put(PERSIST_START_KEY, messages.size());
    }

    private static int readStartIndex(AgentContext context) {
        Object raw = context.getVariables().get(PERSIST_START_KEY);
        if (raw instanceof Number n) return Math.max(0, n.intValue());
        // Legacy: no hydrate() recorded a boundary. Treat whole history as live
        // to preserve prior append-everything intent on first persist.
        return 0;
    }

    private static Message toSpringAi(MemoryMessage mm) {
        return switch (mm.role()) {
            case "system"    -> new SystemMessage(mm.content());
            case "assistant" -> new AssistantMessage(mm.content());
            default           -> new UserMessage(mm.content());
        };
    }

    private static MemoryMessage fromSpringAi(Message m) {
        if (m == null) return null;
        String text = m.getText();
        if (text == null) return null;
        return switch (m.getMessageType()) {
            case SYSTEM    -> MemoryMessage.system(text);
            case ASSISTANT -> MemoryMessage.assistant(text);
            case TOOL      -> MemoryMessage.tool(text);
            default         -> MemoryMessage.user(text);
        };
    }
}
