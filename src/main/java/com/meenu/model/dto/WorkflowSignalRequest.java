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
@Schema(description = "Signal payload to resume a paused Meenu workflow")
public class WorkflowSignalRequest {

    @NotBlank(message = "userMessage is mandatory")
    @Schema(example = "Fetch me Last week orders with payment status pending", requiredMode = Schema.RequiredMode.REQUIRED)
    private String userMessage;
}
