package com.easyflow.mcp;

/**
 * Metadata for one MCP server-side tool, as returned by
 * {@link McpClient#listTools()}.
 *
 * @param name           tool name used in {@link McpClient#callTool(String, String)}
 * @param description    human / LLM-facing description
 * @param inputSchema    JSON Schema for the arguments object (may be {@code null})
 * @param destructive    hint reported by the MCP server (optional); EasyFlow's
 *                       {@code AutonomyPolicy} can read this to decide whether
 *                       the tool needs approval
 */
public record McpToolDescriptor(
        String name,
        String description,
        String inputSchema,
        boolean destructive) {}
