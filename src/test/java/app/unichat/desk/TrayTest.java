package app.unichat.desk;

import app.unichat.api.Core;
import app.unichat.api.MemoryPreferences;
import app.unichat.api.Notice;
import app.unichat.api.Preferences;
import app.unichat.model.Chat;
import app.unichat.model.Message;
import app.unichat.model.MessageType;
import app.unichat.model.Network;
import app.unichat.service.NoticeTexts;
import app.unichat.service.SignInOutcome.State;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.awt.EventQueue;
import java.awt.image.BufferedImage;
import java.lang.reflect.InvocationTargetException;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The tray with no window in it: built on AWT's own thread (on macOS it shares the main thread with JavaFX, and AWT
 * called from the FX one hung the app), the core's notices, the count. Headless (surefire sets {@code java.awt.headless}):
 * there is no tray here, what's seen is the thread, where a click goes and what is told.
 */
class TrayTest {
    @TempDir Path dir;
    private final Preferences before = Core.preferences();
    private final MemoryPreferences prefs = new MemoryPreferences(Path.of("unused"));

    @BeforeEach
    void ownPreferences() {
        Core.use(prefs);
    }

    @AfterEach
    void theirPreferences() {
        Core.use(before);
    }

    private static Tray tray() {
        return new Tray(() -> { }, id -> { }, () -> { });
    }

    /** What AWT's thread had queued before this has run. */
    private static void awtDone() throws InterruptedException, InvocationTargetException {
        EventQueue.invokeAndWait(() -> { });
    }

    private static Chat chat(String id) {
        Chat c = new Chat(id);
        c.setTitle("Laura");
        c.setNetwork(Network.WHATSAPP);
        return c;
    }

    private static Message message(String chatId) {
        Message m = new Message("$1", chatId, "@laura", "Laura", false, Instant.parse("2030-01-01T12:00:00Z"));
        m.setType(MessageType.TEXT);
        m.setBody("hola");
        return m;
    }

    @Test
    void theTrayIsBuiltOnAwtsThreadAndSaysWhenItExists() throws Exception {
        CountDownLatch release = new CountDownLatch(1);
        CompletableFuture<Void> holding = new CompletableFuture<>();
        EventQueue.invokeLater(() -> { // AWT's thread busy: the tray waits for it
            holding.complete(null);
            try {
                release.await();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
        holding.get();
        Tray n = tray();
        CompletableFuture<Boolean> ready = n.ready();
        assertFalse(ready.isDone(), "built on AWT's thread, not the one that made the Tray");
        CompletableFuture<Boolean> onAwt = ready.thenApply(tray -> EventQueue.isDispatchThread());
        release.countDown();
        // The listener's own future first: a thread waiting in ready.get() runs ready's listeners itself when it wakes
        // (CompletableFuture's waiters help complete), and then the listener ran on the test's thread now and then.
        assertTrue(onAwt.get(), "it says so from AWT's thread: whoever listens hops to theirs");
        assertFalse(ready.get(), "no tray without a display");
        n.dispose();
    }

    /** A click on the tray before any notice handed the window a null chat, and opening it threw. */
    @Test
    void theTrayClickedBeforeAnyNoticeBringsTheWindowAlone() {
        AtomicInteger shown = new AtomicInteger();
        List<String> opened = new CopyOnWriteArrayList<>();
        Tray n = new Tray(shown::incrementAndGet, opened::add, () -> { });
        try {
            n.openLast(); // what the tray's click runs: no TrayIcon can be built headless to click
            assertEquals(1, shown.get(), "the window comes");
            assertEquals(List.of(), opened, "no chat to open");
        } finally {
            n.dispose();
        }
    }

    @Test
    void aMessageNoticeIsWhereTheTrayClickGoesAndAClearIsNot() throws Exception {
        List<String> opened = new CopyOnWriteArrayList<>();
        Tray n = new Tray(() -> { }, opened::add, () -> { });
        try {
            n.show(new Notice(Notice.Kind.MESSAGE, "!a", "Laura", "hola", "Laura: hola"));
            n.show(NoticeTexts.cleared("!b"));
            assertEquals("!a", n.lastChatId(), "a chat read doesn't move where the click goes");
            n.openLast();
            assertEquals(List.of("!a"), opened);
        } finally {
            n.dispose();
        }
    }

    @Test
    void withNoticesOffAMessageIsLeftOutAndAReminderStillComes() {
        prefs.setNotificationsEnabled(false);
        Tray n = tray();
        try {
            n.notify(chat("!a"), message("!a"));
            assertNull(n.lastChatId(), "no message notice with notices off");
            n.reminder(chat("!r"));
            assertEquals("!r", n.lastChatId(), "a reminder is asked for: it comes anyway");
        } finally {
            n.dispose();
        }
    }

    @Test
    void aMessageThePersonGetsIsTheCoresNotice() {
        Tray n = tray();
        try {
            n.notify(chat("!a"), message("!a"));
            assertEquals("!a", n.lastChatId(), "posted through the same notice as show(Notice)");
        } finally {
            n.dispose();
        }
    }

    /** macOS without the helper's notices allowed, or no tray: nothing to show it, and the log says so (once). */
    @Test
    void aNoticeWithNowhereToShowItIsSaidInTheLog() throws Exception {
        Tray n = tray();
        try {
            awtDone();
            assertFalse(n.saidNothingShown());
            assertFalse(n.show(NoticeTexts.reminder(chat("!r"))), "nowhere to show it: a window may draw it");
            awtDone();
            assertTrue(n.saidNothingShown(), "no tray headless: the notice went nowhere, and the log said so");
        } finally {
            n.dispose();
        }
    }

    /** What a session tells the computer reaches the tray with no window: a file not saved is a notice of its own. */
    @Test
    void whatASessionTellsTheComputerReachesTheTray() throws Exception {
        Tray n = tray();
        try {
            awtDone();
            app.unichat.service.Session.Shown shown = n.shown(new app.unichat.service.Session() {
                @Override public app.unichat.api.@Nullable CloudSync cloud() { return null; }
                @Override public void onShown(app.unichat.service.Session.@Nullable Shown s) { /* none here */ }
                @Override public CompletableFuture<Void> logout() { return CompletableFuture.completedFuture(null); }
                @Override public void stop() { /* nothing runs */ }
            });
            shown.cloudChanged(); // no cloud: nothing to show, and nothing throws
            shown.downloadFailed("foto.jpg", chat("!d"), "$m", "disco lleno");
            awtDone();
            assertTrue(n.saidNothingShown(), "told as a notice: no tray headless, so the log said it went nowhere");
        } finally {
            n.dispose();
        }
    }

    /**
     * The shortcut that brings Unichat forward follows its setting, changed in a window or on another computer: the
     * core's tray hears it and tells the menu-bar helper (a script standing in for it records what it's told).
     */
    @org.junit.jupiter.api.condition.DisabledOnOs(org.junit.jupiter.api.condition.OS.WINDOWS)
    @Test
    void theGlobalShortcutFollowsItsSettingInTheCore() throws Exception {
        Path told = dir.resolve("told.txt");
        CountDownLatch heard = new CountDownLatch(1);
        NativeBar bar = FakeHelper.recording(dir, told, "hotkey", heard::countDown);
        Tray n = tray();
        try {
            n.useBar(bar);
            prefs.setGlobalShortcut(false);
            heard.await();
            assertEquals("hotkey\t0", java.nio.file.Files.readString(told).strip());
        } finally {
            n.dispose();
            bar.close();
        }
    }

    /**
     * What the helper read first, with {@code early} run before {@code n} has it and {@code late} once it has: a line
     * is sent after both ({@code hotkey 1}), so without an ask that one is the first and the test fails at once.
     */
    private String firstLine(Tray n, Runnable early, Runnable late) throws java.io.IOException, InterruptedException {
        Path told = dir.resolve("told.txt");
        CountDownLatch read = new CountDownLatch(1);
        NativeBar bar = FakeHelper.recording(dir, told, "hotkey", read::countDown);
        try {
            early.run();
            n.useBar(bar); // what was asked before the helper was there is asked of it now
            late.run();
            bar.setGlobalShortcut(true);
            read.await();
            return java.nio.file.Files.readString(told).strip();
        } finally {
            n.dispose();
            bar.close();
        }
    }

    /**
     * The core brings its window (a program of its own): the menu-bar helper is asked to hand the window the turn, since
     * the core, which has no window, can't (macOS 14 lets only the active app hand it over).
     */
    @org.junit.jupiter.api.condition.DisabledOnOs(org.junit.jupiter.api.condition.OS.WINDOWS)
    @Test
    void theCoreBringingItsWindowAsksTheHelperForTheWindowsElsewhere() throws Exception {
        Tray n = tray();
        assertEquals("front\t0", firstLine(n, () -> { }, n::bringWindowForward));
    }

    /**
     * The core opening its window as it starts (a restart), before the helper is there: the ask is kept and made once it
     * is, else that window stayed behind the app in use.
     */
    @org.junit.jupiter.api.condition.DisabledOnOs(org.junit.jupiter.api.condition.OS.WINDOWS)
    @Test
    void aBringAskedBeforeTheHelperIsThereIsAskedOnceItIs() throws Exception {
        Tray n = tray();
        assertEquals("front\t0", firstLine(n, n::bringWindowForward, () -> { }));
    }

    /** One program: the tray's click brings the window here, and the helper is asked to bring this very program. */
    @org.junit.jupiter.api.condition.DisabledOnOs(org.junit.jupiter.api.condition.OS.WINDOWS)
    @Test
    void inOneProgramTheTraysClickAsksTheHelperForThisProgram() throws Exception {
        List<String> brought = new CopyOnWriteArrayList<>();
        Tray n = Tray.withTheWindowHere(brought::add, () -> { });
        assertEquals("front\t1", firstLine(n, () -> { }, () -> {
            n.openLast(); // the icon's click before any notice
            n.show(new Notice(Notice.Kind.MESSAGE, "!a", "Laura", "hola", "Laura: hola"));
            n.openLast(); // and after one
        }));
        assertEquals(List.of("", "!a"), brought, "the window here comes, at the notice's chat once there is one");
    }

    /** One program, Unichat opened again: the window here comes and this program is brought to the front, as from the tray. */
    @org.junit.jupiter.api.condition.DisabledOnOs(org.junit.jupiter.api.condition.OS.WINDOWS)
    @Test
    void inOneProgramOpenedAgainAsksTheHelperForThisProgram() throws Exception {
        List<String> brought = new CopyOnWriteArrayList<>();
        Tray n = Tray.withTheWindowHere(brought::add, () -> { });
        assertEquals("front\t1", firstLine(n, () -> { }, () -> n.bringHere("")));
        assertEquals(List.of(""), brought);
    }

    /** A core's tray has no window here: bringing one here asks the helper nothing (the core's opener brings its windows). */
    @org.junit.jupiter.api.condition.DisabledOnOs(org.junit.jupiter.api.condition.OS.WINDOWS)
    @Test
    void aCoresTrayBringsNoWindowHere() throws Exception {
        Tray n = tray();
        assertEquals("hotkey\t1", firstLine(n, () -> { }, () -> n.bringHere("!a")));
    }

    @Test
    void theCountIsTheTraysUnread() throws Exception {
        Tray n = tray();
        try {
            n.count(3);
            awtDone();
            assertEquals(3, n.unread());
            n.count(0);
            awtDone();
            assertEquals(0, n.unread());
        } finally {
            n.dispose();
        }
    }

    /** Ajustes or another computer turning notices on or off relabel the menu: the tray hears the setting itself. */
    @Test
    void theTrayHearsNoticesTurnedOnOrOffUntilItGoes() {
        Counted counted = new Counted(new MemoryPreferences(dir));
        Core.use(counted);
        Tray n = tray();
        assertEquals(1, counted.listeners.get(), "listening from the start");
        counted.setNotificationsEnabled(false); // relabels; nothing to label headless, and nothing throws
        n.dispose();
        assertEquals(0, counted.listeners.get(), "and no more once it's gone");
    }

    /** Preferences that count who listens. */
    private static final class Counted implements Preferences {
        private final Preferences in;
        final AtomicInteger listeners = new AtomicInteger();

        Counted(Preferences in) { this.in = in; }

        @Override public @Nullable String getString(String key) { return in.getString(key); }
        @Override public String getString(String key, String def) { return in.getString(key, def); }
        @Override public void set(String key, @Nullable String value) { in.set(key, value); }
        @Override public void clear(String key) { in.clear(key); }
        @Override public void flush() { in.flush(); }
        @Override public Path dir() { return in.dir(); }

        @Override public void addListener(Consumer<@Nullable String> l) {
            listeners.incrementAndGet();
            in.addListener(l);
        }

        @Override public void removeListener(Consumer<@Nullable String> l) {
            listeners.decrementAndGet();
            in.removeListener(l);
        }
    }

    @Test
    void theIconCarriesARingWhileSavingAndIsItselfOtherwise() {
        BufferedImage icon = new BufferedImage(32, 32, BufferedImage.TYPE_INT_ARGB);
        assertSame(icon, TrayIcons.withProgress(icon, Double.NaN), "nothing going on: as it is");
        BufferedImage half = TrayIcons.withProgress(icon, 0.5);
        assertNotEquals(0, half.getRGB(4, 24) >>> 24, "the ring, in the lower left corner");
        assertEquals(0, half.getRGB(28, 4) >>> 24, "the rest of the icon untouched");
        assertNotEquals(0, TrayIcons.withProgress(icon, -1).getRGB(8, 18) >>> 24, "still unknown: a ring too");
    }

    @Test
    void aSignInFromTheVaultThatNeedsThePersonIsAlwaysToldASuccessOnlyWithNotices() {
        for (boolean on : new boolean[] {true, false}) {
            assertTrue(Tray.tellsSharedSignIn(State.FAILED, on), "a failure, notices " + on);
            assertTrue(Tray.tellsSharedSignIn(State.NEEDS_PIN, on), "a PIN to type, notices " + on);
            assertTrue(Tray.tellsSharedSignIn(State.NEEDS_PASSWORD, on), "Telegram's password to type, notices " + on);
            assertFalse(Tray.tellsSharedSignIn(State.SIGNING_IN, on), "under way, notices " + on);
        }
        assertTrue(Tray.tellsSharedSignIn(State.SIGNED_IN, true));
        assertFalse(Tray.tellsSharedSignIn(State.SIGNED_IN, false));
    }

    /**
     * The menu-bar icon's left click follows the windows the core knows (any program's): with one shown and focused it
     * opens the menu, otherwise it brings the window. Nothing in the core told the tray, so it only ever brought it.
     */
    @Test
    void theLeftClickFollowsTheWindowsTheCoreKnows() {
        app.unichat.service.WindowStates states = app.unichat.service.WindowStates.inMemory();
        Tray n = tray();
        try {
            n.follow(states);
            assertFalse(n.leftClickOpensMenu(), "no window: the click brings one");
            app.unichat.api.WindowState w = states.of("java");
            w.onTitle(t -> { }); // the window connects
            w.focus(true);
            assertTrue(n.leftClickOpensMenu(), "shown and focused: the menu");
            w.focus(false);
            assertFalse(n.leftClickOpensMenu(), "behind another app: the click brings it");
            w.focus(true);
            w.shown(false);
            assertFalse(n.leftClickOpensMenu(), "minimised: the click brings it");
            w.shown(true);
            states.gone("java");
            assertFalse(n.leftClickOpensMenu(), "its program ended");
        } finally {
            n.dispose();
        }
    }
}
