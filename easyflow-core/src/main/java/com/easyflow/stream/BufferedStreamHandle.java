package com.easyflow.stream;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * Simple {@link StreamHandle} that buffers every chunk until a subscriber
 * attaches, then forwards both the buffered backlog and new chunks to the
 * subscriber(s).
 *
 * <p>Thread safety: safe for one producer and multiple consumers. The
 * handle is designed for intra-process streaming between an EasyFlow node
 * and the application's UI layer; distributed propagation needs a
 * different implementation.</p>
 */
public class BufferedStreamHandle<E> implements StreamHandle<E> {

    private final Object lock = new Object();
    private final List<E> buffered = new ArrayList<>();
    private final List<Consumer<? super E>> chunkListeners = new CopyOnWriteArrayList<>();
    private final List<Runnable> completeListeners = new CopyOnWriteArrayList<>();
    private final List<Consumer<Throwable>> errorListeners = new CopyOnWriteArrayList<>();
    private volatile boolean complete = false;
    private volatile Throwable error;

    /** Called by the producer for every new chunk. */
    public void emit(E chunk) {
        synchronized (lock) {
            buffered.add(chunk);
        }
        for (Consumer<? super E> l : chunkListeners) {
            try { l.accept(chunk); } catch (Exception ignored) {}
        }
    }

    /** Called by the producer once the stream has finished successfully. */
    public void complete() {
        if (complete) return;
        complete = true;
        for (Runnable l : completeListeners) {
            try { l.run(); } catch (Exception ignored) {}
        }
    }

    /** Called by the producer when a terminal error occurs. */
    public void fail(Throwable t) {
        if (complete) return;
        this.error = t;
        this.complete = true;
        for (Consumer<Throwable> l : errorListeners) {
            try { l.accept(t); } catch (Exception ignored) {}
        }
    }

    @Override
    public StreamHandle<E> subscribe(Consumer<? super E> chunkListener) {
        if (chunkListener == null) return this;
        synchronized (lock) {
            // Replay buffered chunks for late subscribers.
            for (E b : buffered) chunkListener.accept(b);
        }
        chunkListeners.add(chunkListener);
        return this;
    }

    @Override
    public StreamHandle<E> onComplete(Runnable l) {
        if (l == null) return this;
        if (complete && error == null) l.run();
        else completeListeners.add(l);
        return this;
    }

    @Override
    public StreamHandle<E> onError(Consumer<Throwable> l) {
        if (l == null) return this;
        if (error != null) l.accept(error);
        else errorListeners.add(l);
        return this;
    }

    @Override
    public boolean isComplete() { return complete; }

    @Override
    public void close() {
        chunkListeners.clear();
        completeListeners.clear();
        errorListeners.clear();
        synchronized (lock) { buffered.clear(); }
    }

    /** Snapshot of the chunks seen so far (useful in tests). */
    public List<E> buffered() {
        synchronized (lock) {
            return new ArrayList<>(buffered);
        }
    }
}
