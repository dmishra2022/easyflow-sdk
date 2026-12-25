package com.easyflow.memory;

import java.time.Instant;

/**
 * One stored message in a {@link MemoryStore} conversation window.
 *
 * <p>Deliberately plain so persistence implementations can map it to any
 * schema. The {@link #role role} string follows the common
 * {@code system|user|assistant|tool} convention; adapters bridging to
 * Spring AI's {@code Message} hierarchy translate as needed.</p>
 */
public record MemoryMessage(
        String role,
        String content,
        Instant timestamp) {

    public static MemoryMessage user(String content)      { return new MemoryMessage("user", content, Instant.now()); }
    public static MemoryMessage assistant(String content) { return new MemoryMessage("assistant", content, Instant.now()); }
    public static MemoryMessage system(String content)    { return new MemoryMessage("system", content, Instant.now()); }
    public static MemoryMessage tool(String content)      { return new MemoryMessage("tool", content, Instant.now()); }
}
