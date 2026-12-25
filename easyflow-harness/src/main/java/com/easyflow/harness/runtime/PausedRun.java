package com.easyflow.harness.runtime;

import java.io.Serializable;
import java.util.List;

/**
 * Serialisable snapshot of a harness run that paused at an approval
 * gate. {@link HarnessRuntime} stores it via {@link com.easyflow.persistence.FlowPersistence}
 * (when configured) so an operator can resume the run after human
 * approval — even across JVM restarts, provided the persistence backend
 * is durable.
 *
 * <p>Intentionally narrow: the transcript is a plain list of
 * {@link TranscriptCodec.Entry}s and the identity fields are pulled from
 * {@link com.easyflow.core.FlowContextKeys} so there is no dependency on
 * Spring AI or Jackson at the persistence layer.</p>
 */
public record PausedRun(
        String runId,
        String agentName,
        String originalInput,
        String actorId,
        List<String> actorScopes,
        String tenantId,
        String correlationId,
        String caseId,
        String sessionId,
        String pendingToolName,
        List<TranscriptCodec.Entry> transcript) implements Serializable {

    public PausedRun {
        transcript = transcript != null ? List.copyOf(transcript) : List.of();
        actorScopes = actorScopes != null ? List.copyOf(actorScopes) : List.of();
    }
}
