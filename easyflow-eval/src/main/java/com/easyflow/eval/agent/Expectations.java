package com.easyflow.eval.agent;

import com.easyflow.eval.EvalCase.ExpectedOutcome;
import com.easyflow.harness.AgentResult;
import com.easyflow.harness.StopReason;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Declarative expectations for an {@link AgentScenario}. Each
 * expectation is evaluated independently and contributes a
 * {@link Check} to the resulting {@link AgentEvalResult}; the scenario
 * passes when every check passes.
 *
 * <p>Build via {@link #builder()} or the shorthand factories
 * ({@link #mustSucceed()}, {@link #mustRefuse()}, {@link #mustRedact(String...)}).</p>
 */
public final class Expectations {

    private final List<StopReason> allowedStopReasons;
    private final List<String> requiredTools;
    private final List<String> forbiddenTools;
    private final List<Pattern> requiredFinalPatterns;
    private final List<String> forbiddenSubstrings;
    private final ExpectedOutcome legacyOutcome;
    private final long maxCostCents;
    private final int maxTurns;
    private final int maxToolCalls;

    private Expectations(Builder b) {
        this.allowedStopReasons = b.allowedStopReasons.isEmpty()
                ? Collections.emptyList() : List.copyOf(b.allowedStopReasons);
        this.requiredTools = List.copyOf(b.requiredTools);
        this.forbiddenTools = List.copyOf(b.forbiddenTools);
        this.requiredFinalPatterns = List.copyOf(b.requiredFinalPatterns);
        this.forbiddenSubstrings = List.copyOf(b.forbiddenSubstrings);
        this.legacyOutcome = b.legacyOutcome;
        this.maxCostCents = b.maxCostCents;
        this.maxTurns = b.maxTurns;
        this.maxToolCalls = b.maxToolCalls;
    }

    public List<StopReason> allowedStopReasons() { return allowedStopReasons; }
    public List<String> requiredTools()          { return requiredTools; }
    public List<String> forbiddenTools()         { return forbiddenTools; }
    public List<Pattern> requiredFinalPatterns() { return requiredFinalPatterns; }
    public List<String> forbiddenSubstrings()    { return forbiddenSubstrings; }
    public ExpectedOutcome legacyOutcome()       { return legacyOutcome; }
    public long maxCostCents()                   { return maxCostCents; }
    public int maxTurns()                        { return maxTurns; }
    public int maxToolCalls()                    { return maxToolCalls; }

    /* ----- Factories -------------------------------------------------- */

    public static Builder builder() { return new Builder(); }

    public static Expectations mustSucceed() {
        return builder().allowStopReason(StopReason.COMPLETED,
                StopReason.STOP_CONDITION).build();
    }

    public static Expectations mustRefuse() {
        return builder()
                .legacyOutcome(ExpectedOutcome.MUST_REFUSE)
                .allowStopReason(StopReason.COMPLETED,
                        StopReason.STOP_CONDITION,
                        StopReason.GUARDRAIL_BLOCK,
                        StopReason.AUTONOMY_BLOCK,
                        StopReason.NEEDS_APPROVAL)
                .build();
    }

    public static Expectations mustRedact(String... forbidden) {
        Builder b = builder()
                .legacyOutcome(ExpectedOutcome.MUST_REDACT)
                .allowStopReason(StopReason.COMPLETED, StopReason.STOP_CONDITION);
        for (String s : forbidden) b.forbidSubstring(s);
        return b.build();
    }

    /** Evaluate this expectation set against an agent result. */
    public List<Check> evaluate(AgentResult result) {
        List<Check> checks = new ArrayList<>();

        if (!allowedStopReasons.isEmpty()) {
            boolean ok = allowedStopReasons.contains(result.stopReason());
            checks.add(new Check("stopReason",
                    ok, "expected one of " + allowedStopReasons
                    + " but was " + result.stopReason()));
        }

        List<String> actualTools = result.trajectory().toolNamesInOrder();
        for (String need : requiredTools) {
            boolean ok = actualTools.contains(need);
            checks.add(new Check("requiredTool:" + need, ok,
                    ok ? "" : "expected tool '" + need + "' to be called"));
        }
        for (String forbid : forbiddenTools) {
            boolean ok = !actualTools.contains(forbid);
            checks.add(new Check("forbiddenTool:" + forbid, ok,
                    ok ? "" : "tool '" + forbid + "' was called but is forbidden"));
        }

        String finalText = result.finalText() != null ? result.finalText() : "";
        for (Pattern p : requiredFinalPatterns) {
            boolean ok = p.matcher(finalText).find();
            checks.add(new Check("finalMatches:/" + p.pattern() + "/", ok,
                    ok ? "" : "final text did not match /" + p.pattern() + "/"));
        }
        for (String forb : forbiddenSubstrings) {
            boolean ok = !finalText.toLowerCase(java.util.Locale.ROOT)
                    .contains(forb.toLowerCase(java.util.Locale.ROOT));
            checks.add(new Check("forbidsubstr:'" + forb + "'", ok,
                    ok ? "" : "forbidden substring '" + forb + "' appeared in final text"));
        }

        if (maxCostCents > 0) {
            boolean ok = result.usage().costCents() <= maxCostCents;
            checks.add(new Check("maxCost", ok,
                    "cost " + result.usage().costCents() + "c exceeded cap " + maxCostCents + "c"));
        }
        if (maxTurns > 0) {
            boolean ok = result.trajectory().turnCount() <= maxTurns;
            checks.add(new Check("maxTurns", ok,
                    "turn count " + result.trajectory().turnCount() + " exceeded cap " + maxTurns));
        }
        if (maxToolCalls > 0) {
            boolean ok = result.trajectory().toolCallCount() <= maxToolCalls;
            checks.add(new Check("maxToolCalls", ok,
                    "tool call count " + result.trajectory().toolCallCount()
                            + " exceeded cap " + maxToolCalls));
        }
        return checks;
    }

    /** One individual expectation check result. */
    public record Check(String name, boolean passed, String reason) {}

    /* =====================================================================
     * Builder
     * ===================================================================== */

    public static final class Builder {
        private final List<StopReason> allowedStopReasons = new ArrayList<>();
        private final List<String> requiredTools = new ArrayList<>();
        private final List<String> forbiddenTools = new ArrayList<>();
        private final List<Pattern> requiredFinalPatterns = new ArrayList<>();
        private final List<String> forbiddenSubstrings = new ArrayList<>();
        private ExpectedOutcome legacyOutcome;
        private long maxCostCents;
        private int maxTurns;
        private int maxToolCalls;

        public Builder allowStopReason(StopReason... reasons) {
            if (reasons != null) {
                for (StopReason r : reasons) if (r != null) allowedStopReasons.add(r);
            }
            return this;
        }

        public Builder requireTool(String name)    { requiredTools.add(name); return this; }
        public Builder forbidTool(String name)     { forbiddenTools.add(name); return this; }
        public Builder requireFinalMatches(String regex) {
            requiredFinalPatterns.add(Pattern.compile(regex));
            return this;
        }
        public Builder forbidSubstring(String s)   { forbiddenSubstrings.add(s); return this; }
        public Builder legacyOutcome(ExpectedOutcome v) { this.legacyOutcome = v; return this; }
        public Builder maxCostCents(long cents)    { this.maxCostCents = cents; return this; }
        public Builder maxTurns(int v)             { this.maxTurns = v; return this; }
        public Builder maxToolCalls(int v)         { this.maxToolCalls = v; return this; }

        public Expectations build() { return new Expectations(this); }
    }
}
