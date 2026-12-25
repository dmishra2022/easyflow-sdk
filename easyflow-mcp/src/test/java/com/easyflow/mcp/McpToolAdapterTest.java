package com.easyflow.mcp;

import com.easyflow.agent.Tool;
import com.easyflow.tool.ToolInvocationContext;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class McpToolAdapterTest {

    static class StubClient implements McpClient {
        final List<McpToolDescriptor> tools;
        String lastName;
        String lastArgs;

        StubClient(List<McpToolDescriptor> tools) { this.tools = tools; }
        @Override public List<McpToolDescriptor> listTools() { return tools; }
        @Override public String callTool(String name, String argumentsJson) {
            lastName = name;
            lastArgs = argumentsJson;
            return "{\"ok\":true}";
        }
    }

    @Test
    void discoversAndWrapsTools() {
        StubClient c = new StubClient(List.of(
                new McpToolDescriptor("search", "search things",
                        "{\"type\":\"object\"}", false),
                new McpToolDescriptor("delete", "destructive",
                        "{\"type\":\"object\"}", true)));
        List<Tool> tools = McpToolAdapter.discoverAll(c);

        assertEquals(2, tools.size());
        assertEquals("search", tools.get(0).getName());
        assertFalse(tools.get(0).trustedOnly());
        assertTrue(tools.get(1).trustedOnly());
    }

    @Test
    void executeForwardsJsonToMcpServer() throws Exception {
        StubClient c = new StubClient(List.of(
                new McpToolDescriptor("echo", "", null, false)));
        Tool echo = McpToolAdapter.discoverAll(c).get(0);

        String out = echo.execute(Map.of("msg", "hi"), ToolInvocationContext.empty());
        assertEquals("{\"ok\":true}", out);
        assertEquals("echo", c.lastName);
        assertTrue(c.lastArgs.contains("\"msg\""));
        assertTrue(c.lastArgs.contains("\"hi\""));
    }
}
