package com.easyflow.agent;

import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.model.ChatResponse;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Holds context for Multi-Agent logic within EasyFlow, like message history
 */
public class AgentContext {
    private List<Message> messages = new ArrayList<>();
    private Map<String, Object> variables = new HashMap<>();
    private ChatResponse lastResponse;
    private List<Tool> availableTools = new ArrayList<>();

    public List<Message> getMessages() { return messages; }
    public void setMessages(List<Message> messages) { this.messages = messages; }

    public Map<String, Object> getVariables() { return variables; }
    public void setVariables(Map<String, Object> variables) { this.variables = variables; }

    public ChatResponse getLastResponse() { return lastResponse; }
    public void setLastResponse(ChatResponse lastResponse) { this.lastResponse = lastResponse; }

    public List<Tool> getAvailableTools() { return availableTools; }
    public void setAvailableTools(List<Tool> availableTools) { this.availableTools = availableTools; }
}
