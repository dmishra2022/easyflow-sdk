package com.easyflow.harness.runtime;

import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.MessageType;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.chat.messages.UserMessage;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Reversible conversion between a Spring AI {@link Message} list and a
 * pure-data {@link Entry} list.
 *
 * <p>Used by {@link HarnessRuntime} to persist the mid-run transcript at
 * an approval pause point. The codec is deliberately conservative: it
 * preserves text, role and (for assistants) tool-call shape but leaves
 * media, metadata and provider-specific payloads behind. That is
 * sufficient for resuming a paused run by replaying the messages back
 * onto a fresh {@link com.easyflow.agent.AgentContext}.</p>
 */
public final class TranscriptCodec {

    private TranscriptCodec() {}

    /** Stable, serialisable shape for one message in the transcript. */
    public record Entry(String role,
                        String text,
                        List<ToolCall> toolCalls,
                        List<ToolResponse> toolResponses) {

        public Entry {
            role = role != null ? role : "user";
            toolCalls = toolCalls != null ? List.copyOf(toolCalls) : List.of();
            toolResponses = toolResponses != null ? List.copyOf(toolResponses) : List.of();
        }
    }

    public record ToolCall(String id, String name, String arguments) {}
    public record ToolResponse(String id, String name, String responseData) {}

    public static List<Entry> encode(List<Message> messages) {
        if (messages == null) return List.of();
        List<Entry> out = new ArrayList<>(messages.size());
        for (Message m : messages) {
            out.add(encodeOne(m));
        }
        return out;
    }

    public static List<Message> decode(List<Entry> entries) {
        if (entries == null) return new ArrayList<>();
        List<Message> out = new ArrayList<>(entries.size());
        for (Entry e : entries) {
            out.add(decodeOne(e));
        }
        return out;
    }

    private static Entry encodeOne(Message m) {
        if (m instanceof AssistantMessage am) {
            List<ToolCall> tcs = new ArrayList<>();
            if (am.hasToolCalls()) {
                for (var tc : am.getToolCalls()) {
                    tcs.add(new ToolCall(tc.id(), tc.name(), tc.arguments()));
                }
            }
            return new Entry("assistant", nullToEmpty(am.getText()), tcs, List.of());
        }
        if (m instanceof ToolResponseMessage trm) {
            List<ToolResponse> trs = new ArrayList<>();
            for (var r : trm.getResponses()) {
                trs.add(new ToolResponse(r.id(), r.name(), r.responseData()));
            }
            return new Entry("tool", "", List.of(), trs);
        }
        if (m instanceof SystemMessage sm) {
            return new Entry("system", nullToEmpty(sm.getText()), List.of(), List.of());
        }
        if (m instanceof UserMessage um) {
            return new Entry("user", nullToEmpty(um.getText()), List.of(), List.of());
        }
        // Fallback for unknown shapes — stringify via getText() so we at
        // least round-trip free-form content.
        String role = m.getMessageType() == MessageType.SYSTEM ? "system"
                : m.getMessageType() == MessageType.ASSISTANT ? "assistant"
                : m.getMessageType() == MessageType.TOOL ? "tool"
                : "user";
        return new Entry(role, nullToEmpty(m.getText()), List.of(), List.of());
    }

    private static Message decodeOne(Entry e) {
        return switch (Objects.requireNonNullElse(e.role(), "user")) {
            case "system" -> new SystemMessage(e.text());
            case "assistant" -> buildAssistant(e);
            case "tool" -> buildToolResponse(e);
            default -> new UserMessage(e.text());
        };
    }

    private static Message buildAssistant(Entry e) {
        List<AssistantMessage.ToolCall> tcs = new ArrayList<>(e.toolCalls().size());
        for (ToolCall tc : e.toolCalls()) {
            tcs.add(new AssistantMessage.ToolCall(tc.id(), "function", tc.name(), tc.arguments()));
        }
        return new AssistantMessage(e.text(), java.util.Map.of(), tcs);
    }

    private static Message buildToolResponse(Entry e) {
        List<ToolResponseMessage.ToolResponse> rs = new ArrayList<>(e.toolResponses().size());
        for (ToolResponse r : e.toolResponses()) {
            rs.add(new ToolResponseMessage.ToolResponse(r.id(), r.name(), r.responseData()));
        }
        return new ToolResponseMessage(rs);
    }

    private static String nullToEmpty(String s) { return s != null ? s : ""; }
}
