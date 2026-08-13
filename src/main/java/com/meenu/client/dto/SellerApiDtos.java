package com.meenu.client.dto;

import com.meenu.model.enums.DeliveryStatus;
import com.meenu.model.enums.PaymentStatus;
import com.meenu.model.enums.PlatformName;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

public final class SellerApiDtos {

    private SellerApiDtos() {
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class PaginatedReportResponse {
        @Builder.Default
        private List<ProductReportResponse> products = new ArrayList<>();
        private int page;
        private int size;
        private long totalElements;
        private int totalPages;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class ProductReportResponse {
        private String productName;
        @Builder.Default
        private List<PlatformOrderResponse> platforms = new ArrayList<>();
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class PlatformOrderResponse {
        private PlatformName platformName;

        @JsonProperty("product_id")
        private String productId;

        private BigDecimal amount;
        private DeliveryStatus deliveryStatus;
        private PaymentStatus paymentStatus;
        private LocalDate orderDate;
        private String remarks;

        @JsonProperty("isDefect")
        private boolean isDefect;
    }
}
