package com.easyflow.guardrail;

import com.easyflow.exception.EasyFlowException;

/**
 * Thrown when a {@link Guardrail} issues a {@link GuardrailDecision#block(String)}
 * decision and the enclosing {@link GuardrailChain} is configured to fail
 * fast (the default). Nodes catch this to emit {@code guardrail.block}
 * audit events and translate it into a routing decision when appropriate.
 */
public class GuardrailViolationException extends EasyFlowException {
    private static final long serialVersionUID = 1L;

    private final String guardrailName;
    private final Guardrail.Stage stage;

    public GuardrailViolationException(String guardrailName, Guardrail.Stage stage, String reason) {
        super("Guardrail '" + guardrailName + "' blocked at stage " + stage + ": " + reason);
        this.guardrailName = guardrailName;
        this.stage = stage;
    }

    public String getGuardrailName() { return guardrailName; }
    public Guardrail.Stage getStage() { return stage; }
}
