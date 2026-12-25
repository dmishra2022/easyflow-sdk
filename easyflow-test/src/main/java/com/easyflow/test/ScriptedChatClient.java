package com.easyflow.test;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.ChatOptions;
import reactor.core.publisher.Flux;

import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Deterministic, Mockito-free {@link ChatClient} fake that replays a
 * scripted queue of {@link ChatResponse}s for both blocking and
 * streaming calls, records every incoming request for inspection, and
 * supports the fluent {@code .messages(...)}, {@code .options(...)} and
 * {@code .tools(...)} shape used by the harness.
 *
 * <p>Built with {@link Proxy} so the test module and the reference
 * deployment can both ship a scripted client without pulling Mockito
 * onto the main classpath. The {@link FakeChatClient} convenience in
 * this module delegates here under the hood.</p>
 *
 * <h3>Usage</h3>
 * <pre>
 *   ScriptedChatClient scripted = ScriptedChatClient.builder()
 *       .respond("hello")
 *       .respondWithToolCall("echo", "{\"m\":1}")
 *       .respondStreaming("one ", "two ", "three")
 *       .build();
 *   AgentHarness harness = AgentHarness.builder(scripted.client()) ...
 *   AgentResult result = harness.run("hi");
 *   assertEquals(3, scripted.requests().size());
 * </pre>
 *
 * <p>When the scripted queue drains, the last response is replayed so a
 * caller that runs one extra turn still gets a sensible terminal answer
 * instead of a crash.</p>
 */
public final class ScriptedChatClient {

    private final ChatClient client;
    private final List<RecordedRequest> requests;
    private final AtomicInteger invocationCount;
    private final AtomicInteger streamingInvocationCount;

    private ScriptedChatClient(ChatClient client,
                               List<RecordedRequest> requests,
                               AtomicInteger invocationCount,
                               AtomicInteger streamingInvocationCount) {
        this.client = client;
        this.requests = requests;
        this.invocationCount = invocationCount;
        this.streamingInvocationCount = streamingInvocationCount;
    }

    /** The bare {@link ChatClient} to pass to an {@code AgentHarness}. */
    public ChatClient client() { return client; }

    /** Every request the scripted client has received, in order. */
    public List<RecordedRequest> requests() {
        return Collections.unmodifiableList(requests);
    }

    /** Number of blocking {@code .call().chatResponse()} invocations. */
    public int invocationCount() { return invocationCount.get(); }

    /** Number of streaming {@code .stream().chatResponse()} invocations. */
    public int streamingInvocationCount() { return streamingInvocationCount.get(); }

    public RecordedRequest lastRequest() {
        return requests.isEmpty() ? null : requests.get(requests.size() - 1);
    }

    /** Clear the recorded request log. */
    public void clearRequests() { requests.clear(); }

    /* =====================================================================
     * Builder
     * ===================================================================== */

    public static Builder builder() { return new Builder(); }

    public static final class Builder {
        private final List<ScriptEntry> script = new ArrayList<>();

        public Builder respond(String text) {
            script.add(ScriptEntry.blocking(responseText(text)));
            return this;
        }

        public Builder respondWithToolCall(String toolName, String argumentsJson) {
            script.add(ScriptEntry.blocking(toolCallResponse(toolName, argumentsJson)));
            return this;
        }

        public Builder respond(ChatResponse canned) {
            script.add(ScriptEntry.blocking(canned));
            return this;
        }

        /**
         * Script a streaming response. The chunks are emitted in order
         * as a {@link Flux} of {@link ChatResponse}s, each carrying one
         * assistant message with the chunk's text, matching how Spring
         * AI delivers incremental deltas.
         */
        public Builder respondStreaming(String... chunks) {
            if (chunks == null || chunks.length == 0) {
                throw new IllegalArgumentException("at least one chunk is required");
            }
            List<ChatResponse> cs = new ArrayList<>(chunks.length);
            for (String c : chunks) cs.add(responseText(c));
            script.add(ScriptEntry.streaming(cs));
            return this;
        }

        /** Script a streaming response from pre-built chunk responses. */
        public Builder respondStreaming(List<ChatResponse> chunks) {
            if (chunks == null || chunks.isEmpty()) {
                throw new IllegalArgumentException("at least one chunk is required");
            }
            script.add(ScriptEntry.streaming(new ArrayList<>(chunks)));
            return this;
        }

        public ScriptedChatClient build() {
            if (script.isEmpty()) {
                throw new IllegalArgumentException(
                        "ScriptedChatClient needs at least one scripted response");
            }
            return assemble(script);
        }
    }

    /* =====================================================================
     * Public convenience aliases (match the legacy static factory API)
     * ===================================================================== */

    public static ScriptedChatClient of(ChatResponse... responses) {
        Builder b = builder();
        for (ChatResponse r : responses) b.respond(r);
        return b.build();
    }

    /** Scripted response: pure assistant text. */
    public static ChatResponse responseText(String text) {
        return new ChatResponse(List.of(new Generation(new AssistantMessage(text))));
    }

    /** Scripted response: assistant asks for a single tool call. */
    public static ChatResponse toolCallResponse(String toolName, String argumentsJson) {
        AssistantMessage.ToolCall tc = new AssistantMessage.ToolCall(
                "call-" + System.nanoTime(), "function", toolName, argumentsJson);
        AssistantMessage msg = new AssistantMessage("", Map.of(), List.of(tc));
        return new ChatResponse(List.of(new Generation(msg)));
    }

    /* =====================================================================
     * Internal: assemble the proxy chain
     * ===================================================================== */

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static ScriptedChatClient assemble(List<ScriptEntry> script) {
        Deque<ScriptEntry> queue = new ArrayDeque<>(script);
        ScriptEntry last = script.get(script.size() - 1);
        List<RecordedRequest> log = Collections.synchronizedList(new ArrayList<>());
        AtomicInteger invocations = new AtomicInteger();
        AtomicInteger streams = new AtomicInteger();

        ChatClient proxied = (ChatClient) Proxy.newProxyInstance(
                ChatClient.class.getClassLoader(),
                new Class<?>[]{ChatClient.class},
                (proxy, method, args) -> {
                    if ("prompt".equals(method.getName()) && method.getParameterCount() == 0) {
                        return newRequestSpec(new ScriptedState(), queue, last,
                                invocations, streams, log);
                    }
                    return defaultReturn(method);
                });

        return new ScriptedChatClient(proxied, log, invocations, streams);
    }

    private static Object newRequestSpec(ScriptedState state,
                                         Deque<ScriptEntry> queue,
                                         ScriptEntry last,
                                         AtomicInteger invocations,
                                         AtomicInteger streams,
                                         List<RecordedRequest> log) {
        Object[] specHolder = new Object[1];
        var handler = new java.lang.reflect.InvocationHandler() {
            @Override
            public Object invoke(Object proxy, Method method, Object[] args) {
                String name = method.getName();
                return switch (name) {
                    case "messages" -> {
                        if (args != null && args.length > 0 && args[0] instanceof List<?> ms) {
                            state.messages.clear();
                            for (Object m : ms) if (m instanceof Message mm) state.messages.add(mm);
                        }
                        yield specHolder[0];
                    }
                    case "options" -> {
                        if (args != null && args.length > 0 && args[0] instanceof ChatOptions co) {
                            state.options = co;
                        }
                        yield specHolder[0];
                    }
                    case "toolNames" -> {
                        if (args != null && args.length > 0 && args[0] instanceof String[] names) {
                            state.toolNames.addAll(Arrays.asList(names));
                        }
                        yield specHolder[0];
                    }
                    case "tools" -> {
                        if (args != null && args.length > 0) {
                            Object arg = args[0];
                            if (arg instanceof String[] names) {
                                state.toolNames.addAll(Arrays.asList(names));
                            } else if (arg instanceof String single) {
                                state.toolNames.add(single);
                            } else if (arg instanceof Object[] callbacks) {
                                state.toolCallbacks.addAll(Arrays.asList(callbacks));
                            } else if (arg instanceof List<?> list) {
                                state.toolCallbacks.addAll(list);
                            } else if (arg != null) {
                                state.toolCallbacks.add(arg);
                            }
                        }
                        yield specHolder[0];
                    }
                    case "call" -> newCallSpec(state, queue, last, invocations, log);
                    case "stream" -> newStreamSpec(state, queue, last, streams, log);
                    default -> {
                        Class<?> ret = method.getReturnType();
                        if (ret.isAssignableFrom(ChatClient.ChatClientRequestSpec.class)) {
                            yield specHolder[0];
                        }
                        yield defaultReturn(method);
                    }
                };
            }
        };
        specHolder[0] = Proxy.newProxyInstance(
                ChatClient.ChatClientRequestSpec.class.getClassLoader(),
                new Class<?>[]{ChatClient.ChatClientRequestSpec.class},
                handler);
        return specHolder[0];
    }

    /** Mutable per-request state carried through the fluent chain. */
    private static final class ScriptedState {
        final List<Message> messages = new ArrayList<>();
        ChatOptions options;
        final List<Object> toolCallbacks = new ArrayList<>();
        final List<String> toolNames = new ArrayList<>();
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static Object newCallSpec(ScriptedState state,
                                      Deque<ScriptEntry> queue,
                                      ScriptEntry last,
                                      AtomicInteger invocations,
                                      List<RecordedRequest> log) {
        return Proxy.newProxyInstance(
                ChatClient.CallResponseSpec.class.getClassLoader(),
                new Class<?>[]{ChatClient.CallResponseSpec.class},
                (proxy, method, args) -> {
                    if ("chatResponse".equals(method.getName())
                            && method.getParameterCount() == 0) {
                        invocations.incrementAndGet();
                        ScriptEntry entry = queue.isEmpty() ? last : queue.poll();
                        ChatResponse resp = entry.firstBlocking();
                        log.add(snapshot(state, false, resp));
                        return resp;
                    }
                    return defaultReturn(method);
                });
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static Object newStreamSpec(ScriptedState state,
                                        Deque<ScriptEntry> queue,
                                        ScriptEntry last,
                                        AtomicInteger streams,
                                        List<RecordedRequest> log) {
        return Proxy.newProxyInstance(
                ChatClient.StreamResponseSpec.class.getClassLoader(),
                new Class<?>[]{ChatClient.StreamResponseSpec.class},
                (proxy, method, args) -> {
                    if ("chatResponse".equals(method.getName())
                            && method.getParameterCount() == 0) {
                        streams.incrementAndGet();
                        ScriptEntry entry = queue.isEmpty() ? last : queue.poll();
                        List<ChatResponse> chunks = entry.streamingChunks();
                        log.add(snapshot(state, true, chunks.get(chunks.size() - 1)));
                        return Flux.fromIterable(chunks);
                    }
                    if ("content".equals(method.getName())
                            && method.getParameterCount() == 0) {
                        streams.incrementAndGet();
                        ScriptEntry entry = queue.isEmpty() ? last : queue.poll();
                        List<ChatResponse> chunks = entry.streamingChunks();
                        log.add(snapshot(state, true, chunks.get(chunks.size() - 1)));
                        List<String> texts = new ArrayList<>(chunks.size());
                        for (ChatResponse r : chunks) {
                            texts.add(r.getResult() != null
                                    && r.getResult().getOutput() != null
                                    ? r.getResult().getOutput().getText() : "");
                        }
                        return Flux.fromIterable(texts);
                    }
                    return defaultReturn(method);
                });
    }

    private static RecordedRequest snapshot(ScriptedState state, boolean streaming, ChatResponse response) {
        return new RecordedRequest(
                List.copyOf(state.messages),
                state.options,
                List.copyOf(state.toolNames),
                List.copyOf(state.toolCallbacks),
                streaming,
                response);
    }

    private static Object defaultReturn(Method method) {
        Class<?> ret = method.getReturnType();
        if (ret == void.class || ret == Void.class) return null;
        if (ret == boolean.class) return Boolean.FALSE;
        if (ret.isPrimitive()) return 0;
        return null;
    }

    /* =====================================================================
     * Data types
     * ===================================================================== */

    /** One scripted turn — blocking or streaming. */
    private record ScriptEntry(List<ChatResponse> blocking, List<ChatResponse> streaming) {

        static ScriptEntry blocking(ChatResponse one)        { return new ScriptEntry(List.of(one), null); }
        static ScriptEntry streaming(List<ChatResponse> cs)  { return new ScriptEntry(null, List.copyOf(cs)); }

        ChatResponse firstBlocking() {
            if (blocking != null) return blocking.get(0);
            return streaming.get(streaming.size() - 1); // fallback: last chunk as a whole response
        }

        List<ChatResponse> streamingChunks() {
            return streaming != null ? streaming : blocking;
        }
    }

    /**
     * Snapshot of one invocation of the scripted client. Lets assertions
     * inspect what the agent actually asked the model.
     *
     * @param messages    the message list on the request spec at call time
     * @param options     the ChatOptions set via {@code .options(...)}, if any
     * @param toolNames   tools referenced by name via {@code .tools(String...)}
     * @param toolCallbacks tool callbacks attached via {@code .tools(Object...)}
     * @param streaming   {@code true} for {@code .stream()...} calls
     * @param response    the scripted response returned
     */
    public record RecordedRequest(
            List<Message> messages,
            ChatOptions options,
            List<String> toolNames,
            List<Object> toolCallbacks,
            boolean streaming,
            ChatResponse response) {}

}
