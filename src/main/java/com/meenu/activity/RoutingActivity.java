package com.meenu.activity;

import com.meenu.model.AppState;
import com.meenu.model.enums.RoutingDecision;
import io.temporal.activity.ActivityInterface;
import io.temporal.activity.ActivityMethod;

@ActivityInterface
public interface RoutingActivity {

    @ActivityMethod
    RoutingDecision route(AppState appState);
}
