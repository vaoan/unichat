package app.unichat.service.pages;

import app.unichat.api.Core;
import app.unichat.api.SettingsPages.Tone;
import app.unichat.api.TelegramApiKeys;
import app.unichat.support.BridgeRefused;
import app.unichat.support.I18n;
import org.jspecify.annotations.Nullable;

import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The person's own Telegram keys: Telegram asks for them and Unichat ships none. What each window types waits here,
 * the hash never sent back; saving checks them ({@code TelegramApiKeys.problem}), keeps them and starts the local
 * Telegram again with them. Ajustes → Redes and connecting Telegram the first time both use it; the sign-in goes on once
 * Telegram has them ({@link #applied}).
 */
public final class TelegramKeysGroup {
    /** What one window typed and what its last save said. */
    private static final class Typed {
        volatile @Nullable String id;
        volatile @Nullable String hash;
        volatile String result = "";
        volatile Tone tone = Tone.PLAIN;
        /** The last save's start of Telegram with its keys: done at once when nothing had to start. */
        volatile CompletableFuture<Void> applied = CompletableFuture.completedFuture(null);
    }

    private final Map<String, Typed> byWindow = new ConcurrentHashMap<>();

    /** What {@code window} typed goes (it left the page): the hash stays no longer than the page. */
    public void forget(String window) { byWindow.remove(window); }

    /** Done once Telegram started again with the keys {@code window} saved last (whether it could or not). */
    public CompletableFuture<Void> applied(String window) {
        Typed t = byWindow.get(window);
        return t == null ? CompletableFuture.completedFuture(null) : t.applied;
    }

    /** Whether {@code window}'s last save kept the keys (said nothing wrong). */
    public boolean kept(String window) {
        Typed t = byWindow.get(window);
        return t != null && t.tone == Tone.OK;
    }

    /** The group, its save button saying {@code saveLabelKey}'s text. */
    public void add(Form f, Context c, String saveLabelKey) {
        TelegramApiKeys keys = Core.telegramKeys();
        Typed t = byWindow.computeIfAbsent(c.window(), w -> new Typed());
        f.group("Telegram");
        f.text(I18n.t("settings.telegram.intro"), Tone.HELP);
        f.text(I18n.t("settings.telegram.steps"), Tone.HELP);
        f.link("telegram.open", I18n.t("settings.telegram.open"), TelegramApiKeys.WHERE).a11y(I18n.t("settings.telegram.openAccessible"));
        String id = t.id;
        f.field("telegram.id", I18n.t("settings.telegram.idLabel"), "", id != null ? id : keys.apiId(),
                I18n.t("settings.telegram.idPrompt"), v -> t.id = v.strip()).a11y(I18n.t("settings.telegram.idAccessible"));
        String hashTyped = t.hash;
        f.secret("telegram.hash", I18n.t("settings.telegram.hashLabel"),
                keys.apiHash().isEmpty() ? "" : I18n.t("settings.telegram.hashSaved"), I18n.t("settings.telegram.hashPrompt"),
                hashTyped != null && !hashTyped.isEmpty(), v -> t.hash = v.strip()).a11y(I18n.t("settings.telegram.hashAccessible"));
        f.button("telegram.save", I18n.t(saveLabelKey), Tone.PRIMARY, () -> save(t, c));
        if (!t.result.isEmpty()) f.text("telegram.result", t.result, "", t.tone);
    }

    private CompletableFuture<String> save(Typed t, Context c) {
        TelegramApiKeys keys = Core.telegramKeys();
        String typedId = t.id;
        String typedHash = t.hash;
        String id = typedId != null ? typedId : keys.apiId();
        String hash = typedHash != null && !typedHash.isEmpty() ? typedHash : keys.apiHash();
        String problem = keys.problem(id, hash);
        if (problem != null) {
            said(t, problem, Tone.ERROR);
            return CompletableFuture.completedFuture("");
        }
        keys.save(id, hash);
        t.hash = null; // kept by the keys now, never here
        said(t, I18n.t("settings.networks.telegramSaved"), Tone.OK);
        if (Core.localBridges().available()) {
            CompletableFuture<Void> applied = new CompletableFuture<>();
            t.applied = applied;
            Thread.ofVirtual().name("telegram-keys").start(() -> {
                try {
                    // Telegram starts again with the new keys when it's in use; otherwise they wait for its first login.
                    Core.localBridges().restartBridge("telegram");
                } catch (Exception e) {
                    said(t, restartFailed(e), Tone.WARNING);
                    c.changed().run();
                } finally {
                    applied.complete(null);
                }
            });
        }
        return CompletableFuture.completedFuture("");
    }

    private static void said(Typed t, String text, Tone tone) {
        t.result = text;
        t.tone = tone;
    }

    /**
     * What the page says when Telegram couldn't start again with its keys: a refusal in the person's words
     * ({@link BridgeRefused}: the disk nearly full) as it is, anything else that they apply next time.
     */
    static String restartFailed(Exception e) {
        String m = e.getMessage();
        if (e instanceof BridgeRefused && m != null && !m.isBlank()) return m;
        return I18n.t("settings.networks.telegramRestartFailed");
    }
}
