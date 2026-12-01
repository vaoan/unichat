package app.unichat.support;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The one shape of a Discord user token, read by the sign-in window and by shared sessions alike. Every token is made up. */
class DiscordTokensTest {
    @Test
    void aUserTokensShapesAreAccepted() {
        assertTrue(DiscordTokens.isUserToken("MTIzNDU2Nzg5MDEyMzQ1Njc4OQ.GaBcDe.abcdefghijklmnopqrstuvwxyz0123456789AB"));
        assertTrue(DiscordTokens.isUserToken("mfa.abcdefghijklmnopqrstuvwxyz0123456789ABCDEFGHIJKLMN_-"));
    }

    @Test
    void anythingElseIsNot() {
        assertFalse(DiscordTokens.isUserToken(null));
        assertFalse(DiscordTokens.isUserToken(""));
        assertFalse(DiscordTokens.isUserToken("a.b.c"));
        assertFalse(DiscordTokens.isUserToken("MTIz.GaBcDe.abc def"), "no spaces (it goes into a bot command)");
        assertFalse(DiscordTokens.isUserToken("Bot MTIzNDU2Nzg5MDEyMzQ1Njc4OQ.GaBcDe.abcdefghijklmnopqrstuvwxyz0123456789AB"),
                "a bot's token isn't the person's");
        assertFalse(DiscordTokens.isUserToken("MTIzNDU2Nzg5MDEyMzQ1Njc4OQ.GaBcDe.abcdefghijklmnopqrstuvwxyz0123456789AB\n!discord logout"));
    }
}
