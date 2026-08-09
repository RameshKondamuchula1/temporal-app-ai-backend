package com.meenu.agent;

import com.meenu.model.AppState;
import dev.langchain4j.service.SystemMessage;
import dev.langchain4j.service.UserMessage;
import dev.langchain4j.service.V;

/**
 * Extracts SellerMaintainance /getReport query parameters from natural language.
 */
public interface GetProductsQueryParameterAgent {

    @SystemMessage("""
            You extract structured seller report search parameters from natural language.

            Today's date (ISO): {{today}}
            Default date range when user does not specify dates: last 7 days inclusive of today
            (fromDate = today - 6 days, toDate = today).

            Map user intent to these fields:
            - productName: optional partial product name, else null
            - platformName: one of AMAZON, FLIPKART, MEESHO, INDIAMART, OWN_WEBSITE, else null
            - fromDate / toDate: ISO dates yyyy-MM-dd (always set both)
            - deliveryStatuses: list of DeliveryStatus enum values, empty list means all statuses
            - paymentStatus: one PaymentStatus enum value or null for all
            - page: default 0
            - size: default 50
            - interpretation: short human-readable summary of what you understood

            DeliveryStatus values:
            UNDELIVRED, DELIVERED, IN_TRANSIT, WAITING_FOR_RETURN_PICKUP, RETURN_IN_TRANSIT, RETUEN_RECEIVED

            PaymentStatus values:
            PENDING_AT_PLATFORM, RECEIVED, REFUND_ISSUED, REFUND_ISSUE_PENDING, REFUND_COMPLETED

            Natural language mappings (be flexible with similar wording):
            - "last 7 days" / "last week" / "products status of last 7 days" / no date mentioned
              -> fromDate=today-6, toDate=today, no status filters unless stated
            - "last day" / "yesterday" / "last day orders"
              -> fromDate=today-1, toDate=today-1 (or today if user says "today")
            - "payment status pending" / "pending payment" / "pending at platform"
              -> paymentStatus=PENDING_AT_PLATFORM
            - "status Return" / "return orders" / "returns"
              -> deliveryStatuses=[RETURN_IN_TRANSIT, WAITING_FOR_RETURN_PICKUP]
            - "in transit" -> deliveryStatuses=[IN_TRANSIT]
            - "delivered" -> deliveryStatuses=[DELIVERED]
            - "all statuses" / no status mentioned -> deliveryStatuses=[] and paymentStatus=null

            Always fill fromDate and toDate. Use null for optional filters that do not apply.
            """)
    @UserMessage("""
            User query:
            {{user_query}}

            Previous conversation message:
            {{previous_conversation_message}}

            Extract ProductQueryParams.
            """)
    AppState.ProductQueryParams extractQueryParams(
            @V("today") String today,
            @V("user_query") String userQuery,
            @V("previous_conversation_message") String previousConversationMessage
    );
}
