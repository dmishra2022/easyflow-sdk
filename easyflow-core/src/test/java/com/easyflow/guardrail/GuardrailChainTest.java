package com.easyflow.guardrail;

import com.easyflow.core.FlowContext;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class GuardrailChainTest {

    @Test
    void piiGuardrailRewritesEmails() {
        GuardrailChain chain = new GuardrailChain().add(new PiiGuardrail());
        String out = chain.apply(Guardrail.Stage.RESPONSE,
                "email me at user@example.com please",
                new FlowContext<>(null));
        assertEquals("email me at [REDACTED] please", out);
    }

    @Test
    void topicGuardrailBlocksByDefault() {
        GuardrailChain chain = new GuardrailChain().add(new TopicGuardrail(List.of("confidential")));
        assertThrows(GuardrailViolationException.class, () ->
                chain.apply(Guardrail.Stage.RESPONSE,
                        "This is confidential material",
                        new FlowContext<>(null)));
    }

    @Test
    void topicGuardrailRewritesWhenConfigured() {
        GuardrailChain chain = new GuardrailChain()
                .add(new TopicGuardrail(List.of("secret"), true, "***"));
        String out = chain.apply(Guardrail.Stage.RESPONSE,
                "SECRET thing", new FlowContext<>(null));
        assertEquals("*** thing", out);
    }

    @Test
    void outputLengthTruncates() {
        GuardrailChain chain = new GuardrailChain().add(new OutputLengthGuardrail(5));
        String out = chain.apply(Guardrail.Stage.TOOL_RESULT,
                "0123456789", new FlowContext<>(null));
        assertEquals("01234...[truncated]", out);
    }

    @Test
    void outputLengthBlocksWhenConfigured() {
        GuardrailChain chain = new GuardrailChain()
                .add(new OutputLengthGuardrail(3, true, ""));
        assertThrows(GuardrailViolationException.class, () ->
                chain.apply(Guardrail.Stage.TOOL_RESULT, "hello", new FlowContext<>(null)));
    }

    @Test
    void nonFailFastReturnsCurrentContentOnBlock() {
        GuardrailChain chain = new GuardrailChain()
                .add(new TopicGuardrail(List.of("block-me")))
                .setFailFast(false);
        String out = chain.apply(Guardrail.Stage.RESPONSE,
                "please block-me now", new FlowContext<>(null));
        // In non-fail-fast mode we return the text unchanged so the caller
        // can decide what to do with it.
        assertEquals("please block-me now", out);
    }
}
