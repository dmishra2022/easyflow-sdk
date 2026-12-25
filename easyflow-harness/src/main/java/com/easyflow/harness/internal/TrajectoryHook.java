package com.easyflow.harness.internal;

import com.easyflow.agent.hook.AgentHook;
import com.easyflow.agent.hook.ModelCallContext;
import com.easyflow.agent.hook.ToolCallContext;
import com.easyflow.agent.hook.ToolCallOutcome;
import com.easyflow.agent.hook.TurnSnapshot;
import com.easyflow.harness.Trajectory;
import com.easyflow.harness.Trajectory.ModelCallRecord;
import com.easyflow.harness.Trajectory.ToolCallRecord;
import com.easyflow.harness.Trajectory.TurnRecord;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatResponse;

import java.util.List;

/**
 * Internal hook that builds the {@link Trajectory} returned on
 * {@link com.easyflow.harness.AgentResult#trajectory()} by subscribing to
 * the standard agent hook callbacks.
 *
 * <p>Thread model: harness runs are single-threaded, so the hook does
 * not synchronise. If a future revision runs sub-agents in parallel on
 * the same trajectory, the hook will need its own lock.</p>
 */
public final class TrajectoryHook implements AgentHook {

    private final Trajectory trajectory;
    private final List<String> recentToolNames;

    public TrajectoryHook(Trajectory trajectory, List<String> recentToolNames) {
        this.trajectory = trajectory;
        this.recentToolNames = recentToolNames;
    }

    @Override
    public void beforeModelCall(ModelCallContext ctx) {
        // Reset the "recent" buffer for this turn so a stop condition that
        // reads it only sees the tools dispatched in the just-finished
        // batch, not the whole run.
        recentToolNames.clear();
        trajectory.addTurn(ctx.turnIndex(), ctx.messagesToSend().size());
    }

    @Override
    public void afterModelCall(ModelCallContext ctx, ChatResponse response) {
        TurnRecord turn = trajectory.currentTurn();
        if (turn == null) return;
        AssistantMessage out = (response != null && response.getResult() != null)
                ? response.getResult().getOutput() : null;
        turn.setModelCall(ModelCallRecord.of(out, 0L, 0L, 0L));
    }

    @Override
    public void afterToolCall(ToolCallContext ctx, ToolCallOutcome outcome) {
        TurnRecord turn = trajectory.currentTurn();
        if (turn == null) return;
        String name = ctx.toolCall() != null ? ctx.toolCall().name() : "?";
        recentToolNames.add(name);
        String resultPreview = ToolCallRecord.preview(outcome.result());
        String errClass = outcome.error() != null
                ? outcome.error().getClass().getSimpleName() : null;
        String errMsg = outcome.error() != null
                ? outcome.error().getMessage() : null;
        turn.addToolCall(new ToolCallRecord(
                ctx.toolCall() != null ? ctx.toolCall().id() : null,
                name,
                ctx.arguments(),
                resultPreview,
                outcome.success(),
                outcome.shortCircuit(),
                errClass,
                errMsg,
                outcome.durationMs()));
    }

    @Override
    public void onTurnEnd(TurnSnapshot snap) {
        TurnRecord turn = trajectory.currentTurn();
        if (turn == null) return;
        // Enrich the model call record with token / cost data now that we
        // have it. The post-call pass preserves the earlier snapshot's
        // text / tool-call info while adding usage numbers.
        if (turn.modelCall() != null) {
            ModelCallRecord prev = turn.modelCall();
            turn.setModelCall(new ModelCallRecord(
                    prev.responseTextPreview(),
                    prev.hasToolCalls(),
                    prev.toolCallCount(),
                    snap.promptTokens(),
                    snap.completionTokens(),
                    snap.costCents()));
        } else {
            ChatResponse response = snap.response();
            AssistantMessage out = (response != null && response.getResult() != null)
                    ? response.getResult().getOutput() : null;
            turn.setModelCall(ModelCallRecord.of(out,
                    snap.promptTokens(), snap.completionTokens(), snap.costCents()));
        }
    }
}
