package app.unichat.web;

import app.unichat.CoreAlone;
import app.unichat.api.BridgeReleases;
import app.unichat.api.BridgeReleases.Outdated;
import app.unichat.api.Core;
import app.unichat.service.FakeBridgeReleases;
import app.unichat.service.OlderService;
import app.unichat.service.WindowStates;
import app.unichat.service.WindowViews;
import app.unichat.settings.Settings;
import app.unichat.support.ManualLater;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import static app.unichat.web.WebSettingsSteps.itemQuery;
import static app.unichat.web.WebSteps.quoted;
import static app.unichat.web.WebSteps.ready;
import static app.unichat.web.WebSteps.settled;
import static app.unichat.web.WebSteps.until;

/** The web window draws the core's "!" on the gear, says it to a screen reader, and its Redes lists the bridges as the core does. */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class WebRailBridgeUiTest {
    private static final Instant NOW = Instant.parse("2030-03-04T12:30:00Z");
    private static final Outdated WA = new Outdated("whatsapp", "v0.2612.0", "v0.2701.0",
            "https://github.com/mautrix/whatsapp/releases/tag/v0.2701.0");
    private static final String GEAR = "document.querySelector('.rail [data-id=settings]')";

    private final BridgeReleases before = Core.bridgeReleases();
    private final FakeBridgeReleases releases = new FakeBridgeReleases();
    private final OlderService svc = new OlderService();
    private final ManualLater later = new ManualLater();
    private final WindowViews views = WindowViews.start(svc, WindowStates.shared(), later, Clock.fixed(NOW, ZoneOffset.UTC));

    @AfterEach
    void clean() {
        WindowViews.forget(svc);
        WindowStates.shared().flush();
        Settings.get().clearSession();
        svc.stop();
        Core.use(before);
    }

    @Test
    void theMarkComesWithTheCoreAndLeadsToTheList() throws Exception {
        Core.use(releases);
        svc.put(app.unichat.service.ListedService.chat("!ana", app.unichat.model.Network.TELEGRAM, "Ana", NOW.minusSeconds(60)));
        try (CoreAlone core = CoreAlone.start(svc); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            ready(p, core);
            until(p, GEAR + " !== null && !" + GEAR + ".querySelector('.badge')");
            releases.set(List.of(WA));
            settled(p);
            later.runAll();
            String said = views.list(WebSteps.windowId(p)).rail().settings().a11y();
            until(p, GEAR + ".querySelector('.badge')?.textContent === '!' && " + GEAR + ".getAttribute('aria-label') === " + quoted(said));
            p.click(".rail [data-id=settings]");
            until(p, "document.querySelector('#settings')?.dataset.page === 'networks'");
            until(p, itemQuery("networks.bridge.whatsapp") + "?.querySelector('a')?.getAttribute('href') === " + quoted(WA.url())
                    + " && " + itemQuery("networks.bridge.whatsapp") + ".querySelector('a').textContent === "
                    + quoted("WhatsApp: 0.2612.0 → 0.2701.0"));
            releases.set(List.of());
            settled(p);
            later.runAll();
            until(p, itemQuery("networks.bridge.whatsapp") + " === null"); // the open page follows the core too
        }
    }
}
