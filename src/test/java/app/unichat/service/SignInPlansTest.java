package app.unichat.service;

import app.unichat.api.BrowserSignIn;
import app.unichat.api.TelegramApiKeys;
import app.unichat.model.Network;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Which way each network signs in, decided once by the core for every window. */
class SignInPlansTest {
    /** Telegram keys that are saved or not. */
    static TelegramApiKeys keys(boolean saved) {
        return new TelegramApiKeys() {
            @Override public String apiId() { return saved ? "12345" : ""; }
            @Override public String apiHash() { return saved ? "0123456789abcdef0123456789abcdef" : ""; }
            @Override public @Nullable String problem(@Nullable String apiId, @Nullable String apiHash) { return saved ? null : "missing"; }
            @Override public void save(String apiId, String apiHash) { /* nothing kept */ }
        };
    }

    /** A browser that says only Instagram signs in with cookies. */
    static final BrowserSignIn COOKIES_FOR_INSTAGRAM = new FakeBrowser();

    private static final class FakeBrowser implements BrowserSignIn {
        @Override public boolean isCookieNetwork(Network n) { return n == Network.INSTAGRAM; }
        @Override public java.util.concurrent.CompletableFuture<java.util.List<app.unichat.api.BrowserSession>> findSessions(Network n) { return NONE.findSessions(n); }
        @Override public java.util.concurrent.CompletableFuture<java.util.List<app.unichat.api.BrowserSession>> findSessions(app.unichat.api.CookieSpec s) { return NONE.findSessions(s); }
        @Override public app.unichat.api.CookieTxtResult fromCookieTxt(java.nio.file.Path f, Network n) { return NONE.fromCookieTxt(f, n); }
        @Override public app.unichat.api.CookieTxtResult fromCookieTxt(java.nio.file.Path f, app.unichat.api.CookieSpec s) { return NONE.fromCookieTxt(f, s); }
        @Override public java.nio.file.@Nullable Path chromeFor(Network n) { return null; }
        @Override public java.nio.file.@Nullable Path installedChrome() { return null; }
        @Override public ChromeRun chrome(Network n, app.unichat.api.BridgeSignIn.CookieParams p, java.nio.file.Path c) { return NONE.chrome(n, p, c); }
    }

    @Test
    void eachNetworkGoesItsWay() {
        BridgeDemo svc = new BridgeDemo();
        svc.signIn = new ScriptedBridgeSignIn();
        assertEquals(SignInPlans.Plan.TELEGRAM_KEYS_FIRST, SignInPlans.plan(svc, Network.TELEGRAM, keys(false), COOKIES_FOR_INSTAGRAM));
        assertEquals(SignInPlans.Plan.BRIDGE_API, SignInPlans.plan(svc, Network.TELEGRAM, keys(true), COOKIES_FOR_INSTAGRAM));
        assertEquals(SignInPlans.Plan.BRIDGE_API, SignInPlans.plan(svc, Network.INSTAGRAM, keys(false), COOKIES_FOR_INSTAGRAM));
        svc.signIn = null;
        assertEquals(SignInPlans.Plan.BOT_COOKIES, SignInPlans.plan(svc, Network.INSTAGRAM, keys(true), COOKIES_FOR_INSTAGRAM));
        assertEquals(SignInPlans.Plan.BOT_DISCORD, SignInPlans.plan(svc, Network.DISCORD, keys(true), COOKIES_FOR_INSTAGRAM));
        assertEquals(SignInPlans.Plan.BOT_PLAIN, SignInPlans.plan(svc, Network.SIGNAL, keys(true), COOKIES_FOR_INSTAGRAM));
        assertEquals(SignInPlans.Plan.BOT_PLAIN, SignInPlans.plan(new MockChatService(), Network.TELEGRAM, keys(false), COOKIES_FOR_INSTAGRAM),
                "no bridge access: the bot chat");
    }
}
