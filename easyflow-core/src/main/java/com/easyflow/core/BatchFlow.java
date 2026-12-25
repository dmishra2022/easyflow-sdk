package com.easyflow.core;

import java.util.Map;
import java.util.HashMap;
import java.util.List;

/**
 * Orchestrates a flow that runs multiple times over a generated batch of parameters.
 */
public class BatchFlow extends Flow {

    public BatchFlow() {
        super();
    }

    public BatchFlow(Node<?, ?> startNode) {
        super(startNode);
    }

    @Override
    public String _run(FlowContext<?> shared) throws Exception {
        Iterable<Map<String, Object>> pr = prepBatch(shared);
        if (pr != null) {
            for (Map<String, Object> bp : pr) {
                Map<String, Object> mergedParams = new HashMap<>(this.params);
                if (bp != null) {
                    mergedParams.putAll(bp);
                }
                orch(shared, mergedParams);
            }
        }
        return post(shared, null, null);
    }

    /** Override this to generate the list of parameters to iterate the flow over */
    public Iterable<Map<String, Object>> prepBatch(FlowContext<?> shared) {
        return List.of(); 
    }
}
