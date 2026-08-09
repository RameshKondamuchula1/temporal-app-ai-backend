package com.meenu.adapter;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.meenu.agent.FormatMessageAgent;
import com.meenu.agent.GetProductsQueryParameterAgent;
import com.meenu.client.SellerMaintenanceClient;
import com.meenu.model.AppState;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * Adapter that turns natural-language user input into SellerMaintainance product results.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ProductQueryAdapter {

    private final GetProductsQueryParameterAgent queryParameterAgent;
    private final FormatMessageAgent formatMessageAgent;
    private final SellerMaintenanceClient sellerMaintenanceClient;
    private final ObjectMapper objectMapper;

    public AppState fetchProducts(AppState appState) {
        LocalDate today = LocalDate.now();
        AppState.ProductQueryParams params = queryParameterAgent.extractQueryParams(
                today.toString(),
                appState.getUserMessage(),
                nullToEmpty(appState.getPreviousMessage()));

        params = applyDefaults(params, today);
        log.info("Extracted product query params: {}", params);

        List<AppState.ProductReport> products = sellerMaintenanceClient.getProducts(params);
        appState.setLastQueryParams(params);
        appState.setProducts(products);

        if (products.isEmpty()) {
            appState.setAssistantMessage("Hi Hello, Looks like No products available for your query");
            appState.setErrorMessage(null);
            return appState;
        }

        String productsJson = toJson(products);
        String assistantMessage = formatMessageAgent.formatMessage(
                appState.getUserMessage(),
                nullToEmpty(params.getInterpretation()),
                productsJson,
                products.size());

        appState.setAssistantMessage(assistantMessage);
        appState.setErrorMessage(null);
        return appState;
    }

    private AppState.ProductQueryParams applyDefaults(AppState.ProductQueryParams params, LocalDate today) {
        if (params == null) {
            params = AppState.ProductQueryParams.builder().build();
        }
        if (params.getDeliveryStatuses() == null) {
            params.setDeliveryStatuses(new ArrayList<>());
        }
        if (!StringUtils.hasText(params.getFromDate()) || !StringUtils.hasText(params.getToDate())) {
            params.setFromDate(today.minusDays(6).toString());
            params.setToDate(today.toString());
        }
        if (params.getSize() <= 0) {
            params.setSize(50);
        }
        if (params.getPage() < 0) {
            params.setPage(0);
        }
        if (!StringUtils.hasText(params.getInterpretation())) {
            params.setInterpretation("Default last-7-days product status lookup");
        }
        return params;
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            return String.valueOf(value);
        }
    }

    private String nullToEmpty(String value) {
        return value == null ? "" : value;
    }
}
