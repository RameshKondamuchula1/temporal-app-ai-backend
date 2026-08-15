package com.meenu.model;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.meenu.model.enums.DeliveryStatus;
import com.meenu.model.enums.PaymentStatus;
import com.meenu.model.enums.PlatformName;
import com.meenu.model.enums.RoutingDecision;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;

/**
 * Durable workflow conversation state shared across start/signal/query.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AppState implements Serializable {

    private String workflowId;
    private String userMessage;
    /** Prior user turn text (for short follow-up notify context). */
    private String previousUserMessage;
    private String previousMessage;
    private String assistantMessage;

    @Builder.Default
    private boolean waitingForUserInput = true;

    @Builder.Default
    private boolean endWorkflow = false;

    /**
     * True while the current user turn's activities are running.
     * Clients should poll query until processing is false and waitingForUserInput/endWorkflow settle.
     */
    @Builder.Default
    private boolean processing = false;

    private RoutingDecision routingDecision;

    @Builder.Default
    private List<ProductReport> products = new ArrayList<>();

    private ProductQueryParams lastQueryParams;

    /** Latest single notification (first of a fan-out batch) for backward-compatible UI. */
    private NotificationModels.NotificationResult lastNotification;

    /** Full multi-email notify overview when fan-out sends to several dealers/platforms. */
    private NotificationModels.NotificationBatch lastNotificationBatch;

    /** Last resolved notify intent — reused for "notify again" / "send again" follow-ups. */
    private NotificationModels.NotifyIntent lastNotifyIntent;

    /** Tracks Reminder 1 / 2 / 3… for identical notification payloads within this workflow. */
    @Builder.Default
    private NotificationModels.ReminderLedger reminderLedger = NotificationModels.ReminderLedger.builder().build();

    private String errorMessage;

    @Builder.Default
    private List<String> conversationHistory = new ArrayList<>();

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ProductQueryParams implements Serializable {
        private String productName;
        private PlatformName platformName;
        private String fromDate;
        private String toDate;
        @Builder.Default
        private List<DeliveryStatus> deliveryStatuses = new ArrayList<>();
        private PaymentStatus paymentStatus;
        /** When true, only defect products; null means no defect filter. */
        private Boolean isDefect;
        @Builder.Default
        private int page = 0;
        @Builder.Default
        private int size = 50;
        private String interpretation;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ProductReport implements Serializable {
        private String productName;
        @Builder.Default
        private List<PlatformOrder> platforms = new ArrayList<>();
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class PlatformOrder implements Serializable {
        private PlatformName platformName;
        private String productId;
        private String amount;
        private DeliveryStatus deliveryStatus;
        private PaymentStatus paymentStatus;
        private String orderDate;
        private String remarks;

        @JsonProperty("isDefect")
        private boolean isDefect;
    }
}
