package com.easyflow.core;

import java.util.ArrayList;
import java.util.List;

/**
 * node that takes an Iterable of P and executes sequentially, mapping it to a List of E.
 */
public abstract class BatchNode<P, E> extends Node<Iterable<P>, List<E>> {

    public BatchNode() {
        super();
    }

    public BatchNode(int maxRetries, long waitDelayMs) {
        super(maxRetries, waitDelayMs);
    }

    public BatchNode(int maxRetries, long waitDelayMs, long timeoutMs) {
        super(maxRetries, waitDelayMs, timeoutMs);
    }

    @Override
    public List<E> exec(Iterable<P> items) throws Exception {
        List<E> results = new ArrayList<>();
        if (items != null) {
            for (P item : items) {
                results.add(execItem(item));
            }
        }
        return results;
    }

    protected abstract E execItem(P item) throws Exception;
}
