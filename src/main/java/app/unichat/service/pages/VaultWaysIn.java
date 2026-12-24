package app.unichat.service.pages;

import app.unichat.api.CloudSync;
import app.unichat.api.SettingsPages.Tone;
import app.unichat.api.VaultView;
import app.unichat.support.I18n;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * "Open the vault": the connected account's own way in (one button, nothing to type), and a secret field for each way
 * in the vault has that can be typed (the recovery code, the password), each with its own button. What a window typed
 * waits here, never sent back, and goes as soon as it's tried; a wrong one is the press's failure, tried again at once.
 */
final class VaultWaysIn {
    private static final VaultView.Way[] TYPED = {VaultView.Way.RECOVERY, VaultView.Way.PASSWORD};
    /** What each window typed, by window and way ("w RECOVERY"). */
    private final Map<String, String> typed = new ConcurrentHashMap<>();

    /** The form's items for {@code c}'s window; {@code opened} is handed the round asked once it opened. */
    void add(Form f, Context c, VaultUse vault, Set<VaultView.Way> ways, Consumer<CompletableFuture<CloudSync.Status>> opened) {
        boolean any = false;
        if (ways.contains(VaultView.Way.ACCOUNT)) {
            any = true;
            f.text(I18n.t("settings.vault.open.help.ACCOUNT"), Tone.HELP);
            f.button("vault.open.ACCOUNT", I18n.t("settings.vault.open.with.ACCOUNT"), Tone.PRIMARY,
                    () -> open(c, vault, VaultView.Way.ACCOUNT, new char[0], opened));
        }
        for (VaultView.Way way : TYPED) {
            if (!ways.contains(way)) continue;
            any = true;
            String key = c.window() + " " + way.name();
            f.secret("vault.open." + way.name() + ".secret", I18n.t("settings.vault.open.field." + way.name()),
                    I18n.t("settings.vault.open.help." + way.name()), way == VaultView.Way.RECOVERY ? "ABCD-EFGH-…" : "",
                    typed.containsKey(key), v -> typed.put(key, v));
            f.button("vault.open." + way.name(), I18n.t("settings.vault.open.with." + way.name()), Tone.PRIMARY, () -> {
                String secret = typed.remove(key);
                if (secret == null || secret.isEmpty()) return CompletableFuture.completedFuture("");
                return open(c, vault, way, secret.toCharArray(), opened);
            });
        }
        if (!any) f.text("vault.open.noWay", I18n.t("settings.vault.open.noWay"), "", Tone.HELP);
    }

    /** What {@code window} typed goes (the step it was typed in ended). */
    void forget(String window) {
        typed.keySet().removeIf(k -> k.startsWith(window + " "));
    }

    private static CompletableFuture<String> open(Context c, VaultUse vault, VaultView.Way way, char[] secret,
                                                  Consumer<CompletableFuture<CloudSync.Status>> opened) {
        return vault.then(c, vault.cloud().vault().openVault(way, secret), opened);
    }
}
