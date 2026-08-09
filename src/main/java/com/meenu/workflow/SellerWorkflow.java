package com.meenu.workflow;

import com.meenu.model.AppState;
import com.meenu.model.dto.WorkflowQueryResponse;
import io.temporal.workflow.QueryMethod;
import io.temporal.workflow.SignalMethod;
import io.temporal.workflow.WorkflowInterface;
import io.temporal.workflow.WorkflowMethod;

@WorkflowInterface
public interface SellerWorkflow {

    @WorkflowMethod
    void startSellerWorkflow(AppState appState);

    @SignalMethod
    void userSignal(AppState appState);

    @QueryMethod
    WorkflowQueryResponse queryWorkflow();
}
