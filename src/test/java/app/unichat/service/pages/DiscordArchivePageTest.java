package app.unichat.service.pages;

import app.unichat.api.Core;
import app.unichat.api.MemoryPreferences;
import app.unichat.api.Preferences;
import app.unichat.api.SettingsPages.Item;
import app.unichat.api.SettingsPages.Option;
import app.unichat.service.DiscordArchive;
import app.unichat.service.DiscordArchiveDemo;
import app.unichat.service.DiscordArchiveTexts;
import app.unichat.support.I18n;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Ajustes → Redes, Discord: the days an archived server keeps its rooms, and "Free space now", as the core draws them. */
class DiscordArchivePageTest {
    @TempDir
    Path dir;
    private final Preferences before = Core.preferences();
    private final DiscordArchiveDemo svc = new DiscordArchiveDemo();
    private final AtomicInteger changed = new AtomicInteger();
    private final NetworksPage page = new NetworksPage();
    private Context c;

    @BeforeEach
    void fakes() {
        Core.use(new MemoryPreferences(dir));
        c = Contexts.of(svc, null, changed::incrementAndGet);
    }

    @AfterEach
    void back() {
        Core.use(before);
        svc.stop();
    }

    private Drawn draw() {
        Step s = c.steps().step(page.id());
        return s == null ? page.draw(c) : s.draw(c);
    }

    @Test
    void theDaysAreAChoiceOfThoseOfferedSevenFirstAndAChoiceIsKept() {
        Item days = page.draw(c).item("networks.discordArchiveDays");
        assertEquals(I18n.t("settings.networks.discordArchive"), days.label());
        assertEquals(I18n.t("settings.networks.discordArchiveHelp"), days.help());
        assertEquals("7", days.value());
        assertEquals(List.of("1", "3", "7", "14", "30", "60", "90"), days.options().stream().map(Option::id).toList());
        assertEquals(I18n.t("settings.networks.discordArchiveAfter", I18n.n("common.days", 30)),
                days.options().get(4).a11y(), "each said whole to a screen reader");
        page.draw(c).set("networks.discordArchiveDays", "30");
        assertEquals(30, Core.preferences().discordArchiveDays());
        assertThrows(IllegalArgumentException.class, () -> page.draw(c).set("networks.discordArchiveDays", "2"), "a day not offered");
        assertThrows(IllegalArgumentException.class, () -> page.draw(c).set("networks.discordArchiveDays", "365"));
        assertEquals(30, Core.preferences().discordArchiveDays());
    }

    @Test
    void theButtonSaysWhatsHeldAndIsOffWithNothingToFree() {
        Drawn none = page.draw(c);
        assertEquals(I18n.t("settings.networks.discordFreeNone"), none.item("networks.discordFreeHeld").label());
        assertFalse(none.item(DiscordFreeStep.FREE).enabled());
        svc.held = new DiscordArchive.Archived(3, 120);
        Drawn some = page.draw(c);
        assertEquals(DiscordArchiveTexts.held(svc.held), some.item("networks.discordFreeHeld").label());
        Item free = some.item(DiscordFreeStep.FREE);
        assertTrue(free.enabled());
        assertEquals(I18n.t("settings.networks.discordFree"), free.label());
        assertEquals(I18n.t("settings.networks.discordFreeA11y"), free.a11y());
    }

    @Test
    void itAsksFirstWithWhatGoesAndOnlyTheYesRemoves() throws Exception {
        svc.held = new DiscordArchive.Archived(3, 120);
        page.draw(c).press(DiscordFreeStep.FREE, "").get();
        Drawn ask = draw();
        assertEquals(DiscordArchiveTexts.ask(svc.held), ask.item("discordFree.ask").label());
        assertEquals(0, svc.runs.get(), "nothing before the yes");
        ask.press(DiscordFreeStep.CANCEL, "").get();
        assertNull(c.steps().step(page.id()), "cancelled: the page again");
        assertEquals(0, svc.runs.get());

        page.draw(c).press(DiscordFreeStep.FREE, "").get();
        draw().press(DiscordFreeStep.YES, "").get();
        assertEquals(1, svc.runs.get());
        assertNull(c.steps().step(page.id()), "the page says the run");
        Drawn running = page.draw(c);
        assertEquals(I18n.t("settings.networks.discordFreeRunning"), running.item("networks.discordFreeRunning").label());
        assertFalse(running.has(DiscordFreeStep.FREE), "no second run while one goes");

        int drawnBefore = changed.get();
        Objects.requireNonNull(svc.run).complete(new DiscordArchive.Freed(3, 0));
        assertEquals(List.of(DiscordArchiveTexts.freed(new DiscordArchive.Freed(3, 0))), Contexts.TOASTS);
        assertTrue(changed.get() > drawnBefore, "the page is drawn again");
        assertTrue(page.draw(c).has(DiscordFreeStep.FREE), "once it ended, it can run again");
    }

    @Test
    void aYesPressedTwiceStartsOneRun() throws Exception {
        svc.held = new DiscordArchive.Archived(1, 4);
        page.draw(c).press(DiscordFreeStep.FREE, "").get();
        Drawn ask = draw();
        ask.press(DiscordFreeStep.YES, "").get();
        ask.press(DiscordFreeStep.YES, "").get(); // the same drawing, pressed again before it's drawn anew
        assertEquals(1, svc.runs.get());
        Objects.requireNonNull(svc.run).complete(new DiscordArchive.Freed(1, 0));
        assertEquals(1, Contexts.TOASTS.size(), "said once: " + Contexts.TOASTS);
    }

    @Test
    void aStepOpenWhileARunGoesOffersNoYes() throws Exception {
        svc.held = new DiscordArchive.Archived(1, 4);
        page.draw(c).press(DiscordFreeStep.FREE, "").get();
        var _ = Objects.requireNonNull(svc.discordArchive()).freeNow(); // pressed in another window meanwhile
        Drawn ask = draw();
        assertFalse(ask.has(DiscordFreeStep.YES));
        assertEquals(I18n.t("settings.networks.discordFreeRunning"), ask.item("discordFree.ask").label());
    }

    @Test
    void withDiscordNotConnectedNothingIsRemovedAndItSaysSo() throws Exception {
        svc.held = new DiscordArchive.Archived(2, 9);
        svc.connected = false;
        page.draw(c).press(DiscordFreeStep.FREE, "").get();
        draw().press(DiscordFreeStep.YES, "").get();
        assertEquals(0, svc.runs.get());
        assertEquals(List.of(I18n.t("settings.networks.discordNotConnected")), Contexts.TOASTS);
        assertTrue(page.draw(c).item(DiscordFreeStep.FREE).enabled(), "it can be pressed again once connected");
    }

    @Test
    void withoutADiscordBridgeThereIsNoButtonButTheDaysStay() {
        Context demo = Contexts.plain();
        Drawn d = page.draw(demo);
        assertFalse(d.has(DiscordFreeStep.FREE));
        assertTrue(d.has("networks.discordArchiveDays"));
    }
}
