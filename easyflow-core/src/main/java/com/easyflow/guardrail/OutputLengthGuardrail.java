package com.easyflow.guardrail;

import com.easyflow.core.FlowContext;

/**
 * Enforces a maximum character length on content, truncating or blocking
 * when the limit is exceeded. Useful on RESPONSE and TOOL_RESULT stages
 * to protect downstream UIs and audit storage from runaway outputs.
 */
public class OutputLengthGuardrail implements Guardrail {

    private final int maxChars;
    private final boolean blockOnOverflow;
    private final String truncationSuffix;

    public OutputLengthGuardrail(int maxChars) {
        this(maxChars, false, "...[truncated]");
    }

    public OutputLengthGuardrail(int maxChars, boolean blockOnOverflow, String truncationSuffix) {
        if (maxChars <= 0) throw new IllegalArgumentException("maxChars must be positive");
        this.maxChars = maxChars;
        this.blockOnOverflow = blockOnOverflow;
        this.truncationSuffix = truncationSuffix != null ? truncationSuffix : "";
    }

    @Override
    public GuardrailDecision check(Stage stage, String content, FlowContext<?> shared) {
        if (content == null || content.length() <= maxChars) {
            return GuardrailDecision.allow(content);
        }
        if (blockOnOverflow) {
            return GuardrailDecision.block("content exceeds " + maxChars + " chars");
        }
        String truncated = content.substring(0, maxChars) + truncationSuffix;
        return GuardrailDecision.rewrite(truncated, "truncated-to-" + maxChars);
    }

    @Override
    public String name() { return "OutputLengthGuardrail"; }
}
