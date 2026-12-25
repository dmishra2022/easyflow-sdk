package com.easyflow.agent;

/**
 * Controls whether an {@link AgentNode} advertises its
 * {@link AgentContext#getAvailableTools() available tools} to the model
 * on each call.
 *
 * <p>Modes:</p>
 * <ul>
 *   <li>{@link #NONE} — the default. The agent sends only messages; the
 *       caller is expected to have registered tools at
 *       {@code ChatClient.Builder} time (via {@code defaultTools(...)}
 *       advisors) or to rely on a scripted test client that already
 *       knows about them. This mode keeps the legacy Mockito-chain tests
 *       working.</li>
 *   <li>{@link #DEFINITIONS} — on each turn, build a
 *       {@link org.springframework.ai.model.tool.ToolCallingChatOptions}
 *       carrying definition-only {@link org.springframework.ai.tool.ToolCallback}s
 *       (via {@link ToolDefinitions#asDefinitionCallbacks}) and attach
 *       it to the request via {@code .options(...)}. Spring AI's
 *       internal tool execution is disabled so tool dispatch stays
 *       inside {@link ToolExecutorNode} where the guardrails, autonomy
 *       and audit controls live.</li>
 * </ul>
 */
public enum ToolRegistrationMode {

    /** Do not send tool definitions on each model call. */
    NONE,

    /**
     * Send one {@link org.springframework.ai.tool.ToolCallback} per
     * registered tool on each model call, with Spring AI's internal
     * execution disabled.
     */
    DEFINITIONS
}
