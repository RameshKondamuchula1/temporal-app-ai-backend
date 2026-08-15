package com.meenu.model.dto;

import com.meenu.model.AppState;
import com.meenu.model.NotificationModels;
import com.meenu.model.enums.RoutingDecision;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "Read-only snapshot of workflow state")
public class WorkflowQueryResponse {

    private String workflowId;
    private String status;
    private String userMessage;
    private String assistantMessage;
    private String previousMessage;
    private boolean waitingForUserInput;
    private boolean endWorkflow;
    private boolean processing;
    private RoutingDecision routingDecision;
    private List<AppState.ProductReport> products;
    private AppState.ProductQueryParams lastQueryParams;
    private NotificationModels.NotificationResult lastNotification;
    private NotificationModels.NotificationBatch lastNotificationBatch;
    private String errorMessage;
}
