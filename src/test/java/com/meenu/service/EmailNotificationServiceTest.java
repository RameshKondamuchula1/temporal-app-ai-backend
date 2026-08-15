package com.meenu.service;

import com.meenu.agent.NotifyIntentAgent;
import com.meenu.model.AppState;
import com.meenu.model.NotificationModels;
import com.meenu.model.enums.DeliveryStatus;
import com.meenu.model.enums.NotificationKind;
import com.meenu.model.enums.PaymentStatus;
import com.meenu.model.enums.PlatformName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mail.javamail.JavaMailSender;
import org.thymeleaf.TemplateEngine;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@ExtendWith(MockitoExtension.class)
class EmailNotificationServiceTest {

    @Mock
    private NotifyIntentAgent notifyIntentAgent;
    @Mock
    private JavaMailSender mailSender;
    @Mock
    private TemplateEngine templateEngine;

    @InjectMocks
    private EmailNotificationService service;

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
    void ignoresFreshNotifyRequestsAsAgain() {
        assertThat(EmailNotificationService.isNotifyAgain("Notify Samsung dealer about defects")).isFalse();
        assertThat(EmailNotificationService.isNotifyAgain("Notify Amazon for pending payments")).isFalse();
        assertThat(EmailNotificationService.isNotifyAgain("show last Monday defects products")).isFalse();
        assertThat(EmailNotificationService.isNotifyAgain("notify")).isFalse();
        assertThat(EmailNotificationService.isNotifyAgain("notify them")).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "notify",
            "notify them",
            "notify defects",
            "notify damage",
            "send email",
            "email them",
            "notify pending payments",
            "notify payments",
            "email them for payments",
            "notify pending deliveries",
            "Notify deliveries"
    })
    void recognizesShortContextualNotify(String message) {
        assertThat(EmailNotificationService.isShortContextualNotify(message)).isTrue();
    }

    @Test
    void shortContextualNotifyRequiresNoNamedTarget() {
        assertThat(EmailNotificationService.isShortContextualNotify("Notify Samsung about defects")).isFalse();
        assertThat(EmailNotificationService.isShortContextualNotify("Notify Amazon for pending payments")).isFalse();
        assertThat(EmailNotificationService.isShortContextualNotify("notify again")).isFalse();
        assertThat(EmailNotificationService.isShortContextualNotify("show defects")).isFalse();
    }

    @Test
    void extractBrandFromProductName() {
        assertThat(EmailNotificationService.extractBrand("Samsung Galaxy S24")).isEqualTo("Samsung");
        assertThat(EmailNotificationService.extractBrand("Apple iPhone 15")).isEqualTo("Apple");
        assertThat(EmailNotificationService.extractBrand("iPhone 14 Pro")).isEqualTo("Apple");
        assertThat(EmailNotificationService.extractBrand("OnePlus 12R")).isEqualTo("OnePlus");
        assertThat(EmailNotificationService.extractBrand("OPPO Reno")).isEqualTo("Oppo");
    }

    @Test
    void expandsDealerDefectsByBrand() {
        List<AppState.ProductReport> products = List.of(
                product("Samsung Galaxy", defect(PlatformName.AMAZON)),
                product("Apple iPhone 15", defect(PlatformName.AMAZON)),
                product("OnePlus 12", defect(PlatformName.FLIPKART)),
                product("Samsung Tab", nonDefect(PlatformName.AMAZON))
        );

        List<NotificationModels.NotifyIntent> targets = service.expandTargets(
                products,
                NotificationModels.NotifyIntent.builder()
                        .kind(NotificationKind.DEALER_DEFECTS)
                        .fanOutAll(true)
                        .alsoNotifyPlatforms(true)
                        .build());

        assertThat(targets).extracting(NotificationModels.NotifyIntent::getKind)
                .contains(NotificationKind.PLATFORM_DEFECTS, NotificationKind.DEALER_DEFECTS);
        assertThat(targets.stream().filter(t -> t.getKind() == NotificationKind.DEALER_DEFECTS))
                .extracting(NotificationModels.NotifyIntent::getBrand)
                .containsExactlyInAnyOrder("Samsung", "Apple", "OnePlus");
        assertThat(targets.stream().filter(t -> t.getKind() == NotificationKind.PLATFORM_DEFECTS))
                .extracting(NotificationModels.NotifyIntent::getPlatformName)
                .containsExactlyInAnyOrder("AMAZON", "FLIPKART");
    }

    @Test
    void expandsSamsungAmazonDefectsAsOnePlatformPlusSupplier() {
        List<AppState.ProductReport> products = List.of(
                product("Samsung Galaxy S24", defect(PlatformName.AMAZON)),
                product("Samsung Tab", defect(PlatformName.AMAZON))
        );

        List<NotificationModels.NotifyIntent> targets = service.expandTargets(
                products,
                NotificationModels.NotifyIntent.builder()
                        .kind(NotificationKind.DEALER_DEFECTS)
                        .brand("Samsung")
                        .fanOutAll(true)
                        .alsoNotifyPlatforms(true)
                        .build());

        assertThat(targets).hasSize(2);
        assertThat(targets.get(0).getKind()).isEqualTo(NotificationKind.PLATFORM_DEFECTS);
        assertThat(targets.get(0).getPlatformName()).isEqualTo("AMAZON");
        assertThat(targets.get(0).getBrand()).isEqualTo("Samsung");
        assertThat(targets.get(1).getKind()).isEqualTo(NotificationKind.DEALER_DEFECTS);
        assertThat(targets.get(1).getBrand()).isEqualTo("Samsung");
    }

    @Test
    void expandsAppleDefectsAcrossPlatformsPlusSupplier() {
        List<AppState.ProductReport> products = List.of(
                product("Apple iPhone 15", defect(PlatformName.AMAZON)),
                product("Apple iPhone 14", defect(PlatformName.FLIPKART)),
                product("iPhone SE", defect(PlatformName.MEESHO))
        );

        List<NotificationModels.NotifyIntent> targets = service.expandTargets(
                products,
                NotificationModels.NotifyIntent.builder()
                        .kind(NotificationKind.DEALER_DEFECTS)
                        .brand("Apple")
                        .fanOutAll(true)
                        .alsoNotifyPlatforms(true)
                        .build());

        assertThat(targets.stream().filter(t -> t.getKind() == NotificationKind.PLATFORM_DEFECTS))
                .extracting(NotificationModels.NotifyIntent::getPlatformName)
                .containsExactlyInAnyOrder("AMAZON", "FLIPKART", "MEESHO");
        assertThat(targets.stream().filter(t -> t.getKind() == NotificationKind.DEALER_DEFECTS))
                .extracting(NotificationModels.NotifyIntent::getBrand)
                .containsExactly("Apple");
    }

    @Test
    void singleDealerTargetDoesNotDualNotifyPlatforms() {
        List<NotificationModels.NotifyIntent> targets = service.expandTargets(
                List.of(product("Samsung Galaxy", defect(PlatformName.AMAZON))),
                NotificationModels.NotifyIntent.builder()
                        .kind(NotificationKind.DEALER_DEFECTS)
                        .brand("Samsung")
                        .fanOutAll(false)
                        .alsoNotifyPlatforms(false)
                        .build());

        assertThat(targets).hasSize(1);
        assertThat(targets.get(0).getKind()).isEqualTo(NotificationKind.DEALER_DEFECTS);
        assertThat(targets.get(0).getBrand()).isEqualTo("Samsung");
    }

    @Test
    void expandsPendingPaymentsByPlatformExcludingOwnWebsite() {
        List<AppState.ProductReport> products = List.of(
                product("Samsung Galaxy", pendingPay(PlatformName.AMAZON), pendingPay(PlatformName.OWN_WEBSITE)),
                product("Apple iPhone", pendingPay(PlatformName.FLIPKART)),
                product("Oppo Reno", pendingPay(PlatformName.MEESHO))
        );

        List<NotificationModels.NotifyIntent> targets = service.expandTargets(
                products,
                NotificationModels.NotifyIntent.builder()
                        .kind(NotificationKind.PLATFORM_PENDING_PAYMENT)
                        .fanOutAll(true)
                        .build());

        assertThat(targets).extracting(NotificationModels.NotifyIntent::getPlatformName)
                .containsExactlyInAnyOrder("AMAZON", "FLIPKART", "MEESHO");
        assertThat(targets).noneMatch(t -> "OWN_WEBSITE".equals(t.getPlatformName()));
    }

    @Test
    void expandsPendingDeliveryByPlatform() {
        List<AppState.ProductReport> products = List.of(
                product("Samsung Galaxy", inTransit(PlatformName.AMAZON)),
                product("Apple iPhone", inTransit(PlatformName.AMAZON))
        );

        List<NotificationModels.NotifyIntent> targets = service.expandTargets(
                products,
                NotificationModels.NotifyIntent.builder()
                        .kind(NotificationKind.PLATFORM_PENDING_DELIVERY)
                        .fanOutAll(true)
                        .build());

        assertThat(targets).hasSize(1);
        assertThat(targets.get(0).getPlatformName()).isEqualTo("AMAZON");
    }

    @Test
    void singleTargetWhenBrandNamed() {
        List<NotificationModels.NotifyIntent> targets = service.expandTargets(
                List.of(product("Samsung Galaxy", defect(PlatformName.AMAZON))),
                NotificationModels.NotifyIntent.builder()
                        .kind(NotificationKind.DEALER_DEFECTS)
                        .brand("Samsung")
                        .fanOutAll(false)
                        .alsoNotifyPlatforms(false)
                        .build());

        assertThat(targets).hasSize(1);
        assertThat(targets.get(0).getBrand()).isEqualTo("Samsung");
    }

    private static AppState.ProductReport product(String name, AppState.PlatformOrder... orders) {
        return AppState.ProductReport.builder()
                .productName(name)
                .platforms(List.of(orders))
                .build();
    }

    private static AppState.PlatformOrder defect(PlatformName platform) {
        return AppState.PlatformOrder.builder()
                .platformName(platform)
                .productId("D-" + platform)
                .amount("100")
                .isDefect(true)
                .deliveryStatus(DeliveryStatus.RETUEN_RECEIVED)
                .paymentStatus(PaymentStatus.RECEIVED)
                .remarks("screen crack")
                .build();
    }

    private static AppState.PlatformOrder nonDefect(PlatformName platform) {
        return AppState.PlatformOrder.builder()
                .platformName(platform)
                .productId("N-" + platform)
                .amount("100")
                .isDefect(false)
                .deliveryStatus(DeliveryStatus.DELIVERED)
                .paymentStatus(PaymentStatus.RECEIVED)
                .build();
    }

    private static AppState.PlatformOrder pendingPay(PlatformName platform) {
        return AppState.PlatformOrder.builder()
                .platformName(platform)
                .productId("P-" + platform)
                .amount("200")
                .isDefect(false)
                .deliveryStatus(DeliveryStatus.DELIVERED)
                .paymentStatus(PaymentStatus.PENDING_AT_PLATFORM)
                .build();
    }

    private static AppState.PlatformOrder inTransit(PlatformName platform) {
        return AppState.PlatformOrder.builder()
                .platformName(platform)
                .productId("T-" + platform)
                .amount("150")
                .isDefect(false)
                .deliveryStatus(DeliveryStatus.IN_TRANSIT)
                .paymentStatus(PaymentStatus.RECEIVED)
                .build();
    }
}
