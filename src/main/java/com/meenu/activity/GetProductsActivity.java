package com.meenu.activity;

import com.meenu.model.AppState;
import io.temporal.activity.ActivityInterface;
import io.temporal.activity.ActivityMethod;

@ActivityInterface
public interface GetProductsActivity {

    @ActivityMethod
    AppState getProducts(AppState appState);
}
