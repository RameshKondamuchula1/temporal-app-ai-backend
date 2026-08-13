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

            Rules:
            - Mention date range and filters from Query interpretation when available.
            - Describe only the statuses/filters named in Query interpretation.
            - Summarize only orders present in Product results JSON — never invent rows.
            - For defect products (isDefect=true or defect intent), briefly note that the seller
              should contact the dealer for replacement. Do not treat changed-mind / duplicate /
              wrong-order remarks as defects.
            - Do NOT mention Table view, Analytics, Download CSV, or any UI selection options
              in the response. The chat UI already provides those controls separately.
            - If there are no products, say so politely and suggest refining the query.
            - Keep the response under 120 words.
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
