package com.meenu.service;

import com.meenu.model.AppState;
import com.meenu.model.dto.WorkflowQueryResponse;
import com.meenu.model.dto.WorkflowSignalRequest;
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

        String workflowId = UUID.randomUUID().toString();

        AppState initialState = AppState.builder()
                .workflowId(workflowId)
                .userMessage(request.getUserMessage())
                .waitingForUserInput(false)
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
        WorkflowQueryResponse state = awaitSettledState(execution.getWorkflowId());

        return WorkflowStartResponse.builder()
                .workflowId(execution.getWorkflowId())
                .message("Seller resolution workflow started")
                .state(state)
                .build();
    }

    public WorkflowQueryResponse queryWorkflow(String workflowId) {
        SellerWorkflow workflow = workflowClient.newWorkflowStub(SellerWorkflow.class, workflowId);
        return workflow.queryWorkflow();
    }

    public WorkflowQueryResponse signalWorkflow(String workflowId, WorkflowSignalRequest request) {
        WorkflowQueryResponse current = queryWorkflow(workflowId);

        RoutingDecision decision = queryValidationService.resolveRoutingDecision(
                request.getUserMessage(),
                current.getAssistantMessage(),
                current.getProducts() == null ? 0 : current.getProducts().size());

        if (decision == RoutingDecision.INVALID) {
            log.info("Rejecting workflow signal for irrelevant query on {}: '{}'", workflowId, request.getUserMessage());
            return buildRejectedSignalResponse(workflowId, request.getUserMessage(), current);
        }

        SellerWorkflow workflow = workflowClient.newWorkflowStub(SellerWorkflow.class, workflowId);
        AppState signalState = AppState.builder()
                .userMessage(request.getUserMessage())
                .build();
        workflow.userSignal(signalState);
        return awaitSettledState(workflowId);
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
                        .endWorkflow(false)
                        .routingDecision(RoutingDecision.INVALID)
                        .products(new ArrayList<>())
                        .errorMessage("Invalid or unsupported request")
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
                .status(current.getStatus() == null ? "WAITING_FOR_USER_INPUT" : current.getStatus())
                .userMessage(userMessage)
                .assistantMessage(SellerChatbotMessages.buildInvalidQueryMessage())
                .previousMessage(current.getAssistantMessage())
                .waitingForUserInput(true)
                .endWorkflow(false)
                .routingDecision(RoutingDecision.INVALID)
                .products(current.getProducts())
                .lastQueryParams(current.getLastQueryParams())
                .errorMessage("Invalid or unsupported request")
                .build();
    }

    /**
     * Polls until the workflow is waiting for the next user message or has ended.
     * LLM + Seller API activities can take several seconds.
     */
    private WorkflowQueryResponse awaitSettledState(String workflowId) {
        long deadline = System.currentTimeMillis() + 90_000;
        WorkflowQueryResponse latest = queryWorkflow(workflowId);

        while (System.currentTimeMillis() < deadline) {
            if (latest.isWaitingForUserInput() || latest.isEndWorkflow()) {
                return latest;
            }
            sleepQuietly(400);
            latest = queryWorkflow(workflowId);
        }

        log.warn("Timed out waiting for workflow {} to settle; returning latest snapshot", workflowId);
        return latest;
    }

    private void sleepQuietly(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
