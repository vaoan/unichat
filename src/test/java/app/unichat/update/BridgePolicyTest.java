package app.unichat.update;

import app.unichat.api.BridgeReleases.Installed;
import app.unichat.api.BridgeReleases.Outdated;
import app.unichat.api.Release;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The bridges' release rules, with no network: what GitHub said of a bridge, and which installed ones are behind it. */
class BridgePolicyTest {
    private static final String WA = "https://github.com/mautrix/whatsapp/releases";

    @Test
    void aReleaseOfTheBridgesRepositoryIsRead() {
        Release r = BridgePolicy.parse("{\"tag_name\":\"v0.2701.0\",\"html_url\":\"" + WA + "/tag/v0.2701.0\"}", "mautrix/whatsapp");
        assertEquals(new Release("v0.2701.0", WA + "/tag/v0.2701.0"), r);
    }

    @Test
    void thePageIsMadeFromTheTagWhateverTheAnswerSays() {
        for (String page : List.of("https://github.com/vaoan/unichat/releases/tag/v1", WA + "/../../../evil/x",
                WA + "/%2e%2e/%2e%2e/%2e%2e/attacker/fake/releases", "javascript:alert(1)")) {
            assertEquals(WA + "/tag/v1", read("{\"tag_name\":\"v1\",\"html_url\":\"" + page + "\"}").url(), page);
        }
        assertEquals(WA + "/tag/v1", read("{\"tag_name\":\"v1\"}").url());
    }

    private static Release read(String json) {
        Release r = BridgePolicy.parse(json, "mautrix/whatsapp");
        if (r == null) throw new AssertionError("no release in " + json);
        return r;
    }

    @Test
    void aMalformedAnswerOrAnythingButAPlainVersionIsNone() {
        assertNull(BridgePolicy.parse("<html>rate limited</html>", "mautrix/whatsapp"));
        assertNull(BridgePolicy.parse("{\"message\":\"API rate limit exceeded\"}", "mautrix/whatsapp"));
        assertNull(BridgePolicy.parse("[1,2]", "mautrix/whatsapp"));
        assertNull(BridgePolicy.parse("{\"tag_name\":\"v0.2701.0-rc1\"}", "mautrix/whatsapp"), "a pre-release isn't offered");
        assertNull(BridgePolicy.parse("{\"tag_name\":\"nightly\"}", "mautrix/whatsapp"));
        assertNull(BridgePolicy.parse("{\"tag_name\":\"v1.2.3.4.5\"}", "mautrix/whatsapp"));
    }

    @Test
    void onlyAPlainOwnerAndNameIsARepository() {
        assertTrue(BridgePolicy.repo("mautrix/whatsapp"));
        assertTrue(BridgePolicy.repo("vaoan/unichat"));
        assertFalse(BridgePolicy.repo("mautrix/../x"));
        assertFalse(BridgePolicy.repo("mautrix"));
        assertFalse(BridgePolicy.repo("a/b/c"));
        assertFalse(BridgePolicy.repo("a/b?x=1"));
        assertFalse(BridgePolicy.repo(""));
    }

    @Test
    void onlyTheBridgesBehindTheirLatestReleaseAreOutdatedByName() {
        List<Installed> here = List.of(new Installed("whatsapp", "mautrix/whatsapp", "v0.2612.0+natives-7"),
                new Installed("signal", "mautrix/signal", "v0.2612.0"),
                new Installed("discord", "mautrix/discord", "v0.7.8+natives-7"),
                new Installed("telegram", "mautrix/telegram", "v0.2612.0"),
                new Installed("linkedin", "mautrix/linkedin", "0123456789abcdef0123456789abcdef01234567"));
        Map<String, Release> known = Map.of(
                "whatsapp", new Release("v0.2701.0", WA + "/tag/v0.2701.0"),
                "signal", new Release("v0.2612.0", "https://github.com/mautrix/signal/releases/tag/v0.2612.0"),
                "discord", new Release("v0.7.9", "https://github.com/mautrix/discord/releases/tag/v0.7.9"),
                "linkedin", new Release("v0.2701.0", "https://github.com/mautrix/linkedin/releases/tag/v0.2701.0"));
        assertEquals(List.of(new Outdated("discord", "v0.7.8", "v0.7.9", "https://github.com/mautrix/discord/releases/tag/v0.7.9"),
                        new Outdated("whatsapp", "v0.2612.0", "v0.2701.0", WA + "/tag/v0.2701.0")),
                BridgePolicy.outdated(here, i -> known.get(i.bridge())),
                "up to date, never asked and pinned at a commit are left out; Unichat's own build counts as its tag");
    }

    @Test
    void anOlderAnswerThanWhatsInstalledIsNothing() {
        List<Installed> here = List.of(new Installed("whatsapp", "mautrix/whatsapp", "v0.2701.0"));
        assertEquals(List.of(), BridgePolicy.outdated(here, b -> new Release("v0.2612.0", WA)));
    }
}
