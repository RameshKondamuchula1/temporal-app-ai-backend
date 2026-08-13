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
            - brand: dealer brand when kind=DEALER_DEFECTS (Samsung, Apple, OnePlus, Oppo, Vivo, …), else null
            - platformName: AMAZON | FLIPKART | MEESHO | INDIAMART | OWN_WEBSITE when kind starts with PLATFORM_, else null
            - interpretation: short summary

            Mapping rules (be flexible with wording: send email, drop a reminder/remainder, notify):

            DEALER_DEFECTS:
            - "Send email to Samsung", "Notify Samsung", "Notify Samsung dealer about defects",
              "drop a remainder to Apple", "Notify Apple dealer about defects"
            - brand = mentioned brand; defaults to defects for that dealer

            PLATFORM_PENDING_PAYMENT:
            - "Notify Amazon for pending payments", "email to amazon regarding pending payments",
              "drop remainder to Amazon about pending payments"
            - If user says only "send email to amazon" / "Notify Amazon" with no other topic,
              prefer PLATFORM_PENDING_PAYMENT when prior context mentioned payment; otherwise
              still use PLATFORM_PENDING_PAYMENT as the default Amazon notify topic.

            PLATFORM_PENDING_DELIVERY:
            - "pending delivery", "pending deliveries", "in transit" with a platform name

            PLATFORM_PENDING_RETURN:
            - "pending return", "pending return delivery", "return pickup" with a platform name

            NOTIFY AGAIN / RESEND (reuse last intent when present):
            - "notify again", "send again", "email again", "resend", "send reminder again",
              "drop remainder again", "reminder again", "notify once more", "send the same email again"
            - If Last notify intent JSON is provided and the user is asking to notify/send/remind again
              without naming a different brand/platform/topic, COPY kind/brand/platformName from
              Last notify intent exactly and set interpretation to "Resend previous notification".
            - If the user names a NEW brand/platform/topic, extract that new intent instead.

            If brand and platform both appear with defects → DEALER_DEFECTS (brand wins).
            If platform appears with pending payment/delivery/return → matching PLATFORM_* kind.
            """)
    @UserMessage("""
            User notification request:
            {{user_query}}

            Previous assistant message:
            {{previous_conversation_message}}

            Last notify intent JSON (may be empty):
            {{last_notify_intent}}

            Extract NotifyIntent.
            """)
    NotificationModels.NotifyIntent extractIntent(
            @V("user_query") String userQuery,
            @V("previous_conversation_message") String previousConversationMessage,
            @V("last_notify_intent") String lastNotifyIntent
    );
}
