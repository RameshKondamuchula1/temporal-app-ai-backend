package com.meenu.client;

import com.meenu.client.dto.SellerApiDtos;
import com.meenu.model.AppState;
import com.meenu.model.enums.DeliveryStatus;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.util.CollectionUtils;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriBuilder;

import java.net.URI;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

@Slf4j
@Component
@RequiredArgsConstructor
public class SellerMaintenanceClient {

    private final RestClient sellerRestClient;

    public List<AppState.ProductReport> getProducts(AppState.ProductQueryParams params) {
        Map<String, AppState.ProductReport> merged = new LinkedHashMap<>();

        if (CollectionUtils.isEmpty(params.getDeliveryStatuses())) {
            mergeResponse(merged, fetchReport(params, null));
        } else {
            for (DeliveryStatus status : params.getDeliveryStatuses()) {
                mergeResponse(merged, fetchReport(params, status));
            }
        }

        return new ArrayList<>(merged.values());
    }

    private void mergeResponse(
            Map<String, AppState.ProductReport> merged,
            SellerApiDtos.PaginatedReportResponse response) {
        if (response == null || CollectionUtils.isEmpty(response.getProducts())) {
            return;
        }
        for (SellerApiDtos.ProductReportResponse product : response.getProducts()) {
            AppState.ProductReport target = merged.computeIfAbsent(
                    product.getProductName(),
                    name -> AppState.ProductReport.builder()
                            .productName(name)
                            .platforms(new ArrayList<>())
                            .build());
            if (product.getPlatforms() == null) {
                continue;
            }
            for (SellerApiDtos.PlatformOrderResponse order : product.getPlatforms()) {
                target.getPlatforms().add(mapOrder(order));
            }
        }
    }

    private SellerApiDtos.PaginatedReportResponse fetchReport(
            AppState.ProductQueryParams params,
            DeliveryStatus deliveryStatus) {

        Function<UriBuilder, URI> uriFunction = uriBuilder -> {
            UriBuilder builder = uriBuilder
                    .path("/api/seller/getReport")
                    .queryParam("fromDate", params.getFromDate())
                    .queryParam("toDate", params.getToDate())
                    .queryParam("page", params.getPage())
                    .queryParam("size", params.getSize());

            if (StringUtils.hasText(params.getProductName())) {
                builder = builder.queryParam("productName", params.getProductName());
            }
            if (params.getPlatformName() != null) {
                builder = builder.queryParam("platformName", params.getPlatformName().name());
            }
            if (deliveryStatus != null) {
                builder = builder.queryParam("deliveryStatus", deliveryStatus.name());
            }
            if (params.getPaymentStatus() != null) {
                builder = builder.queryParam("paymentStatus", params.getPaymentStatus().name());
            }
            if (params.getIsDefect() != null) {
                builder = builder.queryParam("isDefect", params.getIsDefect());
            }
            return builder.build();
        };

        log.info(
                "Calling SellerMaintainance getReport fromDate={}, toDate={}, deliveryStatus={}, paymentStatus={}, isDefect={}",
                params.getFromDate(),
                params.getToDate(),
                deliveryStatus,
                params.getPaymentStatus(),
                params.getIsDefect());

        SellerApiDtos.PaginatedReportResponse response = sellerRestClient.get()
                .uri(uriFunction)
                .retrieve()
                .body(SellerApiDtos.PaginatedReportResponse.class);

        if (response == null || CollectionUtils.isEmpty(response.getProducts())) {
            log.warn(
                    "SellerMaintainance returned no products for fromDate={}, toDate={}, deliveryStatus={}, paymentStatus={}, isDefect={}",
                    params.getFromDate(),
                    params.getToDate(),
                    deliveryStatus,
                    params.getPaymentStatus(),
                    params.getIsDefect());
        } else {
            log.info(
                    "SellerMaintainance returned {} products (totalElements={})",
                    response.getProducts().size(),
                    response.getTotalElements());
        }

        return response;
    }

    private AppState.PlatformOrder mapOrder(SellerApiDtos.PlatformOrderResponse order) {
        return AppState.PlatformOrder.builder()
                .platformName(order.getPlatformName())
                .productId(order.getProductId())
                .amount(order.getAmount() == null ? null : order.getAmount().toPlainString())
                .deliveryStatus(order.getDeliveryStatus())
                .paymentStatus(order.getPaymentStatus())
                .orderDate(order.getOrderDate() == null ? null : order.getOrderDate().toString())
                .remarks(order.getRemarks())
                .isDefect(order.isDefect())
                .build();
    }
}
