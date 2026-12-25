package com.easyflow.agent.context;

import org.springframework.ai.chat.messages.Message;

/**
 * Provider-neutral token counter used by {@link ContextPolicy}
 * implementations that budget on tokens rather than raw message counts.
 *
 * <p>The default {@link #heuristic()} divides character count by 4,
 * which is the common rule of thumb for English-ish text with GPT-style
 * tokenisers. Production deployments that care about exact token
 * accounting should plug in a vendor tokeniser (OpenAI's tiktoken,
 * Anthropic's claude tokeniser, etc.) via this SPI.</p>
 */
@FunctionalInterface
public interface TokenCounter {

    /** Return the (estimated) token count of the given message. */
    int tokensFor(Message message);

    /** Sum the token counts of an entire message list. */
    default int tokensFor(Iterable<Message> messages) {
        int sum = 0;
        for (Message m : messages) sum += tokensFor(m);
        return sum;
    }

    /**
     * Chars-divided-by-4 heuristic. Always returns at least 1 for a
     * non-null message to avoid zero-weight messages falling off budgets.
     */
    static TokenCounter heuristic() {
        return m -> {
            if (m == null) return 0;
            String text = m.getText();
            if (text == null || text.isEmpty()) return 1;
            return Math.max(1, (text.length() + 3) / 4);
        };
    }
}
