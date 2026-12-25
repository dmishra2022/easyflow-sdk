package com.easyflow;

import com.easyflow.dsl.FlowDSL;

/**
 * Top-level facade for the EasyFlow SDK.
 *
 * <p>Provides a short, library-named entry point to the fluent flow builder.
 * All work is delegated to {@link FlowDSL}; this type exists purely so that
 * documentation and samples can read naturally:</p>
 *
 * <pre>
 *   Flow flow = EasyFlow.flow()
 *       .start(nodeA)
 *       .then(nodeB, "success")
 *       .build();
 * </pre>
 *
 * <p>Equivalent to {@link FlowDSL#flow()}. Prefer {@code EasyFlow.flow()} in
 * user-facing code and {@code FlowDSL.flow()} when the builder is wrapped
 * by other library code.</p>
 */
public final class EasyFlow {

    /** Current SDK version string. Kept in sync with the Maven artifact version. */
    public static final String VERSION = "0.2.0-SNAPSHOT";

    private EasyFlow() {
    }

    /**
     * Create a new fluent flow builder. Alias for {@link FlowDSL#flow()}.
     */
    public static FlowDSL.FlowBuilder flow() {
        return FlowDSL.flow();
    }
}
