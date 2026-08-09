package com.meenu.model.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "Response after starting a workflow")
public class WorkflowStartResponse {

    @Schema(description = "Server-generated UUID for this workflow run", example = "550e8400-e29b-41d4-a716-446655440000")
    private String workflowId;
    private String message;
    private WorkflowQueryResponse state;
}
