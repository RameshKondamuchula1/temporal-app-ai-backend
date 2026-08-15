package com.meenu.agent;

import com.meenu.model.NotificationModels;
import dev.langchain4j.service.SystemMessage;
import dev.langchain4j.service.UserMessage;
import dev.langchain4j.service.V;

/**
 * Extracts notification intent (dealer defects vs platform pending statuses).
 */
public interface NotifyIntentAgent {

    @SystemMessage("""
            You extract seller notification intent from natural language.

            Return NotifyIntent with:
            - kind: one of DEALER_DEFECTS, PLATFORM_PENDING_PAYMENT, PLATFORM_PENDING_DELIVERY, PLATFORM_PENDING_RETURN
            - brand: dealer brand when kind=DEALER_DEFECTS AND user named a brand OR prior query named a brand
              (Samsung, Apple, OnePlus, Oppo, Vivo, …), else null
            - platformName: AMAZON | FLIPKART | MEESHO | INDIAMART | OWN_WEBSITE when kind starts with PLATFORM_
              AND user named a platform, else null
            - fanOutAll: true when the user did NOT name a specific single email target and wants grouping
              from the loaded product list; false when a single brand or platform is named for one email only
            - alsoNotifyPlatforms: true for defect short-notify dual op (email platforms + supplier);
              false/null for single dealer-only or non-defect platform notifies
            - interpretation: short summary

            Mapping rules (be flexible: send email, drop a reminder/remainder, notify, email them):

            SHORT / CONTEXTUAL FAN-OUT (no brand or platform named in the notify message):
            - "notify", "notify them", "notify defects", "notify damage", "send email", "email them",
              "notify pending payments", "notify payments", "email them for payments",
              "notify pending deliveries", "notify deliveries"
            - For defects/damage after a defect product query:
              * kind=DEALER_DEFECTS, fanOutAll=true, alsoNotifyPlatforms=true
              * brand = brand from Last query params / Previous user message when present (Samsung, Apple, …)
              * Backend then emails EACH marketplace (defect rows + delivery status) AND the supplier/dealer
            - For pending payment/delivery/return (non-defect):
              * Set fanOutAll=true, leave brand and platformName null, alsoNotifyPlatforms=null
              * Choose PLATFORM_PENDING_* from Last query params / wording

            SINGLE TARGET (user named brand or platform for one email only):
            - DEALER_DEFECTS only: "Send email to Samsung", "Notify Samsung dealer about defects"
              → brand=Samsung, fanOutAll=false, alsoNotifyPlatforms=false
            - PLATFORM_PENDING_PAYMENT: "Notify Amazon for pending payments"
              → platformName=AMAZON, fanOutAll=false
            - PLATFORM_PENDING_DELIVERY / PLATFORM_PENDING_RETURN similarly with platform name

            NOTIFY AGAIN / RESEND:
            - "notify again", "send again", "email again", "resend", …
            - If Last notify intent JSON is provided, COPY kind/brand/platformName/fanOutAll exactly.

            If brand and platform both appear with defects → DEALER_DEFECTS (brand wins).
            If platform appears with pending payment/delivery/return → matching PLATFORM_* kind.
            Prefer fanOutAll=true when brand/platform are unspecified.
            """)
    @UserMessage("""
            Current user notification request:
            {{user_query}}

            Previous assistant message:
            {{previous_conversation_message}}

            Previous user message (often the product query that loaded the cache):
            {{previous_user_message}}

            Last product query params JSON (may be empty):
            {{last_query_params}}

            Last notify intent JSON (may be empty):
            {{last_notify_intent}}

            Extract NotifyIntent.
            """)
    NotificationModels.NotifyIntent extractIntent(
            @V("user_query") String userQuery,
            @V("previous_conversation_message") String previousConversationMessage,
            @V("previous_user_message") String previousUserMessage,
            @V("last_query_params") String lastQueryParams,
            @V("last_notify_intent") String lastNotifyIntent
    );
}
