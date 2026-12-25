package app.unichat.service;

import app.unichat.api.BrowserSignIn;
import app.unichat.api.TelegramApiKeys;
import app.unichat.model.Network;

/** Which way a network signs in: the bridge's own sign-in when it has one (Telegram's keys first), else the bot's chat. */
public final class SignInPlans {
    private SignInPlans() {}

    /** A way in. */
    public enum Plan { BRIDGE_API, TELEGRAM_KEYS_FIRST, BOT_COOKIES, BOT_DISCORD, BOT_PLAIN }

    /** {@code n}'s way in on {@code svc}, with the Telegram keys and browsers as they are. */
    public static Plan plan(ChatService svc, Network n, TelegramApiKeys keys, BrowserSignIn browser) {
        BridgeAccess access = svc.bridgeAccess();
        if (access != null && access.bridgeLogin(n) != null) {
            // Telegram won't run without the person's own keys: asked first, not as an error afterwards.
            return n == Network.TELEGRAM && !keys.saved() ? Plan.TELEGRAM_KEYS_FIRST : Plan.BRIDGE_API;
        }
        if (browser.isCookieNetwork(n)) return Plan.BOT_COOKIES;
        return n == Network.DISCORD ? Plan.BOT_DISCORD : Plan.BOT_PLAIN;
    }
}
