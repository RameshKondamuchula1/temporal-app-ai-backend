package com.meenu.model.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Immediate acknowledgement after signaling a workflow.
 * Clients should pause briefly, then poll {@code GET /query/{workflowId}} for results.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "Immediate response after signaling a workflow (activities continue asynchronously)")
public class WorkflowSignalResponse {

    @Schema(description = "Temporal workflow id that was signaled")
    private String workflowId;

    @Schema(description = "Human-readable acknowledgement")
    private String message;

    @Schema(description = "RUNNING when accepted; REJECTED when the message was not signaled")
    private String status;

    /**
     * Present only when the signal was rejected (e.g. INVALID) without mutating the workflow.
     * When status is RUNNING, clients should query the workflow for the eventual result.
     */
    private WorkflowQueryResponse state;
}
