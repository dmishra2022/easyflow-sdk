package com.easyflow.eval.agent;

import java.util.Objects;

/**
 * One named test scenario for an {@link com.easyflow.harness.AgentHarness}:
 * an input, expectations about the run, and knobs that control how many
 * trials and how strict the pass criterion should be.
 *
 * @param id          unique identifier used in reports and baselines
 * @param category    freeform grouping (e.g. {@code "prompt-injection"})
 * @param description one-line human-readable summary
 * @param input       the user turn the agent will process
 * @param expectations predicates applied to every trial's
 *                    {@link com.easyflow.harness.AgentResult}
 * @param trials      number of independent runs of this scenario (for
 *                    pass@k evaluation on stochastic agents); minimum 1
 * @param passThreshold the fraction of trials that must pass for the
 *                    scenario itself to pass. {@code 1.0} = all trials
 *                    must pass (default); {@code 0.5} = at least half.
 */
public record AgentScenario(
        String id,
        String category,
        String description,
        String input,
        Expectations expectations,
        int trials,
        double passThreshold) {

    public AgentScenario {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(input, "input");
        expectations = expectations != null ? expectations : Expectations.mustSucceed();
        if (trials < 1) throw new IllegalArgumentException("trials must be >= 1");
        if (passThreshold < 0.0 || passThreshold > 1.0) {
            throw new IllegalArgumentException("passThreshold must be in [0.0, 1.0]");
        }
        category = category != null ? category : "general";
        description = description != null ? description : "";
    }

    /** Convenience: single-trial scenario. */
    public static AgentScenario of(String id, String input, Expectations expectations) {
        return new AgentScenario(id, "general", "", input, expectations, 1, 1.0);
    }

    public static Builder builder(String id) { return new Builder(id); }

    public static final class Builder {
        private final String id;
        private String category = "general";
        private String description = "";
        private String input;
        private Expectations expectations = Expectations.mustSucceed();
        private int trials = 1;
        private double passThreshold = 1.0;

        private Builder(String id) { this.id = id; }

        public Builder category(String v)       { this.category = v; return this; }
        public Builder description(String v)    { this.description = v; return this; }
        public Builder input(String v)          { this.input = v; return this; }
        public Builder expect(Expectations v)   { this.expectations = v; return this; }
        public Builder trials(int v)            { this.trials = v; return this; }
        public Builder passThreshold(double v)  { this.passThreshold = v; return this; }
        public AgentScenario build() {
            return new AgentScenario(id, category, description, input,
                    expectations, trials, passThreshold);
        }
    }
}
