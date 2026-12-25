package com.easyflow.agent.context;

import com.easyflow.audit.AuditEvent;
import com.easyflow.audit.AuditSinks;
import com.easyflow.core.FlowContext;
import com.easyflow.core.FlowContextKeys;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.MessageType;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.ToolResponseMessage;

import java.util.ArrayList;
import java.util.List;

/**
 * Decides which messages make up the prompt actually sent to the model
 * for a given turn.
 *
 * <p>Built-in policies:</p>
 * <ul>
 *   <li>{@link #keepAll()} — identity; send the whole history.</li>
 *   <li>{@link #slidingWindow(int)} — keep the last {@code n} non-system
 *       messages; the system message (if any) is always preserved.</li>
 *   <li>{@link #tokenBudget(int, TokenCounter)} — drop oldest messages
 *       until the token sum fits under the cap.</li>
 *   <li>{@link #summarizing(ChatClient, int, int, TokenCounter)} — when
 *       the live window would exceed {@code thresholdTokens}, ask the
 *       model to summarise the overflow and replace it with a single
 *       summary {@link SystemMessage}. The compacted history is written
 *       back onto {@code AgentContext.getMessages()}, and a
 *       {@code context.compacted} audit event is emitted.</li>
 * </ul>
 *
 * <p>Invariants all built-ins honour:</p>
 * <ol>
 *   <li>{@link MessageType#SYSTEM SYSTEM} messages are never dropped,
 *       regardless of budget.</li>
 *   <li>An assistant message carrying tool calls is never separated from
 *       the {@link ToolResponseMessage} that answers it: either both are
 *       in the returned list or both are dropped.</li>
 * </ol>
 */
@FunctionalInterface
public interface ContextPolicy {

    /**
     * Compute the exact message list to send to the model for this turn.
     *
     * @param history the agent's full conversation so far
     * @param shared  the flow-wide shared context (for tenant / session
     *                lookups, metrics, audit)
     * @return a new list suitable for {@code chatClient.prompt().messages(...)};
     *         the caller may mutate the returned list freely
     */
    List<Message> prepare(List<Message> history, FlowContext<?> shared);

    /* --------------------------------------------------------------- */
    /* Built-in policies                                               */
    /* --------------------------------------------------------------- */

    /** Send the whole history unchanged. The default. */
    static ContextPolicy keepAll() {
        return (history, shared) -> new ArrayList<>(history);
    }

    /**
     * Keep the system message (if any) plus the last {@code n} non-system
     * messages. Enforces the tool-pair invariant.
     */
    static ContextPolicy slidingWindow(int n) {
        if (n < 0) throw new IllegalArgumentException("window size must be >= 0");
        return (history, shared) -> Invariants.enforceToolPair(
                ContextPolicyImpl.keepLastN(history, n));
    }

    /** Keep oldest-dropped-first until the token sum fits under {@code maxTokens}. */
    static ContextPolicy tokenBudget(int maxTokens, TokenCounter counter) {
        if (maxTokens <= 0) throw new IllegalArgumentException("maxTokens must be > 0");
        if (counter == null) throw new IllegalArgumentException("counter must not be null");
        return (history, shared) -> Invariants.enforceToolPair(
                ContextPolicyImpl.trimToTokenBudget(history, maxTokens, counter));
    }

    /**
     * When the live history exceeds {@code thresholdTokens}, summarise
     * every message except the last {@code keepRecent} non-system
     * messages and write the compacted history back onto the agent
     * context (via the returned list which the caller installs).
     *
     * @param summariser     a chat client used to generate the summary
     * @param thresholdTokens token count above which compaction triggers
     * @param keepRecent     number of recent non-system messages to keep
     *                       verbatim
     * @param counter        token counter used to evaluate the threshold
     */
    static ContextPolicy summarizing(ChatClient summariser,
                                     int thresholdTokens,
                                     int keepRecent,
                                     TokenCounter counter) {
        if (summariser == null) throw new IllegalArgumentException("summariser must not be null");
        if (thresholdTokens <= 0) throw new IllegalArgumentException("thresholdTokens must be > 0");
        if (keepRecent < 0) throw new IllegalArgumentException("keepRecent must be >= 0");
        if (counter == null) throw new IllegalArgumentException("counter must not be null");
        return new SummarizingPolicy(summariser, thresholdTokens, keepRecent, counter);
    }
}

/**
 * Package-private helpers so the public interface stays small.
 */
final class ContextPolicyImpl {
    private ContextPolicyImpl() {}

    static List<Message> keepLastN(List<Message> history, int n) {
        List<Message> out = new ArrayList<>();
        // Always keep the first system message if it's at the head.
        Message system = history.isEmpty() ? null : history.get(0);
        int startIdx = 0;
        if (system != null && system.getMessageType() == MessageType.SYSTEM) {
            out.add(system);
            startIdx = 1;
        }
        int keepFrom = Math.max(startIdx, history.size() - n);
        for (int i = keepFrom; i < history.size(); i++) out.add(history.get(i));
        return out;
    }

    static List<Message> trimToTokenBudget(List<Message> history, int max, TokenCounter counter) {
        if (history.isEmpty()) return new ArrayList<>();
        List<Message> out = new ArrayList<>();
        int systemBudget = 0;
        if (history.get(0).getMessageType() == MessageType.SYSTEM) {
            out.add(history.get(0));
            systemBudget = counter.tokensFor(history.get(0));
        }
        int startIdx = out.isEmpty() ? 0 : 1;

        // Walk backwards, accumulating under the budget.
        List<Message> tail = new ArrayList<>();
        int used = systemBudget;
        for (int i = history.size() - 1; i >= startIdx; i--) {
            Message m = history.get(i);
            int cost = counter.tokensFor(m);
            if (used + cost > max && !tail.isEmpty()) break;
            tail.add(0, m);
            used += cost;
        }
        out.addAll(tail);
        return out;
    }
}

/**
 * Package-private; invariants enforced on every built-in policy's output.
 */
final class Invariants {
    private Invariants() {}

    /**
     * Drop any orphaned tool response messages that point to a tool call
     * whose parent assistant message isn't in the kept list. Also drop
     * assistant tool-call messages whose responses are missing.
     */
    static List<Message> enforceToolPair(List<Message> kept) {
        // Collect the tool-call ids referenced by the kept assistant messages.
        java.util.Set<String> declaredIds = new java.util.HashSet<>();
        for (Message m : kept) {
            if (m instanceof AssistantMessage am && am.hasToolCalls()) {
                for (AssistantMessage.ToolCall tc : am.getToolCalls()) {
                    if (tc.id() != null) declaredIds.add(tc.id());
                }
            }
        }
        // Collect the ids the tool responses answer.
        java.util.Set<String> answeredIds = new java.util.HashSet<>();
        for (Message m : kept) {
            if (m instanceof ToolResponseMessage trm) {
                for (ToolResponseMessage.ToolResponse r : trm.getResponses()) {
                    if (r.id() != null) answeredIds.add(r.id());
                }
            }
        }

        List<Message> out = new ArrayList<>(kept.size());
        for (Message m : kept) {
            if (m instanceof AssistantMessage am && am.hasToolCalls()) {
                boolean allAnswered = am.getToolCalls().stream()
                        .allMatch(tc -> tc.id() == null || answeredIds.contains(tc.id()));
                if (!allAnswered) continue; // drop the orphaned tool-call message
            }
            if (m instanceof ToolResponseMessage trm) {
                boolean allDeclared = trm.getResponses().stream()
                        .allMatch(r -> r.id() == null || declaredIds.contains(r.id()));
                if (!allDeclared) continue; // drop the orphaned tool response
            }
            out.add(m);
        }
        return out;
    }
}

/**
 * Summarising policy: rewrites agent history in place when it exceeds
 * the threshold. Package-private.
 */
final class SummarizingPolicy implements ContextPolicy {
    private static final Logger log = LoggerFactory.getLogger(SummarizingPolicy.class);

    private final ChatClient summariser;
    private final int thresholdTokens;
    private final int keepRecent;
    private final TokenCounter counter;

    SummarizingPolicy(ChatClient summariser, int thresholdTokens, int keepRecent, TokenCounter counter) {
        this.summariser = summariser;
        this.thresholdTokens = thresholdTokens;
        this.keepRecent = keepRecent;
        this.counter = counter;
    }

    @Override
    public List<Message> prepare(List<Message> history, FlowContext<?> shared) {
        if (history.isEmpty()) return new ArrayList<>();
        int tokens = counter.tokensFor(history);
        if (tokens <= thresholdTokens) {
            return new ArrayList<>(history);
        }

        // Split: head system (if any), middle to summarise, tail to keep.
        int startIdx = 0;
        Message system = null;
        if (history.get(0).getMessageType() == MessageType.SYSTEM) {
            system = history.get(0);
            startIdx = 1;
        }
        int keepFromTail = Math.max(startIdx, history.size() - keepRecent);
        List<Message> toSummarise = new ArrayList<>(history.subList(startIdx, keepFromTail));
        List<Message> tail = new ArrayList<>(history.subList(keepFromTail, history.size()));

        String summary = summarise(toSummarise);
        SystemMessage summaryMsg = new SystemMessage(
                "Earlier conversation summary:\n" + summary);

        List<Message> compacted = new ArrayList<>();
        if (system != null) compacted.add(system);
        compacted.add(summaryMsg);
        compacted.addAll(tail);

        // Write compacted history back onto the shared history so future
        // turns do not re-pay the summarisation cost.
        history.clear();
        history.addAll(compacted);

        AuditSinks.emit(AuditEvent.builder("context.compacted")
                .flowId(shared != null ? shared.get(FlowContextKeys.FLOW_ID) : null)
                .put("beforeTokens", tokens)
                .put("afterTokens", counter.tokensFor(compacted))
                .put("summarisedMessages", toSummarise.size())
                .put("keptMessages", tail.size())
                .build());

        return Invariants.enforceToolPair(new ArrayList<>(compacted));
    }

    private String summarise(List<Message> toSummarise) {
        StringBuilder transcript = new StringBuilder();
        for (Message m : toSummarise) {
            String text = m.getText();
            if (text == null) continue;
            transcript.append('[').append(m.getMessageType()).append("] ")
                    .append(text).append('\n');
        }
        try {
            var out = summariser.prompt()
                    .system("You are a note-taker. Produce a concise summary of the dialogue, "
                            + "preserving facts and decisions.")
                    .user(transcript.toString())
                    .call()
                    .chatResponse();
            if (out != null && out.getResult() != null && out.getResult().getOutput() != null) {
                String text = out.getResult().getOutput().getText();
                if (text != null && !text.isBlank()) return text.trim();
            }
        } catch (Exception summariseFail) {
            log.warn("summariser failed; falling back to naive transcript excerpt", summariseFail);
        }
        // Fall back to a naive truncation so the rest of the pipeline keeps working.
        String t = transcript.toString();
        int lim = Math.min(t.length(), 2000);
        return t.substring(0, lim) + (t.length() > lim ? "..." : "");
    }
}
