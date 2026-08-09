package com.meenu.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Contact;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.servers.Server;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;

@Configuration
public class OpenApiConfig {

    @Bean
    public OpenAPI meenuOpenApi(@Value("${server.port:8082}") int serverPort) {
        return new OpenAPI()
                .info(new Info()
                        .title("Meenu AI Backend API")
                        .description("""
                                AI-powered backend for the Meenu seller chatbot.
                                Orchestrates Temporal workflows with LangChain4J agents for
                                natural-language product/order retrieval and human-in-the-loop control.""")
                        .version("1.0.0")
                        .contact(new Contact()
                                .name("Meenu Team")
                                .email("support@meenu.local")))
                .servers(List.of(new Server()
                        .url("http://localhost:" + serverPort)
                        .description("Local Meenu backend")));
    }
}
