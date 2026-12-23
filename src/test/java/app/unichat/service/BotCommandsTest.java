package app.unichat.service;

import app.unichat.api.SessionCookies;
import app.unichat.model.Network;
import app.unichat.support.I18n;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** What a bridge bot is sent to sign in: a stranger's value never becomes a second command. */
class BotCommandsTest {
    private static final String TOKEN = "MTIzNDU2Nzg5MDEyMzQ1" + "Njc4.GaBcDe.abcdefghijklmnopqrstuvwxyz0123";

    @Test
    void aDiscordTokenGoesAsTheBotsCommand() {
        assertEquals("!discord login-token user " + TOKEN, BotCommands.discordToken(Network.DISCORD, TOKEN));
    }

    @Test
    void aTokenWithALineBreakIsRefusedNeverSent() {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> BotCommands.discordToken(Network.DISCORD, TOKEN + "\n!discord logout"));
        assertEquals(I18n.t("login.discord.badToken"), e.getMessage());
        assertFalse(String.valueOf(e.getMessage()).contains(TOKEN));
    }

    @Test
    void aCookieWithALineBreakIsRefused() {
        assertEquals("{\"a\":\"1\",\"b\":\"2\"}", BotCommands.cookies(new SessionCookies(Network.INSTAGRAM, Map.of("b", "2", "a", "1"))));
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> BotCommands.cookies(new SessionCookies(Network.INSTAGRAM, Map.of("sessionid", "abc\n!ig logout"))));
        assertFalse(String.valueOf(e.getMessage()).contains("abc"));
        assertThrows(IllegalArgumentException.class,
                () -> BotCommands.cookies(new SessionCookies(Network.INSTAGRAM, Map.of("sessionid", "abc\u0007"))));
    }
}
