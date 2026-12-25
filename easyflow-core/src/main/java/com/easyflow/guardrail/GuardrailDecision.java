package com.easyflow.guardrail;

/**
 * Outcome of running a guardrail against a piece of content.
 *
 * <p>Guardrails return one of three decisions:</p>
 * <ul>
 *   <li>{@link #ALLOW} — the content is fine as-is; forward to the next
 *       stage of the chain untouched.</li>
 *   <li>{@link #REWRITE} — the content was mutated into {@link #content()};
 *       downstream stages should see the rewritten text.</li>
 *   <li>{@link #BLOCK} — the content violates policy and must not reach
 *       the next stage. The {@link #reason()} is reported on the audit
 *       event emitted by {@code GuardrailChain}.</li>
 * </ul>
 */
public final class GuardrailDecision {

    public enum Action { ALLOW, REWRITE, BLOCK }

    private final Action action;
    private final String content;
    private final String reason;

    private GuardrailDecision(Action action, String content, String reason) {
        this.action = action;
        this.content = content;
        this.reason = reason;
    }

    public static GuardrailDecision allow(String content) {
        return new GuardrailDecision(Action.ALLOW, content, null);
    }

    public static GuardrailDecision rewrite(String content, String reason) {
        return new GuardrailDecision(Action.REWRITE, content, reason);
    }

    public static GuardrailDecision block(String reason) {
        return new GuardrailDecision(Action.BLOCK, null, reason);
    }

    public Action action()   { return action; }
    public String content()  { return content; }
    public String reason()   { return reason; }
}
