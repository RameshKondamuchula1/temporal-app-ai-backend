package com.meenu.controller;

import com.meenu.model.dto.WorkflowQueryResponse;
import com.meenu.model.dto.WorkflowSignalRequest;
import com.meenu.model.dto.WorkflowStartRequest;
import com.meenu.model.dto.WorkflowStartResponse;
import com.meenu.service.WorkflowService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/workflow")
@RequiredArgsConstructor
@Validated
@Tag(name = "Meenu Workflow", description = "Start, query, and signal Meenu seller resolution workflows")
public class WorkflowController {

    private final WorkflowService workflowService;

    @Operation(
            summary = "Start seller resolution workflow",
            description = "Starts a Temporal SellerWorkflow from a natural-language Meenu user query. "
                    + "A unique workflow id (UUID) is generated server-side and returned in the response.")
    @ApiResponses({
            @ApiResponse(
                    responseCode = "201",
                    description = "Workflow started",
                    content = @Content(schema = @Schema(implementation = WorkflowStartResponse.class))),
            @ApiResponse(responseCode = "400", description = "Invalid request")
    })
    @PostMapping("/start")
    public ResponseEntity<WorkflowStartResponse> start(@Valid @RequestBody WorkflowStartRequest request) {
        WorkflowStartResponse response = workflowService.startWorkflow(request);
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @Operation(
            summary = "Query workflow state",
            description = "Read-only query of current AppState / assistant response without mutating the workflow.")
    @ApiResponses({
            @ApiResponse(
                    responseCode = "200",
                    description = "Current workflow snapshot",
                    content = @Content(schema = @Schema(implementation = WorkflowQueryResponse.class))),
            @ApiResponse(responseCode = "404", description = "Workflow not found")
    })
    @GetMapping("/query/{workflowId}")
    public ResponseEntity<WorkflowQueryResponse> query(
            @Parameter(description = "Temporal workflow id") @PathVariable String workflowId) {
        return ResponseEntity.ok(workflowService.queryWorkflow(workflowId));
    }

    @Operation(
            summary = "Signal workflow with user input",
            description = "Resumes a paused human-in-the-loop workflow with the next Meenu chat message.")
    @ApiResponses({
            @ApiResponse(
                    responseCode = "200",
                    description = "Signal accepted; returns refreshed workflow snapshot",
                    content = @Content(schema = @Schema(implementation = WorkflowQueryResponse.class))),
            @ApiResponse(responseCode = "404", description = "Workflow not found")
    })
    @PostMapping("/signal/{workflowId}")
    public ResponseEntity<WorkflowQueryResponse> signal(
            @Parameter(description = "Temporal workflow id") @PathVariable String workflowId,
            @Valid @RequestBody WorkflowSignalRequest request) {
        return ResponseEntity.ok(workflowService.signalWorkflow(workflowId, request));
    }
}
