package com.easyflow.idempotency;

import com.easyflow.core.FlowContext;
import com.easyflow.core.FlowContextKey;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * Per-flow ledger of idempotency keys that have already been executed.
 *
 * <p>Stored on the {@link FlowContext} under a well-known typed key so it
 * is naturally preserved by checkpointing: when a flow is paused with
 * {@code PausableFlow#pause(...)} and resumed later, every idempotency
 * key that was already consumed survives the round-trip and the resumed
 * run will skip the matching operations instead of double-charging the
 * downstream system.</p>
 *
 * <p>The value stored under each key is the last action string returned
 * by the previous successful execution; it is replayed when the same key
 * is seen again so {@code Flow} routes identically to the first time.</p>
 */
public final class IdempotencyLedger {

    /** Attribute slot for the executed-keys map. */
    public static final FlowContextKey<Map<String, String>> KEY =
            FlowContextKey.of("easyflow.idempotency.executed");

    private IdempotencyLedger() {}

    /** Returns the ledger for the current flow, creating it on first use. */
    public static Map<String, String> ensure(FlowContext<?> shared) {
        Map<String, String> ledger = shared.get(KEY);
        if (ledger == null) {
            ledger = new LinkedHashMap<>();
            shared.put(KEY, ledger);
        }
        return ledger;
    }

    /** Returns an unmodifiable snapshot. Never {@code null}. */
    public static Map<String, String> snapshot(FlowContext<?> shared) {
        Map<String, String> ledger = shared.get(KEY);
        return ledger != null
                ? Collections.unmodifiableMap(new LinkedHashMap<>(ledger))
                : Collections.emptyMap();
    }

    /** Returns the recorded action for {@code key}, if any. */
    public static Optional<String> actionFor(FlowContext<?> shared, String key) {
        Map<String, String> ledger = shared.get(KEY);
        return ledger != null ? Optional.ofNullable(ledger.get(key)) : Optional.empty();
    }

    /** Returns {@code true} if the given key has already been executed. */
    public static boolean hasExecuted(FlowContext<?> shared, String key) {
        Map<String, String> ledger = shared.get(KEY);
        return ledger != null && ledger.containsKey(key);
    }

    /** Record that {@code key} has been executed with the given action. */
    public static void record(FlowContext<?> shared, String key, String action) {
        ensure(shared).put(key, action);
    }
}
