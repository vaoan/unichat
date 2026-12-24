package app.unichat.service.pages;

import app.unichat.api.CloudAccounts;
import app.unichat.api.CloudService;
import app.unichat.api.Core;
import app.unichat.api.SettingsPages.Tone;
import app.unichat.support.Errors;
import app.unichat.support.I18n;
import app.unichat.support.Opening;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.util.Arrays;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * Connecting the person's cloud account: the service, then its browser sign-in (pCloud, Dropbox) or its address, login
 * and secret (WebDAV), tried before it's kept. What each window typed waits here, the secret never sent back; a sign-in
 * waiting in the browser is cancelled when its window leaves the page ({@link #left}).
 */
final class CloudConnect {
    /** What one window chose and typed, what it was last told, and the browser sign-in it waits for. */
    private static final class Typed {
        volatile CloudService service = CloudService.PCLOUD;
        volatile @Nullable String url;
        volatile String user = "";
        volatile String secret = "";
        volatile @Nullable String appKey;
        volatile String said = "";
        volatile Tone tone = Tone.HELP;
        volatile @Nullable CompletableFuture<?> waiting;
        volatile boolean trying;
    }

    private final Map<String, Typed> byWindow = new ConcurrentHashMap<>();

    /** The form's items for {@code c}'s window; {@code connected} hears the account once it answers. */
    void add(Form f, Context c, Consumer<CloudAccounts.Connected> connected) {
        Typed t = byWindow.computeIfAbsent(c.window(), w -> new Typed());
        CloudService s = t.service;
        f.group(I18n.t("settings.cloud.account"));
        f.choice("cloud.service", I18n.t("settings.cloud.service"), "", Arrays.stream(CloudService.values())
                .map(v -> AppearancePage.option(v.name(), serviceName(v))).toList(), s.name(), v -> {
                    t.service = CloudService.valueOf(v);
                    t.url = null;
                    say(t, "", Tone.HELP);
                });
        if (s == CloudService.PCLOUD || s == CloudService.DROPBOX) browserSignIn(f, c, t, s, connected);
        else webdav(f, c, t, s, connected);
        if (!t.said.isEmpty()) f.text("cloud.said", t.said, "", t.tone);
    }

    /** {@code window} left the page: a sign-in it waits for in the browser stops (it holds the port the next one needs). */
    void left(String window) {
        Typed t = byWindow.get(window);
        CompletableFuture<?> w = t == null ? null : t.waiting;
        if (w != null) w.cancel(false);
    }

    /** What {@code window} typed goes (its account connected, or the session ended). */
    void forget(String window) { byWindow.remove(window); }

    private static boolean typed(@Nullable String secret) { return secret != null && !secret.isEmpty(); }

    static String serviceName(CloudService s) { return I18n.t("settings.cloud.service." + s.name()); }

    private void browserSignIn(Form f, Context c, Typed t, CloudService s, Consumer<CloudAccounts.Connected> connected) {
        CloudAccounts accounts = Core.cloudAccounts();
        String setting = keySetting(s);
        String own = Core.preferences().getString(setting, "");
        if (accounts.appKey(s).isEmpty() || !own.isEmpty()) {
            String help = I18n.t("settings.cloud.appKeyHelp." + s.name(), accounts.redirect(s));
            f.secret("cloud.appKey", I18n.t("settings.cloud.appKey." + s.name()),
                    own.isEmpty() ? help : help + " " + I18n.t("settings.cloud.appKeySaved"), "", typed(t.appKey), v -> t.appKey = v);
            if (!own.isEmpty()) {
                f.button("cloud.appKey.remove", I18n.t("settings.cloud.appKeyRemove"), Tone.PLAIN, () -> {
                    Core.preferences().set(setting, null);
                    return CompletableFuture.completedFuture("");
                });
            }
            String keyPage = accounts.keyPage(s);
            if (keyPage != null) f.link("cloud.keyPage", I18n.t("settings.cloud.keyPage"), keyPage);
        }
        f.text(I18n.t("settings.cloud.signInHelp." + s.name()), Tone.HELP);
        boolean waiting = t.waiting != null;
        f.button("cloud.signIn", I18n.t("settings.cloud.connectWith", serviceName(s)), Tone.PRIMARY, () -> signIn(c, t, s, connected));
        if (waiting) {
            f.disabled();
            f.button("cloud.cancel", I18n.t("folders.dialog.cancel"), Tone.PLAIN, () -> {
                left(c.window());
                return CompletableFuture.completedFuture("");
            });
        }
    }

    private CompletableFuture<String> signIn(Context c, Typed t, CloudService s, Consumer<CloudAccounts.Connected> connected) {
        CloudAccounts accounts = Core.cloudAccounts();
        String typed = t.appKey;
        if (typed != null && !typed.isBlank()) Core.preferences().set(keySetting(s), typed.strip()); // kept, never sent back
        t.appKey = null;
        String appKey = accounts.appKey(s);
        if (appKey.isEmpty()) {
            say(t, I18n.t("settings.cloud.noAppKey." + s.name()), Tone.WARNING);
            String keyPage = accounts.keyPage(s);
            if (keyPage != null) Opening.web(keyPage);
            return CompletableFuture.completedFuture("");
        }
        try {
            CompletableFuture<CloudAccounts.Connected> login = accounts.signIn(s, appKey, uri -> Opening.web(uri.toString()), () -> {
                say(t, I18n.t("settings.cloud.trying"), Tone.HELP);
                c.changed().run();
            });
            t.waiting = login;
            say(t, I18n.t("settings.cloud.inBrowser"), Tone.HELP);
            var _ = login.whenComplete((a, err) -> {
                t.waiting = null;
                ended(c, t, a, err, connected);
            });
        } catch (IOException e) {
            say(t, I18n.t("settings.cloud.portBusy", accounts.port()), Tone.ERROR);
        }
        return CompletableFuture.completedFuture("");
    }

    private void webdav(Form f, Context c, Typed t, CloudService s, Consumer<CloudAccounts.Connected> connected) {
        String url = t.url;
        f.field("cloud.url", I18n.t("settings.cloud.url"), "", s.url != null ? s.url : url == null ? "" : url, "https://…",
                v -> t.url = v);
        if (s != CloudService.OTHER) f.disabled();
        f.field("cloud.user", I18n.t("settings.cloud.user"), "", t.user, I18n.t("settings.cloud.userPrompt"), v -> t.user = v);
        f.secret("cloud.secret", I18n.t("settings.cloud.secret"), I18n.t("settings.cloud.secretHelp." + s.name()), "",
                typed(t.secret), v -> t.secret = v);
        f.button("cloud.connect", I18n.t("settings.cloud.connect"), Tone.PRIMARY, () -> connect(c, t, s, connected));
        if (t.trying) f.disabled();
    }

    private CompletableFuture<String> connect(Context c, Typed t, CloudService s, Consumer<CloudAccounts.Connected> connected) {
        String typedUrl = t.url;
        String at = s.url != null ? s.url : typedUrl == null ? "" : typedUrl.strip();
        String who = t.user.strip();
        String secret = t.secret;
        if (at.isEmpty() || who.isEmpty() || secret.isEmpty()) {
            say(t, I18n.t("settings.cloud.missing"), Tone.WARNING);
            return CompletableFuture.completedFuture("");
        }
        t.trying = true;
        say(t, I18n.t("settings.cloud.trying"), Tone.HELP);
        return Core.cloudAccounts().connect(s, at, who, secret).handle((a, err) -> {
            t.trying = false;
            ended(c, t, a, err, connected);
            return "";
        });
    }

    /** A try ended: connected (the window's typing goes, the secret with it), cancelled, or why it didn't. */
    private void ended(Context c, Typed t, CloudAccounts.@Nullable Connected a, @Nullable Throwable err,
                       Consumer<CloudAccounts.Connected> connected) {
        if (err != null && Errors.unwrap(err) instanceof CancellationException) say(t, "", Tone.HELP);
        else if (err != null) say(t, I18n.t("settings.cloud.failed", Errors.message(Errors.unwrap(err))), Tone.ERROR);
        else if (a != null) {
            forget(c.window());
            c.toast().accept(I18n.t("settings.cloud.connected", serviceName(a.service())));
            connected.accept(a);
        }
        c.changed().run();
    }

    private static void say(Typed t, String text, Tone tone) {
        t.said = text;
        t.tone = tone;
    }

    private static String keySetting(CloudService s) {
        return s == CloudService.PCLOUD ? "cloud.pcloudClientId" : "cloud.dropboxAppKey";
    }
}
