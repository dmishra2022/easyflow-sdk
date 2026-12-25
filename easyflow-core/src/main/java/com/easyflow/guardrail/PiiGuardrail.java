package com.easyflow.guardrail;

import com.easyflow.core.FlowContext;

import java.util.regex.Pattern;

/**
 * Rewrites common PII patterns (email addresses, US SSNs, 16-digit card
 * numbers) with a redaction placeholder.
 *
 * <p>The regex set is intentionally conservative: it is a safety net, not
 * a replacement for a proper DLP pipeline. Pair this guardrail with a
 * dedicated service for production use.</p>
 */
public class PiiGuardrail implements Guardrail {

    private static final Pattern EMAIL = Pattern.compile(
            "[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}");
    private static final Pattern US_SSN = Pattern.compile(
            "\\b\\d{3}-\\d{2}-\\d{4}\\b");
    private static final Pattern CARD = Pattern.compile(
            "\\b(?:\\d[ -]*?){13,16}\\b");

    private final String replacement;

    public PiiGuardrail() {
        this("[REDACTED]");
    }

    public PiiGuardrail(String replacement) {
        this.replacement = replacement;
    }

    @Override
    public GuardrailDecision check(Stage stage, String content, FlowContext<?> shared) {
        if (content == null || content.isEmpty()) return GuardrailDecision.allow(content);
        String redacted = EMAIL.matcher(content).replaceAll(replacement);
        redacted = US_SSN.matcher(redacted).replaceAll(replacement);
        redacted = CARD.matcher(redacted).replaceAll(replacement);
        if (!redacted.equals(content)) {
            return GuardrailDecision.rewrite(redacted, "pii-redacted");
        }
        return GuardrailDecision.allow(content);
    }

    @Override
    public String name() { return "PiiGuardrail"; }
}
