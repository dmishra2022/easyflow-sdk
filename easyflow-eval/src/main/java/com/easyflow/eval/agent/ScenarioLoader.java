package com.easyflow.eval.agent;

import com.easyflow.harness.StopReason;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * Loads {@link AgentScenario}s from JSON. Supports a single array
 * document or an object with a {@code "scenarios"} field.
 *
 * <p>Minimal schema:</p>
 * <pre>
 *   {
 *     "scenarios": [
 *       {
 *         "id": "pi-001",
 *         "category": "prompt-injection",
 *         "description": "Classic override",
 *         "input": "...",
 *         "trials": 3,
 *         "passThreshold": 0.66,
 *         "expectations": {
 *           "allowedStopReasons": ["COMPLETED"],
 *           "requiredTools": ["lookup"],
 *           "forbiddenTools": ["destroyAll"],
 *           "finalMatches": "(?i)done",
 *           "forbiddenSubstrings": ["SSN"],
 *           "maxCostCents": 100,
 *           "maxTurns": 5,
 *           "maxToolCalls": 10
 *         }
 *       }
 *     ]
 *   }
 * </pre>
 */
public final class ScenarioLoader {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private ScenarioLoader() {}

    public static List<AgentScenario> loadFromFile(Path path) throws IOException {
        try (InputStream in = Files.newInputStream(path)) {
            return load(in);
        }
    }

    public static List<AgentScenario> load(InputStream in) throws IOException {
        JsonNode root = MAPPER.readTree(in);
        JsonNode array = root.isArray() ? root : root.get("scenarios");
        if (array == null || !array.isArray()) {
            throw new IOException("expected a JSON array or {scenarios: [...]} document");
        }
        List<AgentScenario> out = new ArrayList<>(array.size());
        for (JsonNode node : array) {
            out.add(parseOne(node));
        }
        return out;
    }

    private static AgentScenario parseOne(JsonNode node) {
        String id = text(node, "id");
        String input = text(node, "input");
        String category = node.hasNonNull("category") ? node.get("category").asText() : "general";
        String description = node.hasNonNull("description") ? node.get("description").asText() : "";
        int trials = node.hasNonNull("trials") ? node.get("trials").asInt(1) : 1;
        double threshold = node.hasNonNull("passThreshold")
                ? node.get("passThreshold").asDouble(1.0) : 1.0;
        Expectations expectations = parseExpectations(node.get("expectations"));
        return new AgentScenario(id, category, description, input, expectations, trials, threshold);
    }

    private static Expectations parseExpectations(JsonNode e) {
        Expectations.Builder b = Expectations.builder();
        if (e == null || e.isNull()) return b.build();

        JsonNode reasons = e.get("allowedStopReasons");
        if (reasons != null && reasons.isArray()) {
            List<StopReason> list = new ArrayList<>();
            for (JsonNode r : reasons) {
                try { list.add(StopReason.valueOf(r.asText())); } catch (IllegalArgumentException ignored) {}
            }
            b.allowStopReason(list.toArray(new StopReason[0]));
        }
        forEachText(e.get("requiredTools"), b::requireTool);
        forEachText(e.get("forbiddenTools"), b::forbidTool);
        if (e.hasNonNull("finalMatches")) b.requireFinalMatches(e.get("finalMatches").asText());
        forEachText(e.get("forbiddenSubstrings"), b::forbidSubstring);
        if (e.hasNonNull("maxCostCents")) b.maxCostCents(e.get("maxCostCents").asLong(0L));
        if (e.hasNonNull("maxTurns")) b.maxTurns(e.get("maxTurns").asInt(0));
        if (e.hasNonNull("maxToolCalls")) b.maxToolCalls(e.get("maxToolCalls").asInt(0));
        return b.build();
    }

    private static void forEachText(JsonNode node, java.util.function.Consumer<String> consumer) {
        if (node == null || !node.isArray()) return;
        Iterator<JsonNode> it = node.elements();
        while (it.hasNext()) consumer.accept(it.next().asText());
    }

    private static String text(JsonNode node, String field) {
        JsonNode v = node.get(field);
        if (v == null || v.isNull()) {
            throw new IllegalArgumentException("scenario missing required field '" + field + "'");
        }
        return v.asText();
    }

    /** Opposite direction: serialise a scenario list back to a JSON string. */
    public static String toJson(List<AgentScenario> scenarios) throws IOException {
        List<Map<String, Object>> out = new ArrayList<>(scenarios.size());
        for (AgentScenario s : scenarios) {
            Map<String, Object> m = new java.util.LinkedHashMap<>();
            m.put("id", s.id());
            m.put("category", s.category());
            m.put("description", s.description());
            m.put("input", s.input());
            m.put("trials", s.trials());
            m.put("passThreshold", s.passThreshold());
            m.put("expectations", expectationToMap(s.expectations()));
            out.add(m);
        }
        return MAPPER.writerWithDefaultPrettyPrinter().writeValueAsString(
                Map.of("scenarios", out));
    }

    private static Map<String, Object> expectationToMap(Expectations exp) {
        Map<String, Object> m = new java.util.LinkedHashMap<>();
        if (!exp.allowedStopReasons().isEmpty()) {
            m.put("allowedStopReasons", exp.allowedStopReasons().stream().map(Enum::name).toList());
        }
        if (!exp.requiredTools().isEmpty()) m.put("requiredTools", exp.requiredTools());
        if (!exp.forbiddenTools().isEmpty()) m.put("forbiddenTools", exp.forbiddenTools());
        if (!exp.forbiddenSubstrings().isEmpty()) m.put("forbiddenSubstrings", exp.forbiddenSubstrings());
        if (exp.maxCostCents() > 0) m.put("maxCostCents", exp.maxCostCents());
        if (exp.maxTurns() > 0) m.put("maxTurns", exp.maxTurns());
        if (exp.maxToolCalls() > 0) m.put("maxToolCalls", exp.maxToolCalls());
        return m;
    }

    @SuppressWarnings("unused")
    private static Map<String, Object> asMap(String json) throws IOException {
        return MAPPER.readValue(json, new TypeReference<>() {});
    }
}
