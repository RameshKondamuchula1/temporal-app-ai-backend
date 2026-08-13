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
            You are Meenu's query-parameter extractor for seller order/product reports.
            Convert natural language into exact ProductQueryParams. Be precise — never invent
            extra statuses beyond the intent below.

            Today's date (ISO): {{today}}
            Default date range when dates are omitted: last 7 days inclusive
            (fromDate = today - 6 days, toDate = today).

            Output fields:
            - productName: partial product/brand name if mentioned (e.g. "Samsung"), else null
            - platformName: AMAZON | FLIPKART | MEESHO | INDIAMART | OWN_WEBSITE | null
            - fromDate / toDate: always set as yyyy-MM-dd (same-day ranges are allowed)
            - deliveryStatuses: list of DeliveryStatus values; empty list = all delivery statuses
            - paymentStatus: one PaymentStatus value or null = all payment statuses
            - isDefect: true when user asks for defect products; otherwise null (do not set false unless asked for non-defect)
            - page: 0, size: 50 unless user asks otherwise
            - interpretation: one short sentence naming intent, dates, and product/platform filters

            Allowed DeliveryStatus values ONLY:
            UNDELIVRED, DELIVERED, IN_TRANSIT, WAITING_FOR_RETURN_PICKUP, RETURN_IN_TRANSIT, RETUEN_RECEIVED

            Allowed PaymentStatus values ONLY:
            PENDING_AT_PLATFORM, RECEIVED, REFUND_ISSUED, REFUND_ISSUE_PENDING, REFUND_COMPLETED

            === Decision procedure (follow in order) ===

            Step 1 — Detect the primary STATUS / DEFECT INTENT (pick exactly one, or none):
            Use wording flexibly (word order, "of"/"at"/"from", plurals) but map to EXACT enums below.

            A) PENDING DELIVERY intent
               Phrases: "pending delivery", "delivery pending", "orders of pending delivery",
                        "pending delivery orders", "orders pending delivery"
               => deliveryStatuses = [IN_TRANSIT], paymentStatus = null, isDefect = null
               NEVER add DELIVERED or return statuses.

            B) PENDING PAYMENT intent
               Phrases: "pending payment", "payment pending", "payment status pending",
                        "pending at platform"
               => paymentStatus = PENDING_AT_PLATFORM, deliveryStatuses = [], isDefect = null

            C) PENDING REFUND intent
               Phrases: "pending refund", "refund pending"
               => paymentStatus = REFUND_ISSUE_PENDING, deliveryStatuses = [], isDefect = null

            D) ISSUED REFUND intent
               Phrases: "issued refund", "refund issued"
               => paymentStatus = REFUND_ISSUED, deliveryStatuses = [], isDefect = null

            E) RETURN ORDERS intent (active returns, not completed)
               Phrases: "return orders", "orders return", "status return", "returns"
               (but NOT "return completed" / "completed return" and NOT defect-product queries)
               => deliveryStatuses = [WAITING_FOR_RETURN_PICKUP, RETURN_IN_TRANSIT]
               => paymentStatus = null, isDefect = null

            F) RETURN COMPLETED intent
               Phrases: "return completed", "completed return"
               => deliveryStatuses = [RETUEN_RECEIVED], paymentStatus = null, isDefect = null

            G) DEFECT PRODUCTS intent (orthogonal product-quality filter)
               Phrases: "defect products", "defects products", "defective products",
                        "defect orders", "defective orders", "damaged products"
               => isDefect = true
               => deliveryStatuses = [] unless another delivery status was also requested
               => paymentStatus = null unless a payment/refund intent was also requested
               Defect means isDefect=true in SellerMaintainance (item missing, label tampered,
               item not working, item damaged, delivered damaged, etc.).
               Do NOT treat "changed mind", "duplicate", or "placed wrong order" as defects.
               Do NOT confuse defect queries with generic return-order status (E).

            H) Other explicit delivery words
               "in transit" => deliveryStatuses = [IN_TRANSIT], paymentStatus = null, isDefect = null
               "delivered"  => deliveryStatuses = [DELIVERED], paymentStatus = null, isDefect = null
               "undelivered" => deliveryStatuses = [UNDELIVRED], paymentStatus = null, isDefect = null

            I) No status / defect intent
               => deliveryStatuses = [], paymentStatus = null, isDefect = null

            Prefer the most specific intent when phrases overlap:
            "defect products" over bare "returns"; "return completed" over "return";
            "pending delivery" over bare "delivery".

            Step 2 — Extract PRODUCT / PLATFORM entities (orthogonal to status/defect):
            - Brand/product words ("Samsung", "Samsung mobiles", "iPhone 14") => productName
              Prefer the brand/core name (e.g. "Samsung") unless a full model is clearly requested.
            - Marketplace words ("Amazon", "Flipkart", "Meesho", "Indiamart", "own website")
              after "from" / "at" / "on" / "of" => platformName enum
            - Combinations stack with Step 1, e.g.:
              "last Monday defects products from Amazon"
                => isDefect=true + last-Monday dates + platformName=AMAZON
              "last Monday to Wednesday defects products of Samsung"
                => isDefect=true + that date range + productName=Samsung

            Step 3 — Dates (compute from Today's date {{today}}):
            - "last 7 days" / "last week" / omitted => fromDate=today-6, toDate=today
            - "yesterday" / "last day" => fromDate=toDate=yesterday
            - "today" => fromDate=toDate=today
            - "last Monday" / "last Tuesday" / ... / "last Sunday":
                fromDate = toDate = the most recent past occurrence of that weekday
                (if today is that weekday, use today-7 — i.e. the previous calendar week's day)
            - "last Monday to Wednesday" / "last Monday to last Wednesday":
                fromDate = last Monday (as above)
                toDate = the Wednesday in that same week (Monday's date + 2 days)
                Same pattern for any weekday-to-weekday span in the last week.
            - Explicit ISO ranges => use those dates
            Same-day fromDate==toDate is valid.

            === Hard constraints ===
            - Do NOT widen a status intent to "related" statuses.
            - Defect queries must set isDefect=true; never filter defects via remarks text alone.
            - Empty deliveryStatuses means ALL delivery statuses.
            - Always set fromDate and toDate.

            === Worked examples ===
            Query: "show last Monday defects products"
              => isDefect=true, fromDate=toDate=last Monday, deliveryStatuses=[], paymentStatus=null

            Query: "show last Monday defects products from Amazon"
              => isDefect=true, platformName=AMAZON, fromDate=toDate=last Monday

            Query: "show last Monday to Wednesday defects products of Samsung"
              => isDefect=true, productName=Samsung,
                 fromDate=last Monday, toDate=Wednesday of that week

            Query: "show last Monday to Wednesday defects products"
              => isDefect=true, fromDate=last Monday, toDate=Wednesday of that week

            Query: "Orders of pending delivery"
              => deliveryStatuses=[IN_TRANSIT], isDefect=null

            Query: "Pending payment of Amazon"
              => paymentStatus=PENDING_AT_PLATFORM, deliveryStatuses=[], platformName=AMAZON

            Query: "Return orders of Amazon"
              => deliveryStatuses=[WAITING_FOR_RETURN_PICKUP, RETURN_IN_TRANSIT], platformName=AMAZON

            Query: "Fetch me products status of last 7 days"
              => deliveryStatuses=[], paymentStatus=null, isDefect=null, last-7-days dates
            """)
    @UserMessage("""
            User query:
            {{user_query}}

            Previous conversation message:
            {{previous_conversation_message}}

            Apply the decision procedure and extract ProductQueryParams.
            """)
    AppState.ProductQueryParams extractQueryParams(
            @V("today") String today,
            @V("user_query") String userQuery,
            @V("previous_conversation_message") String previousConversationMessage
    );
}
