package com.meenu.model.enums;

/**
 * Concrete notification intents extracted from natural language.
 */
public enum NotificationKind {
    DEALER_DEFECTS,
    /**
     * Marketplace notice for defect/damage rows on that platform (includes delivery status).
     * Used with dealer fan-out so one "notify" emails platforms + the mobile supplier.
     */
    PLATFORM_DEFECTS,
    PLATFORM_PENDING_PAYMENT,
    PLATFORM_PENDING_DELIVERY,
    PLATFORM_PENDING_RETURN
}
