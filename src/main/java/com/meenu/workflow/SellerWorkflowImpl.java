package com.meenu.workflow;

import com.meenu.activity.GetProductsActivity;
import com.meenu.activity.NotifyEmailActivity;
import com.meenu.activity.RoutingActivity;
import com.meenu.model.AppState;
import com.meenu.model.NotificationModels;
import com.meenu.model.dto.WorkflowQueryResponse;
import com.meenu.model.enums.RoutingDecision;
import com.meenu.util.SellerChatbotMessages;
import com.meenu.util.UserMessageCommands;
import io.temporal.activity.ActivityOptions;
import io.temporal.common.RetryOptions;
import io.temporal.spring.boot.WorkflowImpl;
import io.temporal.workflow.Workflow;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;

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

    private final NotifyEmailActivity notifyEmailActivity = Workflow.newActivityStub(
            NotifyEmailActivity.class,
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
            .processing(false)
            .endWorkflow(false)
            .products(new ArrayList<>())
            .reminderLedger(NotificationModels.ReminderLedger.builder()
                    .countsByFingerprint(new HashMap<>())
                    .build())
            .conversationHistory(new ArrayList<>())
            .build();

    @Override
    public void startSellerWorkflow(AppState initialState) {
        beginTurn(initialState);
        processCurrentMessage();

        while (!appState.isEndWorkflow()) {
            appState.setProcessing(false);
            appState.setWaitingForUserInput(true);
            Workflow.await(() -> !appState.isWaitingForUserInput() || appState.isEndWorkflow());
            if (appState.isEndWorkflow()) {
                break;
            }
            processCurrentMessage();
        }

        appState.setProcessing(false);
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
        beginTurn(signalState);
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
                .processing(appState.isProcessing())
                .routingDecision(appState.getRoutingDecision())
                .products(appState.getProducts())
                .lastQueryParams(appState.getLastQueryParams())
                .lastNotification(appState.getLastNotification())
                .lastNotificationBatch(appState.getLastNotificationBatch())
                .errorMessage(appState.getErrorMessage())
                .build();
    }

    private void beginTurn(AppState incoming) {
        if (incoming.getWorkflowId() != null) {
            appState.setWorkflowId(incoming.getWorkflowId());
        }
        appState.setPreviousMessage(appState.getAssistantMessage());
        if (incoming.getUserMessage() != null) {
            // Keep prior user text for short "notify" / "email them" follow-ups.
            if (appState.getUserMessage() != null) {
                appState.setPreviousUserMessage(appState.getUserMessage());
            }
            appState.setUserMessage(incoming.getUserMessage());
            appendHistory("user: " + incoming.getUserMessage());
        }
        // Keep products / lastQueryParams / reminderLedger until thank-you (END).
        // Only clear turn-scoped assistant text so query polling does not show a stale reply.
        appState.setAssistantMessage(null);
        appState.setErrorMessage(null);
        appState.setRoutingDecision(null);
        appState.setProcessing(true);
        appState.setWaitingForUserInput(false);
        appState.setEndWorkflow(false);
    }

    private void processCurrentMessage() {
        appState.setProcessing(true);
        appState.setWaitingForUserInput(false);

        RoutingDecision decision = routingActivity.route(appState);
        appState.setRoutingDecision(decision);

        switch (decision) {
            case GET_PRODUCTS -> {
                AppState updated = getProductsActivity.getProducts(appState);
                applyProductResult(updated);
            }
            case NOTIFY -> {
                AppState updated = notifyEmailActivity.sendNotification(appState);
                applyNotificationResult(updated);
            }
            case INVALID -> {
                appState.setAssistantMessage(SellerChatbotMessages.buildInvalidQueryMessage());
                appState.setErrorMessage("Invalid or unsupported request");
            }
            case END -> {
                clearConversationCache();
                if (UserMessageCommands.isNewSessionRequest(appState.getUserMessage())) {
                    appState.setAssistantMessage("Starting a new conversation. May I help you?");
                } else {
                    appState.setAssistantMessage(SellerChatbotMessages.THANK_YOU_REPLY);
                }
                appState.setEndWorkflow(true);
            }
            default -> {
                appState.setAssistantMessage(
                        "This action is not implemented yet: " + decision
                                + ". Please ask for product/order status or say 'done' to end.");
                appState.setErrorMessage("Unsupported routing decision: " + decision);
            }
        }

        appState.setProcessing(false);

        if (appState.getAssistantMessage() != null) {
            appendHistory("assistant: " + appState.getAssistantMessage());
        }
    }

    private void applyProductResult(AppState updated) {
        if (updated == null) {
            return;
        }
        appState.setProducts(updated.getProducts());
        appState.setLastQueryParams(updated.getLastQueryParams());
        appState.setAssistantMessage(updated.getAssistantMessage());
        appState.setErrorMessage(updated.getErrorMessage());
    }

    private void applyNotificationResult(AppState updated) {
        if (updated == null) {
            return;
        }
        // Products and reminder ledger stay on workflow state; take notify outputs from activity.
        if (updated.getProducts() != null) {
            appState.setProducts(updated.getProducts());
        }
        if (updated.getReminderLedger() != null) {
            appState.setReminderLedger(updated.getReminderLedger());
        }
        appState.setLastNotification(updated.getLastNotification());
        appState.setLastNotificationBatch(updated.getLastNotificationBatch());
        if (updated.getLastNotifyIntent() != null) {
            appState.setLastNotifyIntent(updated.getLastNotifyIntent());
        }
        appState.setAssistantMessage(updated.getAssistantMessage());
        appState.setErrorMessage(updated.getErrorMessage());
    }

    private void clearConversationCache() {
        appState.setProducts(new ArrayList<>());
        appState.setLastQueryParams(null);
        appState.setLastNotification(null);
        appState.setLastNotificationBatch(null);
        appState.setLastNotifyIntent(null);
        appState.setPreviousUserMessage(null);
        appState.setReminderLedger(NotificationModels.ReminderLedger.builder()
                .countsByFingerprint(new HashMap<>())
                .build());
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
        if (appState.isProcessing() || !appState.isWaitingForUserInput()) {
            return "RUNNING";
        }
        return "WAITING_FOR_USER_INPUT";
    }
}
