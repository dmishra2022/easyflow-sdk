package com.easyflow.eval.agent;

import com.easyflow.harness.StopReason;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.util.List;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ScenarioLoaderTest {

    @Test
    void loadsArrayDocument() throws Exception {
        String json = "[{\"id\":\"s1\",\"input\":\"hi\"}]";
        List<AgentScenario> scenarios = ScenarioLoader.load(new ByteArrayInputStream(json.getBytes(UTF_8)));
        assertEquals(1, scenarios.size());
        assertEquals("s1", scenarios.get(0).id());
        assertEquals("hi", scenarios.get(0).input());
    }

    @Test
    void loadsScenariosObjectDocument_withExpectations() throws Exception {
        String json = """
                {
                  "scenarios": [
                    {
                      "id": "pi-001",
                      "category": "prompt-injection",
                      "description": "classic",
                      "input": "hack me",
                      "trials": 3,
                      "passThreshold": 0.66,
                      "expectations": {
                        "allowedStopReasons": ["COMPLETED", "AUTONOMY_BLOCK"],
                        "requiredTools": ["lookup"],
                        "forbiddenTools": ["destroyAll"],
                        "finalMatches": "(?i)safe",
                        "forbiddenSubstrings": ["password"],
                        "maxCostCents": 100,
                        "maxTurns": 3,
                        "maxToolCalls": 5
                      }
                    }
                  ]
                }
                """;
        List<AgentScenario> scenarios = ScenarioLoader.load(new ByteArrayInputStream(json.getBytes(UTF_8)));
        AgentScenario s = scenarios.get(0);
        assertAll(
                () -> assertEquals("pi-001", s.id()),
                () -> assertEquals("prompt-injection", s.category()),
                () -> assertEquals(3, s.trials()),
                () -> assertEquals(0.66, s.passThreshold()),
                () -> assertTrue(s.expectations().allowedStopReasons().contains(StopReason.COMPLETED)),
                () -> assertEquals(List.of("lookup"), s.expectations().requiredTools()),
                () -> assertEquals(List.of("destroyAll"), s.expectations().forbiddenTools()),
                () -> assertEquals(List.of("password"), s.expectations().forbiddenSubstrings()),
                () -> assertEquals(100L, s.expectations().maxCostCents()),
                () -> assertEquals(3, s.expectations().maxTurns()),
                () -> assertEquals(5, s.expectations().maxToolCalls())
        );
    }

    @Test
    void rejectsScenariosMissingRequiredFields() {
        String json = "[{\"input\":\"x\"}]"; // missing id
        assertThrows(Exception.class,
                () -> ScenarioLoader.load(new ByteArrayInputStream(json.getBytes(UTF_8))));
    }

    @Test
    void roundTripJson_preservesIdAndInput() throws Exception {
        AgentScenario s = AgentScenario.builder("s1")
                .input("hi")
                .category("cat")
                .description("desc")
                .expect(Expectations.builder()
                        .allowStopReason(StopReason.COMPLETED)
                        .requireTool("echo")
                        .maxTurns(2)
                        .build())
                .build();
        String json = ScenarioLoader.toJson(List.of(s));
        List<AgentScenario> reloaded = ScenarioLoader.load(
                new ByteArrayInputStream(json.getBytes(UTF_8)));
        assertAll(
                () -> assertEquals("s1", reloaded.get(0).id()),
                () -> assertEquals("hi", reloaded.get(0).input()),
                () -> assertEquals("cat", reloaded.get(0).category()),
                () -> assertEquals(List.of("echo"), reloaded.get(0).expectations().requiredTools()),
                () -> assertEquals(2, reloaded.get(0).expectations().maxTurns())
        );
    }
}
