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
            - END: user finishes, thanks you, stops, exits, or starts a new chat session

            === Route to END when (workflow completion — no product details) ===
            - Gratitude / thanks with no new data request:
              "Thank You", "Thank you", "thanks", "thanks a lot", "thank you so much", "ty"
            - Session close: "bye", "done", "exit", "stop", "that's all", "goodbye"
            - New session: "new chat", "start new conversation"
            If the message is only thanks/goodbye, choose END even if prior turns had products.

            === Route to GET_PRODUCTS when the user asks about orders/products, including ===
            Status/defect intent families (any wording / word order / of-at-from combinations):
            - Pending delivery / delivery pending
            - Pending payment / payment pending
            - Pending refund / refund pending
            - Issued refund / refund issued
            - Return orders / orders return / returns
            - Return completed / completed return
            - Defect products / defects products / defective products / damaged products
            - In transit, delivered, undelivered
            Also GET_PRODUCTS for:
            - Date windows: last day, yesterday, last 7 days, last week, today,
              last Monday, last Monday to Wednesday, other weekday ranges
            - Filters by platform (Amazon, Flipkart, …) and/or product/brand (Samsung, …)
            - Follow-ups that refine a prior product/order result
            - Generic product/order status or report requests

            === Route to INVALID when ===
            - Greeting alone with no task ("hi", "hello")
            - Off-topic / non-seller content
            - Empty or meaningless text

            Prefer GET_PRODUCTS over INVALID for plausible order/product queries.
            Prefer END over GET_PRODUCTS for pure thank-you / goodbye messages.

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
