# EasyFlow Framework — Extension Guide

This guide covers how to extend EasyFlow with custom nodes, flows, tools, and agents.

## 1. Create a Custom Node

Subclass `Node<P, E>` and implement `prep`, `exec`, and `post`:

```java
package com.easyflow.core;

import java.util.Map;

public class MyCustomNode extends Node<String, Integer> {

    public MyCustomNode() {
        super(3, 1000); // 3 retries, 1 second delay
    }

    @Override
    public String prep(Map<String, Object> shared) {
        return (String) shared.get("input");
    }

    @Override
    public Integer exec(String input) throws Exception {
        // core logic
        return input.length();
    }

    @Override
    public String post(Map<String, Object> shared, String prepRes, Integer execRes) {
        shared.put("result", execRes);
        return execRes > 0 ? "success" : "empty";
    }
}
```

Optionally override `execFallback(prepRes, e)` for custom error handling instead of re-throwing.

## 2. Build a Flow

Chain nodes using `next(node, action)`:

```java
Flow flow = new Flow(startNode);
startNode.next(nextNode, "success");
startNode.next(errorNode, "error");

// Run
Map<String, Object> shared = new HashMap<>();
shared.put("input", "hello");
flow.run(shared);
```

The `post()` return value is used as the action key to look up the next successor.

## 3. Create a Custom Tool

Implement `Tool` and register it in `AgentContext`:

```java
package com.easyflow.agent;

import java.util.Map;

public class WeatherTool implements Tool {
    @Override
    public String getName() { return "get_weather"; }
    @Override
    public String getDescription() { return "Get weather for a city"; }
    @Override
    public String execute(Map<String, Object> arguments) throws Exception {
        String city = (String) arguments.get("city");
        return "Sunny in " + city;
    }
}

// Register
AgentContext ctx = new AgentContext();
ctx.getAvailableTools().add(new WeatherTool());
shared.put("agentContext", ctx);
```

## 4. Create a Custom AgentNode

Subclass `AgentNode` for specialized LLM behavior:

```java
public class MyAgentNode extends AgentNode {
    public MyAgentNode(ChatClient chatClient) {
        super(chatClient);
    }

    @Override
    public String post(Map<String, Object> shared, AgentContext ctx, ChatResponse res) {
        // custom routing logic
        if (res != null && res.getResult() != null) {
            return "custom_route";
        }
        return super.post(shared, ctx, res);
    }
}
```

## 5. Create a Custom Batch/Parallel Node

For sequential batch processing:
```java
public class MyBatchNode extends BatchNode<String, Integer> {
    @Override
    protected Integer execItem(String item) throws Exception {
        return item.length();
    }
}
```

For parallel batch processing:
```java
public class MyParallelBatchNode extends ParallelBatchNode<String, Integer> {
    @Override
    protected Integer execItem(String item) throws Exception {
        return item.length();
    }
}
```

## 6. Configuration

Edit `pom.xml` to adjust:
- `java.version` (currently `24`)
- `spring-ai.version` (currently `1.0.0-M6`)
- Add dependencies as needed

Build with Maven:
```bash
mvn clean compile
mvn test
mvn package
```

## 7. Best Practices

- Keep nodes small and single-purpose
- Use the `shared` context to pass state between nodes
- Prefer `ParallelBatchNode`/`ParallelBatchFlow` for independent, I/O-bound work
- Override `execFallback` for graceful degradation
- Document custom node contracts (expected `shared` keys, input/output types)
