package com.easyflow.harness;

import org.springframework.ai.chat.messages.Message;

import java.time.Duration;
import java.util.Collections;
import java.util.List;

/**
 * Single-run output of an {@link AgentHarness}. Immutable. Safe to
 * serialise / log / return over HTTP.
 *
 * @param finalText        final assistant text (empty when the run
 *                         stopped for a non-{@link StopReason#COMPLETED}
 *                         reason that never produced free-form text)
 * @param stopReason       why the run ended
 * @param trajectory       structured record of every turn and tool call
 * @param usage            total tokens, tool calls and cost
 * @param duration         wall-clock duration of the run
 * @param flowId           the {@code FLOW_ID} assigned to the run
 * @param transcript       full message history at end of run (system +
 *                         user + assistant + tool responses; redacted
 *                         when PROMPT guardrails rewrote entries)
 * @param error            exception that terminated the run; {@code null}
 *                         for {@link StopReason#COMPLETED} /
 *                         {@link StopReason#STOP_CONDITION} etc.
 */
public record AgentResult(
        String finalText,
        StopReason stopReason,
        Trajectory trajectory,
        Usage usage,
        Duration duration,
        String flowId,
        List<Message> transcript,
        Throwable error) {

    public AgentResult {
        trajectory = trajectory != null ? trajectory : new Trajectory();
        usage = usage != null ? usage : Usage.zero();
        transcript = transcript != null ? List.copyOf(transcript) : Collections.emptyList();
    }

    public boolean isSuccess() {
        return stopReason == StopReason.COMPLETED
                || stopReason == StopReason.STOP_CONDITION;
    }

    public boolean isApprovalGated() {
        return stopReason == StopReason.NEEDS_APPROVAL;
    }
}
