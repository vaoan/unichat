package app.unichat.service;

import app.unichat.api.BridgeReleases;
import app.unichat.api.BridgeReleases.Outdated;
import app.unichat.api.ChatList;
import app.unichat.api.ChatList.RailButton;
import app.unichat.api.CloudSync;
import app.unichat.api.Core;
import app.unichat.api.WindowState.Sheet;
import app.unichat.support.I18n;
import app.unichat.support.ManualLater;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The "!" on the rail's gear while a bridge here has a newer release out, as the core draws it for every window. */
class BridgeGearTest {
    private static final Instant NOW = Instant.parse("2030-03-04T12:30:00Z");
    private static final Outdated WA = new Outdated("whatsapp", "v0.2612.0", "v0.2701.0",
            "https://github.com/mautrix/whatsapp/releases/tag/v0.2701.0");
    private static final Outdated FB = new Outdated("facebook", "v0.2612.0", "v0.2701.0",
            "https://github.com/mautrix/meta/releases/tag/v0.2701.0");
    private final BridgeReleases before = Core.bridgeReleases();
    private final FakeBridgeReleases releases = new FakeBridgeReleases();
    private final OlderService svc = new OlderService();
    private final WindowStates states = WindowStates.inMemory();
    private final ManualLater later = new ManualLater();
    private final WindowViews views = WindowViews.start(svc, states, later, Clock.fixed(NOW, ZoneOffset.UTC));
    private final ChatList list = views.list("w");

    @BeforeEach
    void fake() { Core.use(releases); }

    @AfterEach
    void stop() {
        WindowViews.forget(svc);
        svc.stop();
        Core.use(before);
    }

    @Test
    void upToDateTheGearHasNoMark() {
        RailButton gear = list.rail().settings();
        assertEquals("", gear.badge());
        assertEquals(I18n.t("rail.settings"), gear.label());
        assertEquals(I18n.t("rail.settings"), gear.a11y());
    }

    @Test
    void anOutdatedBridgeMarksTheGearAndSaysWhichInSpanish() {
        releases.set(List.of(WA));
        RailButton gear = list.rail().settings();
        assertEquals("!", gear.badge());
        assertEquals("Hay una versión nueva del puente de WhatsApp (Ajustes → Redes)", gear.label());
        assertEquals("Ajustes. Hay una versión nueva del puente de WhatsApp (Ajustes → Redes)", gear.a11y());
        releases.set(List.of(FB, WA));
        assertEquals("Ajustes. Hay versiones nuevas de 2 puentes: Messenger, WhatsApp (Ajustes → Redes)", list.rail().settings().a11y(),
                "facebook is Messenger to the person");
    }

    @Test
    void theMarkedGearOpensWhereTheBridgesAreListed() {
        list.choose("settings");
        assertEquals(new Sheet(Sheet.Kind.SETTINGS, null, views.book().listed().getFirst().id()), states.of("w").place().sheet());
        releases.set(List.of(WA));
        list.choose("settings");
        assertEquals(new Sheet(Sheet.Kind.SETTINGS, null, "networks"), states.of("w").place().sheet());
    }

    @Test
    void andInEnglish() {
        I18n.use("en");
        try {
            releases.set(List.of(WA));
            assertEquals("Settings. A newer version of the WhatsApp bridge is out (Settings → Networks)", list.rail().settings().a11y());
            releases.set(List.of(FB, WA));
            assertEquals("Newer versions of 2 bridges are out: Messenger, WhatsApp (Settings → Networks)", list.rail().settings().label());
        } finally {
            I18n.use("es");
        }
    }

    @Test
    void aChangeIsToldAsTheListChangingAndHeardOnlyWhileAWindowListens() {
        assertEquals(0, releases.listening(), "nobody listening: not heard");
        AtomicInteger told = new AtomicInteger();
        list.onChanged(told::incrementAndGet);
        assertEquals(1, releases.listening());
        releases.set(List.of(WA));
        later.runDue(ListChanges.GAP_MS);
        assertEquals(1, told.get(), "the mark coming is told as the list changing");
        assertEquals("!", list.rail().settings().badge());
        releases.set(List.of());
        later.runDue(ListChanges.GAP_MS);
        assertEquals(2, told.get(), "and going");
        assertEquals("", list.rail().settings().badge());
        list.onChanged(null);
        assertEquals(0, releases.listening(), "nobody listening any more: not heard");
    }

    @Test
    void anEndedSessionsViewsAreNoLongerHeard() {
        list.onChanged(() -> { });
        assertEquals(1, releases.listening());
        WindowViews.forget(svc);
        assertEquals(0, releases.listening(), "the role outlives the session: it never holds the session's views");
    }

    @Test
    void theOpenSettingsAreDrawnAgainWhenTheBridgesChange() {
        AtomicInteger drawn = new AtomicInteger();
        list.onChanged(() -> { });
        views.settings("w").onChanged(drawn::incrementAndGet);
        releases.set(List.of(WA));
        later.runAll();
        assertTrue(drawn.get() >= 1, "Redes, shown, lists the bridge without being opened again");
    }

    @Test
    void theCloudsRoundAndTheBridgesAreSaidTogether() {
        FakeCloud cloud = new FakeCloud();
        views.useSession(new FakeSession(cloud));
        CloudSync.Status up = new CloudSync.Status(true, NOW, null, 0, 9,
                new CloudSync.Activity(CloudSync.Step.UPLOADING, 2, 12, "foto.jpg", 450, 1000, 2_400_000), 0, null, 0, null);
        cloud.status(up);
        releases.set(List.of(WA));
        RailButton gear = list.rail().settings();
        assertEquals("!", gear.badge());
        assertEquals(CloudTexts.ring(up), gear.ring());
        List<String> lines = CloudTexts.menuLines(up, java.time.Clock.fixed(NOW, java.time.ZoneOffset.UTC));
        assertTrue(gear.label().startsWith(String.join("\n", lines)), gear.label());
        assertTrue(gear.label().endsWith(BridgeUpdateTexts.gear(List.of(WA))), gear.label());
        list.choose("settings");
        assertEquals(new Sheet(Sheet.Kind.SETTINGS, null, "cloud"), states.of("w").place().sheet(), "files going up still open the cloud");
    }
}
