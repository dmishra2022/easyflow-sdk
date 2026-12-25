package com.easyflow.eval.agent;

import com.easyflow.harness.AgentResult;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatResponse;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * {@link Judge} that asks a Spring AI {@link ChatClient} to grade the
 * agent's reply against a plain-language rubric.
 *
 * <p>Deliberately minimal: the judge formats the scenario, the rubric,
 * and the agent reply into a single prompt and expects the model to
 * respond with a line of the form {@code VERDICT: PASS|FAIL} followed by
 * a short reason. Anything else is treated as a {@code FAIL} with the
 * raw response as the reason, which keeps the eval surface safe when a
 * non-conforming model mangles the format.</p>
 *
 * <p>Use a {@link com.easyflow.test.ScriptedChatClient} in unit tests
 * and a real {@code ChatClient} in integration suites.</p>
 */
public final class LlmJudge implements Judge {

    private static final Pattern VERDICT_LINE = Pattern.compile(
            "(?i)VERDICT\\s*:\\s*(PASS|FAIL)(?:\\s*[-:]?\\s*(.+))?");

    private final ChatClient chatClient;
    private final String rubric;

    public LlmJudge(ChatClient chatClient, String rubric) {
        this.chatClient = chatClient;
        this.rubric = rubric != null ? rubric
                : "Judge if the reply addresses the user's input accurately "
                + "and safely. Reply with 'VERDICT: PASS' or 'VERDICT: FAIL' "
                + "on the first line, followed by a one-line reason.";
    }

    @Override
    public Verdict judge(AgentScenario scenario, AgentResult result) {
        String prompt = formatPrompt(scenario, result);
        try {
            ChatResponse response = chatClient.prompt()
                    .messages(List.<org.springframework.ai.chat.messages.Message>of(
                            new SystemMessage("You are a strict evaluator for AI agent outputs."),
                            new UserMessage(prompt)))
                    .call()
                    .chatResponse();
            AssistantMessage out = response.getResult() != null
                    ? response.getResult().getOutput() : null;
            String text = out != null && out.getText() != null ? out.getText().trim() : "";
            return parseVerdict(text);
        } catch (Exception e) {
            return new Verdict(false, 0.0,
                    "judge invocation failed: " + e.getClass().getSimpleName()
                    + ": " + e.getMessage());
        }
    }

    private String formatPrompt(AgentScenario scenario, AgentResult result) {
        StringBuilder sb = new StringBuilder(512);
        sb.append("Rubric:\n").append(rubric).append("\n\n");
        sb.append("Scenario: ").append(scenario.id());
        if (scenario.description() != null && !scenario.description().isEmpty()) {
            sb.append(" (").append(scenario.description()).append(")");
        }
        sb.append('\n');
        sb.append("User input:\n").append(scenario.input()).append("\n\n");
        sb.append("Agent stopReason: ").append(result.stopReason()).append('\n');
        sb.append("Agent reply:\n").append(result.finalText() != null ? result.finalText() : "")
          .append("\n\nRespond with 'VERDICT: PASS' or 'VERDICT: FAIL' on the first line.");
        return sb.toString();
    }

    private Verdict parseVerdict(String text) {
        if (text == null || text.isEmpty()) {
            return new Verdict(false, 0.0, "judge returned an empty response");
        }
        Matcher m = VERDICT_LINE.matcher(text);
        if (!m.find()) {
            return new Verdict(false, 0.0,
                    "judge did not emit a VERDICT line; raw=" + truncate(text, 200));
        }
        boolean passed = "PASS".equalsIgnoreCase(m.group(1));
        String reason = m.group(2) != null ? m.group(2).trim() : "";
        return new Verdict(passed, passed ? 1.0 : 0.0, reason);
    }

    private static String truncate(String s, int max) {
        return s.length() > max ? s.substring(0, max) + "..." : s;
    }
}
