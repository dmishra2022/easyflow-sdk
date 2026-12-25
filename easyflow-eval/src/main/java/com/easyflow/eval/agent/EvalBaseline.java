package com.easyflow.eval.agent;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Serialised {@link AgentEvalReport} summary stored on disk so CI runs
 * can detect regressions in pass rate on a per-scenario basis.
 *
 * <p>The baseline captures scenario id + pass rate; it does not freeze
 * the raw trajectory so brittle sampling noise does not fail builds.
 * Use {@link #compare(AgentEvalReport)} to enumerate scenarios whose
 * pass rate dropped below the stored baseline.</p>
 */
public final class EvalBaseline {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final Map<String, Double> baselines;

    public EvalBaseline(Map<String, Double> baselines) {
        this.baselines = new LinkedHashMap<>(baselines);
    }

    /** Build a baseline from a fresh report. */
    public static EvalBaseline from(AgentEvalReport report) {
        Map<String, Double> m = new LinkedHashMap<>();
        for (AgentEvalResult r : report.results()) {
            m.put(r.scenario().id(), r.passRate());
        }
        return new EvalBaseline(m);
    }

    public Map<String, Double> rates() { return Map.copyOf(baselines); }

    public void writeTo(Path path) throws IOException {
        String json = MAPPER.writerWithDefaultPrettyPrinter().writeValueAsString(baselines);
        Files.writeString(path, json);
    }

    public static EvalBaseline readFrom(Path path) throws IOException {
        JsonNode root = MAPPER.readTree(Files.readString(path));
        Map<String, Double> m = new LinkedHashMap<>();
        var fields = root.fields();
        while (fields.hasNext()) {
            var e = fields.next();
            m.put(e.getKey(), e.getValue().asDouble(0.0));
        }
        return new EvalBaseline(m);
    }

    /**
     * Return the scenarios whose pass rate <em>dropped</em> below the
     * baseline. Scenarios present in the report but absent from the
     * baseline do not count as regressions (treat them as new tests).
     */
    public List<Regression> compare(AgentEvalReport report) {
        List<Regression> out = new ArrayList<>();
        for (AgentEvalResult r : report.results()) {
            Double before = baselines.get(r.scenario().id());
            if (before == null) continue;
            if (r.passRate() + 1e-9 < before) {
                out.add(new Regression(r.scenario().id(), before, r.passRate()));
            }
        }
        return out;
    }

    public record Regression(String scenarioId, double baselinePassRate, double currentPassRate) {
        public double delta() { return currentPassRate - baselinePassRate; }
    }

    @Override
    public String toString() {
        return "EvalBaseline{" + baselines.entrySet().stream()
                .map(e -> e.getKey() + "=" + String.format("%.2f", e.getValue()))
                .collect(Collectors.joining(", ")) + "}";
    }
}
