package app.unichat.service;

import app.unichat.api.TelegramApiKeys;
import org.jspecify.annotations.Nullable;

/** Telegram keys kept in memory: an id of digits and a hash of 32 hex. */
public final class FakeTelegramKeys implements TelegramApiKeys {
    private volatile String id = "";
    private volatile String hash = "";

    @Override public String apiId() { return id; }
    @Override public String apiHash() { return hash; }

    @Override public @Nullable String problem(@Nullable String apiId, @Nullable String apiHash) {
        if (apiId == null || !apiId.matches("\\d+")) return "api_id: digits only";
        if (apiHash == null || !apiHash.matches("[0-9a-f]{32}")) return "api_hash: 32 letters and digits";
        return null;
    }

    @Override public void save(String apiId, String apiHash) {
        id = apiId;
        hash = apiHash;
    }
}
