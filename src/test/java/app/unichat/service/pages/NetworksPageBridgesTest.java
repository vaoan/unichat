package app.unichat.service.pages;

import app.unichat.api.BridgeReleases;
import app.unichat.api.BridgeReleases.Outdated;
import app.unichat.api.Core;
import app.unichat.api.MemoryPreferences;
import app.unichat.api.Preferences;
import app.unichat.api.SettingsPages.Group;
import app.unichat.api.SettingsPages.Item;
import app.unichat.api.SettingsPages.Kind;
import app.unichat.service.FakeBridgeReleases;
import app.unichat.support.I18n;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/** Ajustes → Redes lists each bridge with a newer release out: installed → available, a link to its release. */
class NetworksPageBridgesTest {
    private static final String WA_PAGE = "https://github.com/mautrix/whatsapp/releases/tag/v0.2701.0";
    @TempDir
    Path dir;
    private final Preferences prefsBefore = Core.preferences();
    private final BridgeReleases before = Core.bridgeReleases();
    private final FakeBridgeReleases releases = new FakeBridgeReleases();

    @BeforeEach
    void fakes() {
        Core.use(new MemoryPreferences(dir));
        Core.use(releases);
    }

    @AfterEach
    void back() {
        Core.use(prefsBefore);
        Core.use(before);
    }

    private static Group bridges(Drawn d) {
        return d.page().groups().stream().filter(g -> g.title().equals(I18n.t("settings.networks.bridgeUpdates"))).findFirst()
                .orElseThrow(() -> new AssertionError("no bridges' group in " + d.page()));
    }

    @Test
    void upToDateThereIsNoList() {
        Drawn d = new NetworksPage().draw(Contexts.plain());
        assertFalse(d.page().groups().stream().anyMatch(g -> g.title().equals(I18n.t("settings.networks.bridgeUpdates"))));
    }

    @Test
    void eachOutdatedBridgeIsALinkToItsReleaseFirstOnThePage() {
        releases.set(List.of(new Outdated("discord", "v0.7.8", "v0.7.9", "https://github.com/mautrix/discord/releases/tag/v0.7.9"),
                new Outdated("whatsapp", "v0.2612.0", "v0.2701.0", WA_PAGE)));
        Drawn d = new NetworksPage().draw(Contexts.plain());
        assertEquals(I18n.t("settings.networks.bridgeUpdates"), d.page().groups().get(1).title(), "right after the intro");
        Group g = bridges(d);
        assertEquals(I18n.t("settings.networks.bridgeUpdatesHelp"), g.help());
        assertEquals(List.of("networks.bridge.discord", "networks.bridge.whatsapp"), g.items().stream().map(Item::id).toList());
        Item wa = d.item("networks.bridge.whatsapp");
        assertEquals(Kind.LINK, wa.kind());
        assertEquals(WA_PAGE, wa.detail(), "opened through the window's safe link path");
        assertEquals("WhatsApp: 0.2612.0 → 0.2701.0", wa.label());
        assertEquals("Puente de WhatsApp: versión 0.2612.0 instalada, versión 0.2701.0 disponible. Abre la página de la versión", wa.a11y());
    }

    @Test
    void andInEnglish() {
        I18n.use("en");
        try {
            releases.set(List.of(new Outdated("facebook", "v0.2612.0", "v0.2701.0", "https://github.com/mautrix/meta/releases/tag/v0.2701.0")));
            Drawn d = new NetworksPage().draw(Contexts.plain());
            assertEquals("Bridge updates", bridges(d).title());
            Item fb = d.item("networks.bridge.facebook");
            assertEquals("Messenger: 0.2612.0 → 0.2701.0", fb.label());
            assertEquals("Messenger bridge: version 0.2612.0 installed, version 0.2701.0 available. Opens its release page", fb.a11y());
        } finally {
            I18n.use("es");
        }
    }

    @Test
    void anAddressThatIsntAWebPageIsOnlyItsWords() {
        releases.set(List.of(new Outdated("whatsapp", "v0.2612.0", "v0.2701.0", "file:///etc/passwd")));
        Item wa = new NetworksPage().draw(Contexts.plain()).item("networks.bridge.whatsapp");
        assertEquals(Kind.TEXT, wa.kind());
        assertEquals("", wa.detail());
    }
}
