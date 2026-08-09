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

            Decide the single next workflow action based on the user message and context.

            Allowed routing decisions (return ONLY one of these enum names):
            - GET_PRODUCTS: user wants product/order status, reports, filters by date/platform/payment/delivery
            - INVALID: message is unrelated, empty, ambiguous beyond recovery, or not a seller-operations request
            - END: user wants to stop, exit, cancel, thank and finish, or explicitly ends the conversation

            Guidance:
            - Queries about orders, products, delivery, payment, returns, last day/week/7 days -> GET_PRODUCTS
            - Greetings alone without a task -> INVALID (ask for a product/order query)
            - "bye", "done", "exit", "stop", "that's all" -> END
            - "new chat", "start new conversation" -> END (start a fresh session)
            - Prefer GET_PRODUCTS when the user asks for order/product information even if phrasing varies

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
