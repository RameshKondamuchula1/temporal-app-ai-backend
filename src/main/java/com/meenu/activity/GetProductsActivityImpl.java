package com.meenu.activity;

import com.meenu.adapter.ProductQueryAdapter;
import com.meenu.model.AppState;
import io.temporal.spring.boot.ActivityImpl;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@ActivityImpl(taskQueues = "seller-resolution-queue")
@RequiredArgsConstructor
public class GetProductsActivityImpl implements GetProductsActivity {

    private final ProductQueryAdapter productQueryAdapter;

    @Override
    public AppState getProducts(AppState appState) {
        try {
            return productQueryAdapter.fetchProducts(appState);
        } catch (Exception ex) {
            log.error("Failed to fetch products for message={}", appState.getUserMessage(), ex);
            appState.setErrorMessage(ex.getMessage());
            appState.setAssistantMessage(
                    "I could not fetch products right now. Please refine your query or try again.");
            return appState;
        }
    }
}
