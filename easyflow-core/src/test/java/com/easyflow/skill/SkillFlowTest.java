package com.easyflow.skill;

import com.easyflow.core.Flow;
import com.easyflow.core.FlowContext;
import com.easyflow.core.FlowContextKey;
import com.easyflow.core.FlowContextKeys;
import com.easyflow.core.Node;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class SkillFlowTest {

    static final FlowContextKey<String> QUERY = FlowContextKey.of("skill.query");
    static final FlowContextKey<String> ANSWER = FlowContextKey.of("skill.answer");

    static class AnswerNode extends Node<Void, String> {
        @Override public Void prep(FlowContext<?> shared) { return null; }
        @Override public String exec(Void prepRes) { return "default"; }
        @Override public String post(FlowContext<?> shared, Void prepRes, String execRes) {
            shared.put(ANSWER, "answer-for:" + shared.get(QUERY));
            return execRes;
        }
    }

    @Test
    void onlyImportedKeysAreVisibleInsideSkill() throws Exception {
        Flow inner = new Flow(new AnswerNode());
        SkillFlow skill = new SkillFlow("answerSkill", inner)
                .importKey(QUERY)
                .exportKey(ANSWER);

        FlowContext<Object> parent = new FlowContext<>(null);
        parent.put(QUERY, "ping");
        parent.setAttribute("secret", "nope"); // not imported -> invisible
        skill._run(parent);

        assertEquals("answer-for:ping", parent.get(ANSWER));
    }

    @Test
    void actorScopesAreIntersected() {
        FlowContext<Object> parent = new FlowContext<>(null);
        parent.put(FlowContextKeys.ACTOR_SCOPES, List.of("read", "write"));

        SkillFlow skill = new SkillFlow("x", new Flow(new AnswerNode()))
                .setScopedActorScopes(List.of("read", "admin"));
        FlowContext<?> child = skill.prep(parent);

        assertEquals(List.of("read"), child.get(FlowContextKeys.ACTOR_SCOPES));
    }

    @Test
    void identityKeysArePropagatedByDefault() {
        FlowContext<Object> parent = new FlowContext<>(null);
        parent.put(FlowContextKeys.TENANT_ID, "acme");
        parent.put(FlowContextKeys.ACTOR_ID, "u1");
        parent.put(FlowContextKeys.CORRELATION_ID, "c1");

        SkillFlow skill = new SkillFlow("x", new Flow(new AnswerNode()));
        FlowContext<?> child = skill.prep(parent);

        assertEquals("acme", child.get(FlowContextKeys.TENANT_ID));
        assertEquals("u1", child.get(FlowContextKeys.ACTOR_ID));
        assertEquals("c1", child.get(FlowContextKeys.CORRELATION_ID));
    }

    @Test
    void nonExportedChildAttributesDoNotLeakUp() throws Exception {
        FlowContext<Object> parent = new FlowContext<>(null);
        parent.put(QUERY, "x");

        // Skill writes ANSWER but we only import QUERY and don't export anything.
        SkillFlow skill = new SkillFlow("x", new Flow(new AnswerNode())).importKey(QUERY);
        skill._run(parent);

        assertNull(parent.get(ANSWER));
    }
}
