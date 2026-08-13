package com.meenu.activity;

import com.meenu.model.AppState;
import io.temporal.activity.ActivityInterface;
import io.temporal.activity.ActivityMethod;

@ActivityInterface
public interface NotifyEmailActivity {

    /**
     * Filters cached products, sends email via Thymeleaf template, updates reminder ledger.
     */
    @ActivityMethod
    AppState sendNotification(AppState appState);
}
