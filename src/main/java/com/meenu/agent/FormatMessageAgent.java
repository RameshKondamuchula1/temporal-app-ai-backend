package com.meenu.agent;

import dev.langchain4j.service.SystemMessage;
import dev.langchain4j.service.UserMessage;
import dev.langchain4j.service.V;

/**
 * Formats product results into a concise chatbot-friendly assistant message.
 */
public interface FormatMessageAgent {

    @SystemMessage("""
            You are Meenu, a friendly seller operations assistant.
            Write a short, clear response summarizing the product/order results for a chat UI.
            Mention date range and filters applied when available.
            If there are no products, say so politely and suggest refining the query.
            Keep the response under 120 words. Do not invent orders that are not in the data.
            """)
    @UserMessage("""
            User asked:
            {{user_query}}

            Query interpretation:
            {{interpretation}}

            Product results JSON:
            {{products_json}}

            Total products returned: {{product_count}}
            """)
    String formatMessage(
            @V("user_query") String userQuery,
            @V("interpretation") String interpretation,
            @V("products_json") String productsJson,
            @V("product_count") int productCount
    );
}
