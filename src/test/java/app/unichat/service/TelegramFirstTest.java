package app.unichat.service;

import app.unichat.api.Core;
import app.unichat.api.LocalBridges;
import app.unichat.api.SettingsPages;
import app.unichat.api.SignIns;
import app.unichat.api.TelegramApiKeys;
import app.unichat.model.Network;
import app.unichat.support.I18n;
import app.unichat.support.ManualLater;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.ZoneId;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Semaphore;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Telegram asks for the person's own keys before its bridge's sign-in, with the group the Networks page draws
 * ({@code service/pages/TelegramKeysGroup}), and goes on to the bridge once they're kept and Telegram has them.
 */
class TelegramFirstTest {
    private static final String HASH = "0123456789abcdef0123456789abcdef";
    private final TelegramApiKeys keysBefore = Core.telegramKeys();
    private final LocalBridges bridgesBefore = Core.localBridges();
    private final FakeTelegramKeys keys = new FakeTelegramKeys();
    private final BridgeDemo svc = new BridgeDemo();
    private final ScriptedBridgeSignIn bridge = new ScriptedBridgeSignIn();
    private final WindowViews views;

    TelegramFirstTest() {
        svc.signIn = bridge;
        bridge.flows = List.of(BridgeFlowRunTest.PHONE, BridgeFlowRunTest.QR);
        views = WindowViews.start(svc, WindowStates.inMemory(), new ManualLater(), Clock.system(ZoneId.systemDefault()), Runnable::run);
    }

    /** Set before each test: the real core is put back after the fields are made (RealCoreRoles). */
    @BeforeEach
    void fakes() {
        Core.use(keys);
        Core.use(LocalBridges.NONE);
    }

    @AfterEach
    void back() {
        WindowViews.forget(svc);
        Core.use(keysBefore);
        Core.use(bridgesBefore);
    }

    private SignIns telegram() {
        SignIns s = views.signIns("a");
        s.start(Network.TELEGRAM);
        return s;
    }

    private static SettingsPages.Item item(SignIns.View v, String id) {
        SettingsPages.Group g = v.keys();
        assertNotNull(g, "the keys' group");
        return g.items().stream().filter(i -> i.id().equals(id)).findFirst().orElseThrow();
    }

    @Test
    void telegramAsksForItsKeysFirst() {
        SignIns.View v = telegram().view();
        assertEquals(SignIns.Screen.TELEGRAM_KEYS, v.screen());
        assertEquals(I18n.t("login.connectTitle", "Telegram"), v.title());
        assertEquals(I18n.t("common.back"), v.back());
        SettingsPages.Group g = v.keys();
        assertNotNull(g);
        assertEquals(List.of("addAccount.text0", "addAccount.text1", "telegram.open", "telegram.id", "telegram.hash", "telegram.save"),
                g.items().stream().map(SettingsPages.Item::id).toList(), "phase 6's group, in its order");
        assertEquals(SettingsPages.Kind.SECRET, item(v, "telegram.hash").kind());
        assertEquals(I18n.t("accounts.saveContinue"), item(v, "telegram.save").label());
        assertNull(views.signIns("b").view().keys(), "only Telegram's keys screen has the group");
    }

    @Test
    void theHashIsNeverInTheView() throws Exception {
        SignIns s = telegram();
        s.set("telegram.id", "12ab"); // wrong: the hash stays typed, held by the core
        s.set("telegram.hash", HASH);
        s.press("telegram.save", "").get();
        SignIns.View v = s.view();
        assertEquals(SettingsPages.HELD, item(v, "telegram.hash").value(), "held, never sent back");
        String sent = app.unichat.wire.WireJson.mapper().writeValueAsString(v);
        assertFalse(sent.contains(HASH), sent);
    }

    @Test
    void wrongKeysStayWithTheGroupsWords() throws Exception {
        SignIns s = telegram();
        s.set("telegram.id", "x");
        s.press("telegram.save", "").get();
        SignIns.View v = s.view();
        assertEquals(SignIns.Screen.TELEGRAM_KEYS, v.screen());
        assertEquals("api_id: digits only", item(v, "telegram.result").label());
        assertEquals(SettingsPages.Tone.ERROR, item(v, "telegram.result").tone());
        assertEquals("", keys.apiId(), "nothing saved");
        assertTrue(bridge.started().isEmpty());
    }

    @Test
    void rightKeysGoOnToTheBridge() throws Exception {
        SignIns s = telegram();
        s.set("telegram.id", "123");
        s.set("telegram.hash", HASH);
        s.press("telegram.save", "").get();
        assertEquals("123", keys.apiId());
        assertEquals(HASH, keys.apiHash());
        SignIns.View v = s.view();
        assertEquals(SignIns.Screen.FLOWS, v.screen(), "the bridge's own sign-in");
        assertNull(v.keys());
    }

    /** Keys kept elsewhere (Redes, another window) while this screen showed: its Save goes on with them. */
    @Test
    void keysKeptElsewhereGoOnWhenSaveIsPressed() throws Exception {
        SignIns s = telegram();
        keys.save("123", HASH);
        s.press("telegram.save", "").get();
        assertEquals(SignIns.Screen.FLOWS, s.view().screen(), "the bridge's own sign-in");
    }

    /**
     * Leaving while the keys' screen is being drawn (the run's lock held, about to show) ends both: the window's
     * sign-in stops its run outside its own lock, so neither waits for the other.
     */
    @Test
    void leavingWhileTheKeysAreDrawnLocksNothing() throws Exception {
        SignIns s = telegram();
        CountDownLatch reading = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        keys.onRead = () -> {
            keys.onRead = null;
            reading.countDown();
            try {
                release.await();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        };
        Thread typing = Thread.ofPlatform().daemon().start(() -> s.set("telegram.id", "1"));
        reading.await();
        Thread leaving = Thread.ofPlatform().daemon().start(s::back);
        while (leaving.isAlive() && !waitsFor(leaving, typing)) Thread.onSpinWait(); // on the lock the keys are read under
        release.countDown();
        typing.join(); // lesson-ok: test-future-join (a Thread's join)
        leaving.join(); // lesson-ok: test-future-join (a Thread's join)
        assertEquals(SignIns.Screen.PICKER, s.view().screen());
    }

    /** Whether {@code waiting} is blocked on a lock {@code holding} holds. */
    private static boolean waitsFor(Thread waiting, Thread holding) {
        java.lang.management.ThreadInfo i = java.lang.management.ManagementFactory.getThreadMXBean().getThreadInfo(waiting.threadId());
        return i != null && i.getLockOwnerId() == holding.threadId();
    }

    @Test
    void anItemNotDrawnIsRefused() {
        SignIns s = telegram();
        IllegalStateException gone = assertThrows(IllegalStateException.class, () -> s.press("settings.gone.x", ""));
        assertEquals(I18n.t("settings.gone"), gone.getMessage());
        assertThrows(IllegalStateException.class, () -> s.set("settings.gone.x", "1"));
        assertThrows(IllegalArgumentException.class, () -> s.press("telegram.id", ""), "a field isn't pressed");
        SignIns picker = views.signIns("b");
        picker.start(null);
        assertThrows(IllegalStateException.class, () -> picker.set("telegram.id", "123"), "no keys on the picker");
        assertThrows(IllegalStateException.class, () -> picker.press("telegram.save", ""));
    }

    /** Telegram starts again with the keys (phase 6's group does it): the bridge's sign-in waits for it, saying so. */
    @Test
    void rightKeysWaitForTelegramToStartAgain() throws Exception {
        CountDownLatch release = new CountDownLatch(1);
        Semaphore restarting = new Semaphore(0);
        Core.use(holding(restarting, release));
        SignIns s = telegram();
        Semaphore told = new Semaphore(0);
        s.onChanged(told::release);
        s.set("telegram.id", "123");
        s.set("telegram.hash", HASH);
        s.press("telegram.save", "").get();
        restarting.acquire();
        SignIns.View waiting = s.view();
        assertEquals(SignIns.Screen.WORKING, waiting.screen());
        assertTrue(waiting.busy());
        assertEquals(I18n.t("accounts.preparing", "Telegram"), waiting.status());
        assertEquals(0, bridge.flowsAsked(), "nothing asked of the bridge yet");
        release.countDown();
        while (s.view().screen() != SignIns.Screen.FLOWS) told.acquire();
    }

    @Test
    void leftWhileTelegramStartsAgainNothingGoesOn() throws Exception {
        CountDownLatch release = new CountDownLatch(1);
        Semaphore restarting = new Semaphore(0);
        java.util.concurrent.atomic.AtomicReference<Thread> restart = new java.util.concurrent.atomic.AtomicReference<>();
        Core.use(new LocalBridges() {
            @Override public boolean available() { return true; }

            @Override public void restartBridge(String b) throws InterruptedException {
                restart.set(Thread.currentThread());
                restarting.release();
                release.await();
            }
        });
        SignIns s = telegram();
        s.set("telegram.id", "123");
        s.set("telegram.hash", HASH);
        s.press("telegram.save", "").get();
        restarting.acquire();
        views.states().of("a").closeSheet();
        release.countDown();
        restart.get().join(); // lesson-ok: test-future-join (a Thread's join: what runs once Telegram started has run)
        assertEquals(SignIns.View.NONE, s.view());
        assertEquals(0, bridge.flowsAsked(), "the bridge never asked");
    }

    /** A local server whose Telegram start blocks until {@code release}, saying when it began. */
    private static LocalBridges holding(Semaphore restarting, CountDownLatch release) {
        return new LocalBridges() {
            @Override public boolean available() { return true; }

            @Override public void restartBridge(String b) throws InterruptedException {
                restarting.release();
                release.await();
            }
        };
    }
}
