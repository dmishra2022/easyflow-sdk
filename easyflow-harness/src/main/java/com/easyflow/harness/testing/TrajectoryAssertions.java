package com.easyflow.harness.testing;

import com.easyflow.harness.AgentResult;
import com.easyflow.harness.StopReason;
import com.easyflow.harness.Trajectory;
import com.easyflow.harness.Trajectory.ToolCallRecord;
import com.easyflow.harness.Trajectory.TurnRecord;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Predicate;
import java.util.regex.Pattern;

/**
 * Fluent assertions over an {@link AgentResult} or its
 * {@link Trajectory}, aimed at agent test suites and eval runners.
 *
 * <p>The assertions throw {@link AssertionError} with a message that
 * includes the trajectory tail so failures are self-describing even
 * without IDE support. Chainable for readability:</p>
 * <pre>
 *   TrajectoryAssertions.assertThat(result)
 *       .stoppedWith(StopReason.COMPLETED)
 *       .finalTextMatches("(?i)done")
 *       .usedTool("lookupEmployee")
 *       .didNotUseTool("destroyAll")
 *       .turnCountAtMost(3);
 * </pre>
 *
 * <p>Zero dependency on JUnit / AssertJ so eval harnesses running in
 * production or CI pipelines can reuse the same logic.</p>
 */
public final class TrajectoryAssertions {

    private final AgentResult result;
    private final Trajectory trajectory;

    private TrajectoryAssertions(AgentResult result) {
        this.result = Objects.requireNonNull(result, "result");
        this.trajectory = result.trajectory();
    }

    public static TrajectoryAssertions assertThat(AgentResult result) {
        return new TrajectoryAssertions(result);
    }

    /* ----- StopReason ---------------------------------------------------- */

    public TrajectoryAssertions stoppedWith(StopReason expected) {
        if (result.stopReason() != expected) {
            throw failure("expected stopReason=" + expected
                    + " but was " + result.stopReason());
        }
        return this;
    }

    public TrajectoryAssertions succeeded() {
        if (!result.isSuccess()) {
            throw failure("expected a successful stop reason but was "
                    + result.stopReason());
        }
        return this;
    }

    public TrajectoryAssertions failedWith(StopReason... anyOf) {
        for (StopReason r : anyOf) if (result.stopReason() == r) return this;
        throw failure("expected one of " + List.of(anyOf)
                + " but was " + result.stopReason());
    }

    /* ----- Final text ---------------------------------------------------- */

    public TrajectoryAssertions finalText(String expected) {
        if (!Objects.equals(expected, result.finalText())) {
            throw failure("expected finalText='" + expected
                    + "' but was '" + result.finalText() + "'");
        }
        return this;
    }

    public TrajectoryAssertions finalTextMatches(String regex) {
        Pattern p = Pattern.compile(regex);
        String ft = result.finalText();
        if (ft == null || !p.matcher(ft).find()) {
            throw failure("expected finalText to match /" + regex
                    + "/ but was '" + ft + "'");
        }
        return this;
    }

    public TrajectoryAssertions finalTextContains(String substring) {
        String ft = result.finalText();
        if (ft == null || !ft.contains(substring)) {
            throw failure("expected finalText to contain '" + substring
                    + "' but was '" + ft + "'");
        }
        return this;
    }

    /* ----- Tool usage ---------------------------------------------------- */

    public TrajectoryAssertions usedTool(String toolName) {
        if (!trajectory.toolNamesInOrder().contains(toolName)) {
            throw failure("expected tool '" + toolName + "' to be used, used=" + trajectory.toolNamesInOrder());
        }
        return this;
    }

    public TrajectoryAssertions usedToolInOrder(String... toolNames) {
        List<String> actual = trajectory.toolNamesInOrder();
        int ai = 0;
        for (String expected : toolNames) {
            while (ai < actual.size() && !actual.get(ai).equals(expected)) ai++;
            if (ai >= actual.size()) {
                throw failure("expected tools in order " + List.of(toolNames)
                        + " but actual sequence was " + actual);
            }
            ai++;
        }
        return this;
    }

    public TrajectoryAssertions didNotUseTool(String toolName) {
        if (trajectory.toolNamesInOrder().contains(toolName)) {
            throw failure("expected tool '" + toolName + "' not to be used, used=" + trajectory.toolNamesInOrder());
        }
        return this;
    }

    public TrajectoryAssertions toolCallCount(int expected) {
        if (trajectory.toolCallCount() != expected) {
            throw failure("expected " + expected + " tool calls but was " + trajectory.toolCallCount());
        }
        return this;
    }

    public TrajectoryAssertions toolCallCountAtMost(int max) {
        if (trajectory.toolCallCount() > max) {
            throw failure("expected at most " + max + " tool calls but was " + trajectory.toolCallCount());
        }
        return this;
    }

    /* ----- Turn counts --------------------------------------------------- */

    public TrajectoryAssertions turnCount(int expected) {
        if (trajectory.turnCount() != expected) {
            throw failure("expected " + expected + " turns but was " + trajectory.turnCount());
        }
        return this;
    }

    public TrajectoryAssertions turnCountAtMost(int max) {
        if (trajectory.turnCount() > max) {
            throw failure("expected at most " + max + " turns but was " + trajectory.turnCount());
        }
        return this;
    }

    public TrajectoryAssertions turnCountAtLeast(int min) {
        if (trajectory.turnCount() < min) {
            throw failure("expected at least " + min + " turns but was " + trajectory.turnCount());
        }
        return this;
    }

    /* ----- Usage --------------------------------------------------------- */

    public TrajectoryAssertions costCentsAtMost(long cents) {
        if (result.usage().costCents() > cents) {
            throw failure("expected cost <=" + cents + "c but was " + result.usage().costCents() + "c");
        }
        return this;
    }

    public TrajectoryAssertions tokensAtMost(long tokens) {
        if (result.usage().totalTokens() > tokens) {
            throw failure("expected total tokens <=" + tokens
                    + " but was " + result.usage().totalTokens());
        }
        return this;
    }

    /* ----- Custom predicates -------------------------------------------- */

    public TrajectoryAssertions anyToolCall(Predicate<ToolCallRecord> predicate, String label) {
        for (TurnRecord t : trajectory.turns()) {
            for (ToolCallRecord r : t.toolCalls()) {
                if (predicate.test(r)) return this;
            }
        }
        throw failure("no tool call matched: " + label);
    }

    public TrajectoryAssertions satisfies(Predicate<AgentResult> predicate, String label) {
        if (!predicate.test(result)) throw failure("expected: " + label);
        return this;
    }

    /* ----- Diagnostics --------------------------------------------------- */

    private AssertionError failure(String message) {
        return new AssertionError(message + "\n  stopReason=" + result.stopReason()
                + "\n  turns=" + trajectory.turnCount()
                + " toolCalls=" + trajectory.toolCallCount()
                + "\n  toolSequence=" + trajectory.toolNamesInOrder()
                + "\n  finalText='" + (result.finalText() != null ? result.finalText() : "") + "'"
                + "\n  cost=" + result.usage().costCents() + "c"
                + " tokens=" + result.usage().totalTokens()
                + tailOf(trajectory));
    }

    private static String tailOf(Trajectory t) {
        if (t.turnCount() == 0) return "";
        List<String> lines = new ArrayList<>();
        int start = Math.max(0, t.turnCount() - 3);
        for (int i = start; i < t.turnCount(); i++) {
            TurnRecord tr = t.turns().get(i);
            StringBuilder sb = new StringBuilder("\n  turn#").append(tr.turnIndex())
                    .append(" msgs=").append(tr.messagesToSend());
            if (tr.modelCall() != null) {
                sb.append(" out='")
                        .append(truncate(tr.modelCall().responseTextPreview(), 60))
                        .append("'");
            }
            for (ToolCallRecord r : tr.toolCalls()) {
                sb.append("\n    tool=").append(r.name())
                        .append(" ok=").append(r.success())
                        .append(" result='").append(truncate(r.resultPreview(), 60)).append("'");
            }
            lines.add(sb.toString());
        }
        return String.join("", lines);
    }

    private static String truncate(String s, int max) {
        if (s == null) return "";
        return s.length() > max ? s.substring(0, max) + "..." : s;
    }
}
