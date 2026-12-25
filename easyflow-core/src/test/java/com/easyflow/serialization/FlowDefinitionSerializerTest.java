package com.easyflow.serialization;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FlowDefinitionSerializerTest {

    @Test
    void testSerializeAndDeserialize() throws Exception {
        FlowDefinitionSerializer serializer = new FlowDefinitionSerializer();

        FlowDefinition def = new FlowDefinition();
        def.setId("test-flow");
        def.setName("Test Flow");
        def.setDescription("A test flow definition");

        NodeDefinition nodeA = new NodeDefinition();
        nodeA.setId("n1");
        nodeA.setName("Node A");
        nodeA.setType("AgentNode");

        NodeDefinition nodeB = new NodeDefinition();
        nodeB.setId("n2");
        nodeB.setName("Node B");
        nodeB.setType("ToolExecutorNode");

        EdgeDefinition edge = new EdgeDefinition();
        edge.setFrom("n1");
        edge.setTo("n2");
        edge.setAction("call_tool");

        def.addNode(nodeA);
        def.addNode(nodeB);
        def.addEdge(edge);

        // Serialize
        String json = serializer.serialize(def);
        assertNotNull(json);
        assertTrue(json.contains("test-flow"));
        assertTrue(json.contains("Node A"));
        assertTrue(json.contains("Node B"));

        // Deserialize
        FlowDefinition loaded = serializer.deserialize(json);
        assertEquals("test-flow", loaded.getId());
        assertEquals("Test Flow", loaded.getName());
        assertEquals(2, loaded.getNodes().size());
        assertEquals(1, loaded.getEdges().size());
        assertEquals("n1", loaded.getNodes().get(0).getId());
        assertEquals("n2", loaded.getNodes().get(1).getId());
        assertEquals("n1", loaded.getEdges().get(0).getFrom());
        assertEquals("n2", loaded.getEdges().get(0).getTo());
        assertEquals("call_tool", loaded.getEdges().get(0).getAction());
    }

    @Test
    void testSaveAndLoadToFile() throws Exception {
        FlowDefinitionSerializer serializer = new FlowDefinitionSerializer();

        FlowDefinition def = new FlowDefinition();
        def.setId("file-flow");
        def.setName("File Flow");

        java.io.File tempFile = java.io.File.createTempFile("easyflow-test-", ".json");
        tempFile.deleteOnExit();

        try {
            serializer.saveToFile(def, tempFile);
            assertTrue(tempFile.exists());

            FlowDefinition loaded = serializer.loadFromFile(tempFile);
            assertEquals("file-flow", loaded.getId());
            assertEquals("File Flow", loaded.getName());
        } finally {
            tempFile.delete();
        }
    }

    @Test
    void testAddNodeAndEdge() {
        FlowDefinition def = new FlowDefinition();
        def.setId("flow-1");

        NodeDefinition node = new NodeDefinition();
        node.setId("n1");
        node.setName("Test Node");

        def.addNode(node);
        assertEquals(1, def.getNodes().size());

        EdgeDefinition edge = new EdgeDefinition();
        edge.setFrom("n1");
        edge.setTo("n2");
        edge.setAction("default");

        def.addEdge(edge);
        assertEquals(1, def.getEdges().size());
    }

    @Test
    void testMetadata() {
        FlowDefinition def = new FlowDefinition();
        def.setId("meta-flow");

        def.getMetadata().put("version", "1.0");
        def.getMetadata().put("author", "test");

        assertEquals("1.0", def.getMetadata().get("version"));
        assertEquals("test", def.getMetadata().get("author"));
    }
}
