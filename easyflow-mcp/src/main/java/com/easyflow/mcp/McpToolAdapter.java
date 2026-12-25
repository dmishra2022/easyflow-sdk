package com.easyflow.mcp;

import com.easyflow.agent.Tool;
import com.easyflow.tool.ToolInvocationContext;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Adapts a {@link McpToolDescriptor} + an {@link McpClient} into an
 * EasyFlow {@link Tool} so remote MCP tools participate in the same
 * {@code AgentNode} / {@code ToolExecutorNode} / autonomy / audit pipeline
 * as locally-registered tools.
 *
 * <p>Argument marshalling: the arguments map is serialised to JSON before
 * being sent to the MCP server. The server's response is returned
 * verbatim as the {@code Tool} result — EasyFlow does not post-process
 * MCP results, so callers who want structured output should parse it
 * themselves or wrap this adapter.</p>
 */
public class McpToolAdapter implements Tool {
    private static final Logger log = LoggerFactory.getLogger(McpToolAdapter.class);

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final McpClient client;
    private final McpToolDescriptor descriptor;

    public McpToolAdapter(McpClient client, McpToolDescriptor descriptor) {
        this.client = client;
        this.descriptor = descriptor;
    }

    @Override public String getName()        { return descriptor.name(); }
    @Override public String getDescription() { return descriptor.description(); }

    @Override
    public String execute(Map<String, Object> arguments) throws Exception {
        return execute(arguments, ToolInvocationContext.empty());
    }

    @Override
    public String execute(Map<String, Object> arguments,
                          ToolInvocationContext invocation) throws Exception {
        String json = MAPPER.writeValueAsString(arguments != null ? arguments : Map.of());
        if (log.isDebugEnabled()) {
            log.debug("MCP tool '{}' invoked with args {}", getName(), json);
        }
        return client.callTool(getName(), json);
    }

    @Override
    public String argumentSchema() {
        return descriptor.inputSchema();
    }

    @Override
    public boolean trustedOnly() {
        return descriptor.destructive();
    }

    /** Discover every tool exposed by {@code client} and wrap them as EasyFlow tools. */
    public static List<Tool> discoverAll(McpClient client) {
        List<Tool> out = new ArrayList<>();
        for (McpToolDescriptor d : client.listTools()) {
            out.add(new McpToolAdapter(client, d));
        }
        return out;
    }

    /** Discover tools and return them keyed by name. */
    public static Map<String, Tool> discoverAllByName(McpClient client) {
        Map<String, Tool> out = new LinkedHashMap<>();
        for (Tool t : discoverAll(client)) out.put(t.getName(), t);
        return out;
    }
}
