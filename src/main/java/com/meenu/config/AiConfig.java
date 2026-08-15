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

    private static final String CURSOR_BRIDGE_DEFAULT_BASE_URL = "http://localhost:8464/v1";

    /**
     * Builds a chat model for OpenAI-compatible providers, Anthropic, or Cursor (via local bridge).
     * <p>
     * Cursor has no official chat-completions API. Use {@code meenu.ai.provider=cursor} with
     * {@code CURSOR_API_KEY} and run standalone {@code cursor-openai-bridge} (OpenAI-compatible proxy over
     * {@code @cursor/sdk}).
     */
    @Bean
    public ChatModel chatModel(
            @Value("${meenu.ai.provider:auto}") String provider,
            @Value("${meenu.ai.api-key:}") String apiKey,
            @Value("${meenu.ai.base-url:}") String baseUrl,
            @Value("${meenu.ai.model-name:}") String modelName,
            @Value("${meenu.ai.temperature:0.1}") double temperature,
            @Value("${meenu.ai.timeout-seconds:120}") long timeoutSeconds) {

        String resolvedProvider = resolveProvider(provider, apiKey);
        String resolvedKey = resolveApiKey(resolvedProvider, apiKey);
        String resolvedBaseUrl = resolveBaseUrl(resolvedProvider, baseUrl);
        String resolvedModel = resolveModelName(resolvedProvider, modelName);

        if (!StringUtils.hasText(resolvedKey)) {
            log.warn(
                    "No LLM API key configured for provider '{}'. "
                            + "Set CURSOR_API_KEY (cursor), ANTHROPIC_API_KEY (anthropic), "
                            + "or OPENAI_API_KEY / MEENU_AI_API_KEY (openai).",
                    resolvedProvider);
        }

        if ("anthropic".equals(resolvedProvider)) {
            var builder = AnthropicChatModel.builder()
                    .apiKey(StringUtils.hasText(resolvedKey) ? resolvedKey : "missing-api-key")
                    .modelName(resolvedModel)
                    .temperature(temperature)
                    .timeout(Duration.ofSeconds(timeoutSeconds))
                    .logRequests(true)
                    .logResponses(true);
            if (StringUtils.hasText(resolvedBaseUrl)) {
                builder.baseUrl(resolvedBaseUrl);
            }
            log.info("Using Anthropic chat model={}", resolvedModel);
            return builder.build();
        }

        var builder = OpenAiChatModel.builder()
                .apiKey(StringUtils.hasText(resolvedKey) ? resolvedKey : "missing-api-key")
                .modelName(resolvedModel)
                .temperature(temperature)
                .timeout(Duration.ofSeconds(timeoutSeconds))
                .logRequests(true)
                .logResponses(true);

        if (StringUtils.hasText(resolvedBaseUrl)) {
            builder.baseUrl(resolvedBaseUrl);
        }

        if ("cursor".equals(resolvedProvider)) {
            log.info(
                    "Using Cursor via OpenAI-compatible bridge baseUrl={} model={}. "
                            + "Start standalone cursor-openai-bridge first "
                            + "(cd /Users/koramesh/Downloads/myrepos/cursor-openai-bridge && npm start).",
                    resolvedBaseUrl,
                    resolvedModel);
        } else if (StringUtils.hasText(resolvedBaseUrl)) {
            log.info("Using OpenAI-compatible LLM base URL: {} model={}", resolvedBaseUrl, resolvedModel);
        } else {
            log.info("Using default OpenAI API endpoint model={}", resolvedModel);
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

        if (StringUtils.hasText(System.getenv("CURSOR_API_KEY"))
                || looksLikeCursorApiKey(configuredKey)
                || looksLikeCursorApiKey(System.getenv("MEENU_AI_API_KEY"))) {
            return "cursor";
        }
        if (StringUtils.hasText(System.getenv("ANTHROPIC_API_KEY"))
                || looksLikeAnthropicKey(configuredKey)
                || looksLikeAnthropicKey(System.getenv("MEENU_AI_API_KEY"))) {
            return "anthropic";
        }
        return "openai";
    }

    private static String resolveApiKey(String provider, String configured) {
        if (StringUtils.hasText(configured)) {
            return configured.trim();
        }
        if ("cursor".equals(provider)) {
            String cursor = System.getenv("CURSOR_API_KEY");
            if (StringUtils.hasText(cursor)) {
                return cursor.trim();
            }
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
        if ("cursor".equals(provider) || "anthropic".equals(provider)) {
            return "";
        }
        String openai = System.getenv("OPENAI_API_KEY");
        if (StringUtils.hasText(openai)) {
            return openai.trim();
        }
        return "";
    }

    private static String resolveBaseUrl(String provider, String configuredBaseUrl) {
        if (StringUtils.hasText(configuredBaseUrl)) {
            return configuredBaseUrl.trim();
        }
        if ("cursor".equals(provider)) {
            String bridge = System.getenv("CURSOR_BRIDGE_BASE_URL");
            if (StringUtils.hasText(bridge)) {
                return bridge.trim();
            }
            return CURSOR_BRIDGE_DEFAULT_BASE_URL;
        }
        return "";
    }

    private static String resolveModelName(String provider, String configuredModel) {
        if (StringUtils.hasText(configuredModel)) {
            return configuredModel.trim();
        }
        return switch (provider) {
            case "cursor" -> "composer-2.5";
            case "anthropic" -> "claude-3-5-haiku-latest";
            default -> "gpt-4o-mini";
        };
    }

    private static boolean looksLikeAnthropicKey(String key) {
        return StringUtils.hasText(key) && key.trim().toLowerCase(Locale.ROOT).startsWith("sk-ant-");
    }

    private static boolean looksLikeCursorApiKey(String key) {
        if (!StringUtils.hasText(key)) {
            return false;
        }
        String normalized = key.trim().toLowerCase(Locale.ROOT);
        return normalized.startsWith("crsr_") || normalized.startsWith("cursor_");
    }
}
