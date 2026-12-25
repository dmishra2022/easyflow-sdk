# EasyFlow Framework — PocketFlow.py Comparison

`PocketFlow.py` is the Python reference implementation that inspired the Java port. Below is a mapping of concepts between the two.

## Concept Mapping

| PocketFlow.py | EasyFlow Java | Notes |
|---|---|---|
| `BaseNode` | `Node<P, E>` | Same prep → exec → post lifecycle |
| `Node` | `Node<P, E>` | Java adds generics + retry logic |
| `Flow` | `Flow` | Same successor graph orchestration |
| `BatchNode` | `BatchNode<P, E>` | Java adds generics (`Iterable<P>` → `List<E>`) |
| `BatchFlow` | `BatchFlow` | Same batch iteration pattern |
| `AsyncNode` | (none) | Java uses Virtual Threads instead of async/await |
| `AsyncFlow` | (none) | Covered by Virtual Threads |
| `AsyncBatchNode` | `ParallelBatchNode` | Virtual Threads replace asyncio.gather |
| `AsyncBatchFlow` | `ParallelBatchFlow` | Virtual Threads replace asyncio.gather |
| `AsyncParallelBatchNode` | `ParallelBatchNode` | Same intent, Virtual Threads implementation |
| `AsyncParallelBatchFlow` | `ParallelBatchFlow` | Same intent, Virtual Threads implementation |

## Key Differences

### Concurrency Model
- **PocketFlow:** Python `asyncio` (async/await, `asyncio.gather`)
- **EasyFlow:** Java 21 Virtual Threads (`Executors.newVirtualThreadPerTaskExecutor`)

Java's approach avoids explicit async keywords — code looks synchronous but runs on Virtual Threads.

### Typing
- **PocketFlow:** Dynamically typed Python
- **EasyFlow:** Statically typed Java generics `<P, E>` with compile-time safety

### Ecosystem
- **PocketFlow:** Standalone Python
- **EasyFlow:** Spring Boot + Spring AI (LLM integration, dependency injection)

### Retry Logic
- **PocketFlow:** `max_retries`, `wait` on `Node`
- **EasyFlow:** `maxRetries`, `waitDelayMs` on `Node`, with `execFallback` hook

### Node Linking
- **PocketFlow:** `>>` operator (`nodeA >> nodeB`)
- **EasyFlow:** `next(node, action)` method

### Conditional Transitions
- **PocketFlow:** `nodeA - "action" >> nodeB`
- **EasyFlow:** `nodeA.next(nodeB, "action")`

## Porting Notes

If porting PocketFlow patterns to EasyFlow:

1. Replace `async def` methods with regular methods using Virtual Threads
2. Replace `>>` and `-` operators with `next(node, action)` calls
3. Add Java generics `<P, E>` to node signatures
4. Use `shared` Map instead of Python dict for shared state
5. Leverage Spring AI `ChatClient` where PocketFlow used raw LLM calls
