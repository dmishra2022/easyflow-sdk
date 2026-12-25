package com.easyflow.harness;

import org.springframework.ai.chat.messages.AssistantMessage;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * Structured record of what the agent did during a single run.
 *
 * <p>Built incrementally by the harness's internal
 * {@link com.easyflow.harness.internal.TrajectoryHook TrajectoryHook} and
 * returned on {@link AgentResult#trajectory()}. Downstream code (eval
 * reporters, trajectory assertions) walks the record tree without having
 * to parse audit events.</p>
 */
public final class Trajectory {

    private final List<TurnRecord> turns = new ArrayList<>();

    public List<TurnRecord> turns() {
        return Collections.unmodifiableList(turns);
    }

    /**
     * Append a new turn; returns the record so the harness can attach
     * tool-call records before moving on.
     */
    public TurnRecord addTurn(int turnIndex, int messagesToSend) {
        TurnRecord t = new TurnRecord(turnIndex, messagesToSend);
        turns.add(t);
        return t;
    }

    public TurnRecord currentTurn() {
        return turns.isEmpty() ? null : turns.get(turns.size() - 1);
    }

    public int turnCount() { return turns.size(); }

    public int toolCallCount() {
        int c = 0;
        for (TurnRecord t : turns) c += t.toolCalls().size();
        return c;
    }

    public List<String> toolNamesInOrder() {
        List<String> out = new ArrayList<>();
        for (TurnRecord t : turns) {
            for (ToolCallRecord r : t.toolCalls()) out.add(r.name());
        }
        return out;
    }

    /** Snapshot of one reasoning turn. */
    public static final class TurnRecord {
        private final int turnIndex;
        private final int messagesToSend;
        private ModelCallRecord modelCall;
        private final List<ToolCallRecord> toolCalls = new ArrayList<>();

        TurnRecord(int turnIndex, int messagesToSend) {
            this.turnIndex = turnIndex;
            this.messagesToSend = messagesToSend;
        }

        public int turnIndex() { return turnIndex; }
        public int messagesToSend() { return messagesToSend; }

        public ModelCallRecord modelCall() { return modelCall; }
        public void setModelCall(ModelCallRecord modelCall) { this.modelCall = modelCall; }

        public List<ToolCallRecord> toolCalls() {
            return Collections.unmodifiableList(toolCalls);
        }
        public void addToolCall(ToolCallRecord r) { toolCalls.add(r); }
    }

    /** Snapshot of a single model call inside a turn. */
    public record ModelCallRecord(
            String responseTextPreview,
            boolean hasToolCalls,
            int toolCallCount,
            long promptTokens,
            long completionTokens,
            long costCents) {

        public static ModelCallRecord of(AssistantMessage out,
                                  long promptTokens,
                                  long completionTokens,
                                  long costCents) {
            String text = out != null ? out.getText() : null;
            String preview = text == null ? ""
                    : (text.length() > 200 ? text.substring(0, 200) + "..." : text);
            boolean hasTc = out != null && out.hasToolCalls();
            int tcCount = hasTc ? out.getToolCalls().size() : 0;
            return new ModelCallRecord(preview, hasTc, tcCount,
                    promptTokens, completionTokens, costCents);
        }
    }

    /** Snapshot of a single tool call inside a turn. */
    public record ToolCallRecord(
            String id,
            String name,
            Map<String, Object> arguments,
            String resultPreview,
            boolean success,
            boolean shortCircuit,
            String errorClass,
            String errorMessage,
            long durationMs) {

        /** Cap the result preview so trajectories stay cheap to serialise. */
        public static String preview(String text) {
            if (text == null) return "";
            return text.length() > 200 ? text.substring(0, 200) + "..." : text;
        }
    }
}
