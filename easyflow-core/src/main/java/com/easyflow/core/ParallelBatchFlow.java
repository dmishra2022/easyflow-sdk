package com.easyflow.core;

import java.util.List;
import java.util.Map;
import java.util.HashMap;
import java.util.ArrayList;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;

/**
 * An advanced orchestrator running an entire separate subflow instance concurrently
 * for multiple sets of parameters mapped from the prepBatch via Virtual Threads.
 *
 * <p>Uses Virtual Threads for lightweight concurrency — each batch's subflow runs
 * in its own Virtual Thread with structured error propagation.</p>
 *
 * <p><b>Concurrency note:</b> the {@link FlowContext} shared instance is mutable
 * and is passed by reference to all concurrent subtasks. Callers must ensure
 * that concurrent access to shared attributes is externally synchronized if
 * needed.</p>
 */
public class ParallelBatchFlow extends BatchFlow {

    public ParallelBatchFlow() {
        super();
    }

    public ParallelBatchFlow(Node<?, ?> startNode) {
        super(startNode);
    }

    @Override
    public String _run(FlowContext<?> shared) throws Exception {
        Iterable<Map<String, Object>> pr = prepBatch(shared);
        if (pr != null) {
            try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
                List<Callable<Void>> tasks = new ArrayList<>();
                for (Map<String, Object> bp : pr) {
                    Map<String, Object> mergedParams = new HashMap<>(this.params);
                    if (bp != null) {
                        mergedParams.putAll(bp);
                    }
                    tasks.add(() -> {
                        // Publish per-subtask params to the Node thread-local so
                        // nodes reading via effectiveParams() see this batch's
                        // values without racing on the shared Node.params field.
                        Node.PARAMS_OVERRIDE.set(mergedParams);
                        try {
                            orch(shared, mergedParams);
                        } finally {
                            Node.PARAMS_OVERRIDE.remove();
                        }
                        return null;
                    });
                }
                executor.invokeAll(tasks);
            }
        }
        return post(shared, null, null);
    }
}
