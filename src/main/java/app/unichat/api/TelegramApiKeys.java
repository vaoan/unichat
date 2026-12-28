package app.unichat.api;

import org.jspecify.annotations.Nullable;

/** The person's own Telegram API keys (my.telegram.org), which Telegram's bridge needs. */
@CoreOnly
public interface TelegramApiKeys {
    /** Where the person makes their keys. */
    String WHERE = "https://my.telegram.org";

    /** None saved, none taken: until the app sets the real one, and in tests. */
    TelegramApiKeys NONE = new TelegramApiKeys() {
        @Override public String apiId() { return ""; }
        @Override public String apiHash() { return ""; }
        @Override public @Nullable String problem(@Nullable String apiId, @Nullable String apiHash) { return null; }
        @Override public void save(String apiId, String apiHash) { /* kept nowhere */ }
    };

    String apiId();

    String apiHash();

    /** What's wrong with these values, for the person to read; null when they look right. */
    @Nullable String problem(@Nullable String apiId, @Nullable String apiHash);

    void save(String apiId, String apiHash);

    /** Whether valid keys are saved. */
    default boolean saved() { return problem(apiId(), apiHash()) == null; }
}
