package com.meenu.activity;

import com.meenu.model.AppState;
import com.meenu.model.enums.RoutingDecision;
import com.meenu.service.QueryValidationService;
import io.temporal.spring.boot.ActivityImpl;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.util.CollectionUtils;

@Slf4j
@Component
@ActivityImpl(taskQueues = "seller-resolution-queue")
@RequiredArgsConstructor
public class RoutingActivityImpl implements RoutingActivity {

    private final QueryValidationService queryValidationService;

    @Override
    public RoutingDecision route(AppState appState) {
        int productCount = appState == null || CollectionUtils.isEmpty(appState.getProducts())
                ? 0
                : appState.getProducts().size();

        String previousMessage = appState == null || appState.getPreviousMessage() == null
                ? ""
                : appState.getPreviousMessage();

        String userMessage = appState == null ? null : appState.getUserMessage();
        RoutingDecision decision = queryValidationService.resolveRoutingDecision(
                userMessage,
                previousMessage,
                productCount);

        log.info("Routing decision for message='{}' => {}", userMessage, decision);
        return decision;
    }
}
