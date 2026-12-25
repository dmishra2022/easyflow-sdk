package com.easyflow.harness;

import java.time.Duration;

/**
 * Non-cost safety limits applied to every harness run.
 *
 * <p>Zero / empty values disable the corresponding guard. {@link #timeout}
 * is applied by the runtime (phase 4); the other limits are enforced
 * inside the agent and tool nodes.</p>
 *
 * @param maxTurns                  cap on reasoning turns ({@link AgentNode}'s turn limit)
 * @param maxToolCalls              cap on total tool invocations
 * @param maxConsecutiveToolErrors  cap on back-to-back tool errors
 * @param timeout                   wall-clock cap for the whole run
 * @param maxDelegationDepth        cap on nested sub-agent invocations
 *                                  (asTool / asSkill); {@code 0} disables
 *                                  sub-agents entirely
 */
public record Limits(
        int maxTurns,
        int maxToolCalls,
        int maxConsecutiveToolErrors,
        Duration timeout,
        int maxDelegationDepth) {

    public Limits {
        if (maxTurns < 0) throw new IllegalArgumentException("maxTurns must be >= 0");
        if (maxToolCalls < 0) throw new IllegalArgumentException("maxToolCalls must be >= 0");
        if (maxConsecutiveToolErrors < 0) throw new IllegalArgumentException("maxConsecutiveToolErrors must be >= 0");
        if (maxDelegationDepth < 0) throw new IllegalArgumentException("maxDelegationDepth must be >= 0");
    }

    /** Conservative out-of-the-box defaults so unconfigured harnesses are still bounded. */
    public static Limits defaults() {
        return builder()
                .maxTurns(8)
                .maxToolCalls(40)
                .maxConsecutiveToolErrors(3)
                .timeout(Duration.ofMinutes(2))
                .maxDelegationDepth(3)
                .build();
    }

    public static Builder builder() { return new Builder(); }

    public static final class Builder {
        private int maxTurns = 0;
        private int maxToolCalls = 0;
        private int maxConsecutiveToolErrors = 0;
        private Duration timeout = Duration.ZERO;
        private int maxDelegationDepth = 3;

        public Builder maxTurns(int v) { this.maxTurns = v; return this; }
        public Builder maxToolCalls(int v) { this.maxToolCalls = v; return this; }
        public Builder maxConsecutiveToolErrors(int v) { this.maxConsecutiveToolErrors = v; return this; }
        public Builder timeout(Duration v) { this.timeout = v != null ? v : Duration.ZERO; return this; }
        public Builder maxDelegationDepth(int v) { this.maxDelegationDepth = v; return this; }
        public Limits build() {
            return new Limits(maxTurns, maxToolCalls, maxConsecutiveToolErrors,
                    timeout, maxDelegationDepth);
        }
    }
}
