package app.unichat.service;

import app.unichat.api.Bars;
import app.unichat.api.Release;
import app.unichat.api.WindowState;
import app.unichat.model.Account;
import app.unichat.model.AccountStatus;
import app.unichat.model.Chat;
import app.unichat.model.ConnectionState;
import app.unichat.model.Network;
import app.unichat.support.Formats;
import app.unichat.support.I18n;
import app.unichat.support.ManualLater;
import app.unichat.support.Storage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The banner, the account alerts and the update line each window shows, as the core words them. */
class BarsTest {
    private final ToldService svc = new ToldService();
    private final Storage disk = new Storage(() -> Long.MAX_VALUE, () -> 0);
    private final FakeUpdates updates = new FakeUpdates();
    private final WindowStates states = WindowStates.inMemory();

    private WindowViews views() {
        return WindowViews.start(svc, states, new ManualLater(), Clock.system(ZoneId.systemDefault()), disk, () -> updates);
    }

    @AfterEach
    void stop() {
        WindowViews.forget(svc);
        svc.stop();
    }

    @Test
    void theBannerSaysTheConnectionAndTheDiskOverIt() {
        Bars bars = views().bars("w");
        svc.connection(ConnectionState.CONNECTING, false);
        assertEquals(new Bars.Banner(I18n.t("main.connecting"), false), bars.banner());
        svc.connection(ConnectionState.OFFLINE, false);
        assertEquals(new Bars.Banner(I18n.t("main.offline"), true), bars.banner());
        svc.connection(ConnectionState.ONLINE, false);
        assertNull(bars.banner(), "online with nothing behind: no banner");
        long free = 1L << 20;
        Storage low = new Storage(() -> free, () -> 0);
        low.check();
        WindowViews.forget(svc);
        Bars onLowDisk = WindowViews.start(svc, states, new ManualLater(), Clock.system(ZoneId.systemDefault()), low, () -> updates).bars("w");
        assertEquals(new Bars.Banner(I18n.t("main.diskLow", Formats.fileSize(free)), true), onLowDisk.banner());
        svc.connection(ConnectionState.LOGGED_OUT, false);
        assertEquals(new Bars.Banner(I18n.t("main.loggedOut"), true), onLowDisk.banner(), "signed out, the disk is no news");
    }

    @Test
    void aNetworkReconnectingIsTheBannersAndAClosedSessionTheFoots() {
        Bars bars = views().bars("w");
        svc.connection(ConnectionState.ONLINE, false);
        svc.accounts(new Account("t", Network.TELEGRAM, "Telegram", AccountStatus.CONNECTING, null));
        assertEquals(new Bars.Banner(I18n.t("main.syncingNetworks.one", "Telegram"), false), bars.banner());
        assertEquals(List.of(), bars.alerts(), "reconnecting is said on top only");

        Network withChats = svc.chats().stream().filter(c -> !c.bridgeBot() && !c.space()).map(Chat::network).findFirst().orElseThrow();
        svc.accounts(new Account("a", withChats, "Personal", AccountStatus.NEEDS_LOGIN, null));
        List<Bars.AccountAlert> alerts = bars.alerts();
        assertEquals(1, alerts.size(), "one alert: " + alerts);
        Bars.AccountAlert a = alerts.getFirst();
        assertEquals(withChats, a.network());
        assertEquals(I18n.t("alerts.sessionClosed", withChats.displayName()), a.line());
        assertEquals(I18n.t("alerts.needsLogin", withChats.displayName()), a.detail());
        assertEquals(I18n.t("alerts.link"), a.fix());
        assertEquals(I18n.t("alerts.relinkA11y", withChats.displayName()), a.fixA11y());
        assertNull(bars.banner());

        Network without = Arrays.stream(Network.values())
                .filter(n -> svc.chats().stream().noneMatch(c -> c.network() == n)).findFirst().orElseThrow();
        svc.accounts(new Account("b", without, "Personal", AccountStatus.NEEDS_LOGIN, null));
        assertEquals(List.of(), bars.alerts(), "a network without chats that was never signed in to is no news");
    }

    @Test
    void anAccountFixingItselfIsOneQuietLineWithoutAButton() {
        Bars bars = views().bars("w");
        svc.accounts(new Account("a", Network.TELEGRAM, "Telegram", AccountStatus.ERROR, null),
                new Account("b", Network.SIGNAL, "Signal", AccountStatus.ERROR, null));
        List<Bars.AccountAlert> alerts = bars.alerts();
        assertEquals(1, alerts.size(), "one line for all that fix themselves: " + alerts);
        assertEquals(I18n.t("alerts.reconnecting.two", "Telegram", "Signal"), alerts.getFirst().line());
        assertEquals(I18n.t("alerts.error", "Telegram") + "\n" + I18n.t("alerts.error", "Signal"), alerts.getFirst().detail());
        assertEquals("", alerts.getFirst().fix(), "nothing for the person to press");
    }

    @Test
    void anUpdateIsSaidUntilDismissed() {
        Bars bars = views().bars("w");
        Release r = app.unichat.Present.of(updates.pending());
        assertEquals(new Bars.UpdateLine(I18n.t("update.available", r.shown()), I18n.t("update.download"),
                I18n.t("update.downloadA11y", r.shown()), I18n.t("update.dismiss", r.shown()), r.url()), bars.update());
        bars.dismissUpdate();
        assertEquals(List.of(r), updates.dismissed());
        assertNull(bars.update());
        bars.dismissUpdate();
        assertEquals(List.of(r), updates.dismissed(), "nothing more to dismiss");
    }

    /**
     * An account signed in from the vault and waiting for the person's PIN (X Chat's) is at the list's foot, and its fix
     * opens the accounts page where the PIN is typed: only that page said it, and X looked missing (2026-12-29).
     */
    @Test
    void anAccountWaitingForItsPinIsAtTheFootAndItsFixOpensTheAccounts() {
        BridgeDemo demo = new BridgeDemo();
        try {
            demo.outcomes = List.of(new SignInOutcome(Network.X, "99", SignInOutcome.State.NEEDS_PIN, null),
                    new SignInOutcome(Network.INSTAGRAM, "1", SignInOutcome.State.SIGNED_IN, null));
            Bars bars = WindowViews.start(demo, states, new ManualLater(), Clock.system(ZoneId.systemDefault()), disk, () -> updates).bars("w");
            List<Bars.AccountAlert> alerts = bars.alerts();
            assertEquals(1, alerts.size(), "only the one waiting: " + alerts);
            Bars.AccountAlert a = alerts.getFirst();
            assertEquals(Network.X, a.network());
            assertEquals(I18n.t("alerts.needsPin", "X"), a.line());
            assertEquals(I18n.t("sharedSignIn.needsPin"), a.detail());
            assertEquals(I18n.t("alerts.typePin"), a.fix());
            assertEquals(I18n.t("alerts.typePinA11y", "X"), a.fixA11y());
            bars.fixAlert(Network.X);
            assertEquals(new WindowState.Sheet(WindowState.Sheet.Kind.SETTINGS, Network.X, "accounts"), states.of("w").place().sheet());
        } finally {
            WindowViews.forget(demo);
            demo.stop();
        }
    }

    /** A PIN the bridge refused keeps its line's detail to the state, as its notice does (its words are the accounts page's). */
    @Test
    void aPinLinesDetailIsItsStateAlone() {
        List<Bars.AccountAlert> lines = AccountAlerts.waitingForThePerson(List.of(
                new SignInOutcome(Network.X, "99", SignInOutcome.State.NEEDS_PIN, "Wrong PIN, 9 tries left")));
        assertEquals(I18n.t("sharedSignIn.needsPin"), lines.getFirst().detail());
    }

    /**
     * Telegram let in from another computer and waiting for its two-step password is a line at the foot like X's PIN
     * (the person, 1.5.3), its fix Telegram's sign-in (which opens at that step), and gone once it's signed in.
     */
    @Test
    void telegramWaitingForItsPasswordIsAtTheFootAndItsFixOpensItsSignIn() {
        AccountsDemo demo = new AccountsDemo();
        try {
            demo.outcomes = List.of(new SignInOutcome(Network.TELEGRAM, "@ana", SignInOutcome.State.NEEDS_PASSWORD,
                    SignInTexts.needsTelegramPassword(), null, "Escritorio"));
            demo.show(new Account("telegram", Network.TELEGRAM, "Telegram", AccountStatus.ERROR, null),
                    new Account("signal", Network.SIGNAL, "Signal", AccountStatus.ERROR, null));
            Bars bars = WindowViews.start(demo, states, new ManualLater(), Clock.system(ZoneId.systemDefault()), disk, () -> updates).bars("w");
            List<Bars.AccountAlert> alerts = bars.alerts();
            assertEquals(2, alerts.size(), "one line for Telegram, the one waiting, and Signal's: " + alerts);
            assertEquals(I18n.t("alerts.reconnecting.one", "Signal"), alerts.get(1).line(), "Telegram's own trouble isn't said twice");
            Bars.AccountAlert a = alerts.getFirst();
            assertEquals(Network.TELEGRAM, a.network());
            assertEquals(I18n.t("alerts.needsPassword", "Telegram"), a.line());
            assertEquals(I18n.t("sharedSignIn.needsPassword") + ": " + SignInTexts.needsTelegramPassword(), a.detail());
            assertEquals(I18n.t("alerts.typePassword"), a.fix());
            assertEquals(I18n.t("alerts.typePasswordA11y", "Telegram"), a.fixA11y());
            bars.fixAlert(Network.TELEGRAM);
            assertEquals(new WindowState.Sheet(WindowState.Sheet.Kind.SETTINGS, Network.TELEGRAM, app.unichat.api.SignIns.PAGE),
                    states.of("w").place().sheet());
            demo.outcomes = List.of(new SignInOutcome(Network.TELEGRAM, "@ana", SignInOutcome.State.SIGNED_IN, null));
            demo.show(new Account("telegram", Network.TELEGRAM, "Telegram", AccountStatus.CONNECTED, null));
            assertTrue(bars.alerts().stream().noneMatch(x -> x.network() == Network.TELEGRAM), "the password taken: the line goes");
        } finally {
            WindowViews.forget(demo);
            demo.stop();
        }
    }

    /**
     * WhatsApp, Signal or Google Messages signed in on another computer and not here: the vault can't carry their link,
     * so the foot says where it is and offers linking it here; dismissed, it stays gone, on this machine, until that
     * network's state there changes.
     */
    @Test
    void aPhoneNetworkOnAnotherComputerIsAtTheFootUntilDismissedAndBackWhenItChangesThere() {
        app.unichat.api.Preferences was = app.unichat.api.Core.preferences();
        app.unichat.api.Core.use(new app.unichat.api.MemoryPreferences());
        try {
            FakeCloud cloud = new FakeCloud();
            cloud.computers = List.of(new app.unichat.api.Computer("m1", "Escritorio", java.time.Instant.EPOCH,
                    List.of(new app.unichat.api.Computer.Signed("whatsapp", "+57 300", true),
                            new app.unichat.api.Computer.Signed("telegram", "me", true))));
            svc.accounts(new Account("t", Network.TELEGRAM, "Telegram", AccountStatus.CONNECTED, null));
            WindowViews views = views();
            views.useSession(new FakeSession(cloud));
            Bars bars = views.bars("w");
            AtomicInteger told = new AtomicInteger();
            bars.onChanged(told::incrementAndGet);
            List<Bars.AccountAlert> alerts = bars.alerts();
            assertEquals(List.of(Network.WHATSAPP), alerts.stream().map(Bars.AccountAlert::network).toList(), "Telegram goes through the vault");
            assertEquals(I18n.t("alerts.phoneLink", "WhatsApp", "Escritorio"), alerts.getFirst().line());

            bars.dismissAlert(Network.WHATSAPP);
            assertEquals(List.of(), bars.alerts(), "dismissed");
            assertEquals(1, told.get(), "every window is told");
            bars.dismissAlert(Network.SIGNAL); // nothing said of it: nothing kept
            assertEquals(List.of(), bars.alerts());

            int before = told.get();
            cloud.computers = List.of(new app.unichat.api.Computer("m1", "Escritorio", java.time.Instant.EPOCH,
                    List.of(new app.unichat.api.Computer.Signed("whatsapp", "+57 999", true))));
            cloud.status(app.unichat.api.CloudSync.Status.OFF); // a round read the other computers again
            assertEquals(before + 1, told.get(), "the cloud's change is told to the bars");
            assertEquals(List.of(Network.WHATSAPP), bars.alerts().stream().map(Bars.AccountAlert::network).toList(),
                    "its state there changed: said again");
        } finally {
            app.unichat.api.Core.use(was);
        }
    }

    /** A bridge whose ways in are a phone code and a QR, the QR's step scripted. */
    private static ScriptedBridgeSignIn qrAndPhone() {
        ScriptedBridgeSignIn bridge = new ScriptedBridgeSignIn();
        bridge.flows = List.of(BridgeFlowRunTest.PHONE, BridgeFlowRunTest.QR);
        bridge.starts.put("qr", ScriptedBridgeSignIn.step("display_and_wait", "fi.mau.qr", List.of(),
                new app.unichat.api.BridgeSignIn.Display("qr", "2@abc", null, true), null));
        return bridge;
    }

    private static FakeCloud whatsAppOnEscritorio() {
        FakeCloud cloud = new FakeCloud();
        cloud.computers = List.of(new app.unichat.api.Computer("m1", "Escritorio", java.time.Instant.EPOCH,
                List.of(new app.unichat.api.Computer.Signed("whatsapp", "+57 300", true))));
        return cloud;
    }

    /** Runs the core's work until none waits (a QR's wait ended by leaving it, the next sign-in's steps). */
    private static void drain(ManualWork work) {
        boolean ran = true;
        while (ran) ran = work.runNext();
    }

    /**
     * The phone-link notice's fix opens that network's sign-in straight at its QR code, never the list of ways in; only
     * the sign-in that fix starts: a later one, or one already there, keeps its choice of ways.
     */
    @Test
    void aPhoneLinkNoticesFixOpensItsSignInAtTheQrCodeOnce() {
        BridgeDemo demo = new BridgeDemo();
        ScriptedBridgeSignIn bridge = qrAndPhone();
        demo.signIn = bridge;
        synchronized (demo.accounts) {
            demo.accounts.clear();
        }
        try {
            ManualWork work = new ManualWork();
            WindowViews views = WindowViews.start(demo, states, new ManualLater(), Clock.system(ZoneId.systemDefault()), work);
            views.useSession(new FakeSession(whatsAppOnEscritorio()));
            Bars bars = views.bars("w");
            assertEquals(Network.WHATSAPP, bars.alerts().getFirst().network());
            bars.fixAlert(Network.WHATSAPP);
            assertEquals(new WindowState.Sheet(WindowState.Sheet.Kind.SETTINGS, Network.WHATSAPP, "addAccount"), states.of("w").place().sheet());
            work.runNext(); // the bridge made ready
            work.runNext(); // its ways in: QR asked first, so no choice
            work.runNext(); // started
            assertEquals(List.of("qr"), bridge.started(), "straight to the QR");
            assertEquals(app.unichat.api.SignIns.Screen.STEP, views.signIns("w").view().screen());

            int waiting = work.pending(); // the QR's wait, until the person leaves
            bars.fixAlert(Network.WHATSAPP); // already there: nothing starts again
            assertEquals(waiting, work.pending(), "nothing new asked of the bridge");
            assertEquals(List.of("qr"), bridge.started());

            states.of("w").closeSheet();
            drain(work);
            states.of("w").showSheet(new WindowState.Sheet(WindowState.Sheet.Kind.SETTINGS, Network.WHATSAPP, "addAccount"));
            drain(work);
            assertEquals(List.of("qr"), bridge.started(), "a later sign-in, from the settings: the ways in");
            assertEquals(app.unichat.api.SignIns.Screen.FLOWS, views.signIns("w").view().screen());

            states.of("w").closeSheet();
            bars.fixAlert(Network.SIGNAL); // on no other computer: the ways in, as before
            drain(work);
            assertEquals(List.of("qr"), bridge.started(), "nothing started by itself");
            assertEquals(app.unichat.api.SignIns.Screen.FLOWS, views.signIns("w").view().screen());
        } finally {
            WindowViews.forget(demo);
            demo.stop();
        }
    }

    /**
     * The flow asked goes with the move to that network's sign-in, taken once: a sign-in to another network, told
     * meanwhile from another thread, neither takes it nor loses it for the one asked.
     */
    @Test
    void aFlowAskedIsTakenOnceAndOnlyByItsNetworksSignIn() {
        WindowViews views = views();
        SignInWindows signIns = new SignInWindows(views);
        signIns.showAt("w", Network.WHATSAPP, "qr");
        assertNull(signIns.takeFirstFlow("w", Network.SIGNAL), "another network's sign-in");
        assertEquals("qr", signIns.takeFirstFlow("w", Network.WHATSAPP));
        assertNull(signIns.takeFirstFlow("w", Network.WHATSAPP), "once");
        signIns.showAt("w", Network.WHATSAPP, "qr");
        assertNull(signIns.takeFirstFlow("w", Network.WHATSAPP), "already there: nothing asked");
        states.of("w").closeSheet();
        signIns.showAt("w", Network.WHATSAPP, "qr");
        signIns.placed("w", WindowState.Place.START);
        assertNull(signIns.takeFirstFlow("w", Network.WHATSAPP), "off the sign-in: nothing kept for a later one");
    }

    /**
     * WhatsApp waiting for its login here, and working on another computer: one line, the closed session's, whose fix is
     * the sign-in as before, with no cross.
     */
    @Test
    void aNetworkAnotherAlertNamesHasOneLineAndItsFixIsThatAlertsOwn() {
        Network withChats = Network.WHATSAPP;
        svc.accounts(new Account("a", withChats, "Personal", AccountStatus.NEEDS_LOGIN, null));
        WindowViews views = views();
        views.useSession(new FakeSession(whatsAppOnEscritorio()));
        Bars bars = views.bars("w");
        List<Bars.AccountAlert> alerts = bars.alerts();
        assertEquals(1, alerts.size(), "one line: " + alerts);
        assertEquals(I18n.t("alerts.sessionClosed", "WhatsApp"), alerts.getFirst().line());
        assertEquals("", alerts.getFirst().dismiss());
        bars.dismissAlert(Network.WHATSAPP);
        assertEquals(alerts, bars.alerts(), "no cross shown: nothing dismissed");
        bars.fixAlert(Network.WHATSAPP);
        assertEquals(new WindowState.Sheet(WindowState.Sheet.Kind.SETTINGS, Network.WHATSAPP, "addAccount"), states.of("w").place().sheet());
    }

    /** The bars hear the session's cloud only while a window listens to them, and let it go with the session. */
    @Test
    void theBarsLetTheCloudGo() {
        FakeCloud cloud = new FakeCloud();
        WindowViews views = views();
        views.useSession(new FakeSession(cloud));
        Bars bars = views.bars("w");
        assertEquals(0, cloud.listening(), "nobody listening: not heard");
        bars.onChanged(() -> { });
        assertEquals(1, cloud.listening(), "heard while a window listens");
        bars.onChanged(null);
        assertEquals(0, cloud.listening(), "let go when none does");
        bars.onChanged(() -> { });
        views.useSession(null);
        assertEquals(0, cloud.listening(), "the session gone, its cloud too");
        FakeCloud next = new FakeCloud();
        views.useSession(new FakeSession(next));
        assertEquals(1, next.listening(), "the next session's cloud is heard");
        views.changes().stop();
        assertEquals(0, next.listening(), "stopped: nothing heard");
    }

    @Test
    void fixingAnAlertOpensItsAccountSheet() {
        Bars bars = views().bars("w");
        bars.fixAlert(Network.WHATSAPP);
        assertEquals(new WindowState.Sheet(WindowState.Sheet.Kind.SETTINGS, Network.WHATSAPP, "addAccount"), states.of("w").place().sheet());
        assertEquals(WindowState.Sheet.NONE, states.of("other").place().sheet(), "only that window's");
    }

    @Test
    void eachChangeIsToldToEveryWindow() {
        WindowViews views = views();
        AtomicInteger first = new AtomicInteger();
        AtomicInteger second = new AtomicInteger();
        views.bars("one").onChanged(first::incrementAndGet);
        views.bars("two").onChanged(second::incrementAndGet);
        disk.serverStopped(true);
        assertEquals(1, first.get(), "the disk");
        assertEquals(1, second.get());
        svc.accounts(new Account("t", Network.TELEGRAM, "Telegram", AccountStatus.CONNECTING, null));
        svc.connection(ConnectionState.OFFLINE, true);
        updates.dismiss(FakeUpdates.RELEASE);
        assertEquals(4, first.get(), "the accounts, the connection and the update too");
        assertEquals(4, second.get());
    }

    @Test
    void nobodyListeningLetsTheSessionAndTheDiskGo() {
        WindowViews views = views();
        var _ = Savings.of(svc); // what the session saves is there, as a session starts it (SessionCore): it's no bar's
        int before = svc.listening();
        views.bars("one").onChanged(() -> { });
        views.bars("one").onChanged(null);
        assertEquals(before, svc.listening(), "the service no longer holds the bars: " + svc.listeners());
        assertFalse(updates.heard(), "nor the update check");
        disk.serverStopped(true); // told to nobody, and nothing fails
    }
}
