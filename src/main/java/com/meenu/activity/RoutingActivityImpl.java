package com.meenu.activity;

import com.meenu.agent.RoutingAgent;
import com.meenu.model.AppState;
import com.meenu.model.enums.RoutingDecision;
import io.temporal.spring.boot.ActivityImpl;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.util.CollectionUtils;
import org.springframework.util.StringUtils;

@Slf4j
@Component
@ActivityImpl(taskQueues = "seller-resolution-queue")
@RequiredArgsConstructor
public class RoutingActivityImpl implements RoutingActivity {

    private final RoutingAgent routingAgent;

    @Override
    public RoutingDecision route(AppState appState) {
        if (appState == null || !StringUtils.hasText(appState.getUserMessage())) {
            return RoutingDecision.INVALID;
        }

        int productCount = CollectionUtils.isEmpty(appState.getProducts()) ? 0 : appState.getProducts().size();
        RoutingDecision decision = routingAgent.getRoutingDecision(
                appState.getUserMessage(),
                appState.getPreviousMessage() == null ? "" : appState.getPreviousMessage(),
                productCount);

        if (decision == null) {
            log.warn("Routing agent returned null; defaulting to INVALID");
            return RoutingDecision.INVALID;
        }

        log.info("Routing decision for message='{}' => {}", appState.getUserMessage(), decision);
        return decision;
    }
}
