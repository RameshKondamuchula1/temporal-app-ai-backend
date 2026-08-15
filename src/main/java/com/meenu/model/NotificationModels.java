package com.meenu.model;

import com.meenu.model.enums.NotificationKind;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Serializable notification payload retained on {@link AppState} for query/UI.
 */
public final class NotificationModels {

    private NotificationModels() {
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class NotifyIntent implements Serializable {
        private NotificationKind kind;
        /** Brand for dealer notify (Samsung, Apple, …). Null + fanOutAll → every brand in cache. */
        private String brand;
        /** Marketplace for platform notify (AMAZON, …). Null + fanOutAll → every marketplace in cache. */
        private String platformName;
        /**
         * When true, send one email per brand (dealer defects) or per platform (pending payment/delivery/return)
         * discovered in the cached products — used for short follow-ups like "notify" / "email them".
         */
        private Boolean fanOutAll;
        /**
         * When true with defect context: also email each marketplace about those defect rows
         * (delivery status included), then email the supplier/dealer(s).
         */
        private Boolean alsoNotifyPlatforms;
        private String interpretation;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class NotificationRow implements Serializable {
        private int sno;
        private String productName;
        private String productId;
        private String amount;
        private String platformName;
        private String paymentStatus;
        private String deliveryStatus;
        private String remarks;
        private String defectReason;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class NotificationResult implements Serializable {
        private NotificationKind kind;
        private String recipientEmail;
        private String recipientLabel;
        private String subject;
        private String contextMessage;
        private int reminderNumber;
        private boolean sent;
        private String fingerprint;
        @Builder.Default
        private List<String> columns = new ArrayList<>();
        @Builder.Default
        private List<NotificationRow> rows = new ArrayList<>();
        private String errorMessage;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ReminderLedger implements Serializable {
        /** fingerprint → last reminder number sent. */
        @Builder.Default
        private Map<String, Integer> countsByFingerprint = new HashMap<>();
    }

    /**
     * Multi-email notify result (fan-out). Overview text is also mirrored on {@link AppState#getAssistantMessage()}.
     */
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class NotificationBatch implements Serializable {
        private String overviewMessage;
        private int emailsAttempted;
        private int emailsSent;
        private int emailsFailed;
        private int totalRows;
        @Builder.Default
        private List<NotificationResult> results = new ArrayList<>();
    }
}
