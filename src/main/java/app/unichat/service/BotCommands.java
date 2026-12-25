package app.unichat.service;

import app.unichat.api.SessionCookies;
import app.unichat.model.Network;
import app.unichat.support.DiscordTokens;
import app.unichat.support.I18n;

/**
 * What a bridge bot is sent to sign in. A value comes from a page or a file (a stranger may have written it): one with a
 * line break or a control character would be a second command to the bot, so it is refused, and the refusal never
 * repeats the value.
 */
public final class BotCommands {
    private BotCommands() {}

    /** The bot's command to sign in to Discord with {@code token}, a user's token and nothing else. */
    public static String discordToken(Network n, String token) {
        if (!DiscordTokens.isUserToken(token)) throw new IllegalArgumentException(I18n.t("login.discord.badToken"));
        return "!" + n.protocolId() + " login-token user " + token;
    }

    /** The cookies as the JSON the bot reads, every name and value on one line. */
    public static String cookies(SessionCookies c) {
        for (var e : c.values().entrySet()) {
            if (controls(e.getKey()) || controls(e.getValue())) throw new IllegalArgumentException(I18n.t("login.cookies.badValue"));
        }
        return c.toBridgeJson();
    }

    private static boolean controls(String s) {
        return s.chars().anyMatch(Character::isISOControl);
    }
}
