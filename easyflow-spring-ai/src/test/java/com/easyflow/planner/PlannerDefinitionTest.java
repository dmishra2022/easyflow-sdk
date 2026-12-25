package com.easyflow.planner;

import com.easyflow.serialization.EdgeDefinition;
import com.easyflow.serialization.FlowDefinition;
import com.easyflow.serialization.NodeDefinition;
import org.junit.jupiter.api.Test;
import org.mockito.Answers;
import org.springframework.ai.chat.client.ChatClient;
import reactor.core.publisher.Flux;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class PlannerDefinitionTest {

    private static PlannerOptions typeMapping(List<String> explanation) {
        return PlannerOptions.builder()
                .mapType("AgentNode", "AgentHarness")
                .mapType("ToolExecutorNode", "ToolExecutor")
                .mapType("ApprovalGateNode", "ApprovalGate")
                .explanationListener(explanation::add)
                .build();
    }

    @Test
    void templatePlanBecomesSerialisableDefinitionWithMappedTypes() {
        List<String> explanation = new ArrayList<>();
        PlannedDefinition planned = new Planner(null)
                .planDefinition("Research EV charging in Europe", typeMapping(explanation));

        FlowDefinition def = planned.definition();
        assertEquals(5, def.getNodes().size());
        assertEquals(4, def.getEdges().size());
        assertEquals("AgentHarness", def.getNodes().get(0).getType());
        assertEquals("ToolExecutor", def.getNodes().get(1).getType());
        assertEquals("web_search", def.getNodes().get(1).getConfig().get("tool"));
        assertEquals("plan_objectives", def.getMetadata().get("startNodeId"));
        assertEquals("planner-template", def.getMetadata().get("generatedBy"));
        assertFalse(planned.explanation().isBlank());
        assertEquals(List.of(planned.explanation()), explanation);
    }

    @Test
    void strictModeRaisesInsteadOfReturningTheTemplate() {
        PlannerOptions strict = PlannerOptions.builder().strict(true).build();
        PlanningException noModel = assertThrows(PlanningException.class,
                () -> new Planner(null).planDefinition("anything", strict));
        assertTrue(noModel.getMessage().contains("No model"), noModel.getMessage());
        assertThrows(PlanningException.class, () -> new Planner(null).refineDefinition(new FlowDefinition(), "add an approval", strict));

        ChatClient chatty = ChatClient.create(prompt -> new org.springframework.ai.chat.model.ChatResponse(List.of(
                new org.springframework.ai.chat.model.Generation(new org.springframework.ai.chat.messages.AssistantMessage("Sure, sounds good."))))) ;
        PlanningException noSteps = assertThrows(PlanningException.class, () -> new Planner(chatty).planDefinition("anything", strict));
        assertTrue(noSteps.getMessage().contains("no steps"), noSteps.getMessage());

        ChatClient failing = ChatClient.create(prompt -> { throw new IllegalStateException("quota exceeded for key sk-ant-api03-SECRETVALUE"); });
        PlanningException failed = assertThrows(PlanningException.class, () -> new Planner(failing).planDefinition("anything", strict));
        assertTrue(failed.getMessage().contains("quota exceeded"), failed.getMessage());
        assertFalse(failed.getMessage().contains("SECRETVALUE"), failed.getMessage());
    }

    @Test
    @SuppressWarnings("unchecked")
    void layoutPlacesSequentialStepsInIncreasingColumns() {
        PlannedDefinition planned = new Planner(null).planDefinition("anything", PlannerOptions.defaults());
        Map<String, Map<String, Integer>> nodes =
                (Map<String, Map<String, Integer>>) planned.layout().get("nodes");
        assertEquals(0, nodes.get("plan_objectives").get("x"));
        assertEquals(PlanLayout.COLUMN_WIDTH, nodes.get("web_search").get("x"));
        assertEquals(4 * PlanLayout.COLUMN_WIDTH, nodes.get("write_report").get("x"));
    }

    @Test
    void streamedModelOutputForwardsExplanationLinesOnly() {
        ChatClient client = mock(ChatClient.class, Answers.RETURNS_DEEP_STUBS);
        when(client.prompt().messages(anyList()).stream().content()).thenReturn(Flux.just(
                "I will triage the ticket first.\nThen ",
                "escalate when urgent.\nSTEP 1: triage | AgentNode | Classify the ticket\n",
                "STEP 2: escalate | ApprovalGateNode | Human check\n",
                "EDGE 1: triage -> escalate | default\n"));

        List<String> explanation = new ArrayList<>();
        PlannedDefinition planned = new Planner(client)
                .planDefinition("triage tickets", typeMapping(explanation));

        assertEquals(List.of("I will triage the ticket first.\n", "Then escalate when urgent.\n"), explanation);
        assertEquals("planner", planned.definition().getMetadata().get("generatedBy"));
        assertEquals(List.of("AgentHarness", "ApprovalGate"),
                planned.definition().getNodes().stream().map(NodeDefinition::getType).toList());
        assertEquals("I will triage the ticket first.\nThen escalate when urgent.", planned.explanation());
    }

    @Test
    void modelOutputWithoutStepsFallsBackToTemplate() {
        ChatClient client = mock(ChatClient.class, Answers.RETURNS_DEEP_STUBS);
        when(client.prompt().messages(anyList()).stream().content()).thenReturn(Flux.just("I cannot help."));
        PlannedDefinition planned = new Planner(client).planDefinition("x", PlannerOptions.defaults());
        assertEquals("planner-template", planned.definition().getMetadata().get("generatedBy"));
        assertEquals(5, planned.definition().getNodes().size());
    }

    @Test
    void edgesWithUnknownEndpointsAreDropped() {
        ChatClient client = mock(ChatClient.class, Answers.RETURNS_DEEP_STUBS);
        when(client.prompt().messages(anyList()).stream().content()).thenReturn(Flux.just(
                "STEP 1: a | AgentNode | first\nEDGE 1: a -> ghost | default\n"));
        PlannedDefinition planned = new Planner(client).planDefinition("x", PlannerOptions.defaults());
        assertTrue(planned.definition().getEdges().isEmpty());
    }

    @Test
    void deterministicRefineInsertsApprovalGateBeforeNamedStep() {
        FlowDefinition current = new FlowDefinition();
        current.setId("f1");
        NodeDefinition draft = new NodeDefinition("draft", "Draft reply", "AgentHarness");
        draft.getConfig().put("systemPrompt", "user-edited prompt");
        current.addNode(draft);
        current.addNode(new NodeDefinition("send_email", "Send email", "EmailNotify"));
        current.addEdge(new EdgeDefinition("draft", "send_email", "completed"));

        List<String> explanation = new ArrayList<>();
        PlannedDefinition refined = new Planner(null).refineDefinition(
                current, "add an approval before send email", typeMapping(explanation));

        FlowDefinition def = refined.definition();
        assertEquals(List.of("draft", "approve_send_email", "send_email"),
                def.getNodes().stream().map(NodeDefinition::getId).toList());
        assertEquals("ApprovalGate", def.getNodes().get(1).getType());
        assertEquals("approve_send_email", def.getEdges().get(0).getTo());
        assertEquals("completed", def.getEdges().get(0).getAction());
        assertEquals("approved", def.getEdges().get(1).getAction());
        assertEquals("user-edited prompt", def.getNodes().get(0).getConfig().get("systemPrompt"));
        assertEquals(List.of("Inserted an approval gate before Send email."), explanation);
        assertEquals("send_email", current.getEdges().get(0).getTo(), "input must not be mutated");
    }

    @Test
    void modelRefinePreservesConfigOfSurvivingNodes() {
        FlowDefinition current = new FlowDefinition();
        current.setId("f1");
        current.setName("Support");
        NodeDefinition triage = new NodeDefinition("triage", "Triage", "AgentHarness");
        triage.getConfig().put("systemPrompt", "keep me");
        current.addNode(triage);

        ChatClient client = mock(ChatClient.class, Answers.RETURNS_DEEP_STUBS);
        when(client.prompt().messages(anyList()).stream().content()).thenReturn(Flux.just(
                "Added a reply step.\n",
                "STEP 1: triage | AgentNode | Classify\nSTEP 2: reply | AgentNode | Write reply\n",
                "EDGE 1: triage -> reply | completed\n"));

        PlannedDefinition refined = new Planner(client).refineDefinition(
                current, "add a reply step", typeMapping(new ArrayList<>()));
        assertEquals("keep me", refined.definition().getNodes().get(0).getConfig().get("systemPrompt"));
        assertEquals("Write reply", refined.definition().getNodes().get(1).getConfig().get("description"));
        assertEquals("Support", refined.definition().getName());
        assertEquals("Added a reply step.", refined.explanation());
    }

    private static ChatClient answering(String answer, List<String> prompts) {
        return ChatClient.create(prompt -> {
            prompts.add(prompt.getContents());
            return new org.springframework.ai.chat.model.ChatResponse(List.of(
                    new org.springframework.ai.chat.model.Generation(new org.springframework.ai.chat.messages.AssistantMessage(answer))));
        });
    }

    private static FlowDefinition supportFlow() {
        FlowDefinition current = new FlowDefinition();
        current.setId("f1");
        current.setName("Support");
        current.getMetadata().put("startNodeId", "triage");
        NodeDefinition triage = new NodeDefinition("triage", "Triage", "AgentHarness");
        triage.getConfig().put("systemPrompt", "keep me");
        current.addNode(triage);
        current.addNode(new NodeDefinition("notify", "Notify", "EmailNotify"));
        current.addEdge(new EdgeDefinition("triage", "notify", "completed"));
        return current;
    }

    @Test
    void conversationQuestionsGetAnAnswerAndNoProposal() {
        List<String> prompts = new ArrayList<>();
        Planner.Reply reply = new Planner(answering("Triage classifies the ticket, then Notify emails the team.", prompts))
                .converse(supportFlow(), List.of(new Planner.Turn("user", "Hi"), new Planner.Turn("assistant", "Hello! What should we build?")),
                        "What does this flow do?", "Step settings:\n- triage: systemPrompt=\"keep me\"", typeMapping(new ArrayList<>()));

        assertEquals("Triage classifies the ticket, then Notify emails the team.", reply.text());
        assertEquals(null, reply.proposal());
        String prompt = prompts.get(0);
        assertTrue(prompt.contains("Person: Hi\nAssistant: Hello! What should we build?\n"), prompt);
        assertTrue(prompt.contains("Person: What does this flow do?"), prompt);
        assertTrue(prompt.contains("STEP 1: triage | AgentNode | Triage"), prompt);
        assertTrue(prompt.contains("systemPrompt=\"keep me\""), prompt);
    }

    @Test
    void conversationChangesStepsAndSettingsTogether() {
        String answer = """
                I added an approval before the email and set the address.
                STEP 1: triage | AgentNode | Classify
                STEP 2: approve | ApprovalGateNode | Check first
                STEP 3: notify | EmailNotify | Notify
                EDGE 1: triage -> approve | completed
                EDGE 2: approve -> notify | approved
                SET notify.to = "team@example.com"
                SET approve.timeoutMinutes = 60
                SET ghost.url = "https://x.test"
                """;
        Planner.Reply reply = new Planner(answering(answer, new ArrayList<>()))
                .converse(supportFlow(), List.of(), "Approve before emailing team@example.com", null, typeMapping(new ArrayList<>()));

        FlowDefinition def = reply.proposal().definition();
        assertEquals("I added an approval before the email and set the address.", reply.text());
        assertEquals(List.of("triage", "approve", "notify"), def.getNodes().stream().map(NodeDefinition::getId).toList());
        assertEquals("keep me", def.getNodes().get(0).getConfig().get("systemPrompt"), "surviving steps keep their settings");
        assertEquals("team@example.com", def.getNodes().get(2).getConfig().get("to"));
        assertEquals(60, def.getNodes().get(1).getConfig().get("timeoutMinutes"));
        assertEquals("Support", def.getName());
        assertEquals("triage", def.getMetadata().get("startNodeId"));
        assertEquals(List.of("There is no step ghost to set url on."), reply.notes());
    }

    @Test
    void conversationCanChangeOnlySettings() {
        FlowDefinition current = supportFlow();
        Planner.Reply reply = new Planner(answering("Filled in the missing address.\nSET notify.to = team@example.com", new ArrayList<>()))
                .converse(current, null, "Fix the problems", null, typeMapping(new ArrayList<>()));

        FlowDefinition def = reply.proposal().definition();
        assertEquals(2, def.getNodes().size());
        assertEquals(1, def.getEdges().size());
        assertEquals("team@example.com", def.getNodes().get(1).getConfig().get("to"), "text that isn't JSON is kept as text");
        assertFalse(current.getNodes().get(1).getConfig().containsKey("to"), "input must not be mutated");
        assertThrows(PlanningException.class, () -> new Planner(null).converse(current, null, "x", null, null));
    }

    @Test
    void refineWithoutModelAndUnknownInstructionLeavesFlowUnchanged() {
        FlowDefinition current = new FlowDefinition();
        current.addNode(new NodeDefinition("a", "A", "AgentHarness"));
        PlannedDefinition refined = new Planner(null).refineDefinition(current, "make it faster", null);
        assertEquals(1, refined.definition().getNodes().size());
        assertTrue(refined.explanation().contains("unchanged"));
    }

    @Test
    void providerRefusalsAreReportedInTheirOwnWords() {
        String openai = "429 - {\n    \"error\": {\n        \"message\": \"You have no credits remaining.\",\n        \"code\": \"credit_balance_exhausted\"\n    }\n}\n";
        assertEquals("You have no credits remaining. (HTTP 429)", Planner.rootMessage(new RuntimeException(openai)));
        String anthropic = "400 - {\"type\":\"error\",\"error\":{\"type\":\"invalid_request_error\",\"message\":\"Your credit balance is too low.\"}}";
        assertEquals("Your credit balance is too low. (HTTP 400)", Planner.rootMessage(new IllegalStateException("wrapped", new RuntimeException(anthropic))));
        assertEquals("500 - not json", Planner.rootMessage(new RuntimeException("500 - not json")));
        assertEquals("Invalid key [redacted] (HTTP 401)", Planner.rootMessage(new RuntimeException("401 - {\"error\":{\"message\":\"Invalid key sk-abcdef123456\"}}")));
    }
}
