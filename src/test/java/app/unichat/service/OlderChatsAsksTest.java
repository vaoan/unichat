package app.unichat.service;

import app.unichat.api.LoadOlderChats;
import app.unichat.api.LoadOlderChats.OlderChatsPlan;
import app.unichat.api.LoadOlderChats.OlderChatsView;
import app.unichat.api.MenuItem;
import app.unichat.api.WindowState;
import app.unichat.api.WindowState.Sheet;
import app.unichat.model.Account;
import app.unichat.model.AccountStatus;
import app.unichat.model.Network;
import app.unichat.service.OlderChats.Plan;
import app.unichat.support.I18n;
import app.unichat.support.ManualLater;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** "Load older chats" as the core asks it for one window: what each network's plan says, what runs, and the sheet closing. */
class OlderChatsAsksTest {
    private static final Plan TELEGRAM = new Plan(Network.TELEGRAM, 100, true, false, false, null);
    private static final Plan WHATSAPP = new Plan(Network.WHATSAPP, -1, false, false, false, null);
    private static final Plan DISCORD = new Plan(Network.DISCORD, 50, true, true, false, null);
    private static final Plan INSTAGRAM = new Plan(Network.INSTAGRAM, -1, true, false, true, null);

    private final OlderService svc = new OlderService();
    private final WindowStates states = WindowStates.inMemory();
    private final WindowViews views = WindowViews.start(svc, states, new ManualLater(),
            Clock.fixed(Instant.parse("2030-03-04T12:30:00Z"), ZoneOffset.UTC));
    private final WindowState place = states.of("w");
    private final LoadOlderChats older = views.roles("w").older();

    @AfterEach
    void stop() {
        WindowViews.forget(svc);
        svc.stop();
    }

    private static Account account(String id, Network n) {
        return new Account(id, n, n.displayName(), AccountStatus.CONNECTED, null);
    }

    /** The sheet over the window, for {@code n} (null: every network). */
    private void sheet(@org.jspecify.annotations.Nullable Network n) {
        place.showSheet(new Sheet(Sheet.Kind.OLDER_CHATS, n, ""));
    }

    private static OlderChatsPlan plan(OlderChatsView v, Network n) {
        return v.plans().stream().filter(p -> p.network() == n).findFirst().orElseThrow(() -> new AssertionError(n + " in " + v));
    }

    @Test
    void eachPlanSaysWhatWillHappen() {
        Plan paused = new Plan(Network.DISCORD, 50, true, true, false, Duration.ofSeconds(6 * 60 + 1));
        svc.setAccounts(account("tg", Network.TELEGRAM), account("wa", Network.WHATSAPP), account("dc", Network.DISCORD));
        svc.plans(TELEGRAM, WHATSAPP, paused);
        sheet(null);
        OlderChatsView v = older.view(List.of());
        assertEquals(I18n.t("olderChats.sheet.title"), v.title());
        assertEquals(I18n.t("olderChats.sheet.traffic"), v.traffic());
        assertEquals(I18n.t("olderChats.sheet.load"), v.load());
        assertEquals(I18n.t("folders.dialog.cancel"), v.cancel());
        assertEquals(List.of(Network.TELEGRAM, Network.WHATSAPP, Network.DISCORD), v.plans().stream().map(OlderChatsPlan::network).toList(),
                "in the order they'd run");

        OlderChatsPlan telegram = plan(v, Network.TELEGRAM);
        assertEquals("Telegram", telegram.name());
        assertEquals(List.of(I18n.t("olderChats.sheet.upTo", 100), I18n.t("olderChats.sheet.restarts", "Telegram")), telegram.lines());
        OlderChatsPlan whatsapp = plan(v, Network.WHATSAPP);
        assertEquals(List.of(I18n.t("olderChats.sheet.everyGroup"), I18n.t("olderChats.sheet.whatsappPairing")), whatsapp.lines(),
                "every group, no restart, and its pairing note");
        OlderChatsPlan discord = plan(v, Network.DISCORD);
        assertEquals(List.of(I18n.t("olderChats.sheet.privateChats", 50), I18n.t("olderChats.sheet.restarts", "Discord"),
                I18n.t("olderChats.sheet.reconnectsServers"), I18n.n("olderChats.wait", 7)), discord.lines(), "a wait in whole minutes");
        for (OlderChatsPlan p : v.plans()) {
            assertEquals(p.name() + ". " + String.join(" ", p.lines()), p.a11y(), "what it shows, it says");
            assertNull(p.tick(), "nothing to tick but a risky one");
            assertNull(p.risk());
        }
        assertTrue(v.loadable());

        svc.plans(new Plan(Network.LINKEDIN, -1, true, false, false, null));
        svc.setAccounts(account("li", Network.LINKEDIN));
        assertEquals(List.of(I18n.t("olderChats.sheet.all"), I18n.t("olderChats.sheet.restarts", "LinkedIn")),
                plan(older.view(List.of()), Network.LINKEDIN).lines(), "all of them, where it isn't WhatsApp's groups");
    }

    @Test
    void instagramRunsOnlyTicked() {
        svc.setAccounts(account("ig", Network.INSTAGRAM));
        svc.plans(INSTAGRAM);
        sheet(Network.INSTAGRAM);
        OlderChatsView v = older.view(List.of());
        assertFalse(v.loadable(), "Instagram alone, unticked: nothing would run");
        OlderChatsPlan instagram = plan(v, Network.INSTAGRAM);
        assertEquals(I18n.t("olderChats.sheet.instagramRisk"), instagram.risk());
        assertEquals(I18n.t("olderChats.sheet.include", "Instagram"), instagram.tick());
        assertTrue(older.view(List.of(Network.INSTAGRAM)).loadable(), "ticked: it would");

        assertFalse(older.load(List.of()).isCompletedExceptionally());
        assertEquals(List.of(), svc.loads(), "unticked, Load runs nothing");
        assertEquals(Sheet.Kind.OLDER_CHATS, place.place().sheet().kind(), "and the sheet stays");
        var _ = older.load(List.of(Network.INSTAGRAM));
        assertEquals(List.of(List.of(Network.INSTAGRAM)), svc.loads());
    }

    @Test
    void aNetworkInItsPauseIsNotRun() {
        Plan paused = new Plan(Network.DISCORD, 50, true, true, false, Duration.ofMinutes(7));
        svc.setAccounts(account("tg", Network.TELEGRAM), account("dc", Network.DISCORD));
        svc.plans(TELEGRAM, paused);
        sheet(null);
        var _ = older.load(List.of(Network.DISCORD));
        assertEquals(List.of(List.of(Network.TELEGRAM)), svc.loads(), "Discord in its pause doesn't run, ticked or not");

        svc.plans(paused);
        sheet(Network.DISCORD);
        assertFalse(older.view(List.of()).loadable(), "only a network in its pause: nothing would run");
    }

    @Test
    void loadRunsThePlansThatRunAndClosesTheSheet() throws Exception {
        svc.setAccounts(account("tg", Network.TELEGRAM), account("wa", Network.WHATSAPP), account("dc", Network.DISCORD),
                account("ig", Network.INSTAGRAM));
        svc.plans(TELEGRAM, WHATSAPP, DISCORD, INSTAGRAM);
        var _ = older.load(List.of());
        assertEquals(List.of(), svc.loads(), "no sheet shown: nothing runs (a Load from a sheet closed meanwhile)");

        sheet(null);
        assertNull(older.load(List.of(Network.TELEGRAM)).get(), "asked");
        assertEquals(List.of(List.of(Network.TELEGRAM, Network.WHATSAPP, Network.DISCORD)), svc.loads(),
                "the plans that run, in order, Instagram left out unticked");
        assertEquals(Sheet.NONE, place.place().sheet(), "the sheet closes");
        assertEquals(List.of(), older.view(List.of()).plans(), "and shows nothing once closed");
    }

    @Test
    void withNoNetworkEveryBridgedOneWithAStepIsAsked() {
        svc.setAccounts(account("tg", Network.TELEGRAM), account("wa1", Network.WHATSAPP), account("wa2", Network.WHATSAPP),
                account("mx", Network.MATRIX), account("sg", Network.SIGNAL));
        svc.plans(TELEGRAM, WHATSAPP, DISCORD);
        sheet(null);
        OlderChatsView v = older.view(List.of());
        assertEquals(Set.of(Network.TELEGRAM, Network.WHATSAPP, Network.SIGNAL), svc.askedPlans().getLast(),
                "every bridged network with an account, Matrix not, each once");
        assertEquals(List.of(Network.TELEGRAM, Network.WHATSAPP), v.plans().stream().map(OlderChatsPlan::network).toList(),
                "those with a step");

        sheet(Network.WHATSAPP);
        assertEquals(List.of(Network.WHATSAPP), older.view(List.of()).plans().stream().map(OlderChatsPlan::network).toList(),
                "a network's sheet asks only it");
        assertEquals(Set.of(Network.WHATSAPP), svc.askedPlans().getLast());
    }

    @Test
    void theMenuOffersItOnlyWithAStepAndWaitsWhileARunGoes() {
        svc.setAccounts(account("tg", Network.TELEGRAM), account("sg", Network.SIGNAL));
        svc.plans(TELEGRAM);
        assertNull(older.offer(Network.SIGNAL), "no step: not offered");
        MenuItem offered = older.offer(Network.TELEGRAM);
        assertNotNull(offered);
        assertEquals(LoadOlderChats.OFFER, offered.id());
        assertEquals(I18n.t("olderChats.menu"), offered.label());
        assertTrue(offered.enabled());
        assertNotNull(older.offer(null), "every network: one of them has a step");

        svc.tell(new OlderChats.Loading(Network.TELEGRAM, OlderChats.Stage.ASKING, 0, 0, 1, Map.of()));
        MenuItem running = older.offer(Network.TELEGRAM);
        assertNotNull(running);
        assertFalse(running.enabled(), "a run under way: there, but disabled");
        assertEquals(I18n.t("olderChats.menu.loading"), running.label());
        assertNull(older.offer(Network.SIGNAL), "and still none where there's no step");

        svc.tell(new OlderChats.Loading(Network.TELEGRAM, OlderChats.Stage.DONE, 0, 1, 1, Map.of()));
        assertTrue(java.util.Objects.requireNonNull(older.offer(Network.TELEGRAM)).enabled(), "done: offered again");

        OlderService plain = new OlderService() {
            @Override public @org.jspecify.annotations.Nullable OlderChats olderChats() { return null; }
        };
        try {
            WindowViews alone = WindowViews.start(plain, WindowStates.inMemory(), new ManualLater(), Clock.systemUTC());
            LoadOlderChats none = alone.roles("w").older();
            assertNull(none.offer(null), "a session without older chats offers none");
            assertEquals(List.of(), none.view(List.of()).plans());
        } finally {
            WindowViews.forget(plain);
            plain.stop();
        }
    }

    /**
     * Load answers once the run is asked, not when it ends: a run goes on for longer than a window waits for an answer
     * (the wire's patience), and what it brings is the task bar's to say.
     */
    @Test
    void loadAnswersOnceAskedNotWhenTheRunEnds() {
        svc.setAccounts(account("tg", Network.TELEGRAM));
        svc.plans(TELEGRAM);
        svc.runs(new java.util.concurrent.CompletableFuture<>()); // a run that goes on
        sheet(null);
        assertTrue(older.load(List.of()).isDone(), "answered as it's asked");
        assertEquals(List.of(List.of(Network.TELEGRAM)), svc.loads(), "and asked");
    }

    /** A run that fails as a whole is said to the window that asked it, since nobody waits on its answer. */
    @Test
    void aRunThatFailsIsSaidToTheWindow() {
        List<String> said = new java.util.concurrent.CopyOnWriteArrayList<>();
        views.toasts().listen("w", t -> said.add(t.text()));
        svc.setAccounts(account("tg", Network.TELEGRAM));
        svc.plans(TELEGRAM);
        svc.runs(java.util.concurrent.CompletableFuture.failedFuture(new IllegalStateException("the bridge went")));
        sheet(null);
        var _ = older.load(List.of());
        assertEquals(List.of(app.unichat.support.Errors.message(new IllegalStateException("the bridge went"))), said);
    }
}
