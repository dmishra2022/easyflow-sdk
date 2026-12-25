package com.easyflow.examples;

import com.easyflow.core.Flow;
import com.easyflow.core.Node;
import com.easyflow.dsl.FlowDSL;

/**
 * Example: RAG (Retrieval-Augmented Generation) Pipeline Flow.
 *
 * <p>A RAG pipeline retrieves relevant documents, augments the prompt with
 * context, and generates a response using an LLM.</p>
 *
 * <pre>
 *   retrieveNode ──→ augmentNode ──→ generateNode ──→ END
 * </pre>
 */
public class RagPipelineFlow {

    /**
     * Build a RAG pipeline flow.
     */
    public static Flow build(Node<?, ?> retrieveNode, Node<?, ?> augmentNode, Node<?, ?> generateNode) {
        return FlowDSL.flow()
            .start(retrieveNode)
            .then(augmentNode)
            .then(generateNode)
            .build();
    }

    /**
     * Build a RAG pipeline with an optional re-rank step.
     */
    public static Flow buildWithRerank(Node<?, ?> retrieveNode, Node<?, ?> rerankNode,
                                       Node<?, ?> augmentNode, Node<?, ?> generateNode) {
        return FlowDSL.flow()
            .start(retrieveNode)
            .then(rerankNode)
            .then(augmentNode)
            .then(generateNode)
            .build();
    }
}
