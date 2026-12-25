package app.unichat.service;

import app.unichat.api.SignIns;
import app.unichat.api.WindowState;
import app.unichat.model.Network;
import app.unichat.support.I18n;
import app.unichat.support.ManualLater;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.ZoneId;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Each window's sign-in, run by the core: it starts and ends with the window's place, and goes on while the window is
 * away, until the deadline of one that never comes back.
 */
class SignInsTest {
    private static final WindowState.Sheet.Kind SETTINGS = WindowState.Sheet.Kind.SETTINGS;
    private final WindowStates states = WindowStates.inMemory();
    /** How many times the accounts were read (each walks every room). */
    private final java.util.concurrent.atomic.AtomicInteger accountsRead = new java.util.concurrent.atomic.AtomicInteger();
    /** How many bot sign-ins began. */
    private final java.util.concurrent.atomic.AtomicInteger adds = new java.util.concurrent.atomic.AtomicInteger();
    private final BridgeDemo svc = new BridgeDemo() {
        @Override public List<Network> availableNetworks() {
            return super.availableNetworks().stream().filter(n -> n != Network.LINKEDIN).toList();
        }

        // The bot never answers: each sign-in stays on its first screen, the one these tests look at.
        @Override public List<app.unichat.model.Account> accounts() {
            accountsRead.incrementAndGet();
            return super.accounts();
        }

        @Override public java.util.concurrent.CompletableFuture<String> addAccount(Network network) {
            adds.incrementAndGet();
            return new java.util.concurrent.CompletableFuture<>();
        }
    };
    private final ManualLater later = new ManualLater();
    private final WindowViews views = WindowViews.start(svc, states, later, Clock.system(ZoneId.systemDefault()), Runnable::run);

    private WindowState.Sheet sheet(String window) {
        return states.of(window).place().sheet();
    }

    @Test
    void startingWithNoNetworkShowsThePicker() {
        SignIns a = views.signIns("a");
        a.start(null);
        assertEquals(new WindowState.Sheet(SETTINGS, null, "addAccount"), sheet("a"));
        SignIns.View v = a.view();
        assertEquals(SignIns.Screen.PICKER, v.screen());
        assertEquals(I18n.t("accounts.add"), v.title());
        assertEquals(I18n.t("accounts.pickNetwork"), v.heading());
        assertEquals(I18n.t("accounts.riskNotice"), v.note());
        assertEquals(I18n.t("common.back"), v.back());
        List<Network> bridged = java.util.Arrays.stream(Network.values()).filter(Network::isBridged).toList();
        assertEquals(bridged.stream().map(n -> "network:" + n.name()).toList(), v.choices().stream().map(SignIns.Choice::id).toList());
        SignIns.Choice whatsapp = v.choices().get(0);
        assertEquals("WhatsApp", whatsapp.title());
        assertEquals(SignInTexts.method(Network.WHATSAPP), whatsapp.detail());
        assertEquals(SignIns.Look.CARD, whatsapp.look());
        assertTrue(whatsapp.enabled());
        SignIns.Choice linkedin = v.choices().stream().filter(c -> c.id().equals("network:LINKEDIN")).findFirst().orElseThrow();
        assertFalse(linkedin.enabled(), "its bridge is missing");
        assertEquals(I18n.t("accounts.bridgeMissing"), linkedin.detail());
        assertEquals("LinkedIn, " + I18n.t("accounts.bridgeMissing"), linkedin.a11y());
        int count = Accounts.of(svc, Network.WHATSAPP).size();
        if (count > 0) {
            assertEquals(I18n.n("accounts.connectedCount", count), whatsapp.badge());
            assertEquals("WhatsApp, " + whatsapp.detail() + ", " + I18n.t("accounts.connectedA11y", count), whatsapp.a11y());
        }
    }

    @Test
    void choosingANetworkStartsIt() {
        SignIns a = views.signIns("a");
        a.start(null);
        a.choose("network:SIGNAL");
        assertEquals(new WindowState.Sheet(SETTINGS, Network.SIGNAL, "addAccount"), sheet("a"));
        assertEquals(SignIns.Screen.WORKING, a.view().screen());
    }

    @Test
    void aSheetSetFromElsewhereStartsTheSignIn() {
        states.of("a").showSheet(new WindowState.Sheet(SETTINGS, Network.SIGNAL, "addAccount"));
        SignIns.View v = views.signIns("a").view();
        assertEquals(SignIns.Screen.WORKING, v.screen());
        assertEquals(I18n.t("login.connectTitle", "Signal"), v.title());
        assertEquals(I18n.t("accounts.preparingLogin", "Signal"), v.status());
        assertTrue(v.busy());
    }

    @Test
    void eachWindowHasItsOwnSignIn() {
        views.signIns("a").start(Network.SIGNAL);
        views.signIns("b").start(null);
        assertEquals(SignIns.Screen.WORKING, views.signIns("a").view().screen());
        assertEquals(SignIns.Screen.PICKER, views.signIns("b").view().screen());
        assertEquals(SignIns.Screen.NONE, views.signIns("c").view().screen());
    }

    @Test
    void aWindowThatComesBackFindsItsSignInWhereItWas() {
        views.signIns("a").start(Network.SIGNAL);
        SignIns.View before = views.signIns("a").view();
        states.gone("a"); // the window's program ended, or its tab closed
        assertEquals(before, views.signIns("a").view());
    }

    /** A window gone for good (a tab closed) lets its sign-in go once it hasn't come back by the deadline. */
    @Test
    void aWindowThatNeverComesBackLetsItsSignInGo() {
        views.signIns("a").start(Network.SIGNAL);
        assertEquals(1, adds.get());
        states.gone("a");
        later.runAll(); // the deadline
        assertEquals(SignIns.Screen.WORKING, views.signIns("a").view().screen(), "back after it: its kept place starts it again");
        assertEquals(2, adds.get(), "a new sign-in: the one before had ended");
    }

    /** Gone again, the deadline counts from then; a window with no sign-in has none; the session's end cancels them. */
    @Test
    void eachGoneWindowHasOneDeadlineAndTheSessionsEndCancelsIt() {
        states.gone("b"); // signing in nowhere
        assertEquals(0, later.pending(), "nothing to keep, no deadline");
        views.signIns("a").start(Network.SIGNAL);
        states.gone("a");
        states.of("a").showSheet(sheet("a")); // back
        states.gone("a"); // and gone again
        assertEquals(1, later.pending(), "one deadline, counted from the last going");
        WindowViews.forget(svc);
        assertEquals(0, later.pending(), "the session's end leaves none waiting");
    }

    /** Back before the deadline, the window finds the same sign-in. */
    @Test
    void aWindowBackBeforeTheDeadlineKeepsItsSignIn() {
        views.signIns("a").start(Network.SIGNAL);
        states.gone("a");
        states.of("a").showSheet(sheet("a")); // the window tells something again: it's back
        later.runAll();
        var _ = views.signIns("a").view();
        assertEquals(1, adds.get(), "the same sign-in");
    }

    @Test
    void startingTheSameNetworkAgainKeepsTheRunning() {
        List<SignIns.View> told = new CopyOnWriteArrayList<>();
        SignIns a = views.signIns("a");
        a.start(Network.SIGNAL);
        a.onChanged(() -> told.add(a.view()));
        a.start(Network.SIGNAL);
        assertEquals(List.of(), told, "the same sign-in, not a new one");
        assertEquals(SignIns.Screen.WORKING, a.view().screen());
    }

    /** The picker reads the accounts once however many networks it shows: it's made each time it's asked. */
    @Test
    void thePickerReadsTheAccountsOnce() {
        SignIns a = views.signIns("a");
        a.start(null);
        accountsRead.set(0);
        var _ = a.view();
        assertEquals(1, accountsRead.get());
    }

    /** The picker is made each time it is asked: in the language now, with the networks and accounts as they are now. */
    @Test
    void thePickerIsMadeEachTimeItIsAsked() {
        String before = I18n.locale().getLanguage();
        try {
            I18n.use("es");
            SignIns a = views.signIns("a");
            a.start(null);
            I18n.use("en");
            assertEquals(I18n.t("accounts.add"), a.view().title(), "in the language now");
        } finally {
            I18n.use(before);
        }
    }

    @Test
    void leavingTheSheetEndsTheSignIn() {
        SignIns a = views.signIns("a");
        a.start(Network.SIGNAL);
        assertEquals(SignIns.Screen.WORKING, a.view().screen(), "its run started");
        states.of("a").closeSheet();
        assertEquals(SignIns.Screen.NONE, a.view().screen(), "and ended with the sheet");
    }

    @Test
    void backFromThePickerIsTheAccountsPage() {
        SignIns a = views.signIns("a");
        a.start(null);
        a.back();
        assertEquals(new WindowState.Sheet(SETTINGS, null, "accounts"), sheet("a"));
        assertEquals(SignIns.Screen.NONE, a.view().screen());
        a.start(Network.SIGNAL);
        a.back();
        assertEquals(new WindowState.Sheet(SETTINGS, null, "addAccount"), sheet("a"), "a network's back is the picker");
        assertEquals(SignIns.Screen.PICKER, a.view().screen());
    }

    @Test
    void everyChangeIsTold() {
        List<SignIns.Screen> told = new CopyOnWriteArrayList<>();
        SignIns a = views.signIns("a");
        a.onChanged(() -> told.add(a.view().screen()));
        a.start(null);
        a.choose("network:SIGNAL");
        states.of("a").closeSheet();
        assertEquals(List.of(SignIns.Screen.PICKER, SignIns.Screen.WORKING, SignIns.Screen.NONE), told);
        a.onChanged(null);
        a.start(null);
        assertEquals(3, told.size(), "no one listens any more");
        assertNull(views.signIns("b").view().embed());
    }

    /** The places are every session's: following them never keeps a session alive once nothing else holds it. */
    @Test
    @edu.umd.cs.findbugs.annotations.SuppressFBWarnings(value = "DM_GC", justification = "it measures what is kept after a collection (as its NOPMD says)")
    void followingThePlacesNeverKeepsTheSessionAlive() {
        java.lang.ref.WeakReference<ChatService> gone = startedThenDropped();
        for (int collections = 0; gone.get() != null; collections++) { // collected once only the places' listeners could hold it
            assertTrue(collections < 200, "the places' listeners keep the session alive");
            System.gc(); // NOPMD: DoNotCallGarbageCollectionExplicitly, it measures what is kept after a collection
        }
        states.of("z").showSheet(new WindowState.Sheet(SETTINGS, Network.SIGNAL, "addAccount")); // its listener lets go
    }

    private java.lang.ref.WeakReference<ChatService> startedThenDropped() {
        MockChatService other = new MockChatService();
        WindowViews.start(other, states, new ManualLater(), Clock.system(ZoneId.systemDefault()), Runnable::run).signIns("y").start(null);
        states.of("y").closeSheet();
        return new java.lang.ref.WeakReference<>(other);
    }

    @Test
    void anUploadNoStepTookIsDeleted(@org.junit.jupiter.api.io.TempDir java.nio.file.Path own) throws java.io.IOException {
        java.nio.file.Path folder = java.nio.file.Files.createDirectories(app.unichat.support.UploadFolder.path().resolve("t" + System.nanoTime()));
        java.nio.file.Path uploaded = java.nio.file.Files.writeString(folder.resolve("cookies.txt"), "# Netscape HTTP Cookie File\n");
        java.nio.file.Path mine = java.nio.file.Files.writeString(own.resolve("cookies.txt"), "# Netscape HTTP Cookie File\n");
        SignIns a = views.signIns("a");
        a.useCookieFile(uploaded);
        a.useCookieFile(mine);
        assertFalse(java.nio.file.Files.exists(uploaded), "no sign-in: the upload goes");
        assertTrue(java.nio.file.Files.exists(mine), "the person's own file stays");
        a.start(Network.SIGNAL);
        java.nio.file.Path another = java.nio.file.Files.writeString(java.nio.file.Files.createDirectories(folder).resolve("again.txt"), "x");
        a.useCookieFile(another);
        assertFalse(java.nio.file.Files.exists(another), "a run that asked for no file: it goes too");
    }
}
