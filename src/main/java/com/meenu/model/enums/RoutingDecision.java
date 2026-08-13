package com.meenu.model.enums;

/**
 * Extensible routing decisions for the seller resolution workflow.
 * <p>
 * To add a future step:
 * 1) Add the enum value here
 * 2) Teach RoutingAgent prompt to emit it
 * 3) Add a Temporal Activity + case in SellerWorkflowImpl
 */
public enum RoutingDecision {
    GET_PRODUCTS,
    /** Send dealer/platform email notification from cached workflow products. */
    NOTIFY,
    INVALID,
    END
}
