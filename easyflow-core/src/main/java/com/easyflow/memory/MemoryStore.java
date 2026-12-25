package com.easyflow.memory;

import java.util.List;

/**
 * Pluggable long-term conversation / state memory, keyed by session.
 *
 * <p>Agents that span multiple user turns use a {@link MemoryStore} to
 * carry a rolling conversation window and (optionally) key-value facts
 * across runs. Implementations may back the store with in-memory maps,
 * a relational database, a vector store, or a managed service.</p>
 *
 * <p>The SPI is deliberately plain-text: embedding similarity, summarisation,
 * windowing policies and the like are implementation concerns, not core
 * types, so the SPI stays stable while providers evolve.</p>
 */
public interface MemoryStore {

    /** Append a message to the session's conversation history. */
    void appendMessage(String sessionId, MemoryMessage message);

    /** Return the most recent {@code limit} messages for the session, in order. */
    List<MemoryMessage> recentMessages(String sessionId, int limit);

    /** Store or replace a key-value fact scoped to the session. */
    void putFact(String sessionId, String key, String value);

    /** Return the current value for the key, or {@code null} if absent. */
    String getFact(String sessionId, String key);

    /** Drop every message and fact for the session. */
    void clear(String sessionId);
}
