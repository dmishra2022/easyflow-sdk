package com.easyflow.stream;

import java.util.function.Consumer;

/**
 * Opaque handle a caller can use to subscribe to partial output produced
 * by a flow or node, independent of the underlying provider's streaming
 * SDK.
 *
 * <p>Implementations buffer events until a subscriber is attached (so
 * callers that enter the flow and subscribe asynchronously are not
 * racing with the producer).</p>
 *
 * @param <E> event type (typically {@code String} chunks for LLM output,
 *            but can be a provider-specific delta record)
 */
public interface StreamHandle<E> extends AutoCloseable {

    /** Register a listener for subsequent (and buffered) chunks. */
    StreamHandle<E> subscribe(Consumer<? super E> chunkListener);

    /** Register a listener for stream completion. */
    StreamHandle<E> onComplete(Runnable completeListener);

    /** Register a listener for errors raised while producing chunks. */
    StreamHandle<E> onError(Consumer<Throwable> errorListener);

    /** {@code true} once the producer has signalled completion. */
    boolean isComplete();

    /** Idempotent close; releases listeners and buffered chunks. */
    @Override
    void close();
}
