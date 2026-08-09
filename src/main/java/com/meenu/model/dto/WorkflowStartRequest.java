package com.meenu.model.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "Request to start a Meenu seller resolution workflow")
public class WorkflowStartRequest {

    @NotBlank(message = "userMessage is mandatory")
    @Schema(example = "Fetch me products status of last 7 days orders", requiredMode = Schema.RequiredMode.REQUIRED)
    private String userMessage;
}
