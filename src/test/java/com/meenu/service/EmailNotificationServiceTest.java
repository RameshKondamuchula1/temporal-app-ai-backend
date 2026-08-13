package com.meenu.service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

class EmailNotificationServiceTest {

    @ParameterizedTest
    @ValueSource(strings = {
            "notify again",
            "Notify again",
            "send again",
            "email again",
            "resend",
            "resend email",
            "send reminder again",
            "drop remainder again",
            "reminder again",
            "notify once more",
            "send the same email again",
            "send another reminder",
            "remind them again",
            "Please notify again"
    })
    void recognizesNotifyAgainPhrases(String message) {
        assertThat(EmailNotificationService.isNotifyAgain(message)).isTrue();
    }

    @Test
    void ignoresFreshNotifyRequests() {
        assertThat(EmailNotificationService.isNotifyAgain("Notify Samsung dealer about defects")).isFalse();
        assertThat(EmailNotificationService.isNotifyAgain("Notify Amazon for pending payments")).isFalse();
        assertThat(EmailNotificationService.isNotifyAgain("show last Monday defects products")).isFalse();
    }
}
