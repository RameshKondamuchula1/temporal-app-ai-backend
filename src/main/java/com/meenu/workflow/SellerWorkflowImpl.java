package com.meenu.workflow;

import com.meenu.activity.GetProductsActivity;
import com.meenu.activity.RoutingActivity;
import com.meenu.model.AppState;
import com.meenu.model.dto.WorkflowQueryResponse;
import com.meenu.model.enums.RoutingDecision;
import com.meenu.util.UserMessageCommands;
import io.temporal.activity.ActivityOptions;
import io.temporal.common.RetryOptions;
import io.temporal.spring.boot.WorkflowImpl;
import io.temporal.workflow.Workflow;

import java.time.Duration;
import java.util.ArrayList;

@WorkflowImpl(taskQueues = "seller-resolution-queue")
public class SellerWorkflowImpl implements SellerWorkflow {

    private final RoutingActivity routingActivity = Workflow.newActivityStub(
            RoutingActivity.class,
            ActivityOptions.newBuilder()
                    .setStartToCloseTimeout(Duration.ofSeconds(120))
                    .setRetryOptions(RetryOptions.newBuilder()
                            .setMaximumAttempts(3)
                            .setInitialInterval(Duration.ofSeconds(1))
                            .setMaximumInterval(Duration.ofSeconds(2))
                            .build())
                    .build());

    private final GetProductsActivity getProductsActivity = Workflow.newActivityStub(
            GetProductsActivity.class,
            ActivityOptions.newBuilder()
                    .setStartToCloseTimeout(Duration.ofSeconds(120))
                    .setRetryOptions(RetryOptions.newBuilder()
                            .setMaximumAttempts(3)
                            .setInitialInterval(Duration.ofSeconds(1))
                            .setMaximumInterval(Duration.ofSeconds(2))
                            .build())
                    .build());

    private AppState appState = AppState.builder()
            .waitingForUserInput(true)
            .endWorkflow(false)
            .products(new ArrayList<>())
            .conversationHistory(new ArrayList<>())
            .build();

    @Override
    public void startSellerWorkflow(AppState initialState) {
        mergeIncoming(initialState);
        processCurrentMessage();

        while (!appState.isEndWorkflow()) {
            appState.setWaitingForUserInput(true);
            Workflow.await(() -> !appState.isWaitingForUserInput() || appState.isEndWorkflow());
            if (appState.isEndWorkflow()) {
                break;
            }
            processCurrentMessage();
        }

        appState.setWaitingForUserInput(false);
        appState.setEndWorkflow(true);
        if (appState.getRoutingDecision() == null) {
            appState.setRoutingDecision(RoutingDecision.END);
        }
    }

    @Override
    public void userSignal(AppState signalState) {
        if (signalState == null) {
            return;
        }
        appState.setPreviousMessage(appState.getAssistantMessage());
        if (signalState.getUserMessage() != null) {
            appState.setUserMessage(signalState.getUserMessage());
            appendHistory("user: " + signalState.getUserMessage());
        }
        appState.setWaitingForUserInput(false);
    }

    @Override
    public WorkflowQueryResponse queryWorkflow() {
        return WorkflowQueryResponse.builder()
                .workflowId(appState.getWorkflowId())
                .status(resolveStatus())
                .userMessage(appState.getUserMessage())
                .assistantMessage(appState.getAssistantMessage())
                .previousMessage(appState.getPreviousMessage())
                .waitingForUserInput(appState.isWaitingForUserInput())
                .endWorkflow(appState.isEndWorkflow())
                .routingDecision(appState.getRoutingDecision())
                .products(appState.getProducts())
                .lastQueryParams(appState.getLastQueryParams())
                .errorMessage(appState.getErrorMessage())
                .build();
    }

    private void processCurrentMessage() {
        RoutingDecision decision = routingActivity.route(appState);
        appState.setRoutingDecision(decision);

        switch (decision) {
            case GET_PRODUCTS -> {
                AppState updated = getProductsActivity.getProducts(appState);
                applyActivityResult(updated);
            }
            case INVALID -> {
                appState.setAssistantMessage(
                        "I can help with seller product and order status. "
                                + "Try: \"Fetch me products status of last 7 days orders\" "
                                + "or \"Fetch me Last week orders with payment status pending\".");
                appState.setErrorMessage("Invalid or unsupported request");
            }
            case END -> {
                clearConversationCache();
                if (UserMessageCommands.isNewSessionRequest(appState.getUserMessage())) {
                    appState.setAssistantMessage("Starting a new conversation. May I help you?");
                } else if (appState.getAssistantMessage() == null) {
                    appState.setAssistantMessage("Goodbye! Meenu workflow completed.");
                }
                appState.setEndWorkflow(true);
            }
            default -> {
                // Future-ready: unknown/new enum values pause for clarification
                appState.setAssistantMessage(
                        "This action is not implemented yet: " + decision
                                + ". Please ask for product/order status or say 'done' to end.");
                appState.setErrorMessage("Unsupported routing decision: " + decision);
            }
        }

        if (appState.getAssistantMessage() != null) {
            appendHistory("assistant: " + appState.getAssistantMessage());
        }
    }

    private void applyActivityResult(AppState updated) {
        if (updated == null) {
            return;
        }
        appState.setProducts(updated.getProducts());
        appState.setLastQueryParams(updated.getLastQueryParams());
        appState.setAssistantMessage(updated.getAssistantMessage());
        appState.setErrorMessage(updated.getErrorMessage());
    }

    private void mergeIncoming(AppState initialState) {
        if (initialState == null) {
            return;
        }
        if (initialState.getWorkflowId() != null) {
            appState.setWorkflowId(initialState.getWorkflowId());
        }
        if (initialState.getUserMessage() != null) {
            appState.setUserMessage(initialState.getUserMessage());
            appendHistory("user: " + initialState.getUserMessage());
        }
        appState.setWaitingForUserInput(false);
    }

    private void clearConversationCache() {
        appState.setProducts(new ArrayList<>());
        appState.setLastQueryParams(null);
        appState.setErrorMessage(null);
    }

    private void appendHistory(String entry) {
        if (appState.getConversationHistory() == null) {
            appState.setConversationHistory(new ArrayList<>());
        }
        appState.getConversationHistory().add(entry);
    }

    private String resolveStatus() {
        if (appState.isEndWorkflow()) {
            return "COMPLETED";
        }
        if (appState.isWaitingForUserInput()) {
            return "WAITING_FOR_USER_INPUT";
        }
        return "RUNNING";
    }
}
