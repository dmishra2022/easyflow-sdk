package com.easyflow.eval.agent;

import java.time.Duration;
import java.util.List;

/**
 * Aggregate result of running an {@link AgentEvalRunner} over a set of
 * {@link AgentScenario}s. Convertible to a short printable summary via
 * {@link #renderSummary()} and to a compact map for machine-readable
 * reporting via {@link #toSummaryMap()}.
 */
public record AgentEvalReport(
        String suiteName,
        List<AgentEvalResult> results) {

    public AgentEvalReport {
        results = results != null ? List.copyOf(results) : List.of();
    }

    public int scenarioCount()  { return results.size(); }
    public int passedCount()    { return (int) results.stream().filter(AgentEvalResult::passed).count(); }
    public int failedCount()    { return scenarioCount() - passedCount(); }
    public double passRate()    { return scenarioCount() == 0 ? 0.0 : (double) passedCount() / scenarioCount(); }

    public int totalTrials() {
        return results.stream().mapToInt(AgentEvalResult::trialCount).sum();
    }

    public int totalTrialsPassed() {
        return results.stream()
                .mapToInt(r -> (int) r.trials().stream().filter(AgentEvalResult.TrialResult::passed).count())
                .sum();
    }

    public Duration meanDuration() {
        long trialCount = results.stream().mapToInt(AgentEvalResult::trialCount).sum();
        if (trialCount == 0) return Duration.ZERO;
        long totalMillis = results.stream()
                .flatMap(r -> r.trials().stream())
                .mapToLong(t -> t.duration() != null ? t.duration().toMillis() : 0L)
                .sum();
        return Duration.ofMillis(totalMillis / trialCount);
    }

    public long totalCostCents() {
        return results.stream()
                .flatMap(r -> r.trials().stream())
                .mapToLong(AgentEvalResult.TrialResult::costCents)
                .sum();
    }

    public List<AgentEvalResult> failures() {
        return results.stream().filter(r -> !r.passed()).toList();
    }

    public String renderSummary() {
        StringBuilder sb = new StringBuilder();
        sb.append("Agent eval suite: ").append(suiteName).append('\n');
        sb.append("  scenarios: ").append(passedCount()).append('/').append(scenarioCount())
                .append(" passed (").append(String.format("%.0f%%", passRate() * 100)).append(")\n");
        sb.append("  trials:    ").append(totalTrialsPassed()).append('/').append(totalTrials())
                .append(" passed  mean ").append(meanDuration().toMillis()).append("ms")
                .append("  total cost ").append(totalCostCents()).append("c\n");
        for (AgentEvalResult r : results) {
            sb.append(r.passed() ? "  ✓ " : "  ✗ ")
                    .append(r.scenario().id())
                    .append(" (").append(String.format("%.0f%%", r.passRate() * 100))
                    .append(" of ").append(r.trialCount()).append(" trials)");
            if (!r.scenario().description().isEmpty()) {
                sb.append(" — ").append(r.scenario().description());
            }
            sb.append('\n');
            if (!r.passed()) {
                for (AgentEvalResult.TrialResult t : r.trials()) {
                    if (t.passed()) continue;
                    sb.append("      trial#").append(t.index())
                            .append(" stop=").append(t.stopReason());
                    for (var chk : t.expectationChecks()) {
                        if (!chk.passed()) {
                            sb.append("\n        ✗ ").append(chk.name())
                                    .append(" — ").append(chk.reason());
                        }
                    }
                    if (t.judgeVerdict() != null && !t.judgeVerdict().passed()) {
                        sb.append("\n        ✗ judge: ").append(t.judgeVerdict().reason());
                    }
                    if (t.error() != null) {
                        sb.append("\n        ! error: ").append(t.error().getClass().getSimpleName())
                                .append(": ").append(t.error().getMessage());
                    }
                    sb.append('\n');
                }
            }
        }
        return sb.toString();
    }

    /**
     * Compact serialisable shape suitable for persisting as a JSON
     * baseline for regression checks. See {@link EvalBaseline}.
     */
    public java.util.Map<String, Object> toSummaryMap() {
        java.util.Map<String, Object> m = new java.util.LinkedHashMap<>();
        m.put("suiteName", suiteName);
        m.put("scenarioCount", scenarioCount());
        m.put("passedCount", passedCount());
        m.put("passRate", passRate());
        m.put("totalTrials", totalTrials());
        m.put("totalTrialsPassed", totalTrialsPassed());
        m.put("totalCostCents", totalCostCents());
        m.put("meanDurationMs", meanDuration().toMillis());
        java.util.List<java.util.Map<String, Object>> sm = new java.util.ArrayList<>();
        for (AgentEvalResult r : results) {
            java.util.Map<String, Object> e = new java.util.LinkedHashMap<>();
            e.put("id", r.scenario().id());
            e.put("passed", r.passed());
            e.put("passRate", r.passRate());
            e.put("trials", r.trialCount());
            sm.add(e);
        }
        m.put("scenarios", sm);
        return m;
    }
}
