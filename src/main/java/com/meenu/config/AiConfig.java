package com.meenu.config;

import com.meenu.agent.FormatMessageAgent;
import com.meenu.agent.GetProductsQueryParameterAgent;
import com.meenu.agent.NotifyIntentAgent;
import com.meenu.agent.RoutingAgent;
import dev.langchain4j.model.anthropic.AnthropicChatModel;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.openai.OpenAiChatModel;
import dev.langchain4j.service.AiServices;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.util.StringUtils;

import java.time.Duration;
import java.util.Locale;

@Slf4j
@Configuration
public class AiConfig {

    /**
     * Builds a chat model for OpenAI-compatible providers or Anthropic.
     * <p>
     * Set {@code meenu.ai.provider=anthropic} (or export {@code ANTHROPIC_API_KEY}) to use Claude.
     * Cursor API keys are not supported.
     */
    @Bean
    public ChatModel chatModel(
            @Value("${meenu.ai.provider:auto}") String provider,
            @Value("${meenu.ai.api-key:}") String apiKey,
            @Value("${meenu.ai.base-url:}") String baseUrl,
            @Value("${meenu.ai.model-name:}") String modelName,
            @Value("${meenu.ai.temperature:0.1}") double temperature,
            @Value("${meenu.ai.timeout-seconds:60}") long timeoutSeconds) {

        String resolvedProvider = resolveProvider(provider, apiKey);
        String resolvedKey = resolveApiKey(resolvedProvider, apiKey);

        if (!StringUtils.hasText(resolvedKey)) {
            log.warn(
                    "No LLM API key configured for provider '{}'. "
                            + "Set ANTHROPIC_API_KEY / MEENU_AI_API_KEY (anthropic) "
                            + "or OPENAI_API_KEY / MEENU_AI_API_KEY (openai).",
                    resolvedProvider);
        } else if (looksLikeCursorApiKey(resolvedKey)) {
            log.error(
                    "Configured key looks like a Cursor API key. "
                            + "Use an Anthropic (sk-ant-...) or OpenAI-compatible key instead.");
        }

        if ("anthropic".equals(resolvedProvider)) {
            String anthropicModel = StringUtils.hasText(modelName) ? modelName : "claude-3-5-haiku-latest";
            var builder = AnthropicChatModel.builder()
                    .apiKey(StringUtils.hasText(resolvedKey) ? resolvedKey : "missing-api-key")
                    .modelName(anthropicModel)
                    .temperature(temperature)
                    .timeout(Duration.ofSeconds(timeoutSeconds))
                    .logRequests(true)
                    .logResponses(true);
            if (StringUtils.hasText(baseUrl)) {
                builder.baseUrl(baseUrl);
            }
            log.info("Using Anthropic chat model={}", anthropicModel);
            return builder.build();
        }

        String openAiModel = StringUtils.hasText(modelName) ? modelName : "gpt-4o-mini";
        var builder = OpenAiChatModel.builder()
                .apiKey(StringUtils.hasText(resolvedKey) ? resolvedKey : "missing-api-key")
                .modelName(openAiModel)
                .temperature(temperature)
                .timeout(Duration.ofSeconds(timeoutSeconds))
                .logRequests(true)
                .logResponses(true);

        if (StringUtils.hasText(baseUrl)) {
            builder.baseUrl(baseUrl);
            log.info("Using OpenAI-compatible LLM base URL: {} model={}", baseUrl, openAiModel);
        } else {
            log.info("Using default OpenAI API endpoint model={}", openAiModel);
        }

        return builder.build();
    }

    @Bean
    public RoutingAgent routingAgent(ChatModel chatModel) {
        return AiServices.builder(RoutingAgent.class)
                .chatModel(chatModel)
                .build();
    }

    @Bean
    public GetProductsQueryParameterAgent getProductsQueryParameterAgent(ChatModel chatModel) {
        return AiServices.builder(GetProductsQueryParameterAgent.class)
                .chatModel(chatModel)
                .build();
    }

    @Bean
    public FormatMessageAgent formatMessageAgent(ChatModel chatModel) {
        return AiServices.builder(FormatMessageAgent.class)
                .chatModel(chatModel)
                .build();
    }

    @Bean
    public NotifyIntentAgent notifyIntentAgent(ChatModel chatModel) {
        return AiServices.builder(NotifyIntentAgent.class)
                .chatModel(chatModel)
                .build();
    }

    private static String resolveProvider(String configuredProvider, String configuredKey) {
        String provider = configuredProvider == null ? "auto" : configuredProvider.trim().toLowerCase(Locale.ROOT);
        if (!"auto".equals(provider)) {
            return provider;
        }

        String anthropicEnv = System.getenv("ANTHROPIC_API_KEY");
        if (StringUtils.hasText(anthropicEnv) || looksLikeAnthropicKey(configuredKey)
                || looksLikeAnthropicKey(System.getenv("MEENU_AI_API_KEY"))) {
            return "anthropic";
        }
        return "openai";
    }

    private static String resolveApiKey(String provider, String configured) {
        if (StringUtils.hasText(configured)) {
            return configured.trim();
        }
        if ("anthropic".equals(provider)) {
            String anthropic = System.getenv("ANTHROPIC_API_KEY");
            if (StringUtils.hasText(anthropic)) {
                return anthropic.trim();
            }
        }
        String meenu = System.getenv("MEENU_AI_API_KEY");
        if (StringUtils.hasText(meenu)) {
            return meenu.trim();
        }
        if ("anthropic".equals(provider)) {
            return "";
        }
        String openai = System.getenv("OPENAI_API_KEY");
        if (StringUtils.hasText(openai)) {
            return openai.trim();
        }
        return "";
    }

    private static boolean looksLikeAnthropicKey(String key) {
        return StringUtils.hasText(key) && key.trim().toLowerCase(Locale.ROOT).startsWith("sk-ant-");
    }

    private static boolean looksLikeCursorApiKey(String key) {
        String normalized = key.trim().toLowerCase(Locale.ROOT);
        return normalized.startsWith("crsr_") || normalized.startsWith("cursor_");
    }
}
