package app.unichat.api;

import org.jspecify.annotations.Nullable;

/**
 * A draft the AI wrote, what the person actually sent instead, what it answered and the chat (null where older
 * entries didn't keep them).
 * @param context what the others had written, that the draft answered (so style can be told from content); null
 *                when unknown, as in corrections kept before it was
 */
public record StyleCorrection(String draft, String sent, @Nullable String context, @Nullable String chatId) {
    public StyleCorrection(String draft, String sent) { this(draft, sent, null, null); }
    public StyleCorrection(String draft, String sent, @Nullable String context) { this(draft, sent, context, null); }
}

