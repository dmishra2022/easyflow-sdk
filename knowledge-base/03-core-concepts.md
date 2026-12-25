# EasyFlow Framework — Core Concepts

## Node<P, E>

The fundamental building block. Generic over:
- **P** — Prep (input) data type
- **E** — Exec (output) data type

Key methods:
- `prep(Map<String, Object> shared): P` — prepare input from shared context
- `exec(P prepRes): E` — core logic (must be implemented by subclass)
- `post(Map<String, Object> shared, P prepRes, E execRes): String` — returns transition action
- `execFallback(P prepRes, Exception e): E` — override for error handling
- `next(Node<?, ?> node, String action)` — link to successor with an action label
- `run(shared)` / `_run(shared)` — execute the prep → exec → post cycle

Retry behavior: `_exec()` retries `exec()` up to `maxRetries` times, waiting `waitDelayMs` between attempts, then calls `execFallback()` on final failure.

## Flow

Extends `Node<Map<String, Object>, String>`. Orchestrates a chain of nodes:
- Holds a `startNode`
- `orch(shared, runParams)` loops: `curr._run(shared)` → read action → `getNextNode(curr, action)` → repeat until null
- `getNextNode(curr, action)` looks up `curr.successors.get(action)` (defaults to `"default"`)

## BatchFlow

Extends `Flow`. Overrides `_run()` to iterate over a batch of parameter maps:
- `prepBatch(shared)` returns `Iterable<Map<String, Object>>` (override to supply batches)
- For each batch, merges with `this.params` and calls `orch(shared, mergedParams)`

## BatchNode<P, E>

Abstract node that processes `Iterable<P>` and returns `List<E>`:
- `exec(items)` iterates and calls `execItem(item)` for each
- Subclasses implement `execItem(P item): E`

## ParallelBatchNode<P, E>

Extends `BatchNode`. Executes all items concurrently using a Virtual Thread executor:
```java
try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
    // submit all execItem tasks, invokeAll, collect results
}
```

## ParallelBatchFlow

Extends `BatchFlow`. Runs each batch's subflow in its own Virtual Thread via `StructuredTaskScope`-style executor, waiting for all to complete.

## AgentContext

Shared state holder for multi-agent flows:
- `List<Message> messages` — conversation history
- `Map<String, Object> variables` — arbitrary variables
- `ChatResponse lastResponse` — most recent LLM response
- `List<Tool> availableTools` — tools exposed to the agent

## AgentNode

LLM-backed node (`Node<AgentContext, ChatResponse>`):
- `prep()` pulls `AgentContext` from shared context under key `"agentContext"`
- `exec()` calls Spring AI `ChatClient` with stored messages
- `post()` inspects the response: if it contains tool calls → returns `"call_tool"`, else `"default"`
- Default: 3 retries, 1000 ms wait

## Tool

Functional interface:
```java
public interface Tool {
    String getName();
    String getDescription();
    String execute(Map<String, Object> arguments) throws Exception;
}
```

## ToolExecutorNode

Node that reads the tool calls in the last model response, runs each tool with the caller's identity, passes the results through the tool-result guardrails and adds them to the conversation so the agent can continue. Returns `"return_to_agent"` when at least one tool ran, `"default"` otherwise. Limits stop runaway loops: a maximum number of tool calls per run and of consecutive tool errors; `setFailOnMissingTool` and `setFailOnToolError` choose whether a missing or failing tool fails the node.
