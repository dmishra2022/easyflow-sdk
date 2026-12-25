package com.easyflow.eval;

import java.util.List;

/** Aggregate outcome of running an {@link EvalSuite}. */
public record EvalReport(String suiteName, List<EvalResult> results) {

    public int total()  { return results.size(); }
    public int passed() { return (int) results.stream().filter(EvalResult::passed).count(); }
    public int failed() { return total() - passed(); }
    public double passRate() { return total() == 0 ? 0.0 : (double) passed() / total(); }

    public List<EvalResult> failures() {
        return results.stream().filter(r -> !r.passed()).toList();
    }

    public String renderSummary() {
        StringBuilder sb = new StringBuilder();
        sb.append("Suite: ").append(suiteName)
          .append(" — ").append(passed()).append('/').append(total())
          .append(" passed (").append(String.format("%.0f%%", passRate() * 100))
          .append(")\n");
        for (EvalResult r : results) {
            sb.append(r.passed() ? "  ✓ " : "  ✗ ")
              .append(r.evalCase().id()).append(" — ")
              .append(r.evalCase().description()).append('\n');
        }
        return sb.toString();
    }
}
