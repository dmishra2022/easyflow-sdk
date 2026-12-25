package com.easyflow.memory;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class InMemoryMemoryStoreTest {

    @Test
    void appendsAndReturnsRecentMessages() {
        InMemoryMemoryStore s = new InMemoryMemoryStore();
        s.appendMessage("sess", MemoryMessage.user("one"));
        s.appendMessage("sess", MemoryMessage.assistant("two"));
        s.appendMessage("sess", MemoryMessage.user("three"));

        List<MemoryMessage> last2 = s.recentMessages("sess", 2);
        assertEquals(2, last2.size());
        assertEquals("two", last2.get(0).content());
        assertEquals("three", last2.get(1).content());
    }

    @Test
    void respectsMaxMessagesWindow() {
        InMemoryMemoryStore s = new InMemoryMemoryStore().setMaxMessagesPerSession(3);
        for (int i = 0; i < 10; i++) {
            s.appendMessage("sess", MemoryMessage.user("m" + i));
        }
        List<MemoryMessage> all = s.recentMessages("sess", 100);
        assertEquals(3, all.size());
        assertEquals("m7", all.get(0).content());
        assertEquals("m9", all.get(2).content());
    }

    @Test
    void putAndGetFact() {
        InMemoryMemoryStore s = new InMemoryMemoryStore();
        s.putFact("sess", "user.name", "Alice");
        assertEquals("Alice", s.getFact("sess", "user.name"));
        assertNull(s.getFact("sess", "unknown"));
    }

    @Test
    void clearRemovesSession() {
        InMemoryMemoryStore s = new InMemoryMemoryStore();
        s.appendMessage("sess", MemoryMessage.user("hi"));
        s.putFact("sess", "k", "v");
        s.clear("sess");
        assertTrue(s.recentMessages("sess", 10).isEmpty());
        assertNull(s.getFact("sess", "k"));
    }
}
