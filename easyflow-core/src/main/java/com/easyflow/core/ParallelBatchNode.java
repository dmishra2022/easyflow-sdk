package com.easyflow.core;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;

/**
 * Native Java Virtual Threads substitute for async execution.
 * Easily runs large iterables concurrently without thread exhaustion!
 */
public abstract class ParallelBatchNode<P, E> extends BatchNode<P, E> {

    public ParallelBatchNode() {
        super();
    }

    public ParallelBatchNode(int maxRetries, long waitDelayMs) {
        super(maxRetries, waitDelayMs);
    }

    public ParallelBatchNode(int maxRetries, long waitDelayMs, long timeoutMs) {
        super(maxRetries, waitDelayMs, timeoutMs);
    }

    @Override
    public List<E> exec(Iterable<P> items) throws Exception {
        if (items == null) return List.of();

        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Callable<E>> tasks = new ArrayList<>();
            for (P item : items) {
                P itemCtx = item; // effectively final for lambda capture
                tasks.add(() -> execItem(itemCtx));
            }
            return executor.invokeAll(tasks).stream()
                .map(f -> {
                    try {
                        return f.get();
                    } catch (Exception e) {
                        throw new RuntimeException(e);
                    }
                })
                .toList();
        }
    }
}
