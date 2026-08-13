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
    private String previousMessage;
    private String assistantMessage;

    @Builder.Default
    private boolean waitingForUserInput = true;

    @Builder.Default
    private boolean endWorkflow = false;

    private RoutingDecision routingDecision;

    @Builder.Default
    private List<ProductReport> products = new ArrayList<>();

    private ProductQueryParams lastQueryParams;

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
