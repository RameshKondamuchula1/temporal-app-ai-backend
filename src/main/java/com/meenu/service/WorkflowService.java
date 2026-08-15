package com.meenu.service;

import com.meenu.model.AppState;
import com.meenu.model.dto.WorkflowQueryResponse;
import com.meenu.model.dto.WorkflowSignalRequest;
import com.meenu.model.dto.WorkflowSignalResponse;
import com.meenu.model.dto.WorkflowStartRequest;
import com.meenu.model.dto.WorkflowStartResponse;
import com.meenu.model.enums.RoutingDecision;
import com.meenu.util.SellerChatbotMessages;
import com.meenu.util.UserMessageCommands;
import com.meenu.workflow.SellerWorkflow;
import io.temporal.api.common.v1.WorkflowExecution;
import io.temporal.client.WorkflowClient;
import io.temporal.client.WorkflowOptions;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.ArrayList;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class WorkflowService {

    private final WorkflowClient workflowClient;
    private final QueryValidationService queryValidationService;

    @Value("${meenu.temporal.task-queue}")
    private String taskQueue;

    @Value("${meenu.temporal.workflow-execution-timeout-minutes:20}")
    private long workflowExecutionTimeoutMinutes;

    /**
     * Starts the workflow asynchronously and returns the workflow id immediately.
     * Clients should pause briefly, then call {@link #queryWorkflow(String)} for results.
     * Invalid / irrelevant messages never start a workflow.
     */
    public WorkflowStartResponse startWorkflow(WorkflowStartRequest request) {
        RoutingDecision decision = queryValidationService.resolveRoutingDecision(
                request.getUserMessage(),
                "",
                0);

        if (decision == RoutingDecision.INVALID) {
            log.info("Rejecting workflow start for irrelevant query: '{}'", request.getUserMessage());
            return buildRejectedStartResponse(request.getUserMessage());
        }

        if (decision == RoutingDecision.END) {
            log.info("Rejecting workflow start for session/end command: '{}'", request.getUserMessage());
            return buildEndWithoutWorkflowResponse(request.getUserMessage());
        }

        if (decision == RoutingDecision.NOTIFY) {
            log.info("Rejecting workflow start for notify without cached products: '{}'", request.getUserMessage());
            return buildNotifyRequiresDataResponse(request.getUserMessage());
        }

        String workflowId = UUID.randomUUID().toString();

        AppState initialState = AppState.builder()
                .workflowId(workflowId)
                .userMessage(request.getUserMessage())
                .waitingForUserInput(false)
                .processing(true)
                .endWorkflow(false)
                .products(new ArrayList<>())
                .conversationHistory(new ArrayList<>())
                .build();

        SellerWorkflow workflow = workflowClient.newWorkflowStub(
                SellerWorkflow.class,
                WorkflowOptions.newBuilder()
                        .setWorkflowId(workflowId)
                        .setTaskQueue(taskQueue)
                        .setWorkflowExecutionTimeout(Duration.ofMinutes(workflowExecutionTimeoutMinutes))
                        .build());

        WorkflowExecution execution = WorkflowClient.start(workflow::startSellerWorkflow, initialState);
        log.info("Started workflow {} asynchronously for message='{}'", execution.getWorkflowId(), request.getUserMessage());

        return WorkflowStartResponse.builder()
                .workflowId(execution.getWorkflowId())
                .message("Seller resolution workflow started")
                .state(buildRunningSnapshot(execution.getWorkflowId(), request.getUserMessage()))
                .build();
    }

    public WorkflowQueryResponse queryWorkflow(String workflowId) {
        SellerWorkflow workflow = workflowClient.newWorkflowStub(SellerWorkflow.class, workflowId);
        return workflow.queryWorkflow();
    }

    /**
     * Signals the workflow asynchronously and returns immediately.
     * Clients should pause briefly, then call {@link #queryWorkflow(String)} for results.
     * Invalid / irrelevant messages are not signaled.
     */
    public WorkflowSignalResponse signalWorkflow(String workflowId, WorkflowSignalRequest request) {
        WorkflowQueryResponse current = queryWorkflow(workflowId);

        RoutingDecision decision = queryValidationService.resolveRoutingDecision(
                request.getUserMessage(),
                current.getAssistantMessage(),
                current.getProducts() == null ? 0 : current.getProducts().size());

        if (decision == RoutingDecision.INVALID) {
            log.info("Rejecting workflow signal for irrelevant query on {}: '{}'", workflowId, request.getUserMessage());
            return WorkflowSignalResponse.builder()
                    .workflowId(workflowId)
                    .message("Query not processed")
                    .status("REJECTED")
                    .state(buildRejectedSignalResponse(workflowId, request.getUserMessage(), current))
                    .build();
        }

        SellerWorkflow workflow = workflowClient.newWorkflowStub(SellerWorkflow.class, workflowId);
        AppState signalState = AppState.builder()
                .userMessage(request.getUserMessage())
                .build();
        workflow.userSignal(signalState);
        log.info("Signaled workflow {} asynchronously for message='{}'", workflowId, request.getUserMessage());

        return WorkflowSignalResponse.builder()
                .workflowId(workflowId)
                .message("Signal accepted")
                .status("RUNNING")
                .state(buildRunningSnapshot(workflowId, request.getUserMessage()))
                .build();
    }

    private WorkflowQueryResponse buildRunningSnapshot(String workflowId, String userMessage) {
        return WorkflowQueryResponse.builder()
                .workflowId(workflowId)
                .status("RUNNING")
                .userMessage(userMessage)
                .assistantMessage(null)
                .waitingForUserInput(false)
                .processing(true)
                .endWorkflow(false)
                .products(new ArrayList<>())
                .build();
    }

    private WorkflowStartResponse buildRejectedStartResponse(String userMessage) {
        return WorkflowStartResponse.builder()
                .workflowId(null)
                .message("Query not processed")
                .state(WorkflowQueryResponse.builder()
                        .userMessage(userMessage)
                        .assistantMessage(SellerChatbotMessages.buildInvalidQueryMessage())
                        .status("REJECTED")
                        .waitingForUserInput(true)
                        .processing(false)
                        .endWorkflow(false)
                        .routingDecision(RoutingDecision.INVALID)
                        .products(new ArrayList<>())
                        .errorMessage("Invalid or unsupported request")
                        .build())
                .build();
    }

    private WorkflowStartResponse buildNotifyRequiresDataResponse(String userMessage) {
        return WorkflowStartResponse.builder()
                .workflowId(null)
                .message("Notification requires loaded products")
                .state(WorkflowQueryResponse.builder()
                        .userMessage(userMessage)
                        .assistantMessage(SellerChatbotMessages.NOTIFY_REQUIRES_DATA)
                        .status("REJECTED")
                        .waitingForUserInput(true)
                        .processing(false)
                        .endWorkflow(false)
                        .routingDecision(RoutingDecision.NOTIFY)
                        .products(new ArrayList<>())
                        .errorMessage("Fetch products before notifying")
                        .build())
                .build();
    }

    private WorkflowStartResponse buildEndWithoutWorkflowResponse(String userMessage) {
        String assistantMessage = UserMessageCommands.isNewSessionRequest(userMessage)
                ? "Starting a new conversation. May I help you?"
                : SellerChatbotMessages.THANK_YOU_REPLY;

        return WorkflowStartResponse.builder()
                .workflowId(null)
                .message("Session command handled without workflow")
                .state(WorkflowQueryResponse.builder()
                        .userMessage(userMessage)
                        .assistantMessage(assistantMessage)
                        .status("COMPLETED")
                        .waitingForUserInput(false)
                        .processing(false)
                        .endWorkflow(true)
                        .routingDecision(RoutingDecision.END)
                        .products(new ArrayList<>())
                        .build())
                .build();
    }

    private WorkflowQueryResponse buildRejectedSignalResponse(
            String workflowId,
            String userMessage,
            WorkflowQueryResponse current) {

        return WorkflowQueryResponse.builder()
                .workflowId(workflowId)
                .status("REJECTED")
                .userMessage(userMessage)
                .assistantMessage(SellerChatbotMessages.buildInvalidQueryMessage())
                .previousMessage(current.getAssistantMessage())
                .waitingForUserInput(true)
                .processing(false)
                .endWorkflow(false)
                .routingDecision(RoutingDecision.INVALID)
                .products(current.getProducts())
                .lastQueryParams(current.getLastQueryParams())
                .lastNotification(current.getLastNotification())
                .lastNotificationBatch(current.getLastNotificationBatch())
                .errorMessage("Invalid or unsupported request")
                .build();
    }
}
