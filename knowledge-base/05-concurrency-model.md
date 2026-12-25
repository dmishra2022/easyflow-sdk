# EasyFlow Framework — Concurrency Model

## Java Virtual Threads

EasyFlow targets **Java 21 LTS+** and uses **Virtual Threads** (`java.util.concurrent.Executors.newVirtualThreadPerTaskExecutor()`) for lightweight, high-concurrency execution. Virtual Threads are cheap to create (millions possible) and avoid platform thread exhaustion.

## Where Concurrency Is Used

### ParallelBatchNode<P, E>

Processes all items in an `Iterable<P>` concurrently:

```java
try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
    List<Callable<E>> tasks = items.stream()
        .map(item -> (Callable<E>) () -> execItem(item))
        .toList();
    return executor.invokeAll(tasks).stream()
        .map(f -> { try { return f.get(); } catch (Exception e) { throw new RuntimeException(e); } })
        .collect(Collectors.toList());
}
```

- Each `execItem(item)` runs in its own Virtual Thread
- Results are collected in order via `invokeAll`
- Exceptions are wrapped in `RuntimeException`

### ParallelBatchFlow

Runs each batch's subflow concurrently:

```java
try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
    List<Callable<Void>> tasks = new ArrayList<>();
    for (Map<String, Object> bp : pr) {
        // merge params...
        tasks.add(() -> { orch(shared, mergedParams); return null; });
    }
    for (var future : executor.invokeAll(tasks)) {
        future.get(); // propagates exceptions
    }
}
```

- Each batch gets its own Virtual Thread
- Uses `StructuredTaskScope`-style scoped executor (try-with-resources)
- Waits for all subflows to complete before returning

## Comparison: Sequential vs Parallel

| Class | Concurrency | Use Case |
|---|---|---|
| `BatchNode` | Sequential (for-loop) | Ordered processing, low item count |
| `ParallelBatchNode` | Virtual Threads | High item count, independent items |
| `BatchFlow` | Sequential | Ordered batch subflows |
| `ParallelBatchFlow` | Virtual Threads | Independent batch subflows |

## Considerations

- Shared `Map<String, Object> shared` context is accessed concurrently in parallel modes — external synchronization may be needed if mutable shared state is written from multiple threads
- Virtual Threads are not a replacement for all concurrency; use for I/O-bound or embarrassingly parallel tasks
- Exception handling in parallel modes wraps checked exceptions in `RuntimeException`
