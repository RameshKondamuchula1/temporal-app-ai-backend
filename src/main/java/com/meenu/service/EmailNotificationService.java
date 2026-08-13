package com.meenu.service;

import com.meenu.agent.NotifyIntentAgent;
import com.meenu.model.AppState;
import com.meenu.model.NotificationModels;
import com.meenu.model.enums.DeliveryStatus;
import com.meenu.model.enums.NotificationKind;
import com.meenu.model.enums.PaymentStatus;
import com.meenu.model.enums.PlatformName;
import jakarta.mail.internet.MimeMessage;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;
import org.springframework.util.CollectionUtils;
import org.springframework.util.StringUtils;
import org.thymeleaf.TemplateEngine;
import org.thymeleaf.context.Context;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class EmailNotificationService {

    private static final List<String> DEALER_COLUMNS = List.of(
            "S.NO", "ProductName", "ProductId", "amount", "Returned From platform", "reason or description of the defect");

    private static final List<String> PLATFORM_COLUMNS = List.of(
            "S.NO", "ProductName", "ProductId", "amount", "Platform", "Payment Status", "remarks");

    private final NotifyIntentAgent notifyIntentAgent;
    private final JavaMailSender mailSender;
    private final TemplateEngine templateEngine;

    @Value("${meenu.mail.from:meenu@seller.local}")
    private String fromAddress;

    @Value("${meenu.mail.test-recipient:local_test@seller.com}")
    private String testRecipient;

    public AppState sendNotification(AppState appState) {
        if (appState == null) {
            return AppState.builder()
                    .assistantMessage("Unable to send notification: empty workflow state.")
                    .errorMessage("Empty app state")
                    .build();
        }

        if (CollectionUtils.isEmpty(appState.getProducts())) {
            appState.setAssistantMessage(
                    "No product data is loaded in this conversation yet. "
                            + "Please fetch orders first (for example defects or pending payments), "
                            + "then ask me to notify the dealer or platform.");
            appState.setErrorMessage("No cached products for notification");
            appState.setLastNotification(null);
            return appState;
        }

        NotificationModels.NotifyIntent intent = resolveIntent(appState);

        if (intent == null || intent.getKind() == null) {
            if (isNotifyAgain(appState.getUserMessage()) && appState.getLastNotifyIntent() == null) {
                appState.setAssistantMessage(
                        "There is no previous notification in this conversation to send again. "
                                + "First notify a dealer or platform "
                                + "(for example: Notify Samsung dealer about defects), then say notify again.");
            } else {
                appState.setAssistantMessage(
                        "I could not determine who to notify or what the reminder is about. "
                                + "Try: Notify Samsung dealer about defects, or Notify Amazon for pending payments. "
                                + "After one notification, you can say notify again.");
            }
            appState.setErrorMessage("Unable to extract notify intent");
            return appState;
        }

        appState.setLastNotifyIntent(intent);

        List<NotificationModels.NotificationRow> rows = buildRows(appState.getProducts(), intent);
        if (rows.isEmpty()) {
            appState.setAssistantMessage(buildEmptyFilterMessage(intent));
            appState.setErrorMessage("No matching rows for notification");
            appState.setLastNotification(NotificationModels.NotificationResult.builder()
                    .kind(intent.getKind())
                    .recipientEmail(testRecipient)
                    .recipientLabel(resolveRecipientLabel(intent))
                    .sent(false)
                    .rows(new ArrayList<>())
                    .columns(new ArrayList<>(columnsFor(intent.getKind())))
                    .errorMessage("No matching rows")
                    .build());
            return appState;
        }

        String fingerprint = buildFingerprint(intent, rows);
        int reminderNumber = nextReminderNumber(appState, fingerprint);
        String recipientLabel = resolveRecipientLabel(intent);
        String subject = buildSubject(intent, reminderNumber);
        String contextMessage = buildContextMessage(intent, rows.size(), reminderNumber);

        NotificationModels.NotificationResult result = NotificationModels.NotificationResult.builder()
                .kind(intent.getKind())
                .recipientEmail(testRecipient)
                .recipientLabel(recipientLabel)
                .subject(subject)
                .contextMessage(contextMessage)
                .reminderNumber(reminderNumber)
                .fingerprint(fingerprint)
                .columns(new ArrayList<>(columnsFor(intent.getKind())))
                .rows(rows)
                .sent(false)
                .build();

        try {
            sendEmail(result, intent.getKind());
            result.setSent(true);
            recordReminder(appState, fingerprint, reminderNumber);
            appState.setLastNotification(result);
            appState.setAssistantMessage(buildSuccessMessage(result));
            appState.setErrorMessage(null);
            log.info(
                    "Sent {} Reminder {} to {} ({} rows) for workflow {}",
                    result.getKind(),
                    reminderNumber,
                    testRecipient,
                    rows.size(),
                    appState.getWorkflowId());
        } catch (Exception ex) {
            log.error("Failed to send notification email", ex);
            result.setSent(false);
            result.setErrorMessage(ex.getMessage());
            appState.setLastNotification(result);
            appState.setAssistantMessage(
                    "I prepared the notification table but failed to send the email: " + ex.getMessage()
                            + ". Check MailHog / SMTP settings.");
            appState.setErrorMessage("Email send failed");
        }

        return appState;
    }

    private NotificationModels.NotifyIntent resolveIntent(AppState appState) {
        String userMessage = appState.getUserMessage() == null ? "" : appState.getUserMessage().trim();

        // Deterministic path for short "notify again" follow-ups when prior intent is known.
        if (isNotifyAgain(userMessage) && appState.getLastNotifyIntent() != null
                && appState.getLastNotifyIntent().getKind() != null) {
            NotificationModels.NotifyIntent previous = appState.getLastNotifyIntent();
            return NotificationModels.NotifyIntent.builder()
                    .kind(previous.getKind())
                    .brand(previous.getBrand())
                    .platformName(previous.getPlatformName())
                    .interpretation("Resend previous notification ("
                            + previous.getKind()
                            + (StringUtils.hasText(previous.getBrand()) ? ", " + previous.getBrand() : "")
                            + (StringUtils.hasText(previous.getPlatformName()) ? ", " + previous.getPlatformName() : "")
                            + ")")
                    .build();
        }

        String lastIntentJson = summarizeLastIntent(appState.getLastNotifyIntent());
        NotificationModels.NotifyIntent extracted = notifyIntentAgent.extractIntent(
                userMessage,
                appState.getPreviousMessage() == null ? "" : appState.getPreviousMessage(),
                lastIntentJson);

        // If LLM missed an "again" follow-up but we still have prior intent, reuse it.
        if ((extracted == null || extracted.getKind() == null)
                && isNotifyAgain(userMessage)
                && appState.getLastNotifyIntent() != null) {
            return resolveIntentFromPrevious(appState.getLastNotifyIntent());
        }

        return extracted;
    }

    private NotificationModels.NotifyIntent resolveIntentFromPrevious(NotificationModels.NotifyIntent previous) {
        return NotificationModels.NotifyIntent.builder()
                .kind(previous.getKind())
                .brand(previous.getBrand())
                .platformName(previous.getPlatformName())
                .interpretation("Resend previous notification")
                .build();
    }

    static boolean isNotifyAgain(String message) {
        if (!StringUtils.hasText(message)) {
            return false;
        }
        String normalized = message.trim().toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
        if (normalized.startsWith("resend")
                || normalized.equals("send another reminder")
                || normalized.equals("send another remainder")) {
            return true;
        }
        boolean againCue = normalized.contains("again")
                || normalized.contains("once more")
                || normalized.contains("same email")
                || normalized.contains("same notification")
                || normalized.contains("same reminder")
                || normalized.contains("same remainder");
        if (!againCue) {
            return false;
        }
        return normalized.contains("notify")
                || normalized.contains("send")
                || normalized.contains("email")
                || normalized.contains("remind")
                || normalized.contains("reminder")
                || normalized.contains("remainder")
                || normalized.contains("drop");
    }

    private String summarizeLastIntent(NotificationModels.NotifyIntent intent) {
        if (intent == null || intent.getKind() == null) {
            return "";
        }
        return "{"
                + "\"kind\":\"" + intent.getKind() + "\","
                + "\"brand\":" + jsonStringOrNull(intent.getBrand()) + ","
                + "\"platformName\":" + jsonStringOrNull(intent.getPlatformName())
                + "}";
    }

    private String jsonStringOrNull(String value) {
        if (!StringUtils.hasText(value)) {
            return "null";
        }
        return "\"" + value.replace("\"", "\\\"") + "\"";
    }

    private void sendEmail(NotificationModels.NotificationResult result, NotificationKind kind) throws Exception {
        Context context = new Context();
        context.setVariable("subject", result.getSubject());
        context.setVariable("contextMessage", result.getContextMessage());
        context.setVariable("reminderNumber", result.getReminderNumber());
        context.setVariable("recipientLabel", result.getRecipientLabel());
        context.setVariable("recipientEmail", result.getRecipientEmail());
        context.setVariable("rows", result.getRows());
        context.setVariable("actionGuidance", actionGuidance(kind));

        String template = kind == NotificationKind.DEALER_DEFECTS
                ? "email/dealer-defect"
                : "email/platform-pending";
        String html = templateEngine.process(template, context);

        MimeMessage message = mailSender.createMimeMessage();
        MimeMessageHelper helper = new MimeMessageHelper(message, true, StandardCharsets.UTF_8.name());
        helper.setFrom(fromAddress);
        helper.setTo(result.getRecipientEmail());
        helper.setSubject(result.getSubject());
        helper.setText(html, true);
        mailSender.send(message);
    }

    private List<NotificationModels.NotificationRow> buildRows(
            List<AppState.ProductReport> products,
            NotificationModels.NotifyIntent intent) {

        List<NotificationModels.NotificationRow> rows = new ArrayList<>();
        int sno = 1;

        for (AppState.ProductReport product : products) {
            if (product == null || CollectionUtils.isEmpty(product.getPlatforms())) {
                continue;
            }
            for (AppState.PlatformOrder order : product.getPlatforms()) {
                if (order == null || !matches(product, order, intent)) {
                    continue;
                }
                rows.add(NotificationModels.NotificationRow.builder()
                        .sno(sno++)
                        .productName(product.getProductName())
                        .productId(order.getProductId())
                        .amount(order.getAmount())
                        .platformName(order.getPlatformName() == null ? "" : order.getPlatformName().name())
                        .paymentStatus(order.getPaymentStatus() == null ? "" : order.getPaymentStatus().name())
                        .remarks(order.getRemarks())
                        .defectReason(StringUtils.hasText(order.getRemarks()) ? order.getRemarks() : "Defect reported")
                        .build());
            }
        }

        rows.sort(Comparator.comparing(NotificationModels.NotificationRow::getProductName, String.CASE_INSENSITIVE_ORDER)
                .thenComparing(NotificationModels.NotificationRow::getProductId, Comparator.nullsLast(String::compareTo)));
        for (int i = 0; i < rows.size(); i++) {
            rows.get(i).setSno(i + 1);
        }
        return rows;
    }

    private boolean matches(
            AppState.ProductReport product,
            AppState.PlatformOrder order,
            NotificationModels.NotifyIntent intent) {

        return switch (intent.getKind()) {
            case DEALER_DEFECTS -> order.isDefect() && brandMatches(product.getProductName(), intent.getBrand());
            case PLATFORM_PENDING_PAYMENT -> platformMatches(order.getPlatformName(), intent.getPlatformName())
                    && order.getPaymentStatus() == PaymentStatus.PENDING_AT_PLATFORM;
            case PLATFORM_PENDING_DELIVERY -> platformMatches(order.getPlatformName(), intent.getPlatformName())
                    && order.getDeliveryStatus() == DeliveryStatus.IN_TRANSIT;
            case PLATFORM_PENDING_RETURN -> platformMatches(order.getPlatformName(), intent.getPlatformName())
                    && (order.getDeliveryStatus() == DeliveryStatus.WAITING_FOR_RETURN_PICKUP
                    || order.getDeliveryStatus() == DeliveryStatus.RETURN_IN_TRANSIT);
        };
    }

    private boolean brandMatches(String productName, String brand) {
        if (!StringUtils.hasText(productName) || !StringUtils.hasText(brand)) {
            return false;
        }
        return productName.toLowerCase(Locale.ROOT).contains(brand.trim().toLowerCase(Locale.ROOT));
    }

    private boolean platformMatches(PlatformName orderPlatform, String requested) {
        if (orderPlatform == null || !StringUtils.hasText(requested)) {
            return false;
        }
        String normalized = requested.trim().toUpperCase(Locale.ROOT)
                .replace(' ', '_')
                .replace("-", "_");
        if (normalized.endsWith("_PLATFORM")) {
            normalized = normalized.substring(0, normalized.length() - "_PLATFORM".length());
        }
        return orderPlatform.name().equals(normalized)
                || orderPlatform.name().contains(normalized)
                || normalized.contains(orderPlatform.name());
    }

    private String buildFingerprint(NotificationModels.NotifyIntent intent, List<NotificationModels.NotificationRow> rows) {
        String ids = rows.stream()
                .map(NotificationModels.NotificationRow::getProductId)
                .filter(Objects::nonNull)
                .sorted()
                .collect(Collectors.joining("|"));
        return intent.getKind() + "::"
                + nullSafe(intent.getBrand()) + "::"
                + nullSafe(intent.getPlatformName()) + "::"
                + ids;
    }

    private int nextReminderNumber(AppState appState, String fingerprint) {
        NotificationModels.ReminderLedger ledger = appState.getReminderLedger();
        if (ledger == null || ledger.getCountsByFingerprint() == null) {
            return 1;
        }
        Integer previous = ledger.getCountsByFingerprint().get(fingerprint);
        return previous == null ? 1 : previous + 1;
    }

    private void recordReminder(AppState appState, String fingerprint, int reminderNumber) {
        NotificationModels.ReminderLedger ledger = appState.getReminderLedger();
        if (ledger == null) {
            ledger = NotificationModels.ReminderLedger.builder().countsByFingerprint(new HashMap<>()).build();
            appState.setReminderLedger(ledger);
        }
        if (ledger.getCountsByFingerprint() == null) {
            ledger.setCountsByFingerprint(new HashMap<>());
        }
        ledger.getCountsByFingerprint().put(fingerprint, reminderNumber);
    }

    private String resolveRecipientLabel(NotificationModels.NotifyIntent intent) {
        if (intent.getKind() == NotificationKind.DEALER_DEFECTS) {
            return (StringUtils.hasText(intent.getBrand()) ? intent.getBrand() : "Brand") + " dealer";
        }
        String platform = StringUtils.hasText(intent.getPlatformName()) ? intent.getPlatformName() : "Platform";
        return platform + " platform";
    }

    private String buildSubject(NotificationModels.NotifyIntent intent, int reminderNumber) {
        String prefix = "Reminder " + reminderNumber + ": ";
        return switch (intent.getKind()) {
            case DEALER_DEFECTS -> prefix + "Defect products requiring replacement — "
                    + (StringUtils.hasText(intent.getBrand()) ? intent.getBrand() : "Dealer");
            case PLATFORM_PENDING_PAYMENT -> prefix + "Pending payments at "
                    + nullSafe(intent.getPlatformName());
            case PLATFORM_PENDING_DELIVERY -> prefix + "Pending deliveries at "
                    + nullSafe(intent.getPlatformName());
            case PLATFORM_PENDING_RETURN -> prefix + "Pending return deliveries at "
                    + nullSafe(intent.getPlatformName());
        };
    }

    private String buildContextMessage(NotificationModels.NotifyIntent intent, int rowCount, int reminderNumber) {
        String base = switch (intent.getKind()) {
            case DEALER_DEFECTS -> "This is a seller operations notice about defective products for "
                    + resolveRecipientLabel(intent)
                    + ". Please contact the dealer for replacement of the listed items.";
            case PLATFORM_PENDING_PAYMENT -> "This is a follow-up about orders with payment status PENDING_AT_PLATFORM on "
                    + nullSafe(intent.getPlatformName()) + ".";
            case PLATFORM_PENDING_DELIVERY -> "This is a follow-up about orders still IN_TRANSIT (pending delivery) on "
                    + nullSafe(intent.getPlatformName()) + ".";
            case PLATFORM_PENDING_RETURN -> "This is a follow-up about pending return deliveries "
                    + "(WAITING_FOR_RETURN_PICKUP / RETURN_IN_TRANSIT) on "
                    + nullSafe(intent.getPlatformName()) + ".";
        };
        return base + " Included rows: " + rowCount + ". Reminder sequence: Reminder " + reminderNumber + ".";
    }

    private String actionGuidance(NotificationKind kind) {
        return switch (kind) {
            case DEALER_DEFECTS -> "Please arrange replacement for the defective items listed below.";
            case PLATFORM_PENDING_PAYMENT -> "Please release or update the pending platform payouts listed below.";
            case PLATFORM_PENDING_DELIVERY -> "Please expedite or update the pending in-transit deliveries listed below.";
            case PLATFORM_PENDING_RETURN -> "Please complete pickup / return transit for the items listed below.";
        };
    }

    private String buildSuccessMessage(NotificationModels.NotificationResult result) {
        return "Notification sent (" + "Reminder " + result.getReminderNumber() + ") to "
                + result.getRecipientLabel() + " at " + result.getRecipientEmail()
                + " with " + result.getRows().size() + " row(s). "
                + "Open Notification table for the emailed details. "
                + "Cached order data remains available if you want to notify someone else.";
    }

    private String buildEmptyFilterMessage(NotificationModels.NotifyIntent intent) {
        return switch (intent.getKind()) {
            case DEALER_DEFECTS -> "No defect products found for "
                    + (StringUtils.hasText(intent.getBrand()) ? intent.getBrand() : "that brand")
                    + " in the loaded data. Fetch defect orders first, then retry.";
            case PLATFORM_PENDING_PAYMENT -> "No PENDING_AT_PLATFORM orders found for "
                    + nullSafe(intent.getPlatformName()) + " in the loaded data.";
            case PLATFORM_PENDING_DELIVERY -> "No IN_TRANSIT orders found for "
                    + nullSafe(intent.getPlatformName()) + " in the loaded data.";
            case PLATFORM_PENDING_RETURN -> "No pending return orders found for "
                    + nullSafe(intent.getPlatformName()) + " in the loaded data.";
        };
    }

    private List<String> columnsFor(NotificationKind kind) {
        return kind == NotificationKind.DEALER_DEFECTS ? DEALER_COLUMNS : PLATFORM_COLUMNS;
    }

    private String nullSafe(String value) {
        return value == null ? "" : value;
    }
}
