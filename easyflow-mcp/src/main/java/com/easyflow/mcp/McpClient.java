package com.easyflow.mcp;

import java.util.List;

/**
 * Minimal client contract for talking to a <a href="https://modelcontextprotocol.io/">
 * Model Context Protocol</a> server.
 *
 * <p>Only the two operations the EasyFlow adapter needs are exposed:
 * discovering the available tools and invoking one. The transport (STDIO,
 * HTTP/SSE, websocket) is the implementation's responsibility; applications
 * that already use an official MCP SDK can wrap it in a one-off
 * {@link McpClient} without pulling that SDK into {@code easyflow-mcp}.</p>
 */
public interface McpClient extends AutoCloseable {

    /** List the tools the server advertises. */
    List<McpToolDescriptor> listTools();

    /**
     * Invoke a tool by name with a JSON-encoded argument object. Returns
     * the JSON-encoded result as a string.
     */
    String callTool(String name, String argumentsJson);

    /** Idempotent close. Default is a no-op for implementations that don't own a transport. */
    @Override
    default void close() {}
}
