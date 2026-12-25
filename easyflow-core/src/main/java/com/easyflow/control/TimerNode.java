package com.easyflow.control;

import com.easyflow.audit.AuditSinks;
import com.easyflow.core.FlowContext;
import com.easyflow.core.FlowContextKey;
import com.easyflow.core.Node;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.time.Instant;
import java.util.function.Function;

/**
 * A node that waits until a configurable instant before advancing.
 *
 * <p>Two modes are supported:</p>
 * <ul>
 *   <li><b>Inline wait</b> (default): {@link #exec(Void)} blocks the
 *       calling thread until the deadline is reached. Suitable for short
 *       waits inside a single process.</li>
 *   <li><b>Pause mode</b>: when the deadline is further than
 *       {@link #getInlineThreshold()} and this node is executed as part
 *       of a {@link PausableFlow}, the flow is paused and the deadline
 *       is written to {@link #RESUME_AT_KEY} on the shared context so an
 *       external scheduler can resume it via {@code PausableFlow.resumeAt}.
 *       The node routes {@code "pause"} in this case.</li>
 * </ul>
 *
 * <p>Routes:</p>
 * <ul>
 *   <li>{@code "default"} — deadline reached (or inline wait completed).</li>
 *   <li>{@code "pause"} — flow was asked to pause until a future instant.</li>
 * </ul>
 */
public class TimerNode extends Node<Void, String> {
    private static final Logger log = LoggerFactory.getLogger(TimerNode.class);

    /** Key on {@link FlowContext} carrying the next scheduled resume instant. */
    public static final FlowContextKey<Instant> RESUME_AT_KEY =
            FlowContextKey.of("easyflow.resumeAt");

    private final Function<FlowContext<?>, Instant> deadlineResolver;
    private Duration inlineThreshold = Duration.ofSeconds(5);
    private boolean preferPause = true;

    /** Fixed-delay timer: wait {@code delay} from the moment the node runs. */
    public TimerNode(Duration delay) {
        this(shared -> Instant.now().plus(delay));
    }

    /** Wait until the given instant. */
    public static TimerNode until(Instant deadline) {
        return new TimerNode(shared -> deadline);
    }

    /** Resolve the deadline from the current {@link FlowContext}. */
    public TimerNode(Function<FlowContext<?>, Instant> deadlineResolver) {
        super(1, 0);
        this.deadlineResolver = deadlineResolver;
    }

    public Duration getInlineThreshold() { return inlineThreshold; }

    public TimerNode setInlineThreshold(Duration inlineThreshold) {
        this.inlineThreshold = inlineThreshold;
        return this;
    }

    public boolean isPreferPause() { return preferPause; }

    public TimerNode setPreferPause(boolean preferPause) {
        this.preferPause = preferPause;
        return this;
    }

    @Override public Void prep(FlowContext<?> shared) { return null; }

    @Override
    public String exec(Void prepRes) throws Exception {
        FlowContext<?> shared = currentShared();
        Instant deadline = deadlineResolver.apply(shared);
        if (deadline == null) return "default";

        Duration remaining = Duration.between(Instant.now(), deadline);
        if (remaining.isZero() || remaining.isNegative()) return "default";

        if (preferPause && shared != null && remaining.compareTo(inlineThreshold) > 0) {
            shared.put(RESUME_AT_KEY, deadline);
            AuditSinks.emit(auditEvent(shared, "timer.pause")
                    .put("deadline", deadline.toString())
                    .put("remainingMs", remaining.toMillis())
                    .build());
            PausableFlow pf = PausableFlowContext.current();
            if (pf != null) {
                pf.pause();
                return "pause";
            }
            // No PausableFlow available — fall through to inline wait.
        }

        log.debug("TimerNode '{}' waiting {} ms", getName(), remaining.toMillis());
        Thread.sleep(remaining.toMillis());
        return "default";
    }

    @Override
    public String post(FlowContext<?> shared, Void prepRes, String execRes) {
        return execRes;
    }
}
