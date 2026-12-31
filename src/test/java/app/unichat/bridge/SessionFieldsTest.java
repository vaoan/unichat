package app.unichat.bridge;

import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Which login values each cookie/token bridge keeps and which login step field each one fills (the table in
 * {@code server/CLAUDE.md}, "Shared sessions"). Every value here is made up.
 */
class SessionFieldsTest {
    @Test
    void aMetaLoginsWebCookiesAreItsCookiesOnlyWithTheOneThatSaysWhichLogin() {
        String xs = "x" + "s-" + 9_876_543L;
        assertEquals(Optional.of(Map.of("xs", xs, "c_user", "2")),
                SessionFields.webCookies("facebook", Map.of("xs", xs, "c_user", "2", SessionFields.FLOW, "facebook", "other", "y")),
                "the flow isn't a cookie, nor a field the bridge doesn't keep");
        assertEquals(Optional.of(Map.of("sessionid", "s1d", "mid", "m")),
                SessionFields.webCookies("instagram", Map.of("sessionid", "s1d", "mid", "m", "csrftoken", "a\tb")),
                "a value that isn't one token is left out");
        assertEquals(Optional.empty(), SessionFields.webCookies("facebook", Map.of("xs", xs, SessionFields.FLOW, "messenger")),
                "a Messenger login's cookies are messenger.com's");
        assertEquals(Optional.empty(), SessionFields.webCookies("instagram", Map.of("csrftoken", "c")), "no sessionid: nobody");
        assertEquals(Optional.empty(), SessionFields.webCookies("twitter", Map.of("ct0", "a", "auth_token", "b")), "only Meta's");
    }

    /** user-id.timestamp.hmac, the shape of a Discord user token; made up. */
    static final String DISCORD_TOKEN = "MTAwMDAwMDAwMDAwMDAwMDAw.Gabcde.abcdefghijklmnopqrstuvwxyz0123";

    @Test
    void instagramMapsTheSpikesFields() {
        String metadata = """
                {"platform":"instagram","cookies":{"sessionid":"s1","csrftoken":"c1","ds_user_id":"42","mid":"m1",
                 "ig_did":"d1","rur":"not-asked"},"wa_device_id":7}""";
        assertEquals(Optional.of(Map.of("sessionid", "s1", "csrftoken", "c1", "ds_user_id", "42", "mid", "m1", "ig_did", "d1")),
                SessionFields.fromMetadata("instagram", metadata));
        assertEquals(Optional.of("instagram"), SessionFields.flow("instagram"));
    }

    @Test
    void facebookMapsTheSpikesFieldsAndItsFlowFollowsThePlatform() {
        String fb = """
                {"platform":"facebook","cookies":{"xs":"x1","c_user":"100","datr":"d1","sb":"not-asked"}}""";
        Map<String, String> fields = SessionFields.fromMetadata("facebook", fb).orElseThrow();
        assertEquals(Map.of("xs", "x1", "c_user", "100", "datr", "d1"), fields);
        assertEquals(Optional.of("facebook"), SessionFields.flow("facebook", fields));

        Map<String, String> messenger = SessionFields.fromMetadata("facebook",
                "{\"platform\":\"messenger\",\"cookies\":{\"xs\":\"x1\",\"c_user\":\"100\",\"datr\":\"d1\"}}").orElseThrow();
        assertEquals(Map.of("xs", "x1", "c_user", "100", "datr", "d1", SessionFields.FLOW, "messenger"), messenger);
        assertEquals(Optional.of("messenger"), SessionFields.flow("facebook", messenger));

        Map<String, String> tor = SessionFields.fromMetadata("facebook",
                "{\"platform\":\"facebook-tor\",\"cookies\":{\"xs\":\"x1\",\"c_user\":\"100\",\"datr\":\"d1\"}}").orElseThrow();
        assertEquals(Optional.of("facebook"), SessionFields.flow("facebook", tor));
    }

    @Test
    void messengerLiteIsLinkedAgain() {
        assertEquals(Optional.empty(), SessionFields.fromMetadata("facebook",
                "{\"platform\":\"messenger-lite\",\"cookies\":{\"xs\":\"x1\",\"c_user\":\"100\",\"datr\":\"d1\"}}"));
        assertEquals(Optional.empty(), SessionFields.fromMetadata("facebook",
                "{\"platform\":\"messenger-lite-android\",\"cookies\":{\"xs\":\"x1\",\"c_user\":\"100\",\"datr\":\"d1\"}}"));
    }

    @Test
    void twitterMapsTheSpikesFields() {
        String metadata = """
                {"cookies":"guest_id=g1; ct0=csrf1; auth_token=auth1; twid=u%3D1","secret_key":"never","signing_key":"never",
                 "signing_key_version":"1"}""";
        assertEquals(Optional.of(Map.of("ct0", "csrf1", "auth_token", "auth1")), SessionFields.fromMetadata("twitter", metadata));
        assertEquals(Optional.of("cookies"), SessionFields.flow("twitter"));
    }

    @Test
    void slackMapsTheSpikesFields() {
        assertEquals(Optional.of(Map.of("auth_token", "xoxc-1-2-3", "cookie_token", "xoxd-abc%2Fdef")),
                SessionFields.fromMetadata("slack",
                        "{\"email\":\"someone@example.com\",\"token\":\"xoxc-1-2-3\",\"cookie_token\":\"xoxd-abc%2Fdef\"}"));
        assertEquals(Optional.of("token"), SessionFields.flow("slack"));
    }

    @Test
    void aSlackAppLoginIsLinkedAgain() {
        assertEquals(Optional.empty(), SessionFields.fromMetadata("slack",
                "{\"email\":\"\",\"token\":\"xoxb-1\",\"app_token\":\"xapp-1\"}"));
    }

    @Test
    void linkedinMapsTheSpikesFields() {
        String metadata = """
                {"cookies":[{"Name":"li_at","Value":"at1","Path":"/"},{"Name":"JSESSIONID","Value":"ajax:123","Quoted":true}],
                 "x_li_track":"{\\"clientVersion\\":\\"1.0\\"}","x_li_page_instance":"urn:li:page:messaging;abc=="}""";
        assertEquals(Optional.of(Map.of(
                        "fi.mau.linkedin.login.cookie_header", "li_at=at1; JSESSIONID=\"ajax:123\"",
                        "fi.mau.linkedin.login.x_li_track", "{\"clientVersion\":\"1.0\"}",
                        "fi.mau.linkedin.login.x_li_page_instance", "urn:li:page:messaging;abc==")),
                SessionFields.fromMetadata("linkedin", metadata));
        assertEquals(Optional.of("cookies"), SessionFields.flow("linkedin"));
    }

    @Test
    void aLinkedinSessionMadeAsAnotherBrowserIsNotShared() {
        String metadata = """
                {"cookies":"li_at=at1; JSESSIONID=ajax:123","x_li_track":"{\\"clientVersion\\":\\"1.0\\"}",
                 "x_li_page_instance":"urn:li:page:p"%s}""";
        assertTrue(SessionFields.fromMetadata("linkedin", metadata.formatted("")).isPresent());
        assertTrue(SessionFields.fromMetadata("linkedin", metadata.formatted(",\"browser_headers\":{}")).isPresent());
        assertEquals(Optional.empty(), SessionFields.fromMetadata("linkedin",
                metadata.formatted(",\"browser_headers\":{\"User-Agent\":[\"Otro/1.0\"]}")),
                "the other computer's bridge would use it as its own browser, and LinkedIn would cancel it everywhere");
    }

    @Test
    void linkedinsOlderCookieStringIsReadToo() {
        String metadata = """
                {"cookies":"li_at=at1; JSESSIONID=ajax:123","x_li_track":"{\\"clientVersion\\":\\"1.0\\"}",
                 "x_li_page_instance":"urn:li:page:p"}""";
        assertEquals(Optional.of("li_at=at1; JSESSIONID=ajax:123"), SessionFields.fromMetadata("linkedin", metadata)
                .map(f -> f.get("fi.mau.linkedin.login.cookie_header")));
    }

    @Test
    void discordMapsTheSpikesFields() {
        assertEquals(Optional.of(Map.of("token", DISCORD_TOKEN)), SessionFields.fromLegacyDiscordToken(DISCORD_TOKEN));
        assertEquals(Optional.empty(), SessionFields.flow("discord"), "a bot command, not a /v3 flow");
        assertEquals(Optional.empty(), SessionFields.fromMetadata("discord", "{}"), "legacy: no user_login");
    }

    @Test
    void aDiscordBotOrOauthTokenIsNotShared() {
        assertEquals(Optional.empty(), SessionFields.fromLegacyDiscordToken("Bot " + DISCORD_TOKEN));
        assertEquals(Optional.empty(), SessionFields.fromLegacyDiscordToken("Bearer " + DISCORD_TOKEN));
    }

    @Test
    void googleMessagesAndDeviceNetworksAreNeverShared() {
        for (String b : new String[]{"gmessages", "whatsapp", "telegram", "signal"}) {
            assertFalse(SessionFields.shared(b), b);
            assertEquals(Optional.empty(), SessionFields.fromMetadata(b, "{\"cookies\":{\"sessionid\":\"s1\"},\"token\":\"t\"}"), b);
        }
        for (String b : new String[]{"discord", "twitter", "instagram", "facebook", "linkedin", "slack"}) {
            assertTrue(SessionFields.shared(b), b);
        }
    }

    @Test
    void metadataWithoutTheValuesMapsToNothing() {
        assertEquals(Optional.empty(), SessionFields.fromMetadata("instagram", "{\"cookies\":{}}"));
        assertEquals(Optional.empty(), SessionFields.fromMetadata("instagram", "{\"cookies\":null}"));
        assertEquals(Optional.empty(), SessionFields.fromMetadata("instagram",
                "{\"cookies\":{\"sessionid\":\"s1\",\"csrftoken\":\"c1\",\"ds_user_id\":\"42\",\"mid\":\"m1\"}}"), "one missing");
        assertEquals(Optional.empty(), SessionFields.fromMetadata("twitter", "{\"cookies\":\"ct0=c1\"}"));
        assertEquals(Optional.empty(), SessionFields.fromMetadata("linkedin",
                "{\"cookies\":[{\"Name\":\"li_at\",\"Value\":\"a\"}],\"x_li_track\":\"t\",\"x_li_page_instance\":\"p\"}"),
                "no JSESSIONID");
        assertEquals(Optional.empty(), SessionFields.fromMetadata("slack", "{\"token\":\"xoxc-1\",\"cookie_token\":\"\"}"));
        assertEquals(Optional.empty(), SessionFields.fromMetadata("instagram", "not json"));
        assertEquals(Optional.empty(), SessionFields.fromMetadata("instagram", "[1]"));
    }

    @Test
    void aStoredValueThatIsntValidMapsToNothing() {
        assertEquals(Optional.empty(), SessionFields.fromMetadata("twitter", "{\"cookies\":\"ct0=c\\n1; auth_token=a1\"}"));
        assertEquals(Optional.empty(), SessionFields.fromMetadata("slack",
                "{\"token\":\"xoxc-1\",\"cookie_token\":\"xoxd; evil=1\"}"));
    }

    @Test
    void aValueWithALineBreakOrControlCharacterIsNotValid() {
        assertFalse(SessionFields.valid("twitter", "auth_token", "a\nb"));
        assertFalse(SessionFields.valid("twitter", "auth_token", "a\u0000b"));
        assertFalse(SessionFields.valid("twitter", "auth_token", "a\u007fb"));
        assertFalse(SessionFields.valid("linkedin", "fi.mau.linkedin.login.x_li_track", "a\u2028b"), "a Unicode line break");
        assertFalse(SessionFields.valid("twitter", "auth_token", "a".repeat(9 * 1024)));
        assertFalse(SessionFields.valid("twitter", "auth_token", ""));
        assertTrue(SessionFields.valid("twitter", "auth_token", "a1b2c3"));
        assertFalse(SessionFields.valid("discord", "token", "x y"));
        assertFalse(SessionFields.valid("discord", "token", DISCORD_TOKEN + "\n!discord logout"));
        assertTrue(SessionFields.valid("discord", "token", DISCORD_TOKEN));
    }

    @Test
    void aSingleCookieCantCarryAnother() {
        assertFalse(SessionFields.valid("instagram", "sessionid", "s1; csrftoken=x"));
        assertFalse(SessionFields.valid("instagram", "sessionid", "s1 x"));
        assertTrue(SessionFields.valid("linkedin", "fi.mau.linkedin.login.cookie_header", "li_at=a; JSESSIONID=\"ajax:1\""));
    }

    @Test
    void aValueIsValidOnlyForItsOwnNetworksFields() {
        assertFalse(SessionFields.valid("twitter", "sessionid", "s1"), "an Instagram field");
        assertFalse(SessionFields.valid("discord", "auth_token", DISCORD_TOKEN));
        assertFalse(SessionFields.valid("gmessages", "token", "t"));
        assertTrue(SessionFields.valid("facebook", SessionFields.FLOW, "messenger"));
        assertFalse(SessionFields.valid("facebook", SessionFields.FLOW, "messenger-lite"), "only a flow it shares");
        assertFalse(SessionFields.valid("instagram", SessionFields.FLOW, "instagram"), "only Messenger's choice travels");
    }

    @Test
    void xAsksThePersonForItsPinAndMetasHistoryPinIsSkipped() {
        assertEquals(Optional.of(new SessionFields.FollowUp("fi.mau.twitter.login.juicebox_pin", "pin", true)),
                SessionFields.followUp("twitter"));
        assertEquals(Optional.of(new SessionFields.FollowUp("fi.mau.meta.history_pin", "pin", false)),
                SessionFields.followUp("facebook"));
        assertEquals(Optional.empty(), SessionFields.followUp("instagram"));
        assertEquals(Optional.empty(), SessionFields.followUp("slack"));
    }

    /** The secret that says which session it is: what two computers compare, never a token a site renews on its own. */
    @Test
    void eachNetworksSessionIsToldByItsIdentity() {
        assertEquals("s1", SessionFields.identity("instagram", Map.of("sessionid", "s1", "csrftoken", "c1")));
        assertEquals("x1", SessionFields.identity("facebook", Map.of("xs", "x1", "c_user", "4")));
        assertEquals("a1", SessionFields.identity("twitter", Map.of("auth_token", "a1", "ct0", "c")));
        assertEquals("t1", SessionFields.identity("discord", Map.of("token", "t1")));
        assertEquals("a2", SessionFields.identity("slack", Map.of("auth_token", "a2", "cookie_token", "d")));
        assertEquals("AQ1", SessionFields.identity("linkedin",
                Map.of("fi.mau.linkedin.login.cookie_header", "JSESSIONID=\"ajax:1\"; li_at=AQ1; lang=v=2")));
        assertEquals("AQ2", SessionFields.identity("linkedin", Map.of("fi.mau.linkedin.login.cookie_header", "li_at=AQ2")));
        assertNull(SessionFields.identity("linkedin", Map.of("fi.mau.linkedin.login.cookie_header", "JSESSIONID=x; xli_at=no")));
        assertNull(SessionFields.identity("instagram", Map.of("csrftoken", "c1")));
        assertNull(SessionFields.identity("whatsapp", Map.of("x", "y")));
    }
}
