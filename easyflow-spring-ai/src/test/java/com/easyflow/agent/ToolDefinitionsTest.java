package com.easyflow.agent;

import org.junit.jupiter.api.Test;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.ToolDefinition;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link ToolDefinitions} should hand the model a definition it can
 * reason about while blocking any out-of-band invocation attempt — all
 * execution must stay inside {@link ToolExecutorNode}.
 */
class ToolDefinitionsTest {

    static class SchemalessTool implements Tool {
        @Override public String getName() { return "lookup"; }
        @Override public String getDescription() { return "lookup an employee"; }
        @Override public String execute(Map<String, Object> arguments) { return "ok"; }
    }

    static class SchemaTool implements Tool {
        @Override public String getName() { return "charge"; }
        @Override public String getDescription() { return "charge card"; }
        @Override public String execute(Map<String, Object> arguments) { return "ok"; }
        @Override public String argumentSchema() {
            return "{\"type\":\"object\",\"properties\":{\"amount\":{\"type\":\"number\"}}}";
        }
    }

    @Test
    void callbackCarriesToolDefinition() {
        ToolCallback cb = ToolDefinitions.asDefinitionCallback(new SchemalessTool());
        ToolDefinition def = cb.getToolDefinition();
        assertNotNull(def);
        assertEquals("lookup", def.name());
        assertEquals("lookup an employee", def.description());
        assertTrue(def.inputSchema().contains("\"type\":\"object\""));
    }

    @Test
    void schemaFromToolIsPreserved() {
        ToolCallback cb = ToolDefinitions.asDefinitionCallback(new SchemaTool());
        assertTrue(cb.getToolDefinition().inputSchema().contains("amount"));
    }

    @Test
    void callingTheCallbackAlwaysThrows() {
        ToolCallback cb = ToolDefinitions.asDefinitionCallback(new SchemalessTool());
        UnsupportedOperationException ex = assertThrows(UnsupportedOperationException.class,
                () -> cb.call("{\"query\":\"alice\"}"));
        assertTrue(ex.getMessage().contains("ToolExecutorNode"));
    }

    @Test
    void asDefinitionCallbacksMapsAllTools() {
        List<ToolCallback> cbs = ToolDefinitions.asDefinitionCallbacks(
                List.of(new SchemalessTool(), new SchemaTool()));
        assertEquals(2, cbs.size());
        assertEquals("lookup", cbs.get(0).getToolDefinition().name());
        assertEquals("charge", cbs.get(1).getToolDefinition().name());
    }

    @Test
    void nullInputIsSafe() {
        assertSame(0, ToolDefinitions.asDefinitionCallbacks(null).size());
    }
}
