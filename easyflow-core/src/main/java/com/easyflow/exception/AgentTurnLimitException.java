package com.easyflow.exception;

/**
 * Thrown when an {@code AgentNode} is about to start a reasoning turn
 * that would exceed the configured per-flow turn limit and the flow has
 * no {@code "max_turns"} successor to route to instead.
 *
 * <p>The turn counter lives on the shared {@code FlowContext} under
 * {@code FlowContextKeys.AGENT_TURNS} and is incremented at the start of
 * every {@code AgentNode.exec}. The limit is a cheap cousin of the
 * step-limit guard: both stop a chatty model from spinning forever, but
 * {@code max_turns} is semantically richer because it counts model calls
 * instead of raw node transitions.</p>
 */
public class AgentTurnLimitException extends EasyFlowException {

    private static final long serialVersionUID = 1L;

    private final int maxTurns;
    private final int observedTurns;

    public AgentTurnLimitException(int maxTurns, int observedTurns) {
        super("Agent reached turn limit " + maxTurns
                + " (observed turns: " + observedTurns + ")");
        this.maxTurns = maxTurns;
        this.observedTurns = observedTurns;
    }

    public int getMaxTurns() {
        return maxTurns;
    }

    public int getObservedTurns() {
        return observedTurns;
    }
}
