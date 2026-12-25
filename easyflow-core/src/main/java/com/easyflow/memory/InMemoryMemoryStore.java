package com.easyflow.memory;

import java.util.ArrayList;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Default {@link MemoryStore} that keeps everything in process memory.
 *
 * <p>Thread-safe at the session level: operations on different sessions
 * are independent, operations on the same session synchronise on the
 * per-session message list.</p>
 */
public class InMemoryMemoryStore implements MemoryStore {

    private final Map<String, LinkedList<MemoryMessage>> conversations = new ConcurrentHashMap<>();
    private final Map<String, Map<String, String>> facts = new ConcurrentHashMap<>();
    private int maxMessagesPerSession = 1024;

    public int getMaxMessagesPerSession() { return maxMessagesPerSession; }

    public InMemoryMemoryStore setMaxMessagesPerSession(int maxMessagesPerSession) {
        if (maxMessagesPerSession < 1) throw new IllegalArgumentException("must be >= 1");
        this.maxMessagesPerSession = maxMessagesPerSession;
        return this;
    }

    @Override
    public void appendMessage(String sessionId, MemoryMessage message) {
        if (sessionId == null || message == null) return;
        LinkedList<MemoryMessage> list = conversations.computeIfAbsent(
                sessionId, k -> new LinkedList<>());
        synchronized (list) {
            list.add(message);
            while (list.size() > maxMessagesPerSession) list.removeFirst();
        }
    }

    @Override
    public List<MemoryMessage> recentMessages(String sessionId, int limit) {
        LinkedList<MemoryMessage> list = conversations.get(sessionId);
        if (list == null) return List.of();
        synchronized (list) {
            int from = Math.max(0, list.size() - limit);
            return new ArrayList<>(list.subList(from, list.size()));
        }
    }

    @Override
    public void putFact(String sessionId, String key, String value) {
        if (sessionId == null || key == null) return;
        facts.computeIfAbsent(sessionId, k -> new ConcurrentHashMap<>()).put(key, value);
    }

    @Override
    public String getFact(String sessionId, String key) {
        Map<String, String> session = facts.get(sessionId);
        return session != null ? session.get(key) : null;
    }

    @Override
    public void clear(String sessionId) {
        conversations.remove(sessionId);
        facts.remove(sessionId);
    }
}
