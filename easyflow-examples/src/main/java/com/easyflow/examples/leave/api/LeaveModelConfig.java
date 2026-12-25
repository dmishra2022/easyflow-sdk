package com.easyflow.examples.leave.api;

import com.easyflow.eval.agent.Judge;
import com.easyflow.eval.agent.LlmJudge;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.anthropic.AnthropicChatModel;
import org.springframework.ai.anthropic.AnthropicChatOptions;
import org.springframework.ai.anthropic.api.AnthropicApi;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.ai.openai.api.OpenAiApi;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Builds the chat model that drives the leave agent and grades the evals,
 * from {@code OPENAI_API_KEY} or {@code ANTHROPIC_API_KEY}. Startup fails
 * when neither is set: the API has no offline mode.
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(LeaveModelConfig.ModelProperties.class)
@ConditionalOnProperty(name = "leave.model.enabled", havingValue = "true", matchIfMissing = true)
public class LeaveModelConfig {

    private static final Logger log = LoggerFactory.getLogger(LeaveModelConfig.class);
    private static final int ANTHROPIC_MAX_TOKENS = 2048;

    @ConfigurationProperties("leave.model")
    public record ModelProperties(String provider, String name, String openaiApiKey, String anthropicApiKey) {}

    @Bean
    ChatModel leaveChatModel(ModelProperties p) {
        String provider = resolveProvider(p);
        return switch (provider) {
            case "openai" -> {
                String model = blank(p.name()) ? "gpt-4o-mini" : p.name();
                log.info("Leave agent uses OpenAI model {}", model);
                yield OpenAiChatModel.builder()
                        .openAiApi(OpenAiApi.builder().apiKey(p.openaiApiKey()).build())
                        .defaultOptions(OpenAiChatOptions.builder().model(model).temperature(0.0).build())
                        .build();
            }
            case "anthropic" -> {
                String model = blank(p.name()) ? "claude-3-5-haiku-latest" : p.name();
                log.info("Leave agent uses Anthropic model {}", model);
                yield AnthropicChatModel.builder()
                        .anthropicApi(AnthropicApi.builder().apiKey(p.anthropicApiKey()).build())
                        .defaultOptions(AnthropicChatOptions.builder().model(model)
                                .maxTokens(ANTHROPIC_MAX_TOKENS).temperature(0.0).build())
                        .build();
            }
            default -> throw new IllegalStateException(
                    "leave.model.provider must be openai or anthropic, not '" + provider + "'");
        };
    }

    /** The model client is stateless, so every request shares one. */
    @Bean
    LeaveChatClientFactory leaveChatClientFactory(ChatModel leaveChatModel) {
        ChatClient client = ChatClient.create(leaveChatModel);
        return request -> client;
    }

    @Bean
    Judge leaveJudge(ChatModel leaveChatModel) {
        return new DraftCaseJudge(new LlmJudge(ChatClient.create(leaveChatModel), DraftCaseJudge.RUBRIC));
    }

    private static String resolveProvider(ModelProperties p) {
        if (!blank(p.provider())) {
            String provider = p.provider().trim().toLowerCase();
            String key = "anthropic".equals(provider) ? p.anthropicApiKey() : p.openaiApiKey();
            if (blank(key)) {
                throw new IllegalStateException("LEAVE_MODEL_PROVIDER is " + provider + " but "
                        + ("anthropic".equals(provider) ? "ANTHROPIC_API_KEY" : "OPENAI_API_KEY") + " is not set");
            }
            return provider;
        }
        if (!blank(p.openaiApiKey())) return "openai";
        if (!blank(p.anthropicApiKey())) return "anthropic";
        throw new IllegalStateException(
                "The leave API needs a model: set OPENAI_API_KEY or ANTHROPIC_API_KEY before starting it");
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }
}
