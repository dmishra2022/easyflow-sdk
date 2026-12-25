package com.easyflow.agent;

import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.ToolDefinition;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Converts EasyFlow {@link Tool}s into definition-only Spring AI
 * {@link ToolCallback}s so a model can see them in its tool catalogue
 * without being able to run them from the chat client.
 *
 * <p>The callbacks returned here deliberately throw on {@code call(...)}:
 * tool execution <em>must</em> go through {@link ToolExecutorNode} so
 * autonomy, guardrails, audit, approvals, and taint tracking all apply.
 * Sending these callbacks to the model with Spring AI's
 * {@code internalToolExecutionEnabled(false)} setting gives the model
 * the tool definitions but lets the host agent loop drive dispatch.</p>
 *
 * <p>Tools without an explicit {@link Tool#argumentSchema() argumentSchema}
 * fall back to a permissive JSON Schema that accepts any object
 * properties; providers reject completely absent schemas.</p>
 */
public final class ToolDefinitions {

    /** Permissive fallback schema used when a tool exposes none. */
    public static final String DEFAULT_ARG_SCHEMA =
            "{\"type\":\"object\",\"properties\":{},\"additionalProperties\":true}";

    private ToolDefinitions() {}

    /**
     * Return one {@link ToolCallback} per {@code tool}. Intended to be
     * passed to {@code ToolCallingChatOptions.builder().toolCallbacks(...)}.
     */
    public static List<ToolCallback> asDefinitionCallbacks(List<Tool> tools) {
        List<ToolCallback> out = new ArrayList<>();
        if (tools == null) return out;
        for (Tool t : tools) {
            if (t == null) continue;
            out.add(new DefinitionOnlyCallback(t));
        }
        return out;
    }

    /** Single-tool overload. */
    public static ToolCallback asDefinitionCallback(Tool tool) {
        Objects.requireNonNull(tool, "tool");
        return new DefinitionOnlyCallback(tool);
    }

    /**
     * Expose the derived {@link ToolDefinition} for diagnostics /
     * audit event payloads without having to build a {@link ToolCallback}.
     */
    public static ToolDefinition toToolDefinition(Tool tool) {
        Objects.requireNonNull(tool, "tool");
        return buildDefinition(tool);
    }

    private static ToolDefinition buildDefinition(Tool tool) {
        String schema = tool.argumentSchema();
        if (schema == null || schema.isBlank()) schema = DEFAULT_ARG_SCHEMA;
        return ToolDefinition.builder()
                .name(tool.getName())
                .description(tool.getDescription() != null ? tool.getDescription() : "")
                .inputSchema(schema)
                .build();
    }

    /**
     * Definition-only callback: all identity (name, description, schema)
     * comes from the underlying {@link Tool}, but {@code call(...)}
     * refuses to run. This routes every real invocation back to
     * {@link ToolExecutorNode}.
     */
    private static final class DefinitionOnlyCallback implements ToolCallback {
        private final Tool tool;
        private final ToolDefinition definition;

        DefinitionOnlyCallback(Tool tool) {
            this.tool = tool;
            this.definition = buildDefinition(tool);
        }

        @Override public ToolDefinition getToolDefinition() { return definition; }

        @Override
        public String call(String toolInput) {
            throw new UnsupportedOperationException(
                    "Tool '" + tool.getName() + "' must run inside ToolExecutorNode"
                            + " (EasyFlow autonomy / guardrails / audit apply there). "
                            + "Set internalToolExecutionEnabled(false) on the chat options"
                            + " when using ToolRegistrationMode.DEFINITIONS.");
        }

        @Override
        public String call(String toolInput, ToolContext toolContext) {
            return call(toolInput);
        }
    }
}
