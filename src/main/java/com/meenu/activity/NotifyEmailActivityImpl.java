package com.meenu.activity;

import com.meenu.model.AppState;
import com.meenu.service.EmailNotificationService;
import io.temporal.spring.boot.ActivityImpl;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@ActivityImpl(taskQueues = "seller-resolution-queue")
@RequiredArgsConstructor
public class NotifyEmailActivityImpl implements NotifyEmailActivity {

    private final EmailNotificationService emailNotificationService;

    @Override
    public AppState sendNotification(AppState appState) {
        return emailNotificationService.sendNotification(appState);
    }
}
