# EasyFlow Framework — Quick Reference

## Maven Commands

```bash
mvn clean compile                  # Compile every module
mvn test                           # Run the tests
mvn -pl easyflow-core -am test     # Test one module and what it needs
mvn verify                         # Tests, including Postgres integration tests (needs Docker)
```

## Key Classes at a Glance

| Class | Package | Extends | Purpose |
|---|---|---|---|
| `Node<P, E>` | `core` | abstract | Base node: prep → exec → post |
| `Flow` | `core` | `Node<Map,String>` | Orchestrate node chains |
| `BatchFlow` | `core` | `Flow` | Iterate flow over param batches |
| `ParallelBatchFlow` | `core` | `BatchFlow` | Concurrent subflows (Virtual Threads) |
| `BatchNode<P, E>` | `core` | `Node<Iterable,List>` | Map items sequentially |
| `ParallelBatchNode` | `core` | `BatchNode` | Map items concurrently (Virtual Threads) |
| `AgentNode` | `agent` | `Node<AgentContext,ChatResponse>` | LLM node via Spring AI |
| `AgentContext` | `agent` | (POJO) | Agent state: messages, variables, tools |
| `Tool` | `agent` | (interface) | Executable tool capability |
| `ToolExecutorNode` | `agent` | `Node<AgentContext,Boolean>` | Execute tool calls |

## Common Patterns

### Chain two nodes
```java
nodeA.next(nodeB, "success");
nodeA.next(nodeC, "failure");
```

### Default transition
```java
nodeA.next(nodeB); // uses "default" action
```

### Custom node with retries
```java
public class MyNode extends Node<String, Integer> {
    public MyNode() { super(5, 2000); } // 5 retries, 2s delay
    // implement prep, exec, post
}
```

### Agent flow with tool routing
```java
AgentNode agentNode = new AgentNode(chatClient);
ToolExecutorNode toolNode = new ToolExecutorNode();

agentNode.next(toolNode, "call_tool");
agentNode.next(endNode, "default");
toolNode.next(agentNode, "return_to_agent");
```

### Parallel batch processing
```java
ParallelBatchNode<String, Integer> pbn = new ParallelBatchNode<String, Integer>() {
    @Override
    protected Integer execItem(String item) {
        return item.length();
    }
};
```

## Configuration (pom.xml)

- Java: `21`
- Spring Boot: `3.4.3`
- Spring AI: `1.0.0-M6`
- Retry defaults: `maxRetries=3`, `waitDelayMs=1000` (AgentNode)

## Shared Context Keys

| Key | Type | Used By |
|---|---|---|
| `"agentContext"` | `AgentContext` | AgentNode, ToolExecutorNode |

## Modules

| Module | What it is |
|---|---|
| `easyflow-core` | Nodes, flows, batches and the parallel variants; no dependencies |
| `easyflow-spring-ai` | `AgentNode`, `ToolExecutorNode`, tools and the planner, on Spring AI |
| `easyflow-harness` | The agent harness runtime: loop limits, controls, context policy and hooks |
| `easyflow-spring-boot-starter` | Auto-configuration and properties for Spring Boot applications |
| `easyflow-persistence-jdbc` | Durable flow checkpoints in a database (H2, PostgreSQL, MySQL) |
| `easyflow-test` | Shared fakes and assertion helpers for unit and integration tests |
| `easyflow-eval` | Canned evaluation suites for agents, such as prompt injection and PII leaks |
| `easyflow-mcp` | MCP servers as tools |
| `easyflow-examples` | Runnable examples: ReAct agent, RAG pipeline, multi-agent debate, market research, and a parental-leave agent with its own Spring Boot API |
