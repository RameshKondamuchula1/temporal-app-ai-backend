package com.meenu.service;

import com.meenu.model.AppState;
import com.meenu.model.dto.WorkflowQueryResponse;
import com.meenu.model.dto.WorkflowSignalRequest;
import com.meenu.model.dto.WorkflowStartRequest;
import com.meenu.model.dto.WorkflowStartResponse;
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

    @Value("${meenu.temporal.task-queue}")
    private String taskQueue;

    @Value("${meenu.temporal.workflow-execution-timeout-minutes:20}")
    private long workflowExecutionTimeoutMinutes;

    public WorkflowStartResponse startWorkflow(WorkflowStartRequest request) {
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
        SellerWorkflow workflow = workflowClient.newWorkflowStub(SellerWorkflow.class, workflowId);
        AppState signalState = AppState.builder()
                .userMessage(request.getUserMessage())
                .build();
        workflow.userSignal(signalState);
        return awaitSettledState(workflowId);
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
