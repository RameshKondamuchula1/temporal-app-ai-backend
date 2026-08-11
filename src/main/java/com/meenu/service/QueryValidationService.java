package com.meenu.service;

import com.meenu.agent.RoutingAgent;
import com.meenu.model.enums.RoutingDecision;
import com.meenu.util.UserMessageCommands;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

@Slf4j
@Service
@RequiredArgsConstructor
public class QueryValidationService {

    private final RoutingAgent routingAgent;

    public RoutingDecision resolveRoutingDecision(
            String userMessage,
            String previousAssistantMessage,
            int productCount) {

        if (!StringUtils.hasText(userMessage)) {
            return RoutingDecision.INVALID;
        }

        if (UserMessageCommands.isNewSessionRequest(userMessage)) {
            return RoutingDecision.END;
        }

        RoutingDecision decision = routingAgent.getRoutingDecision(
                userMessage,
                previousAssistantMessage == null ? "" : previousAssistantMessage,
                productCount);

        if (decision == null) {
            log.warn("Routing agent returned null for message='{}'; defaulting to INVALID", userMessage);
            return RoutingDecision.INVALID;
        }

        log.info("Pre-workflow routing for message='{}' => {}", userMessage, decision);
        return decision;
    }
}
