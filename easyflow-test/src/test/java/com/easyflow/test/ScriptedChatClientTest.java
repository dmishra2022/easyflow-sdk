package com.easyflow.test;

import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.ChatOptions;
import reactor.core.publisher.Flux;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ScriptedChatClientTest {

    @Test
    void blockingCall_returnsScriptedResponseInOrder_andReplaysLast() {
        ScriptedChatClient scripted = ScriptedChatClient.builder()
                .respond("one")
                .respond("two")
                .build();
        ChatClient c = scripted.client();

        var r1 = c.prompt().messages(List.of(new UserMessage("a"))).call().chatResponse();
        var r2 = c.prompt().messages(List.of(new UserMessage("b"))).call().chatResponse();
        var r3 = c.prompt().messages(List.of(new UserMessage("c"))).call().chatResponse();

        assertAll(
                () -> assertEquals("one", r1.getResult().getOutput().getText()),
                () -> assertEquals("two", r2.getResult().getOutput().getText()),
                () -> assertEquals("two", r3.getResult().getOutput().getText()),
                () -> assertEquals(3, scripted.invocationCount())
        );
    }

    @Test
    void requestsAreRecorded_withMessagesAndOptions() {
        ScriptedChatClient scripted = ScriptedChatClient.builder()
                .respond("hi")
                .build();
        ChatClient c = scripted.client();
        ChatOptions options = ChatOptions.builder().temperature(0.0).build();

        c.prompt()
                .messages(List.of(new UserMessage("hello")))
                .options(options)
                .call()
                .chatResponse();

        var req = scripted.lastRequest();
        assertAll(
                () -> assertEquals(1, scripted.requests().size()),
                () -> assertEquals(1, req.messages().size()),
                () -> assertEquals("hello", req.messages().get(0).getText()),
                () -> assertSame(options, req.options()),
                () -> assertEquals(false, req.streaming())
        );
    }

    @Test
    void toolsAreRecorded_whenAttachedAsStringsAndCallbacks() {
        ScriptedChatClient scripted = ScriptedChatClient.builder()
                .respond("ok")
                .build();
        ChatClient c = scripted.client();

        c.prompt()
                .messages(List.of(new UserMessage("x")))
                .toolNames("searchBrand")
                .tools(new Object(), new Object())
                .call()
                .chatResponse();

        var req = scripted.lastRequest();
        assertEquals(List.of("searchBrand"), req.toolNames());
        assertEquals(2, req.toolCallbacks().size());
    }

    @Test
    void streaming_callReplaysScriptedChunks() {
        ScriptedChatClient scripted = ScriptedChatClient.builder()
                .respondStreaming("one ", "two ", "three")
                .build();
        ChatClient c = scripted.client();

        Flux<ChatResponse> flux = c.prompt().messages(List.of(new UserMessage("x")))
                .stream().chatResponse();
        List<ChatResponse> chunks = flux.collectList().block();

        assertAll(
                () -> assertNotNull(chunks),
                () -> assertEquals(3, chunks.size()),
                () -> assertEquals("one ", chunks.get(0).getResult().getOutput().getText()),
                () -> assertEquals("two ", chunks.get(1).getResult().getOutput().getText()),
                () -> assertEquals("three", chunks.get(2).getResult().getOutput().getText()),
                () -> assertEquals(1, scripted.streamingInvocationCount()),
                () -> assertTrue(scripted.lastRequest().streaming())
        );
    }

    @Test
    void toolCallResponseFactory_producesAssistantMessageWithCall() {
        ChatResponse r = ScriptedChatClient.toolCallResponse("echo", "{\"m\":1}");
        AssistantMessage out = r.getResult().getOutput();
        assertTrue(out.hasToolCalls());
        assertEquals("echo", out.getToolCalls().get(0).name());
        assertEquals("{\"m\":1}", out.getToolCalls().get(0).arguments());
    }

    @Test
    void clearRequests_resetsLog() {
        ScriptedChatClient scripted = ScriptedChatClient.builder()
                .respond("x")
                .build();
        ChatClient c = scripted.client();
        c.prompt().messages(List.of(new UserMessage("a"))).call().chatResponse();
        c.prompt().messages(List.of(new UserMessage("b"))).call().chatResponse();
        assertEquals(2, scripted.requests().size());
        scripted.clearRequests();
        assertEquals(0, scripted.requests().size());
    }

    @Test
    void fakeChatClient_delegates_to_scriptedChatClient() {
        ChatClient c = FakeChatClient.scripted(
                FakeChatClient.textResponse("hi"),
                FakeChatClient.toolCallResponse("echo", "{}"));
        c.prompt().messages(List.of(new UserMessage("a"))).call().chatResponse();
        assertEquals(1, FakeChatClient.invocations(c));
        assertNotNull(FakeChatClient.underlying(c));
        assertEquals(1, FakeChatClient.underlying(c).requests().size());
    }

    @Test
    void builderRejectsEmptyScript() {
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> ScriptedChatClient.builder().build());
    }

    @Test
    void messageListIsCopied_soMutatingCallerListDoesNotAffectRecord() {
        ScriptedChatClient scripted = ScriptedChatClient.builder().respond("ok").build();
        java.util.ArrayList<Message> msgs = new java.util.ArrayList<>();
        msgs.add(new UserMessage("a"));
        scripted.client().prompt().messages(msgs).call().chatResponse();
        msgs.clear();
        assertEquals(1, scripted.lastRequest().messages().size());
    }
}
