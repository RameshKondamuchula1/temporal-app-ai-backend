package com.meenu.util;

import java.util.List;
import java.util.stream.Collectors;

public final class SellerChatbotMessages {

    public static final String APOLOGY =
            "Please accept my apologies, I am unable to process query, I am seller chatbot.";

    public static final String THANK_YOU_REPLY =
            "No Problem 😊 How may I further assist you?";

    public static final List<String> QUERY_SUGGESTIONS = List.of(
            "Fetch me products status of last 7 days orders",
            "Pull orders info of status Return",
            "Fetch me Last day orders please",
            "Show Flipkart orders with payment pending",
            "Get delivered Amazon orders from last week");

    private SellerChatbotMessages() {
    }

    public static String buildInvalidQueryMessage() {
        String suggestions = QUERY_SUGGESTIONS.stream()
                .map(suggestion -> "• " + suggestion)
                .collect(Collectors.joining("\n"));
        return APOLOGY + "\n\nYou can try:\n" + suggestions;
    }
}
