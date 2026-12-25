package com.easyflow.guardrail;

import com.easyflow.core.FlowContext;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;

/**
 * Blocks (or rewrites) content containing any of a configurable list of
 * blocklisted keywords.
 *
 * <p>Case-insensitive substring matching; use for sanity-check off-topic
 * filters, not for serious content moderation.</p>
 */
public class TopicGuardrail implements Guardrail {

    private final Set<String> blockedPhrases;
    private final boolean rewriteInsteadOfBlock;
    private final String rewriteWith;

    public TopicGuardrail(Collection<String> blockedPhrases) {
        this(blockedPhrases, false, null);
    }

    public TopicGuardrail(Collection<String> blockedPhrases,
                          boolean rewriteInsteadOfBlock,
                          String rewriteWith) {
        this.blockedPhrases = new LinkedHashSet<>();
        if (blockedPhrases != null) {
            for (String p : blockedPhrases) {
                if (p != null && !p.isBlank()) {
                    this.blockedPhrases.add(p.toLowerCase(Locale.ROOT));
                }
            }
        }
        this.rewriteInsteadOfBlock = rewriteInsteadOfBlock;
        this.rewriteWith = rewriteWith != null ? rewriteWith : "[REDACTED]";
    }

    @Override
    public GuardrailDecision check(Stage stage, String content, FlowContext<?> shared) {
        if (content == null || content.isEmpty()) return GuardrailDecision.allow(content);
        String lower = content.toLowerCase(Locale.ROOT);
        for (String phrase : blockedPhrases) {
            if (lower.contains(phrase)) {
                if (rewriteInsteadOfBlock) {
                    String rewritten = content.replaceAll(
                            "(?i)" + java.util.regex.Pattern.quote(phrase), rewriteWith);
                    return GuardrailDecision.rewrite(rewritten, "topic-redacted:" + phrase);
                }
                return GuardrailDecision.block("blocked phrase: " + phrase);
            }
        }
        return GuardrailDecision.allow(content);
    }

    @Override
    public String name() { return "TopicGuardrail"; }
}
