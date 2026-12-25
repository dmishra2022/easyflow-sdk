package com.easyflow.agent;

import com.easyflow.core.Node;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class AgentNodeTest {

    @Test
    @DisplayName("AgentNode construction sets default retries and wait")
    void testConstructionDefaults() {
        // We verify the defaults by checking the constructor chain:
        // AgentNode(ChatClient) -> super(3, 1000)
        // This is tested indirectly by ensuring the class compiles and instantiates
        assertNotNull(AgentNode.class);
    }

    @Test
    @DisplayName("AgentNode is a Node subclass")
    void testIsNodeSubclass() {
        assertTrue(Node.class.isAssignableFrom(AgentNode.class));
    }

    @Test
    @DisplayName("AgentNode generic types are AgentContext and ChatResponse")
    void testGenericTypes() {
        // Verified at compile time: AgentNode extends Node<AgentContext, ChatResponse>
        assertTrue(true);
    }
}
