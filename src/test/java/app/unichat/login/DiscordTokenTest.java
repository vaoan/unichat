package app.unichat.login;

import app.unichat.api.DiscordToken;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DiscordTokenTest {
    @Test
    void acceptsDiscordTokenShapes() {
        assertTrue(DiscordToken.isToken("MTIzNDU2Nzg5MDEyMzQ1Njc4OQ.GaBcDe.abcdefghijklmnopqrstuvwxyz0123456789AB"));
        assertTrue(DiscordToken.isToken("mfa.abcdefghijklmnopqrstuvwxyz0123456789ABCDEFGHIJKLMN_-"));
    }

    @Test
    void rejectsAnythingElse() {
        assertFalse(DiscordToken.isToken(null));
        assertFalse(DiscordToken.isToken(""));
        assertFalse(DiscordToken.isToken("null"));
        assertFalse(DiscordToken.isToken("not a token"));
        assertFalse(DiscordToken.isToken("a.b.c"));
        assertFalse(DiscordToken.isToken("MTIz.GaBcDe.abc def"), "no spaces (it goes into a bot command)");
    }

    @Test
    void chromeAsksForTheTokenThePageHolds() {
        app.unichat.api.BridgeSignIn.CookieParams p = DiscordToken.chromeParams();
        assertTrue(p.url().equals(DiscordToken.LOGIN_URL) && DiscordToken.EXTRACT_JS.equals(p.extractJs()), "discord.com, read by the page's script");
        var f = p.fields().getFirst();
        assertTrue(p.fields().size() == 1 && "token".equals(f.id()) && f.required(), "one field, the token");
        assertTrue("special".equals(f.sources().getFirst().type()) && app.unichat.support.DiscordTokens.PATTERN.equals(f.pattern()),
                "filled from the page, only in a token's shape");
    }
}
