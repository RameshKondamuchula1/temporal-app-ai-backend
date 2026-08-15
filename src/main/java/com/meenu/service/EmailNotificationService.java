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
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class EmailNotificationService {

    private static final List<String> DEALER_COLUMNS = List.of(
            "S.NO", "ProductName", "ProductId", "amount", "Returned From platform", "reason or description of the defect");

    private static final List<String> PLATFORM_COLUMNS = List.of(
            "S.NO", "ProductName", "ProductId", "amount", "Platform", "Payment Status", "remarks");

    private static final List<String> PLATFORM_DEFECT_COLUMNS = List.of(
            "S.NO", "ProductName", "ProductId", "amount", "Platform", "Delivery Status", "reason or remarks");

    /**
     * Known handset brands for fan-out grouping. Longer aliases first for matching.
     * iPhone / Pixel map to Apple / Google via {@link #canonicalBrand(String)}.
     */
    private static final List<String> KNOWN_BRANDS = List.of(
            "OnePlus", "Samsung", "Apple", "iPhone", "Oppo", "OPPO", "Vivo", "Xiaomi", "Redmi",
            "Realme", "Google", "Pixel", "Motorola", "Nokia", "Nothing", "Honor", "Huawei",
            "IQOO", "iQOO", "Poco", "POCO", "Infinix", "Tecno", "Lava", "Micromax");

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
                            + "then ask me to notify (for example: notify / notify them / send email).");
            appState.setErrorMessage("No cached products for notification");
            appState.setLastNotification(null);
            appState.setLastNotificationBatch(null);
            return appState;
        }

        NotificationModels.NotifyIntent plan = resolveIntent(appState);

        if (plan == null || plan.getKind() == null) {
            if (isNotifyAgain(appState.getUserMessage()) && appState.getLastNotifyIntent() == null) {
                appState.setAssistantMessage(
                        "There is no previous notification in this conversation to send again. "
                                + "First load orders, then say notify (or notify Samsung / Notify Amazon…), "
                                + "then you can say notify again.");
            } else {
                appState.setAssistantMessage(
                        "I could not determine who to notify or what the reminder is about. "
                                + "After loading defects, say notify / notify them / notify defects to email each dealer. "
                                + "After pending payments/deliveries, say notify to email each platform. "
                                + "Or name a target: Notify Samsung dealer about defects, Notify Amazon for pending payments.");
            }
            appState.setErrorMessage("Unable to extract notify intent");
            return appState;
        }

        List<NotificationModels.NotifyIntent> targets = expandTargets(appState.getProducts(), plan);
        if (targets.isEmpty()) {
            appState.setAssistantMessage(buildEmptyFilterMessage(plan));
            appState.setErrorMessage("No matching rows for notification");
            appState.setLastNotification(null);
            appState.setLastNotificationBatch(null);
            return appState;
        }

        // Remember the plan (including dual fan-out) so "notify again" repeats the same grouping.
        appState.setLastNotifyIntent(NotificationModels.NotifyIntent.builder()
                .kind(plan.getKind())
                .brand(plan.getBrand())
                .platformName(plan.getPlatformName())
                .fanOutAll(targets.size() > 1 || Boolean.TRUE.equals(plan.getFanOutAll()))
                .alsoNotifyPlatforms(plan.getAlsoNotifyPlatforms())
                .interpretation(plan.getInterpretation())
                .build());

        List<NotificationModels.NotificationResult> results = new ArrayList<>();
        for (NotificationModels.NotifyIntent target : targets) {
            results.add(sendOne(appState, target));
        }

        NotificationModels.NotificationBatch batch = buildBatch(results, plan);
        appState.setLastNotificationBatch(batch);
        appState.setLastNotification(pickPrimaryResult(results));
        appState.setAssistantMessage(batch.getOverviewMessage());
        appState.setErrorMessage(batch.getEmailsSent() == 0 ? "No emails sent" : null);

        log.info(
                "Notify fan-out kind={} targets={} sent={} failed={} workflow={}",
                plan.getKind(),
                targets.size(),
                batch.getEmailsSent(),
                batch.getEmailsFailed(),
                appState.getWorkflowId());

        return appState;
    }

    private NotificationModels.NotificationResult sendOne(
            AppState appState, NotificationModels.NotifyIntent intent) {

        List<NotificationModels.NotificationRow> rows = buildRows(appState.getProducts(), intent);
        if (rows.isEmpty()) {
            return NotificationModels.NotificationResult.builder()
                    .kind(intent.getKind())
                    .recipientEmail(testRecipient)
                    .recipientLabel(resolveRecipientLabel(intent))
                    .sent(false)
                    .rows(new ArrayList<>())
                    .columns(new ArrayList<>(columnsFor(intent.getKind())))
                    .errorMessage("No matching rows")
                    .build();
        }

        String fingerprint = buildFingerprint(intent, rows);
        int reminderNumber = nextReminderNumber(appState, fingerprint);
        NotificationModels.NotificationResult result = NotificationModels.NotificationResult.builder()
                .kind(intent.getKind())
                .recipientEmail(testRecipient)
                .recipientLabel(resolveRecipientLabel(intent))
                .subject(buildSubject(intent, reminderNumber))
                .contextMessage(buildContextMessage(intent, rows.size(), reminderNumber))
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
        } catch (Exception ex) {
            log.error("Failed to send notification email to {}", result.getRecipientLabel(), ex);
            result.setSent(false);
            result.setErrorMessage(ex.getMessage());
        }
        return result;
    }

    private NotificationModels.NotificationBatch buildBatch(
            List<NotificationModels.NotificationResult> results,
            NotificationModels.NotifyIntent plan) {

        int sent = (int) results.stream().filter(NotificationModels.NotificationResult::isSent).count();
        int failed = results.size() - sent;
        int totalRows = results.stream()
                .filter(NotificationModels.NotificationResult::isSent)
                .mapToInt(r -> r.getRows() == null ? 0 : r.getRows().size())
                .sum();

        String overview = buildOverviewMessage(results, plan, sent, failed, totalRows);
        return NotificationModels.NotificationBatch.builder()
                .overviewMessage(overview)
                .emailsAttempted(results.size())
                .emailsSent(sent)
                .emailsFailed(failed)
                .totalRows(totalRows)
                .results(results)
                .build();
    }

    private String buildOverviewMessage(
            List<NotificationModels.NotificationResult> results,
            NotificationModels.NotifyIntent plan,
            int sent,
            int failed,
            int totalRows) {

        if (results.isEmpty()) {
            return "No notifications were prepared.";
        }

        String topic = resolveOverviewTopic(plan, results);

        StringBuilder sb = new StringBuilder();
        if (results.size() == 1) {
            NotificationModels.NotificationResult only = results.get(0);
            if (only.isSent()) {
                sb.append("Notification sent (Reminder ").append(only.getReminderNumber()).append(") to ")
                        .append(only.getRecipientLabel()).append(" at ").append(only.getRecipientEmail())
                        .append(" with ").append(only.getRows().size()).append(" row(s).");
            } else {
                sb.append("Could not send notification to ").append(only.getRecipientLabel()).append(": ")
                        .append(StringUtils.hasText(only.getErrorMessage()) ? only.getErrorMessage() : "unknown error");
            }
        } else {
            sb.append("Notification overview (").append(topic).append("): ")
                    .append(sent).append(" email(s) sent");
            if (failed > 0) {
                sb.append(", ").append(failed).append(" failed");
            }
            sb.append(", ").append(totalRows).append(" total row(s).\n");
            for (NotificationModels.NotificationResult r : results) {
                sb.append("• ").append(r.isSent() ? "Sent" : "Failed")
                        .append(" — ").append(r.getRecipientLabel())
                        .append(" (Reminder ").append(r.getReminderNumber()).append(", ")
                        .append(r.getRows() == null ? 0 : r.getRows().size()).append(" rows)");
                if (!r.isSent() && StringUtils.hasText(r.getErrorMessage())) {
                    sb.append(": ").append(r.getErrorMessage());
                }
                sb.append('\n');
            }
            sb.append("Open Notification table to inspect each emailed group. ");
        }

        sb.append(" Cached order data remains available — say notify again to resend the same grouping.");
        return sb.toString().trim();
    }

    private String resolveOverviewTopic(
            NotificationModels.NotifyIntent plan,
            List<NotificationModels.NotificationResult> results) {
        boolean hasDealer = results.stream().anyMatch(r -> r.getKind() == NotificationKind.DEALER_DEFECTS);
        boolean hasPlatformDefect = results.stream().anyMatch(r -> r.getKind() == NotificationKind.PLATFORM_DEFECTS);
        if (hasDealer && hasPlatformDefect) {
            return "defect dual alerts (platforms + supplier)";
        }
        return switch (plan.getKind()) {
            case DEALER_DEFECTS -> "defect / damage dealer alerts";
            case PLATFORM_DEFECTS -> "platform defect / delivery alerts";
            case PLATFORM_PENDING_PAYMENT -> "pending payment platform alerts";
            case PLATFORM_PENDING_DELIVERY -> "pending delivery platform alerts";
            case PLATFORM_PENDING_RETURN -> "pending return platform alerts";
        };
    }

    private NotificationModels.NotificationResult pickPrimaryResult(
            List<NotificationModels.NotificationResult> results) {
        return results.stream()
                .filter(NotificationModels.NotificationResult::isSent)
                .findFirst()
                .orElse(results.isEmpty() ? null : results.get(0));
    }

    private NotificationModels.NotifyIntent resolveIntent(AppState appState) {
        String userMessage = appState.getUserMessage() == null ? "" : appState.getUserMessage().trim();

        if (isNotifyAgain(userMessage) && appState.getLastNotifyIntent() != null
                && appState.getLastNotifyIntent().getKind() != null) {
            NotificationModels.NotifyIntent previous = appState.getLastNotifyIntent();
            return NotificationModels.NotifyIntent.builder()
                    .kind(previous.getKind())
                    .brand(previous.getBrand())
                    .platformName(previous.getPlatformName())
                    .fanOutAll(previous.getFanOutAll())
                    .alsoNotifyPlatforms(previous.getAlsoNotifyPlatforms())
                    .interpretation("Resend previous notification grouping ("
                            + previous.getKind()
                            + (Boolean.TRUE.equals(previous.getFanOutAll()) ? ", fan-out" : "")
                            + (Boolean.TRUE.equals(previous.getAlsoNotifyPlatforms()) ? ", platforms+supplier" : "")
                            + ")")
                    .build();
        }

        // Short follow-ups ("notify", "notify them", "send email"…) — use last query + cache, fan out.
        if (isShortContextualNotify(userMessage)) {
            NotificationKind kind = inferKindFromMessage(userMessage);
            if (kind == null) {
                kind = inferKindFromContext(appState);
            }
            if (kind != null) {
                String brandHint = resolveBrandHint(appState);
                boolean defectDual = kind == NotificationKind.DEALER_DEFECTS
                        || kind == NotificationKind.PLATFORM_DEFECTS;
                return NotificationModels.NotifyIntent.builder()
                        .kind(defectDual ? NotificationKind.DEALER_DEFECTS : kind)
                        .brand(defectDual ? brandHint : null)
                        .fanOutAll(true)
                        .alsoNotifyPlatforms(defectDual ? Boolean.TRUE : null)
                        .interpretation(defectDual
                                ? "Contextual defect dual notify (platforms + supplier"
                                        + (StringUtils.hasText(brandHint) ? ": " + brandHint : "s")
                                        + ")"
                                : "Contextual notify from prior product query (" + kind + "), fan-out")
                        .build();
            }
        }

        String lastIntentJson = summarizeLastIntent(appState.getLastNotifyIntent());
        String lastQueryJson = summarizeLastQueryParams(appState.getLastQueryParams());
        NotificationModels.NotifyIntent extracted = notifyIntentAgent.extractIntent(
                userMessage,
                appState.getPreviousMessage() == null ? "" : appState.getPreviousMessage(),
                appState.getPreviousUserMessage() == null ? "" : appState.getPreviousUserMessage(),
                lastQueryJson,
                lastIntentJson);

        if ((extracted == null || extracted.getKind() == null)
                && isNotifyAgain(userMessage)
                && appState.getLastNotifyIntent() != null) {
            return resolveIntentFromPrevious(appState.getLastNotifyIntent());
        }

        if (extracted != null && extracted.getKind() != null) {
            if (extracted.getKind() == NotificationKind.DEALER_DEFECTS
                    || extracted.getKind() == NotificationKind.PLATFORM_DEFECTS) {
                // Defect short / fan-out → dual op (platforms + supplier) unless explicitly single-target.
                boolean dual = Boolean.TRUE.equals(extracted.getAlsoNotifyPlatforms())
                        || Boolean.TRUE.equals(extracted.getFanOutAll())
                        || (!StringUtils.hasText(extracted.getBrand()) && !StringUtils.hasText(extracted.getPlatformName()));
                if (dual) {
                    extracted.setKind(NotificationKind.DEALER_DEFECTS);
                    extracted.setFanOutAll(true);
                    extracted.setAlsoNotifyPlatforms(true);
                    if (!StringUtils.hasText(extracted.getBrand())) {
                        extracted.setBrand(resolveBrandHint(appState));
                    }
                }
                return extracted;
            }
            boolean needsFanOut = Boolean.TRUE.equals(extracted.getFanOutAll())
                    || !StringUtils.hasText(extracted.getPlatformName());
            if (needsFanOut) {
                extracted.setFanOutAll(true);
                extracted.setPlatformName(null);
            }
            return extracted;
        }

        // Fallback: any notify-looking message with loaded products → contextual fan-out.
        if (looksLikeNotify(userMessage)) {
            NotificationKind kind = inferKindFromContext(appState);
            if (kind != null) {
                String brandHint = resolveBrandHint(appState);
                boolean defectDual = kind == NotificationKind.DEALER_DEFECTS;
                return NotificationModels.NotifyIntent.builder()
                        .kind(kind)
                        .brand(defectDual ? brandHint : null)
                        .fanOutAll(true)
                        .alsoNotifyPlatforms(defectDual ? Boolean.TRUE : null)
                        .interpretation(defectDual
                                ? "Fallback defect dual fan-out (platforms + supplier)"
                                : "Fallback contextual fan-out (" + kind + ")")
                        .build();
            }
        }

        return extracted;
    }

    private NotificationModels.NotifyIntent resolveIntentFromPrevious(NotificationModels.NotifyIntent previous) {
        return NotificationModels.NotifyIntent.builder()
                .kind(previous.getKind())
                .brand(previous.getBrand())
                .platformName(previous.getPlatformName())
                .fanOutAll(previous.getFanOutAll())
                .alsoNotifyPlatforms(previous.getAlsoNotifyPlatforms())
                .interpretation("Resend previous notification")
                .build();
    }

    /** Prefer brand from last product query (e.g. Samsung / Apple). */
    private String resolveBrandHint(AppState appState) {
        AppState.ProductQueryParams params = appState.getLastQueryParams();
        if (params != null && StringUtils.hasText(params.getProductName())) {
            String fromQuery = extractBrand(params.getProductName());
            if (StringUtils.hasText(fromQuery)) {
                return fromQuery;
            }
            return params.getProductName().trim();
        }
        if (StringUtils.hasText(appState.getPreviousUserMessage())) {
            for (String brand : KNOWN_BRANDS) {
                if (appState.getPreviousUserMessage().toLowerCase(Locale.ROOT)
                        .contains(brand.toLowerCase(Locale.ROOT))) {
                    return canonicalBrand(brand);
                }
            }
        }
        return null;
    }

    /**
     * Expand a plan into concrete email targets.
     * Defect short-notify dual op: one {@link NotificationKind#PLATFORM_DEFECTS} email per marketplace
     * (excluding OWN_WEBSITE), then dealer/supplier email(s).
     */
    List<NotificationModels.NotifyIntent> expandTargets(
            List<AppState.ProductReport> products,
            NotificationModels.NotifyIntent plan) {

        if (plan.getKind() == NotificationKind.DEALER_DEFECTS
                || plan.getKind() == NotificationKind.PLATFORM_DEFECTS) {
            return expandDefectDualTargets(products, plan);
        }

        boolean fanOut = Boolean.TRUE.equals(plan.getFanOutAll())
                || !StringUtils.hasText(plan.getPlatformName());

        if (!fanOut) {
            return List.of(plan);
        }

        Set<String> platforms = discoverPlatforms(products, plan.getKind(), null);
        List<NotificationModels.NotifyIntent> intents = new ArrayList<>();
        for (String platform : platforms) {
            intents.add(NotificationModels.NotifyIntent.builder()
                    .kind(plan.getKind())
                    .platformName(platform)
                    .fanOutAll(false)
                    .interpretation("Fan-out platform notify: " + platform)
                    .build());
        }
        return intents;
    }

    /**
     * Task1/Task2: platforms get defect+delivery emails; supplier gets defect replacement email.
     * Brand from the prior query scopes both (Samsung-only or Apple-only). If brand unknown, all brands.
     */
    private List<NotificationModels.NotifyIntent> expandDefectDualTargets(
            List<AppState.ProductReport> products,
            NotificationModels.NotifyIntent plan) {

        List<NotificationModels.NotifyIntent> intents = new ArrayList<>();
        String brandScope = StringUtils.hasText(plan.getBrand()) ? plan.getBrand().trim() : null;
        boolean dual = Boolean.TRUE.equals(plan.getAlsoNotifyPlatforms())
                || Boolean.TRUE.equals(plan.getFanOutAll())
                || plan.getKind() == NotificationKind.PLATFORM_DEFECTS;

        // Explicit single dealer target without dual flag → one dealer email only.
        if (!dual && StringUtils.hasText(brandScope) && plan.getKind() == NotificationKind.DEALER_DEFECTS) {
            return List.of(NotificationModels.NotifyIntent.builder()
                    .kind(NotificationKind.DEALER_DEFECTS)
                    .brand(brandScope)
                    .fanOutAll(false)
                    .alsoNotifyPlatforms(false)
                    .interpretation(plan.getInterpretation())
                    .build());
        }

        if (dual) {
            Set<String> platforms = discoverPlatforms(products, NotificationKind.PLATFORM_DEFECTS, brandScope);
            for (String platform : platforms) {
                intents.add(NotificationModels.NotifyIntent.builder()
                        .kind(NotificationKind.PLATFORM_DEFECTS)
                        .platformName(platform)
                        .brand(brandScope)
                        .fanOutAll(false)
                        .interpretation("Platform defect/delivery notify: " + platform
                                + (brandScope != null ? " (" + brandScope + ")" : ""))
                        .build());
            }
        }

        if (StringUtils.hasText(brandScope)) {
            intents.add(NotificationModels.NotifyIntent.builder()
                    .kind(NotificationKind.DEALER_DEFECTS)
                    .brand(brandScope)
                    .fanOutAll(false)
                    .interpretation("Supplier defect notify: " + brandScope)
                    .build());
        } else {
            Set<String> brands = discoverBrands(products, NotificationKind.DEALER_DEFECTS);
            for (String brand : brands) {
                intents.add(NotificationModels.NotifyIntent.builder()
                        .kind(NotificationKind.DEALER_DEFECTS)
                        .brand(brand)
                        .fanOutAll(false)
                        .interpretation("Fan-out dealer notify: " + brand)
                        .build());
            }
        }

        return intents;
    }

    private Set<String> discoverBrands(List<AppState.ProductReport> products, NotificationKind kind) {
        Set<String> brands = new LinkedHashSet<>();
        for (AppState.ProductReport product : products) {
            if (product == null || CollectionUtils.isEmpty(product.getPlatforms())) {
                continue;
            }
            boolean hasMatch = product.getPlatforms().stream()
                    .filter(Objects::nonNull)
                    .anyMatch(order -> matchesKindOnly(order, kind));
            if (!hasMatch) {
                continue;
            }
            String brand = extractBrand(product.getProductName());
            if (StringUtils.hasText(brand)) {
                brands.add(brand);
            }
        }
        return brands;
    }

    private Set<String> discoverPlatforms(
            List<AppState.ProductReport> products,
            NotificationKind kind,
            String brandScope) {
        Set<String> platforms = new LinkedHashSet<>();
        for (AppState.ProductReport product : products) {
            if (product == null || CollectionUtils.isEmpty(product.getPlatforms())) {
                continue;
            }
            if (StringUtils.hasText(brandScope) && !brandMatches(product.getProductName(), brandScope)) {
                continue;
            }
            for (AppState.PlatformOrder order : product.getPlatforms()) {
                if (order == null || order.getPlatformName() == null) {
                    continue;
                }
                if (order.getPlatformName() == PlatformName.OWN_WEBSITE) {
                    continue;
                }
                if (matchesKindOnly(order, kind)) {
                    platforms.add(order.getPlatformName().name());
                }
            }
        }
        return platforms;
    }

    private boolean matchesKindOnly(AppState.PlatformOrder order, NotificationKind kind) {
        return switch (kind) {
            case DEALER_DEFECTS, PLATFORM_DEFECTS -> order.isDefect();
            case PLATFORM_PENDING_PAYMENT -> order.getPaymentStatus() == PaymentStatus.PENDING_AT_PLATFORM;
            case PLATFORM_PENDING_DELIVERY -> order.getDeliveryStatus() == DeliveryStatus.IN_TRANSIT;
            case PLATFORM_PENDING_RETURN -> order.getDeliveryStatus() == DeliveryStatus.WAITING_FOR_RETURN_PICKUP
                    || order.getDeliveryStatus() == DeliveryStatus.RETURN_IN_TRANSIT;
        };
    }

    static String extractBrand(String productName) {
        if (!StringUtils.hasText(productName)) {
            return null;
        }
        String lower = productName.toLowerCase(Locale.ROOT);
        String best = null;
        int bestLen = 0;
        for (String brand : KNOWN_BRANDS) {
            String needle = brand.toLowerCase(Locale.ROOT);
            if (lower.contains(needle) && needle.length() > bestLen) {
                best = brand;
                bestLen = needle.length();
            }
        }
        if (best != null) {
            return canonicalBrand(best);
        }
        // Fallback: first token of the product name (e.g. "Acme Phone 12" → Acme)
        String token = productName.trim().split("\\s+")[0].replaceAll("[^A-Za-z0-9+]", "");
        return StringUtils.hasText(token) ? token : productName.trim();
    }

    private static String canonicalBrand(String matched) {
        String lower = matched.toLowerCase(Locale.ROOT);
        if (lower.equals("iphone")) {
            return "Apple";
        }
        if (lower.equals("pixel")) {
            return "Google";
        }
        if (lower.equals("redmi") || lower.equals("poco")) {
            return "Xiaomi";
        }
        if (lower.equals("oppo")) {
            return "Oppo";
        }
        if (lower.equals("iqoo")) {
            return "IQOO";
        }
        // Preserve common casing for known brands
        for (String brand : KNOWN_BRANDS) {
            if (brand.equalsIgnoreCase(matched)
                    && !brand.equalsIgnoreCase("iPhone")
                    && !brand.equalsIgnoreCase("Pixel")
                    && !brand.equalsIgnoreCase("Redmi")
                    && !brand.equalsIgnoreCase("POCO")) {
                return brand.equals("OPPO") ? "Oppo" : brand;
            }
        }
        return matched;
    }

    private NotificationKind inferKindFromMessage(String message) {
        if (!StringUtils.hasText(message)) {
            return null;
        }
        String n = message.toLowerCase(Locale.ROOT);
        if (n.contains("defect") || n.contains("damage") || n.contains("dealer")) {
            return NotificationKind.DEALER_DEFECTS;
        }
        if (n.contains("payment") || n.contains("payout") || n.contains("pending pay")) {
            return NotificationKind.PLATFORM_PENDING_PAYMENT;
        }
        if (n.contains("return")) {
            return NotificationKind.PLATFORM_PENDING_RETURN;
        }
        if (n.contains("delivery") || n.contains("deliveries") || n.contains("in transit") || n.contains("transit")) {
            return NotificationKind.PLATFORM_PENDING_DELIVERY;
        }
        return null;
    }

    private NotificationKind inferKindFromContext(AppState appState) {
        AppState.ProductQueryParams params = appState.getLastQueryParams();
        if (params != null) {
            if (Boolean.TRUE.equals(params.getIsDefect())) {
                return NotificationKind.DEALER_DEFECTS;
            }
            if (params.getPaymentStatus() == PaymentStatus.PENDING_AT_PLATFORM) {
                return NotificationKind.PLATFORM_PENDING_PAYMENT;
            }
            if (!CollectionUtils.isEmpty(params.getDeliveryStatuses())) {
                if (params.getDeliveryStatuses().contains(DeliveryStatus.IN_TRANSIT)) {
                    return NotificationKind.PLATFORM_PENDING_DELIVERY;
                }
                if (params.getDeliveryStatuses().contains(DeliveryStatus.WAITING_FOR_RETURN_PICKUP)
                        || params.getDeliveryStatuses().contains(DeliveryStatus.RETURN_IN_TRANSIT)) {
                    return NotificationKind.PLATFORM_PENDING_RETURN;
                }
            }
        }
        return inferKindFromProducts(appState.getProducts());
    }

    private NotificationKind inferKindFromProducts(List<AppState.ProductReport> products) {
        boolean defects = false;
        boolean pendingPay = false;
        boolean pendingDelivery = false;
        boolean pendingReturn = false;
        if (CollectionUtils.isEmpty(products)) {
            return null;
        }
        for (AppState.ProductReport product : products) {
            if (product == null || CollectionUtils.isEmpty(product.getPlatforms())) {
                continue;
            }
            for (AppState.PlatformOrder order : product.getPlatforms()) {
                if (order == null) {
                    continue;
                }
                if (order.isDefect()) {
                    defects = true;
                }
                if (order.getPaymentStatus() == PaymentStatus.PENDING_AT_PLATFORM) {
                    pendingPay = true;
                }
                if (order.getDeliveryStatus() == DeliveryStatus.IN_TRANSIT) {
                    pendingDelivery = true;
                }
                if (order.getDeliveryStatus() == DeliveryStatus.WAITING_FOR_RETURN_PICKUP
                        || order.getDeliveryStatus() == DeliveryStatus.RETURN_IN_TRANSIT) {
                    pendingReturn = true;
                }
            }
        }
        // Prefer the dominant prior-query semantics: defects first, then payment, delivery, return.
        if (defects) {
            return NotificationKind.DEALER_DEFECTS;
        }
        if (pendingPay) {
            return NotificationKind.PLATFORM_PENDING_PAYMENT;
        }
        if (pendingDelivery) {
            return NotificationKind.PLATFORM_PENDING_DELIVERY;
        }
        if (pendingReturn) {
            return NotificationKind.PLATFORM_PENDING_RETURN;
        }
        return null;
    }

    /**
     * Short follow-ups that should fan out from the last product query, without naming a brand/platform.
     */
    static boolean isShortContextualNotify(String message) {
        if (!StringUtils.hasText(message) || isNotifyAgain(message)) {
            return false;
        }
        if (!looksLikeNotify(message)) {
            return false;
        }
        // Explicit brand or platform target → not a short contextual fan-out.
        return !mentionsKnownBrand(message) && !mentionsKnownPlatform(message);
    }

    static boolean looksLikeNotify(String message) {
        if (!StringUtils.hasText(message)) {
            return false;
        }
        String n = message.trim().toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
        return n.contains("notify")
                || n.contains("email")
                || n.contains("send mail")
                || n.contains("send email")
                || n.contains("reminder")
                || n.contains("remainder")
                || n.equals("send")
                || n.startsWith("send ")
                || n.contains("drop a remind")
                || n.contains("drop a remain");
    }

    static boolean mentionsKnownBrand(String message) {
        if (!StringUtils.hasText(message)) {
            return false;
        }
        String lower = message.toLowerCase(Locale.ROOT);
        for (String brand : KNOWN_BRANDS) {
            if (lower.contains(brand.toLowerCase(Locale.ROOT))) {
                return true;
            }
        }
        return false;
    }

    static boolean mentionsKnownPlatform(String message) {
        if (!StringUtils.hasText(message)) {
            return false;
        }
        String lower = message.toLowerCase(Locale.ROOT)
                .replace('-', ' ')
                .replace('_', ' ');
        return lower.contains("amazon")
                || lower.contains("flipkart")
                || lower.contains("meesho")
                || lower.contains("indiamart")
                || lower.contains("own website")
                || lower.contains("ownwebsite");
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
                + "\"platformName\":" + jsonStringOrNull(intent.getPlatformName()) + ","
                + "\"fanOutAll\":" + Boolean.TRUE.equals(intent.getFanOutAll()) + ","
                + "\"alsoNotifyPlatforms\":" + Boolean.TRUE.equals(intent.getAlsoNotifyPlatforms())
                + "}";
    }

    private String summarizeLastQueryParams(AppState.ProductQueryParams params) {
        if (params == null) {
            return "";
        }
        return "{"
                + "\"productName\":" + jsonStringOrNull(params.getProductName()) + ","
                + "\"platformName\":" + (params.getPlatformName() == null ? "null" : "\"" + params.getPlatformName() + "\"") + ","
                + "\"paymentStatus\":" + (params.getPaymentStatus() == null ? "null" : "\"" + params.getPaymentStatus() + "\"") + ","
                + "\"isDefect\":" + params.getIsDefect() + ","
                + "\"deliveryStatuses\":" + (params.getDeliveryStatuses() == null ? "[]" : params.getDeliveryStatuses().toString())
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

        String template = switch (kind) {
            case DEALER_DEFECTS -> "email/dealer-defect";
            case PLATFORM_DEFECTS -> "email/platform-defect";
            default -> "email/platform-pending";
        };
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
                        .deliveryStatus(order.getDeliveryStatus() == null ? "" : order.getDeliveryStatus().name())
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
            case PLATFORM_DEFECTS -> order.isDefect()
                    && platformMatches(order.getPlatformName(), intent.getPlatformName())
                    && (!StringUtils.hasText(intent.getBrand()) || brandMatches(product.getProductName(), intent.getBrand()));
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
        String canonicalRequested = canonicalBrand(brand);
        String extracted = extractBrand(productName);
        if (extracted != null && extracted.equalsIgnoreCase(canonicalRequested)) {
            return true;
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
        if (intent.getKind() == NotificationKind.PLATFORM_DEFECTS) {
            return platform + " platform (defects/delivery)";
        }
        return platform + " platform";
    }

    private String buildSubject(NotificationModels.NotifyIntent intent, int reminderNumber) {
        String prefix = "Reminder " + reminderNumber + ": ";
        return switch (intent.getKind()) {
            case DEALER_DEFECTS -> prefix + "Defect products requiring replacement — "
                    + (StringUtils.hasText(intent.getBrand()) ? intent.getBrand() : "Dealer");
            case PLATFORM_DEFECTS -> prefix + "Defect / delivery follow-up at "
                    + nullSafe(intent.getPlatformName())
                    + (StringUtils.hasText(intent.getBrand()) ? " — " + intent.getBrand() : "");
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
            case PLATFORM_DEFECTS -> "This is a marketplace follow-up about defective / damaged products on "
                    + nullSafe(intent.getPlatformName())
                    + (StringUtils.hasText(intent.getBrand()) ? " for " + intent.getBrand() : "")
                    + ". Delivery status is included for each row.";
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
            case PLATFORM_DEFECTS -> "Please review delivery status and take action on the defective / damaged items listed below.";
            case PLATFORM_PENDING_PAYMENT -> "Please release or update the pending platform payouts listed below.";
            case PLATFORM_PENDING_DELIVERY -> "Please expedite or update the pending in-transit deliveries listed below.";
            case PLATFORM_PENDING_RETURN -> "Please complete pickup / return transit for the items listed below.";
        };
    }

    private String buildEmptyFilterMessage(NotificationModels.NotifyIntent intent) {
        if (Boolean.TRUE.equals(intent.getAlsoNotifyPlatforms())
                || Boolean.TRUE.equals(intent.getFanOutAll())
                || intent.getKind() == NotificationKind.PLATFORM_DEFECTS) {
            return "No defect products found in the loaded data to notify platforms and/or suppliers. "
                    + "Fetch defect orders first (for example: show defects of Samsung from Amazon), then say notify.";
        }
        if (Boolean.TRUE.equals(intent.getFanOutAll()) || !StringUtils.hasText(intent.getPlatformName())) {
            return switch (intent.getKind()) {
                case PLATFORM_PENDING_PAYMENT -> "No PENDING_AT_PLATFORM marketplace orders found in the loaded data "
                        + "(own website is excluded from platform notify).";
                case PLATFORM_PENDING_DELIVERY -> "No IN_TRANSIT marketplace orders found in the loaded data.";
                case PLATFORM_PENDING_RETURN -> "No pending return marketplace orders found in the loaded data.";
                default -> "No matching rows found in the loaded data for notification.";
            };
        }
        return switch (intent.getKind()) {
            case DEALER_DEFECTS -> "No defect products found for "
                    + (StringUtils.hasText(intent.getBrand()) ? intent.getBrand() : "that brand")
                    + " in the loaded data. Fetch defect orders first, then retry.";
            case PLATFORM_DEFECTS -> "No defect products found for "
                    + nullSafe(intent.getPlatformName()) + " in the loaded data.";
            case PLATFORM_PENDING_PAYMENT -> "No PENDING_AT_PLATFORM orders found for "
                    + nullSafe(intent.getPlatformName()) + " in the loaded data.";
            case PLATFORM_PENDING_DELIVERY -> "No IN_TRANSIT orders found for "
                    + nullSafe(intent.getPlatformName()) + " in the loaded data.";
            case PLATFORM_PENDING_RETURN -> "No pending return orders found for "
                    + nullSafe(intent.getPlatformName()) + " in the loaded data.";
        };
    }

    private List<String> columnsFor(NotificationKind kind) {
        return switch (kind) {
            case DEALER_DEFECTS -> DEALER_COLUMNS;
            case PLATFORM_DEFECTS -> PLATFORM_DEFECT_COLUMNS;
            default -> PLATFORM_COLUMNS;
        };
    }

    private String nullSafe(String value) {
        return value == null ? "" : value;
    }
}
