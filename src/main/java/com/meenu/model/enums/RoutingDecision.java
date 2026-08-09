package com.meenu.model.enums;

/**
 * Extensible routing decisions for the seller resolution workflow.
 * Current production actions: GET_PRODUCTS, INVALID, END.
 * <p>
 * To add a future step (e.g. NOTIFY_PLATFORM):
 * 1) Add the enum value here
 * 2) Teach RoutingAgent prompt to emit it
 * 3) Add a Temporal Activity + case in SellerWorkflowImpl
 */
public enum RoutingDecision {
    GET_PRODUCTS,
    INVALID,
    END
}
