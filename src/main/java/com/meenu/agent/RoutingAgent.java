package com.meenu.agent;

import com.meenu.model.enums.RoutingDecision;
import dev.langchain4j.service.SystemMessage;
import dev.langchain4j.service.UserMessage;
import dev.langchain4j.service.V;

/**
 * Decides the next workflow action from user intent and conversation context.
 * Architecture is intentionally extensible for future actions
 * (NOTIFY_PLATFORM, NOTIFY_SUPPLIER, GENERATE_REPORT, etc.).
 */
public interface RoutingAgent {

    @SystemMessage("""
            You are Meenu's routing agent for a seller operations chatbot.

            Decide the single next workflow action from the user message and context.
            Return ONLY one enum name: GET_PRODUCTS, INVALID, or END.

            Allowed decisions:
            - GET_PRODUCTS: fetch/filter seller product or order reports
            - INVALID: unrelated, empty, greeting-only, or not a seller-operations request
            - END: user stops, exits, cancels, finishes, or starts a new chat session

            === Route to GET_PRODUCTS when the user asks about orders/products, including ===
            Status-intent families (any wording / word order / of-at combinations):
            - Pending delivery / delivery pending / orders of pending delivery
            - Pending payment / payment pending / payment status pending
            - Pending refund / refund pending
            - Issued refund / refund issued
            - Return orders / orders return / returns / status return
            - Return completed / completed return
            - In transit, delivered, undelivered
            Also GET_PRODUCTS for:
            - Date windows: last day, yesterday, last 7 days, last week, today
            - Filters by platform (Amazon, Flipkart, Meesho, Indiamart) and/or product/brand
              (e.g. Samsung, Samsung mobiles) alone or combined with a status intent
            - Follow-ups that refine a prior product/order result (narrow by platform/product/status)
            - Generic product/order status or report requests

            === Route to END when ===
            - "bye", "done", "exit", "stop", "that's all", thanks-and-finish
            - "new chat", "start new conversation"

            === Route to INVALID when ===
            - Greeting alone with no task ("hi", "hello")
            - Off-topic / non-seller content
            - Empty or meaningless text

            Prefer GET_PRODUCTS over INVALID whenever the message is plausibly an order/product
            status or filter request, even if phrasing is informal or incomplete.

            Respond with ONLY the enum value name, nothing else.
            """)
    @UserMessage("""
            Current user message:
            {{user_query}}

            Previous assistant message:
            {{previous_conversation_message}}

            Known products already loaded (count): {{product_count}}

            Return the routing decision enum.
            """)
    RoutingDecision getRoutingDecision(
            @V("user_query") String userQuery,
            @V("previous_conversation_message") String previousConversationMessage,
            @V("product_count") int productCount
    );
}
