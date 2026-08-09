package com.meenu.util;

import org.springframework.util.StringUtils;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Deterministic command detection for user messages.
 * Checked before LLM routing so session control is predictable and does not affect normal queries.
 */
public final class UserMessageCommands {

    private static final Pattern NEW_SESSION = Pattern.compile(
            "^(new\\s+chat|start\\s+new\\s+conversation)\\.?$",
            Pattern.CASE_INSENSITIVE);

    private UserMessageCommands() {
    }

    public static boolean isNewSessionRequest(String message) {
        if (!StringUtils.hasText(message)) {
            return false;
        }
        return NEW_SESSION.matcher(message.trim()).matches();
    }

    public static String normalize(String message) {
        return message == null ? "" : message.trim().toLowerCase(Locale.ROOT);
    }
}
