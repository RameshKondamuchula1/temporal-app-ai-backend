package com.meenu.config;

import com.meenu.agent.FormatMessageAgent;
import com.meenu.agent.GetProductsQueryParameterAgent;
import com.meenu.agent.NotifyIntentAgent;
import com.meenu.agent.RoutingAgent;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.openai.OpenAiChatModel;
import dev.langchain4j.service.AiServices;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.util.StringUtils;

import java.time.Duration;

@Slf4j
@Configuration
public class AiConfig {

    @Bean
    public ChatModel chatModel(
            @Value("${meenu.ai.api-key:}") String apiKey,
            @Value("${meenu.ai.base-url:}") String baseUrl,
            @Value("${meenu.ai.model-name:gpt-4o-mini}") String modelName,
            @Value("${meenu.ai.temperature:0.1}") double temperature,
            @Value("${meenu.ai.timeout-seconds:60}") long timeoutSeconds) {

        if (!StringUtils.hasText(apiKey)) {
            log.warn("No OPENAI_API_KEY configured. Set meenu.ai.api-key before calling LLM agents.");
        }

        var builder = OpenAiChatModel.builder()
                .apiKey(StringUtils.hasText(apiKey) ? apiKey : "missing-api-key")
                .modelName(modelName)
                .temperature(temperature)
                .timeout(Duration.ofSeconds(timeoutSeconds))
                .logRequests(true)
                .logResponses(true);

        if (StringUtils.hasText(baseUrl)) {
            builder.baseUrl(baseUrl);
            log.info("Using OpenAI-compatible LLM base URL: {}", baseUrl);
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
}
