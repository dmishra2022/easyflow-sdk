package com.easyflow.control;

/**
 * Thread-local handle to the {@link PausableFlow} that owns the current
 * node execution. Nodes that want to request a pause from inside
 * {@code exec} (e.g. {@link TimerNode}, {@link EventWaitNode}) can read
 * it to call {@link PausableFlow#pause()} without being coupled to how
 * they were wired into the flow.
 */
public final class PausableFlowContext {

    private static final ThreadLocal<PausableFlow> CURRENT = new ThreadLocal<>();

    private PausableFlowContext() {}

    public static PausableFlow current() {
        return CURRENT.get();
    }

    static void set(PausableFlow flow) {
        if (flow != null) CURRENT.set(flow);
        else CURRENT.remove();
    }

    static void clear() {
        CURRENT.remove();
    }
}
