package com.easyflow.harness;

import com.easyflow.memory.MemoryStore;

/**
 * Binds a {@link MemoryStore} and a conversation window to a harness so
 * each run hydrates the agent context on start and persists the new turn
 * on finish via
 * {@link com.easyflow.agent.MemoryStoreBridge MemoryStoreBridge}.
 *
 * @param store  the backing memory store; {@code null} disables memory
 * @param window number of most-recent messages to hydrate on start
 *               (must be &gt;= 0 when {@code store} is non-null)
 */
public record MemoryOptions(MemoryStore store, int window) {

    public MemoryOptions {
        if (store != null && window < 0) {
            throw new IllegalArgumentException("window must be >= 0");
        }
    }

    /** No memory hydrate / persist. The default. */
    public static MemoryOptions none() {
        return new MemoryOptions(null, 0);
    }

    public static MemoryOptions of(MemoryStore store, int window) {
        return new MemoryOptions(store, window);
    }

    public boolean enabled() {
        return store != null;
    }
}
